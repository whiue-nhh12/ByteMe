// Benchmark A/B checkout đồng thời (Pha 2, Thành viên 2).
// Chạy qua run_checkout_ab.py (chuẩn bị dữ liệu, bật/tắt cờ concurrency, đối soát DB).
// Có thể chạy tay: k6 run -e BASE_URL=... -e HOT_A=<foodId> -e HOT_B=<foodId> checkout_ab_k6.js
//
// Mỗi VU là một khách riêng. Mỗi vòng lặp:
//   1. Dọn giỏ, thêm 2 món "nóng" HOT_A, HOT_B (VU chẵn A→B, VU lẻ B→A để thử deadlock thứ tự khóa);
//      với ITEMS_PER_CART=1 chỉ thêm HOT_A.
//   2. Gửi đồng thời 3 POST /api/orders cho cùng một giỏ: 2 request cùng Idempotency-Key (mô phỏng retry
//      sau timeout) + 1 request key khác (mô phỏng bấm đặt hàng 2 lần).
//      Đúng: tối đa 1 đơn; 2 request cùng key nhận cùng đơn; request còn lại nhận 400 EMPTY_CART.
//   3. Cứ CANCEL_EVERY vòng, nếu có đơn thì gửi đồng thời 2 DELETE /api/orders/{id}.
//      Đúng: chỉ 1 lần chuyển sang CANCELLED (hoàn kho 1 lần).
import http from "k6/http";
import { Counter, Trend } from "k6/metrics";
import exec from "k6/execution";

const BASE_URL = (__ENV.BASE_URL || "http://localhost:8090").replace(/\/$/, "");
const CUSTOMERS = parseInt(__ENV.CUSTOMERS || "100", 10);
const VUS = parseInt(__ENV.VUS || String(CUSTOMERS), 10);
const ITERATIONS = parseInt(__ENV.ITERATIONS || "2000", 10);
const HOT_A = parseInt(__ENV.HOT_A || "0", 10);
const HOT_B = parseInt(__ENV.HOT_B || "0", 10);
const EMAIL_PREFIX = __ENV.EMAIL_PREFIX || "ab.cust.";
const PASSWORD = __ENV.PASSWORD || "ByteMeDemo!2026";
const CANCEL_EVERY = parseInt(__ENV.CANCEL_EVERY || "2", 10);
// 2 (mặc định): giỏ có 2 món nóng, thứ tự ngược nhau giữa VU chẵn/lẻ -> lộ deadlock thứ tự khóa.
// 1: mọi giỏ chỉ có HOT_A -> không có deadlock thứ tự, đo riêng oversell/lost update.
const ITEMS_PER_CART = parseInt(__ENV.ITEMS_PER_CART || "2", 10);
const RUN_LABEL = __ENV.RUN_LABEL || "run";
const SUMMARY_FILE = __ENV.SUMMARY_FILE || `checkout-ab-${RUN_LABEL}-k6.json`;

if (!HOT_A || !HOT_B) throw new Error("Thiếu HOT_A/HOT_B (ID hai món dùng để tranh chấp).");
if (VUS > CUSTOMERS) throw new Error("VUS phải <= CUSTOMERS để mỗi VU là một khách riêng.");

export const options = {
  scenarios: {
    checkout_ab: { executor: "shared-iterations", vus: VUS, iterations: ITERATIONS, maxDuration: "20m" },
  },
  setupTimeout: "10m",
  summaryTrendStats: ["avg", "min", "med", "p(90)", "p(95)", "p(99)", "max"],
};

const JSON_HEADERS = { "Content-Type": "application/json" };

