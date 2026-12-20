import http from "k6/http";
import { check } from "k6";

const baseUrl = (__ENV.BASE_URL || "http://127.0.0.1").replace(/\/$/, "");
const apiKey = required("API_KEY");

export const options = {
  vus: 1,
  iterations: 1,
  thresholds: {
    checks: ["rate==1"],
  },
};

export default function () {
  const body = JSON.stringify({ sku: "WIDGET", quantity: 1 });
  const valid = http.post(`${baseUrl}/api/orders`, body, {
    headers: {
      "Content-Type": "application/json",
      "X-API-Key": apiKey,
    },
  });
  check(valid, {
    "valid key is forwarded": (response) => response.status === 201,
  });
  const invalid = http.post(`${baseUrl}/api/orders`, body, {
    headers: {
      "Content-Type": "application/json",
      "X-API-Key": "not-a-real-key",
    },
  });
  check(invalid, {
    "invalid key is rejected": (response) => response.status === 401,
  });
}

function required(name) {
  const value = __ENV[name];
  if (!value) {
    throw new Error(`${name} is required`);
  }
  return value;
}
