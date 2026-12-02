import http from 'k6/http';
import { check } from 'k6';
import { Trend } from 'k6/metrics';

// Run MODE=cold once immediately after restarting the backend. Each VU requests
// a different cache key, so one cold run samples every selected key exactly once.
// Run MODE=warm on the same backend afterward; setup() primes the same keys.
// MODE=uncached is an optional control with APP_CACHE_ENABLED=false.
const MODE = __ENV.MODE || 'warm';
const BASE_URL = (__ENV.BASE_URL || 'http://127.0.0.1:8080').replace(/\/+$/, '');

function parseIds(value, fallback, label) {
  const ids = (value || fallback).split(',').map((item) => Number(item.trim()));
  if (ids.length === 0 || ids.some((id) => !Number.isSafeInteger(id) || id <= 0)) {
    throw new Error(`${label} must be a comma-separated list of positive integer IDs`);
  }
  if (new Set(ids).size !== ids.length) {
    throw new Error(`${label} must not contain duplicate IDs`);
  }
  return ids;
}

// IDs match src/main/resources/db/seed.sql. Override them if the Kaggle dataset
// has different seed data. Food 12 is intentionally excluded because it is INACTIVE.
const FOOD_IDS = parseIds(
  __ENV.FOOD_IDS,
  '1,2,3,4,5,6,7,8,9,10,11,13,14,15,16,17,18',
  'FOOD_IDS',
);
const CATEGORY_IDS = parseIds(__ENV.CATEGORY_IDS, '1,2,3,4,5,6', 'CATEGORY_IDS');
const COLD_KEY_COUNT = FOOD_IDS.length + CATEGORY_IDS.length + 1; // food details + category lists + "all"

if (!['cold', 'warm', 'uncached'].includes(MODE)) {
  throw new Error('MODE must be one of: cold, warm, uncached');
}

const VUS_LOW = Number(__ENV.VUS_LOW || 50);
const VUS_MID = Number(__ENV.VUS_MID || 200);
const VUS_HIGH = Number(__ENV.VUS_HIGH || 500);
const STAGE_LOW = __ENV.STAGE_LOW || '30s';
const STAGE_MID = __ENV.STAGE_MID || '60s';
const STAGE_HIGH = __ENV.STAGE_HIGH || '60s';
const STAGE_DOWN = __ENV.STAGE_DOWN || '30s';

if ([VUS_LOW, VUS_MID, VUS_HIGH].some((vus) => !Number.isSafeInteger(vus) || vus <= 0)) {
  throw new Error('VUS_LOW, VUS_MID, and VUS_HIGH must be positive integers');
}

const timing = {
  cold: {
    listAll: new Trend('cache_cold_list_all_ms', true),
    listCategory: new Trend('cache_cold_list_category_ms', true),
    foodDetail: new Trend('cache_cold_food_detail_ms', true),
  },
  warm: {
    listAll: new Trend('cache_warm_list_all_ms', true),
    listCategory: new Trend('cache_warm_list_category_ms', true),
    foodDetail: new Trend('cache_warm_food_detail_ms', true),
  },
  uncached: {
    listAll: new Trend('cache_disabled_list_all_ms', true),
    listCategory: new Trend('cache_disabled_list_category_ms', true),
    foodDetail: new Trend('cache_disabled_food_detail_ms', true),
  },
};

export const options = MODE === 'cold'
  ? {
      scenarios: {
        one_request_per_cold_key: {
          executor: 'per-vu-iterations',
          vus: COLD_KEY_COUNT,
          iterations: 1,
          maxDuration: '2m',
        },
      },
      thresholds: {
        http_req_failed: ['rate<0.01'],
        checks: ['rate==1'],
      },
    }
  : {
      stages: [
        { duration: STAGE_LOW, target: VUS_LOW },
        { duration: STAGE_MID, target: VUS_MID },
        { duration: STAGE_HIGH, target: VUS_HIGH },
        { duration: STAGE_DOWN, target: 0 },
      ],
      thresholds: {
        http_req_failed: ['rate<0.01'],
        checks: ['rate==1'],
      },
    };

