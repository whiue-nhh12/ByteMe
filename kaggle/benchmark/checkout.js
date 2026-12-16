import http from "k6/http";
import { check } from "k6";
import { Counter, Trend } from "k6/metrics";
import { SharedArray } from "k6/data";

const baseUrl = __ENV.BASE_URL || "http://127.0.0.1:8080";
const usersFile = __ENV.CHECKOUT_USERS_FILE || "/kaggle/working/checkout-customers.json";
const vus = Number(__ENV.VUS || "50");
const maxDuration = __ENV.MAX_DURATION || "2m";
const users = new SharedArray("checkout-customers", () => JSON.parse(open(usersFile)));

if (users.length !== vus) {
  throw new Error("The checkout fixture must contain exactly one customer per VU");
}

http.setResponseCallback(http.expectedStatuses(200, 201, 409));

const checkoutDuration = new Trend("checkout_transaction_duration", true);
const checkoutCreated = new Counter("checkout_created");
const checkoutInsufficientStock = new Counter("checkout_insufficient_stock");
const checkoutUnexpected = new Counter("checkout_unexpected_status");

export const options = {
  scenarios: {
    checkout: {
      executor: "per-vu-iterations",
      vus,
      iterations: 1,
      maxDuration,
    },
  },
  summaryTrendStats: ["avg", "min", "med", "max", "p(50)", "p(95)", "p(99)"],
};

export function setup() {
  const authenticated = [];
  for (const user of users) {
    const response = http.post(
      baseUrl + "/api/auth/token",
      JSON.stringify({ email: user.email, password: user.password }),
      {
        headers: { "Content-Type": "application/json" },
        tags: { operation: "setup_login" },
        timeout: "30s",
      },
    );
    const loginOk = check(response, {
      "fixture customer login succeeds": (result) => result.status === 200,
    });
    if (!loginOk) {
      throw new Error("Could not authenticate checkout fixture customer " + user.email);
    }
    authenticated.push({ email: user.email, token: response.json("accessToken") });
  }
  return authenticated;
}

export default function (authenticated) {
  const user = authenticated[__VU - 1];
  if (!user) {
    throw new Error("No fixture customer assigned to VU " + __VU);
  }

  const body = {
    orderType: "DINE_IN",
    tableNumber: "B" + String(__VU).padStart(2, "0"),
    paymentMethod: "CASH",
  };
  const response = http.post(baseUrl + "/api/orders", JSON.stringify(body), {
    headers: {
      "Content-Type": "application/json",
      Authorization: "Bearer " + user.token,
    },
    tags: { operation: "checkout" },
    timeout: "30s",
  });

  checkoutDuration.add(response.timings.duration, { outcome: String(response.status) });
  const errorCode = response.status === 409 ? response.json("code") : null;
  if (response.status === 201) {
    checkoutCreated.add(1);
  } else if (response.status === 409 && errorCode === "INSUFFICIENT_STOCK") {
    checkoutInsufficientStock.add(1);
  } else {
    checkoutUnexpected.add(1);
  }

  check(response, {
    "checkout is created or rejected for insufficient stock": (result) =>
      result.status === 201 ||
      (result.status === 409 && result.json("code") === "INSUFFICIENT_STOCK"),
  });
}
