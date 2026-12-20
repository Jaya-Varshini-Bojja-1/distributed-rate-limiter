import http from "k6/http";
import { Trend } from "k6/metrics";

const baseUrl = (__ENV.BASE_URL || "http://127.0.0.1").replace(/\/$/, "");
const apiKey = required("API_KEY");
const limiterLatency = new Trend("limiter_latency", true);

export const options = {
  scenarios: {
    steady: {
      executor: "constant-arrival-rate",
      rate: 20,
      timeUnit: "1s",
      duration: "15s",
      preAllocatedVUs: 10,
      maxVUs: 30,
    },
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
  if (response.status === 201 || response.status === 429) {
    limiterLatency.add(response.timings.duration);
  }
}

function required(name) {
  const value = __ENV[name];
  if (!value) {
    throw new Error(`${name} is required`);
  }
  return value;
}