function targets() {
  const listAll = { endpoint: 'list_all', key: 'all', url: `${BASE_URL}/api/foods` };
  const listCategories = CATEGORY_IDS.map((id) => ({
    endpoint: 'list_category',
    key: `category-${id}`,
    url: `${BASE_URL}/api/foods?categoryId=${id}`,
  }));
  const foodDetails = FOOD_IDS.map((id) => ({
    endpoint: 'food_detail',
    key: `food-${id}`,
    url: `${BASE_URL}/api/foods/${id}`,
  }));
  return [listAll, ...listCategories, ...foodDetails];
}

function getTarget(target, phase) {
  const tags = { endpoint: target.endpoint, cache_key: target.key, phase };
  const response = http.get(target.url, { tags, responseType: 'text' });
  const label = `${target.endpoint} ${target.key} returns HTTP 200`;
  check(response, { [label]: (res) => res.status === 200 }, tags);
  const trendName = target.endpoint === 'list_all'
    ? 'listAll'
    : target.endpoint === 'list_category' ? 'listCategory' : 'foodDetail';
  timing[phase][trendName].add(response.timings.duration, tags);
  return response;
}

export function setup() {
  // Health is not cached and does not warm any menu key.
  const health = http.get(`${BASE_URL}/actuator/health`, { tags: { endpoint: 'health' } });
  if (health.status !== 200) {
    throw new Error(`Backend health check failed: HTTP ${health.status} at ${BASE_URL}`);
  }

  // Warm/uncached load runs make setup traffic before measured VU traffic. In
  // uncached mode these requests warm the JVM/DB path, but NoOpCacheManager stores nothing.
  if (MODE !== 'cold') {
    for (const target of targets()) {
      const response = http.get(target.url, {
        tags: { endpoint: target.endpoint, cache_key: target.key, phase: 'setup' },
      });
      if (response.status !== 200) {
        throw new Error(`Setup request for ${target.key} failed: HTTP ${response.status}`);
      }
    }
  }
}

export default function () {
  if (MODE === 'cold') {
    // Per-VU unique key mapping: 1 all-menu key, each category key, each active food ID.
    const index = __VU - 1;
    if (index === 0) {
      getTarget({ endpoint: 'list_all', key: 'all', url: `${BASE_URL}/api/foods` }, MODE);
    } else if (index <= CATEGORY_IDS.length) {
      const categoryId = CATEGORY_IDS[index - 1];
      getTarget({
        endpoint: 'list_category',
        key: `category-${categoryId}`,
        url: `${BASE_URL}/api/foods?categoryId=${categoryId}`,
      }, MODE);
    } else {
      const foodId = FOOD_IDS[index - CATEGORY_IDS.length - 1];
      getTarget({
        endpoint: 'food_detail',
        key: `food-${foodId}`,
        url: `${BASE_URL}/api/foods/${foodId}`,
      }, MODE);
    }
    return;
  }

  // Same 40/30/30 endpoint mix for warm-cache and cache-disabled control runs.
  const roll = Math.random();
  if (roll < 0.4) {
    getTarget({ endpoint: 'list_all', key: 'all', url: `${BASE_URL}/api/foods` }, MODE);
  } else if (roll < 0.7) {
    const categoryId = CATEGORY_IDS[Math.floor(Math.random() * CATEGORY_IDS.length)];
    getTarget({
      endpoint: 'list_category',
      key: `category-${categoryId}`,
      url: `${BASE_URL}/api/foods?categoryId=${categoryId}`,
    }, MODE);
  } else {
    const foodId = FOOD_IDS[Math.floor(Math.random() * FOOD_IDS.length)];
    getTarget({
      endpoint: 'food_detail',
      key: `food-${foodId}`,
      url: `${BASE_URL}/api/foods/${foodId}`,
    }, MODE);
  }
}
