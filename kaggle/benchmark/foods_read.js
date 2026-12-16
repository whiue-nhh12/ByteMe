import http from "k6/http";
import { check, sleep } from "k6";

const baseUrl = __ENV.BASE_URL || "http://127.0.0.1:8080";
const endpoint = __ENV.ENDPOINT || "foods";
const foodId = __ENV.FOOD_ID || "1";
const categoryId = __ENV.CATEGORY_ID || "1";
const thinkTime = Number(__ENV.THINK_TIME || "0.1");

if (!["foods", "food_detail"].includes(endpoint)) {
  throw new Error("ENDPOINT must be 'foods' or 'food_detail'");
}

if (endpoint === "foods" && !/^\d+$/.test(categoryId)) {
  throw new Error("CATEGORY_ID must be a positive integer");
}

const url = endpoint === "foods"
  ? `${baseUrl}/api/foods?categoryId=${encodeURIComponent(categoryId)}`
  : `${baseUrl}/api/foods/${encodeURIComponent(foodId)}`;

export const options = {
  discardResponseBodies: true,
  summaryTrendStats: ["avg", "min", "med", "max", "p(50)", "p(90)", "p(95)", "p(99)"],
  tags: {
    benchmark: "byteme-menu",
    endpoint,
  },
};

export default function () {
  const response = http.get(url, {
    tags: { endpoint },
    timeout: "30s",
  });

  check(response, {
    [`GET ${endpoint} returns 200`]: (result) => result.status === 200,
  });

  sleep(thinkTime);
}
