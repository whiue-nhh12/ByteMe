import http from "k6/http";
import { check, sleep } from "k6";
import { Counter, Rate, Trend } from "k6/metrics";

const baseUrl = (__ENV.BASE_URL || "http://127.0.0.1:8080").replace(/\/+$/, "");
const searchQuery = __ENV.SEARCH_QUERY || "Phở";
const userEmail = __ENV.USER_EMAIL || "an.customer@byteme.example";
const userPassword = __ENV.USER_PASSWORD || "ByteMeDemo!2026";
const thinkTime = Number(__ENV.THINK_TIME !== undefined ? __ENV.THINK_TIME : "0.1");
const requestTimeout = __ENV.REQUEST_TIMEOUT || "30s";

if (!Number.isFinite(thinkTime) || thinkTime < 0) {
  throw new Error("THINK_TIME must be a non-negative number");
}

const foodsDuration = new Trend("foods_duration", true);
const searchDuration = new Trend("search_duration", true);
const cartDuration = new Trend("cart_duration", true);
const loginDuration = new Trend("login_duration", true);

const authThrottled503 = new Counter("auth_throttled_503");
const unexpectedHttpErrors = new Rate("unexpected_http_errors");
const foodsFailed = new Rate("foods_failed");
const searchFailed = new Rate("search_failed");
const cartFailed = new Rate("cart_failed");
const loginUnexpectedFailed = new Rate("login_unexpected_failed");

const foodsUrl = `${baseUrl}/api/foods`;
const searchUrl = `${baseUrl}/api/foods/search?q=${encodeURIComponent(searchQuery)}`;
const cartUrl = `${baseUrl}/api/cart`;
const loginUrl = `${baseUrl}/api/auth/token`;
const loginBody = JSON.stringify({ email: userEmail, password: userPassword });
const jsonHeaders = { "Content-Type": "application/json" };

export const options = {
  discardResponseBodies: true,
  stages: [
    { duration: "30s", target: 50 },
    { duration: "1m", target: 200 },
    { duration: "1m", target: 500 },
    { duration: "30s", target: 0 },
  ],
  summaryTrendStats: ["avg", "min", "med", "max", "p(50)", "p(90)", "p(95)", "p(99)"],
};

export function setup() {
  const health = http.get(`${baseUrl}/actuator/health`, { timeout: "10s", tags: { endpoint: "health" } });
  if (health.status !== 200) {
    throw new Error(`Backend health check failed: HTTP ${health.status}`);
  }

  const loginRes = http.post(loginUrl, loginBody, {
    headers: jsonHeaders,
    timeout: requestTimeout,
    tags: { endpoint: "setup_login" },
    responseType: "text",
  });
  if (loginRes.status !== 200) {
    throw new Error(`Setup login failed: HTTP ${loginRes.status} ${loginRes.body}`);
  }

  const token = loginRes.json("accessToken") || loginRes.json("token");
  if (!token) {
    throw new Error(`Setup login response missing token field: ${loginRes.body}`);
  }
  return { token };
}

export default function (data) {
  const foodsRes = http.get(foodsUrl, {
    timeout: requestTimeout,
    tags: { endpoint: "foods" },
  });
  const foodsOk = foodsRes.status === 200;
  check(foodsRes, { "GET /api/foods status is 200": () => foodsOk });
  foodsDuration.add(foodsRes.timings.duration);
  foodsFailed.add(!foodsOk);
  unexpectedHttpErrors.add(!foodsOk);

  const searchRes = http.get(searchUrl, {
    timeout: requestTimeout,
    tags: { endpoint: "search" },
  });
  const searchOk = searchRes.status === 200;
  check(searchRes, { "GET /api/foods/search status is 200": () => searchOk });
  searchDuration.add(searchRes.timings.duration);
  searchFailed.add(!searchOk);
  unexpectedHttpErrors.add(!searchOk);

  const cartRes = http.get(cartUrl, {
    headers: { Authorization: `Bearer ${data.token}` },
    timeout: requestTimeout,
    tags: { endpoint: "cart" },
  });
  const cartOk = cartRes.status === 200;
  check(cartRes, { "GET /api/cart status is 200": () => cartOk });
  cartDuration.add(cartRes.timings.duration);
  cartFailed.add(!cartOk);
  unexpectedHttpErrors.add(!cartOk);

  const loginRes = http.post(loginUrl, loginBody, {
    headers: jsonHeaders,
    timeout: requestTimeout,
    tags: { endpoint: "login" },
  });
  loginDuration.add(loginRes.timings.duration);
  if (loginRes.status === 503) {
    authThrottled503.add(1);
    loginUnexpectedFailed.add(false);
    unexpectedHttpErrors.add(false);
    check(loginRes, { "POST /api/auth/token status is 200 or 503": () => true });
  } else {
    const loginOk = loginRes.status === 200;
    check(loginRes, { "POST /api/auth/token status is 200 or 503": () => loginOk });
    loginUnexpectedFailed.add(!loginOk);
    unexpectedHttpErrors.add(!loginOk);
  }

  if (thinkTime > 0) {
    sleep(thinkTime);
  }
}