const checkoutMs = new Trend("checkout_ms", true);
const cancelMs = new Trend("cancel_ms", true);
const m = {
  checkoutRequests: new Counter("checkout_requests"),
  checkout201: new Counter("checkout_201"),
  checkoutEmptyCart: new Counter("checkout_400_empty_cart"),
  checkoutInsufficient: new Counter("checkout_409_insufficient_stock"),
  checkoutConcurrent: new Counter("checkout_409_concurrent_update"),
  checkoutIdemReused: new Counter("checkout_409_idempotency_key_reused"),
  checkoutOther4xx: new Counter("checkout_other_4xx"),
  checkout5xx: new Counter("checkout_5xx"),
  checkoutTransport: new Counter("checkout_transport_error"),
  cartsWithOrder: new Counter("carts_with_order"),
  duplicateOrders: new Counter("duplicate_orders"),
  retryMismatch: new Counter("retry_same_key_different_order"),
  cancelRequests: new Counter("cancel_requests"),
  cancel200: new Counter("cancel_200"),
  cancel409: new Counter("cancel_409"),
  cancelConcurrent: new Counter("cancel_409_concurrent_update"),
  cancel5xx: new Counter("cancel_5xx"),
  cancelOther: new Counter("cancel_other"),
  cancelBursts: new Counter("cancel_bursts"),
  doubleRestore: new Counter("cancel_double_transition"),
  setupFailures: new Counter("iteration_setup_failure"),
};

function code(res) {
  try { return res.json("code"); } catch (_) { return null; }
}

function auth(token, extra) {
  return { headers: Object.assign({ Authorization: `Bearer ${token}` }, JSON_HEADERS, extra || {}) };
}

export function setup() {
  const tokens = [];
  const batchSize = 20;
  for (let start = 1; start <= CUSTOMERS; start += batchSize) {
    const reqs = [];
    for (let i = start; i < Math.min(start + batchSize, CUSTOMERS + 1); i++) {
      reqs.push(["POST", `${BASE_URL}/api/auth/token`,
        JSON.stringify({ email: `${EMAIL_PREFIX}${i}@byteme.example`, password: PASSWORD }), { headers: JSON_HEADERS }]);
    }
    for (const res of http.batch(reqs)) {
      if (res.status !== 200) throw new Error(`Đăng nhập khách benchmark thất bại: HTTP ${res.status} ${res.body}`);
      tokens.push(res.json("accessToken"));
    }
  }
  return { tokens };
}

function resetCart(token) {
  const cart = http.get(`${BASE_URL}/api/cart`, Object.assign(auth(token), { tags: { name: "cart" } }));
  if (cart.status !== 200) return false;
  for (const item of cart.json("items") || []) {
    http.del(`${BASE_URL}/api/cart/items/${item.id}`, null, Object.assign(auth(token), { tags: { name: "cart" } }));
  }
  const first = __VU % 2 === 0 ? HOT_A : HOT_B;
  const second = first === HOT_A ? HOT_B : HOT_A;
  for (const foodId of ITEMS_PER_CART === 1 ? [HOT_A] : [first, second]) {
    const res = http.post(`${BASE_URL}/api/cart/items`, JSON.stringify({ foodId, quantity: 1 }),
      Object.assign(auth(token), { tags: { name: "cart" } }));
    if (res.status !== 200) return false;
  }
  return true;
}

