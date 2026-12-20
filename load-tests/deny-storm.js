import http from "k6/http";
import { check } from "k6";
import { Counter } from "k6/metrics";

const requests = Number(__ENV.DENY_REQUESTS || 20);
const baseUrl = (__ENV.BASE_URL || "http://127.0.0.1").replace(/\/$/, "");
const apiKey = required("API_KEY");

const denied = new Counter("denied_requests");

export const options = {
  scenarios: {
    deny: {
      executor: "shared-iterations",
      vus: requests,
      iterations: requests,
      maxDuration: "30s",
    },
  },
  thresholds: {
    checks: ["rate==1"],
    denied_requests: [`count==${requests}`],
  },
};

export default function () {
  const response = http.post(
    `${baseUrl}/api/orders`,
    JSON.stringify({ sku: "WIDGET", quantity: 1 }),
    {
      headers: {
        "Content-Type": "application/json",
        "X-API-Key": apiKey,
      },
    },
  );
  check(response, {
    "denied": (result) => result.status === 429,
  });
  if (response.status === 429) {
    denied.add(1);
  }
}

function required(name) {
  const value = __ENV[name];
  if (!value) {
    throw new Error(`${name} is required`);
  }
  return value;
}
