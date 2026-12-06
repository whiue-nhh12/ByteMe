import http from 'k6/http';
import { check } from 'k6';
import { Trend } from 'k6/metrics';
import exec from 'k6/execution';

// Two comparison cases:
// MODE=warm: backend cache enabled; setup primes every selected cache key.
// MODE=uncached: backend cache disabled; setup warms JVM/DB path only.
// Keep RATE, DURATION, IDs, data, and runtime identical between the two runs.
const MODE = __ENV.MODE || 'warm';
const BASE_URL = (__ENV.BASE_URL || 'http://127.0.0.1:8080').replace(/\/+$/, '');
const RATE = Number(__ENV.RATE || 50); // target iterations (requests) per second
const DURATION = __ENV.DURATION || '5m';
const WARMUP_RATE = Number(__ENV.WARMUP_RATE || Math.min(RATE, 25));
const WARMUP_DURATION = __ENV.WARMUP_DURATION || '1m';
const WARMUP_SETTLE_DURATION = __ENV.WARMUP_SETTLE_DURATION || '30s';
const PRE_ALLOCATED_VUS = Number(__ENV.PRE_ALLOCATED_VUS || 100);
const MAX_VUS = Number(__ENV.MAX_VUS || 500);
const REQUEST_TIMEOUT = __ENV.REQUEST_TIMEOUT || '30s';

function parseIds(value, fallback, label) {
  const ids = (value || fallback).split(',').map((item) => Number(item.trim()));
  if (!ids.length || ids.some((id) => !Number.isSafeInteger(id) || id <= 0)) {
    throw new Error(`${label} must be comma-separated positive integer IDs`);
  }
  if (new Set(ids).size !== ids.length) throw new Error(`${label} must not contain duplicate IDs`);
  return ids;
}

function durationSeconds(value, label) {
  const match = value.match(/^(\d+)(s|m)$/);
  if (!match) throw new Error(`${label} must use integer seconds or minutes, for example 30s or 1m`);
  return Number(match[1]) * (match[2] === 'm' ? 60 : 1);
}

// Seed IDs known ACTIVE; override only when using a different seed. Food 12 is INACTIVE.
const FOOD_IDS = parseIds(__ENV.FOOD_IDS, '1,2,3,4,5,6,7,8,9,10,11,13,14,15,16,17,18', 'FOOD_IDS');
const CATEGORY_IDS = parseIds(__ENV.CATEGORY_IDS, '1,2,3,4,5,6', 'CATEGORY_IDS');
if (!['warm', 'uncached'].includes(MODE)) throw new Error('MODE must be warm or uncached');
if (!Number.isSafeInteger(RATE) || RATE <= 0) throw new Error('RATE must be a positive integer');
if (!Number.isSafeInteger(WARMUP_RATE) || WARMUP_RATE <= 0) throw new Error('WARMUP_RATE must be a positive integer');
const measurementStartSeconds = durationSeconds(WARMUP_DURATION, 'WARMUP_DURATION') +
  durationSeconds(WARMUP_SETTLE_DURATION, 'WARMUP_SETTLE_DURATION');
if (!Number.isSafeInteger(PRE_ALLOCATED_VUS) || PRE_ALLOCATED_VUS <= 0 ||
    !Number.isSafeInteger(MAX_VUS) || MAX_VUS < PRE_ALLOCATED_VUS) {
  throw new Error('VUs must be positive integers and MAX_VUS >= PRE_ALLOCATED_VUS');
}

const trends = {
  all: new Trend('menu_all_duration', true),
  category: new Trend('menu_category_duration', true),
  detail: new Trend('food_detail_duration', true),
};

export const options = {
  scenarios: {
    warmup: {
      executor: 'constant-arrival-rate',
      rate: WARMUP_RATE,
      timeUnit: '1s',
      duration: WARMUP_DURATION,
      preAllocatedVUs: PRE_ALLOCATED_VUS,
      maxVUs: MAX_VUS,
      gracefulStop: WARMUP_SETTLE_DURATION,
    },
    measure: {
      executor: 'constant-arrival-rate',
      startTime: `${measurementStartSeconds}s`,
      rate: RATE,
      timeUnit: '1s',
      duration: DURATION,
      preAllocatedVUs: PRE_ALLOCATED_VUS,
      maxVUs: MAX_VUS,
      gracefulStop: '30s',
    },
  },
  thresholds: {
    'http_req_failed{scenario:warmup}': ['rate<0.01'],
    'checks{scenario:warmup}': ['rate==1'],
    'dropped_iterations{scenario:warmup}': ['count==0'],
    'http_req_failed{scenario:measure}': ['rate<0.01'],
    'checks{scenario:measure}': ['rate==1'],
    'dropped_iterations{scenario:measure}': ['count==0'],
  },
  summaryTrendStats: ['min', 'med', 'avg', 'max', 'p(90)', 'p(95)', 'p(99)'],
};

function get(url, endpoint, key) {
  const phase = exec.scenario.name;
  const tags = { endpoint, cache_key: key, mode: MODE, phase };
  const response = http.get(url, { tags, timeout: REQUEST_TIMEOUT });
  check(response, { [`${endpoint} returns HTTP 200`]: (r) => r.status === 200 }, tags);
  trends[endpoint].add(response.timings.duration, tags);
}

function targets() {
  return [
    { endpoint: 'all', key: 'all', url: `${BASE_URL}/api/foods` },
    ...CATEGORY_IDS.map((id) => ({ endpoint: 'category', key: `category-${id}`, url: `${BASE_URL}/api/foods?categoryId=${id}` })),
    ...FOOD_IDS.map((id) => ({ endpoint: 'detail', key: `food-${id}`, url: `${BASE_URL}/api/foods/${id}` })),
  ];
}

export function setup() {
  const health = http.get(`${BASE_URL}/actuator/health`, { timeout: '10s', tags: { endpoint: 'health' } });
  if (health.status !== 200 || health.json('status') !== 'UP') {
    throw new Error(`Backend health check failed: HTTP ${health.status}`);
  }
  // Prime cache only in the cache-enabled case. For uncached, same requests warm JVM/DB path.
  for (const target of targets()) {
    const response = http.get(target.url, {
      timeout: REQUEST_TIMEOUT,
      tags: { endpoint: target.endpoint, cache_key: target.key, phase: 'setup' },
    });
    if (response.status !== 200) throw new Error(`Preflight ${target.key} failed: HTTP ${response.status}`);
  }
  return { ready: true };
}

export default function () {
  // Fixed 40/30/30 mix, deterministic per VU iteration, avoiding random workload drift.
  const slot = exec.vu.iterationInScenario % 10;
  if (slot < 4) {
    get(`${BASE_URL}/api/foods`, 'all', 'all');
  } else if (slot < 7) {
    const index = Math.floor(exec.vu.iterationInScenario / 10) % CATEGORY_IDS.length;
    const id = CATEGORY_IDS[index];
    get(`${BASE_URL}/api/foods?categoryId=${id}`, 'category', `category-${id}`);
  } else {
    const index = Math.floor(exec.vu.iterationInScenario / 10) % FOOD_IDS.length;
    const id = FOOD_IDS[index];
    get(`${BASE_URL}/api/foods/${id}`, 'detail', `food-${id}`);
  }
}
