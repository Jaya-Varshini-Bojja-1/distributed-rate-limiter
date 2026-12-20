import http from "k6/http";
import { check } from "k6";
import { Counter } from "k6/metrics";

const capacity = requiredNumber("CAPACITY");
const extra = Number(__ENV.EXTRA || capacity);
const total = capacity + extra;
const baseUrl = (__ENV.BASE_URL || "http://127.0.0.1").replace(/\/$/, "");
const apiKey = required("API_KEY");

const allowed = new Counter("allowed_requests");
const denied = new Counter("denied_requests");

export const options = {
  scenarios: {
    burst: {
      executor: "shared-iterations",
      vus: total,
      iterations: total,
      maxDuration: "60s",
    },
  },
  thresholds: {
    checks: ["rate==1"],
    allowed_requests: [`count==${capacity}`],
    denied_requests: [`count==${extra}`],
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
    "limiter status": (result) => result.status === 201 || result.status === 429,
  });
  if (response.status === 201) {
    allowed.add(1);
  }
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

function requiredNumber(name) {
  const value = Number(required(name));
  if (!Number.isFinite(value) || value < 1) {
    throw new Error(`${name} must be a positive number`);
  }
  return value;
}