export default function (data) {
  const token = data.tokens[(__VU - 1) % data.tokens.length];
  const iter = exec.scenario.iterationInTest;
  if (!resetCart(token)) {
    m.setupFailures.add(1);
    return;
  }

  // 3 checkout đồng thời trên cùng một giỏ.
  const body = JSON.stringify({ orderType: "DINE_IN", tableNumber: "AB", paymentMethod: "CASH", note: `ab-${RUN_LABEL}-${iter}` });
  const retryKey = `ab-${RUN_LABEL}-${iter}-retry`;
  const otherKey = `ab-${RUN_LABEL}-${iter}-other`;
  const params = (key) => Object.assign(auth(token, { "Idempotency-Key": key }), { tags: { name: "checkout" } });
  const responses = http.batch([
    ["POST", `${BASE_URL}/api/orders`, body, params(retryKey)],
    ["POST", `${BASE_URL}/api/orders`, body, params(retryKey)],
    ["POST", `${BASE_URL}/api/orders`, body, params(otherKey)],
  ]);

  const ids = [];
  responses.forEach((res) => {
    m.checkoutRequests.add(1);
    if (res.status === 0) { m.checkoutTransport.add(1); return; }
    checkoutMs.add(res.timings.duration);
    const c = code(res);
    if (res.status === 201) { m.checkout201.add(1); ids.push(res.json("id")); }
    else if (res.status === 400 && c === "EMPTY_CART") m.checkoutEmptyCart.add(1);
    else if (res.status === 409 && c === "INSUFFICIENT_STOCK") m.checkoutInsufficient.add(1);
    else if (res.status === 409 && c === "CONCURRENT_UPDATE") m.checkoutConcurrent.add(1);
    else if (res.status === 409 && c === "IDEMPOTENCY_KEY_REUSED") m.checkoutIdemReused.add(1);
    else if (res.status >= 500) m.checkout5xx.add(1);
    else m.checkoutOther4xx.add(1);
  });

  const distinct = [...new Set(ids)];
  if (distinct.length > 0) m.cartsWithOrder.add(1);
  if (distinct.length > 1) m.duplicateOrders.add(distinct.length - 1);
  const [r0, r1] = responses;
  if (r0.status === 201 && r1.status === 201 && r0.json("id") !== r1.json("id")) m.retryMismatch.add(1);

  // Hủy đồng thời cùng một đơn.
  if (distinct.length === 0 || iter % CANCEL_EVERY !== 0) return;
  m.cancelBursts.add(1);
  const cancelParams = Object.assign(auth(token), { tags: { name: "cancel" } });
  const cancels = http.batch([
    ["DELETE", `${BASE_URL}/api/orders/${distinct[0]}`, null, cancelParams],
    ["DELETE", `${BASE_URL}/api/orders/${distinct[0]}`, null, cancelParams],
  ]);
  const cancelledAt = [];
  cancels.forEach((res) => {
    m.cancelRequests.add(1);
    if (res.status !== 0) cancelMs.add(res.timings.duration);
    const c = code(res);
    if (res.status === 200) { m.cancel200.add(1); cancelledAt.push(res.json("cancelledAt")); }
    else if (res.status === 409 && c === "CONCURRENT_UPDATE") m.cancelConcurrent.add(1);
    else if (res.status === 409) m.cancel409.add(1);
    else if (res.status >= 500) m.cancel5xx.add(1);
    else m.cancelOther.add(1);
  });
  // Hai phản hồi 200 với cancelledAt khác nhau = hai lần chuyển trạng thái = hoàn kho 2 lần.
  // (Pha 2 trả lại đúng dữ liệu đã lưu cho lần hủy lặp nên cancelledAt trùng nhau.)
  if (cancelledAt.length === 2 && cancelledAt[0] !== cancelledAt[1]) m.doubleRestore.add(1);
}

function metric(data, name, field) {
  const entry = data.metrics[name];
  if (!entry) return 0;
  return entry.values[field] !== undefined ? entry.values[field] : 0;
}

export function handleSummary(data) {
  const durationS = data.state.testRunDurationMs / 1000;
  const counters = {};
  for (const name of Object.keys(data.metrics)) {
    if (data.metrics[name].type === "counter") counters[name] = metric(data, name, "count");
  }
  const result = {
    run: RUN_LABEL,
    config: { baseUrl: BASE_URL, customers: CUSTOMERS, vus: VUS, iterations: ITERATIONS, hotA: HOT_A, hotB: HOT_B, cancelEvery: CANCEL_EVERY, itemsPerCart: ITEMS_PER_CART },
    durationS,
    httpReqs: metric(data, "http_reqs", "count"),
    httpRps: metric(data, "http_reqs", "rate"),
    checkoutRps: counters.checkout_requests ? counters.checkout_requests / durationS : 0,
    checkoutMs: data.metrics.checkout_ms ? data.metrics.checkout_ms.values : {},
    cancelMs: data.metrics.cancel_ms ? data.metrics.cancel_ms.values : {},
    counters,
  };
  const lines = [
    `== Checkout A/B: ${RUN_LABEL} ==`,
    `Thời gian: ${durationS.toFixed(1)} s, HTTP: ${result.httpReqs} (${result.httpRps.toFixed(1)} req/s), checkout: ${result.checkoutRps.toFixed(1)} req/s`,
    `checkout P50/P95/P99: ${(result.checkoutMs.med || 0).toFixed(1)} / ${(result.checkoutMs["p(95)"] || 0).toFixed(1)} / ${(result.checkoutMs["p(99)"] || 0).toFixed(1)} ms`,
    ...Object.entries(counters).filter(([k]) => k !== "http_reqs" && k !== "iterations").map(([k, v]) => `  ${k}: ${v}`),
    "",
  ];
  return { stdout: lines.join("\n"), [SUMMARY_FILE]: JSON.stringify(result, null, 2) };
}
