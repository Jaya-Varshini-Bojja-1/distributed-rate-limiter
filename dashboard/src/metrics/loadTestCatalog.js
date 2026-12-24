export const recordedRun = {
  date: "2026-12-20",
  environment: "Docker Desktop",
  note: "These measurements are from that Docker Desktop run. They are not a live result and they are not a target.",
  burst: "40 POST /api/orders requests: 20 responses were 201 and 20 were 429. Demo orders went from 0 to 20.",
  denyStorm: "20 requests, all 429. The order count stayed 20.",
  upstream: "Across those 60 posts, nginx logged 172.20.0.3:8080 33 times and 172.20.0.4:8080 27 times.",
  failOpen: "With Redis stopped, one valid key returned 201 and one invalid key returned 401.",
  latency: "301 requests, http_req_failed 0%, limiter_latency median 8.95 ms, p99 12.98 ms, 20.05 requests/s.",
};

export const scripts = [
  {
    file: "burst.js",
    needs: "API_KEY and CAPACITY",
    configuration: "Shared iterations of CAPACITY plus EXTRA. EXTRA defaults to CAPACITY. Every status must be 201 or 429. The 201 count must equal CAPACITY and the 429 count must equal EXTRA.",
  },
  {
    file: "deny-storm.js",
    needs: "API_KEY",
    configuration: "Shared iterations, 20 requests unless DENY_REQUESTS is set. Every status must be 429.",
  },
  {
    file: "latency.js",
    needs: "API_KEY",
    configuration: "20 arrivals per second for 15 seconds. limiter_latency is recorded for 201 and 429 responses. There is no pass or fail threshold.",
  },
  {
    file: "fail-open.js",
    needs: "API_KEY",
    configuration: "One iteration. The supplied key must be forwarded with status 201. The fixed invalid placeholder must be rejected with status 401.",
  },
];

export const commands = [
  "k6 run --include-system-env-vars load-tests/burst.js",
  "k6 run --include-system-env-vars load-tests/deny-storm.js",
  "k6 run --include-system-env-vars load-tests/latency.js",
  "API_KEY=$API_KEY load-tests/run-fail-open.sh",
];
