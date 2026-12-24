# Project plan

Frozen architecture pack: Sections 1–10 (approved). This file tracks implementation only.

**Status key:** unimplemented until a checkbox is marked after real verification.

---

## Approved architecture decisions (do not reopen in code)

- Rate limiter is a **Maven library** (`rate-limiter-core`), not a microservice.
- Gateway is **Spring Cloud Gateway Server MVC** + Java 21 virtual threads (virtual threads enabled in Milestone 5).
- Custom Redis 7 **Lua Token Bucket**; optional later comparison with built-in `RedisRateLimiter`.
- Start with one gateway; **two instances** for distributed proof (Milestone 10).
- **Out of scope:** Eureka, Spring Cloud Config Server, Kafka, Kubernetes, Redis Cluster.
- Policies in PostgreSQL; gateway uses an **in-memory snapshot** with periodic refresh (no per-request SQL).
- Identity: `X-API-Key`; SHA-256 stored; many keys per client share one `clientId` budget.
- Plans + most-specific policy; default `/**` + `ANY` per plan (protected).
- Fail-open on Redis **never** skips authentication or client-status checks.
- Metrics are **best-effort** (lost Redis ACK can double-count); isolated from allow/deny.
- Milestone 10 depends on the **gateway request path, snapshot refresh, and Compose** — not the dashboard or metrics.

---

## Milestone dependencies

```text
0 ─┬─► 1 ─► 2 ─┐
   └─► 3 ──────┼─► 5 ─► 6 ─► 7 ─► 8 ─► 9
          4 ───┘              │
                              └─► 10 (needs 5, 6, Compose; not 8 or 9) ─► 11
                                                                         └─► 12 (optional)
```

- Milestones 1–2 and 3 proceed **in parallel** after Milestone 0.
- Milestone 5 requires 2, 3, and 4.
- Milestone 10 requires 5, 6, and Compose with two gateways on one Redis.
- Milestone 11 follows the distributed proof for a distributed deployment claim.

---

## Milestone 0: Repository skeleton and local infrastructure

**Objective.** Compilable multi-module repo, Maven Wrapper, Postgres 16 + Redis 7, docs that match the frozen pack.

**Dependencies.** None.

**Implementation tasks**

- [x] Parent POM (Java 21, Spring Boot 3.5.16, Spring Cloud 2025.0.3)
- [x] Modules: `snapshot-api`, `rate-limiter-core`, `config-service`, `gateway`, `demo-service`
- [x] Approved dependency boundaries
- [x] Spring Boot entry points only (no business logic)
- [x] Maven Wrapper (3.10.0, only-script)
- [x] Compose: Postgres + Redis on `backend` network, no published ports in the base file
- [x] Compose override publishes `5432` and `6379` for IDE use
- [x] `.env.example`, gitignored `.env`
- [x] `README.md` and this plan

**Required tests / verification**

- [x] `./mvnw -version`
- [x] `./mvnw test` succeeds
- [x] `docker compose … config` for both Compose configurations
- [x] Postgres and Redis health checks pass
- [x] Local connections work with the override (ports 5432 and 6379)
- [x] `.env` is ignored by Git

**Completion criteria.** Modules compile; infra runs; no Milestone 1+ features; docs do not claim unimplemented work.

**Interview checkpoints.** Why a multi-module Maven build; why config-service must not depend on `rate-limiter-core`; why Redis/Postgres stay off the public network; env files vs hardcoded secrets.

**Verification notes (2026-11-05)**

- `./mvnw -version`: Apache Maven 3.10.0, Java 21.0.13.0.3 (Oracle)
- `./mvnw test`: **BUILD SUCCESS**. `contextLoads` — config-service 1/0/0, gateway 1/0/0, demo-service 1/0/0. Library modules have no tests.
- Base Compose `config`: no published ports for Postgres/Redis.
- Infra override `config`: `5432` and `6379` published.
- After `up` with override: both containers `healthy` on try 4; `pg_isready` accepting connections; `psql` connected as `ratelimiter`/`ratelimiter`; Redis `PONG` with password; wrong password → `WRONGPASS`; host `localhost:5432` and `localhost:6379` reachable.
- `git check-ignore -v .env` → `.gitignore:2:.env`. `.env.example` is not ignored.
- Containers were stopped after verification (`down`, volume kept).

---

## Milestone 1: Configuration Service — schema and admin API

**Objective.** Persist plans, clients, keys, and policies. Admin HTTP works without the gateway.

**Dependencies.** Milestone 0.

**Implementation tasks**

- [x] Flyway `V1__init.sql` (approved columns, `'ANY'`, `HEAD`/`OPTIONS`, default-policy `CHECK`, `@Version`)
- [x] JPA + feature packages + record DTOs
- [x] Admin endpoints for plans, policies, clients, API keys
- [x] Plan create + default policy in one transaction; default cannot be deleted
- [x] Seed FREE / PRO / ENTERPRISE
- [x] No Spring Security yet (Milestone 7). Historical: the admin API was unauthenticated. Superseded by Milestone 7.

**Required tests**

- [x] Testcontainers PostgreSQL 16: Flyway, unique constraint, default disable, `RESTRICT`, optimistic `409`, hash-only keys, revoke idempotency, `Cache-Control: no-store`

**Completion criteria.** Admin CRUD works against Postgres; constraints match the frozen schema.

**Interview checkpoints.** 3NF; `NULL` vs `'ANY'` in `UNIQUE`; optimistic locking; SHA-256 for API keys vs bcrypt for passwords.

**Verification notes (2026-11-05)**

- `./mvnw test`: **BUILD SUCCESS**. config-service 6 unit tests (hash, path pattern, default-policy rule). gateway 1, demo-service 1. No Docker.
- `./mvnw verify`: **BUILD SUCCESS**. `AdminApiIT` 7 tests on Testcontainers PostgreSQL 16.15. Flyway `V1` applied; `ddl-auto=validate` accepted the schema. Covered unique `ANY`, default-policy check and delete protection, `RESTRICT` / cascade, stale `version` → `409`, hash-only key storage, revoke idempotency, and `Cache-Control: no-store`.
- At Milestone 1 completion, Spring Security was not on the classpath and the admin API was unauthenticated. That record is historical and is superseded by Milestone 7. Snapshot and Redis code were not added.

---

## Milestone 2: Snapshot API and ETag

**Objective.** `GET /internal/v1/snapshot` returns deterministic JSON and a content hash `ETag`.

**Dependencies.** Milestone 1.

**Implementation tasks**

- [x] `snapshot-api` records (no `generatedAt`)
- [x] Two ordered queries in one `READ ONLY REPEATABLE READ` transaction
- [x] Serialize once → SHA-256 those bytes → send those bytes
- [x] `If-None-Match` → `304`
- [x] Thin `X-Internal-Token` check. Milestone 2 left the endpoint open on localhost and deferred the check. Milestone 7 completed it: `GET /internal/v1/snapshot` requires `X-Internal-Token`.

**Required tests**

- [x] Stable `ETag` when data is unchanged; contents rules (enabled policies, revoked omitted, suspended keys + `clientStatus`)

**Completion criteria.** Gateway-ready snapshot contract; `304` works. The internal-token check was deferred in this milestone. Milestone 7 now protects the endpoint.

**Interview checkpoints.** Why `generatedAt` would break `304`; why `MAX(updated_at)` is wrong; MVCC / `REPEATABLE READ`.

**Verification notes (2026-11-05)**

- `./mvnw test`: **BUILD SUCCESS**. config-service 15 unit tests (the Milestone 1 tests plus snapshot JSON, ETag, and assembler). gateway 1, demo-service 1. No Docker.
- `./mvnw verify`: **BUILD SUCCESS**. `AdminApiIT` 7 tests unchanged. `SnapshotApiIT` 7 tests on Testcontainers PostgreSQL 16.15. Covered the seeded snapshot without `generatedAt`, a stable `ETag` equal to the SHA-256 of the body, `304` with an empty body, disabled policies omitted, revoked keys omitted, suspended keys kept with `clientStatus`, and a key committed between the two queries staying invisible under `REPEATABLE READ` (`transaction_read_only` on).
- At Milestone 2 completion, `X-Internal-Token` and Spring Security were not added. That record is historical. Milestone 7 protects `GET /internal/v1/snapshot`. Gateway, `rate-limiter-core`, and demo-service were not changed.

---

## Milestone 3: rate-limiter-core and Redis Lua Token Bucket

**Objective.** Atomic Token Bucket in Redis. Highest technical priority.

**Dependencies.** Milestone 0 (not the config service).

**Implementation tasks**

- [x] `token_bucket.lua` (Redis `TIME`, write on allow only, integer returns, TTL)
- [x] Java `EVALSHA` wrapper, Lettuce, 100 ms / 500 ms timeouts
- [x] Key `rl:bucket:<clientId>:<policyId>`
- [x] Redis unavailable → `UNAVAILABLE` (HTTP fail-open is the gateway’s job)

**Required tests**

- [x] **Priority:** concurrent `CountDownLatch`, allows == tokens available
- [x] Burst, deny-does-not-write, short-period refill, capacity clamp, TTL
- [x] Connection refused → `UNAVAILABLE`
- [x] No Java production copy of the refill math

**Completion criteria.** Core is correct against Redis 7 Testcontainers.

**Interview checkpoints.** Check-then-act; JVM locks vs Redis atomicity; lazy refill.

**Verification notes (2026-11-05)**

- `./mvnw -pl rate-limiter-core test`: **BUILD SUCCESS**. 10 unit tests (key format, argument bounds, frozen 100 ms / 500 ms settings, Redis failure classification). No Docker.
- `./mvnw -pl rate-limiter-core verify`: **BUILD SUCCESS**. `TokenBucketIT` 12 tests on Testcontainers Redis 7. Concurrent virtual threads with one `CountDownLatch`: 60 callers, capacity 30, allows == 30 and the rest denied. Also covered a full first bucket, burst then deny, deny leaving `tokens` / `ts` / `PTTL` unchanged, a 1-second refill clamped to `capacity - 1`, a stored balance above a lowered capacity clamped on the next allow, a future `ts` adding no tokens, `PTTL` in the 12–13 second window for capacity 20 / 100 tokens / 60 seconds, `SCRIPT FLUSH SYNC` then another allow, a closed port returning `UNAVAILABLE` in under 2 seconds, separate client and policy keys, and `requirepass` (right password allowed, wrong password `UNAVAILABLE`).
- `./mvnw test` and `./mvnw verify`: **BUILD SUCCESS**. Gateway and demo context tests still pass. config-service stays at 15 unit tests and 14 PostgreSQL 16 integration tests. Gateway’s dependency tree does not include Lettuce or Spring Data Redis.
- Refill math is only in `token_bucket.lua`. No metrics buffer, gateway filter, or HTTP status mapping was added.

---

## Milestone 4: Demo service

**Objective.** In-memory backend the gateway can forward to.

**Dependencies.** Milestone 0.

**Implementation tasks**

- [x] Small in-memory HTTP API (for example orders)
- [x] No second database; not published in full-stack Compose

**Required tests**

- [x] Web slice / context tests for the demo endpoints

**Completion criteria.** Demo responds locally; no limiter logic.

**Interview checkpoints.** Why backends trust `X-Client-Id` only when they are not public.

**Verification notes (2026-11-05)**

- `./mvnw -pl demo-service test`: **BUILD SUCCESS**. 17 tests. 6 unit tests (order store and `X-Client-Id` parsing), 6 web-slice tests, and 5 context tests (full MockMvc path plus a check that JPA and Redis are absent). No Docker.
- `./mvnw -pl demo-service verify`: **BUILD SUCCESS**. Same 17 tests. Failsafe reported no `*IT` tests.
- `./mvnw verify`: **BUILD SUCCESS**. This includes the reactor `test` phase. rate-limiter-core stays at 10 unit tests and 12 Redis 7 integration tests. config-service stays at 15 unit tests and 14 PostgreSQL 16 integration tests. gateway stays at 1 context test. demo-service is 17 tests and no containers. Gateway, config-service, rate-limiter-core, and snapshot-api were not changed. Compose was not changed. The demo service has no rate-limit logic and is not a Compose service.
- Local `./mvnw -pl demo-service spring-boot:run` on port 8082: `POST /api/orders` returned `201`, `Location: /api/orders/1`, trimmed `sku`, and echoed the supplied `X-Request-Id`. `GET /api/orders` listed that order and replaced a malformed `X-Request-Id`. `GET /api/orders/9` returned `404` `application/problem+json` with `code` `NOT_FOUND`. The process was stopped afterward.

---

## Milestone 5: Gateway request path

**Objective.** One gateway enforces identity, limits, and forwarding.

**Dependencies.** Milestones 2, 3, and 4.

**Implementation tasks**

- [x] Virtual threads; shared Lettuce and HTTP clients
- [x] Filters: request id → API key → policy match → `tryConsume` → forward
- [x] Approved status codes and rate-limit headers
- [x] Fail-open only after snapshot auth/status checks

**Required tests**

- [x] Redis + MockWebServer: 401/403/429/200, header hygiene, Redis down + invalid key still 401

**Completion criteria.** Happy path and fail-open-with-auth work on one instance.

**Interview checkpoints.** One Redis RTT on the hot path; Remaining vs Reset vs Retry-After.

**Verification notes (2026-12-19)**

`./mvnw -pl gateway -am test`, `./mvnw -pl gateway -am verify`, and `./mvnw verify`: **BUILD SUCCESS**. `-am` is required because the sibling SNAPSHOT modules are not installed in the local repository. This Milestone 5 verification recorded 23 gateway unit tests and 7 gateway integration tests. config-service, snapshot-api, rate-limiter-core, and demo-service were not changed. At Milestone 5 completion, the gateway did not poll the snapshot and did not expose readiness. That description is historical; current polling and readiness are recorded under Milestone 6. At Milestone 5 completion, the admin API was unauthenticated. That statement is historical and is superseded by Milestone 7. A process started without a loaded snapshot returns `503` for `/api/**`.

Five additional test scenarios:

- A second `tryConsume` after a thrown `connect()` retries the connection (`SharedRateLimiterTest.aFailedConnectIsRetriedOnTheNextConsume`).
- Two overlapping consumes share one `connect()` (`SharedRateLimiterTest.overlappingConsumesShareOneConnect`).
- An authenticated plan with no matching policy returns `500` and does not call Redis (`GatewayRequestPathIT.noMatchingPolicyReturnsInternalErrorWithoutRedis`).
- `IllegalArgumentException` and `IllegalStateException` from `tryConsume` return `500` and do not forward (`GatewayLimiterFailureTest.limiterContractViolationsReturnInternalErrorWithoutForwarding`).
- A backend read timeout returns `504` after one consume, and the next request is `429` (`GatewayBackendTimeoutIT.backendResponseTimeoutReturnsGatewayTimeoutWithoutAnotherConsume`).

---

## Milestone 6: Snapshot refresh, validation, and readiness

**Objective.** Approved configuration propagation.

**Dependencies.** Milestone 5.

**Implementation tasks**

- [x] ~10 s fixed-delay poll + jitter; timeouts
- [x] `ETag` / `304`; update `lastSuccessfulRefreshAt` on 200 and 304
- [x] All-or-nothing validation; one `AtomicReference` read per request
- [x] Readiness = snapshot loaded, not Redis up
- [x] Keep last snapshot on refresh failure

**Required tests**

- [x] Invalid snapshot rejected; 304 updates timestamp; readiness UP if Redis is down; `503` before first snapshot

**Completion criteria.** Refresh and health match the frozen pack.

**Interview checkpoints.** Eventual consistency (~10–12 s typical); liveness vs readiness; revoked keys during a config outage.

**Verification notes (2026-12-19)**

`./mvnw -pl gateway -am test`, `./mvnw -pl gateway -am verify`, and `./mvnw verify`: **BUILD SUCCESS**. `-am` is required because the sibling SNAPSHOT modules are not installed in the local repository. Those commands recorded the counts then shown in the Testing table. The current table is the later Milestone 7 count. config-service, snapshot-api, rate-limiter-core, demo-service, and Compose were not changed. At Milestone 6 completion, the gateway polled `GET /internal/v1/snapshot` and did not send `X-Internal-Token`. That statement is historical. Milestone 7 sends `X-Internal-Token` on every snapshot poll. Readiness is the loaded snapshot, not Redis. A process with no snapshot returns `503` for `/api/**`.

Tests added:

- An invalid snapshot is rejected. Duplicate policy ids, duplicate plan codes, and `clientStatus` `PENDING` are accepted (`SnapshotValidatorTest`).
- `304` keeps the same view and `ETag` and updates `lastSuccessfulRefreshAt`. A `200` without an `ETag` clears the stored tag. A failed refresh changes neither the view, the `ETag`, nor the timestamp. The stale warning is logged once and resets after a successful `200` or `304` (`SnapshotRefreshTest`).
- Readiness is `DOWN` with an empty holder and `UP` after a valid snapshot while Redis is down. Liveness stays `UP`. `/api/**` is `503` before the first snapshot, and Redis is not called (`GatewayReadinessTest`).
- The scheduler loads a snapshot from `200`, and `destroy()` stops further polls (`SnapshotRefreshSchedulerTest`).
- Startup backoff and the steady 8–12 second delay (`RefreshScheduleTest`).

---

## Milestone 7: Security

**Objective.** Protect admin and internal APIs.

**Dependencies.** Milestones 1–2 and 6.

**Implementation tasks**

- [x] Session login, CSRF, `HttpOnly` / `SameSite` cookie
- [x] One bcrypt admin from environment variables
- [x] Constant-time `X-Internal-Token`
- [x] Logging redaction

**Required tests**

- [x] CSRF; unauthenticated admin denied; bad internal token denied

**Completion criteria.** Admin and snapshot endpoints reject anonymous callers.

**Interview checkpoints.** CSRF; bcrypt vs SHA-256; timing attacks.

**Verification notes (2026-12-19)**

`./mvnw -pl config-service -am test`, `./mvnw -pl config-service -am verify`, `./mvnw -pl gateway -am test`, `./mvnw -pl gateway -am verify`, and `./mvnw verify`: **BUILD SUCCESS**. `-am` is required for config-service as well as the gateway because the sibling SNAPSHOT modules are not installed in the local repository. That full `./mvnw verify` recorded config-service at 18 unit tests and 24 integration tests. A later `./mvnw -pl config-service -am verify`, after `stateChangeWithValidCsrfAndNoSessionIsUnauthorized`, recorded 18 unit tests and 25 integration tests. The Testing table in [README.md](README.md) uses 25. `docker compose config` for both Compose files does not print `ADMIN_PASSWORD_BCRYPT` or `INTERNAL_TOKEN`. `.env` remains gitignored. Compose files were not changed.

The admin API requires a session. `POST /login` accepts form fields `username` and `password`. The raw `XSRF-TOKEN` cookie is sent back as `X-XSRF-TOKEN`. The session cookie is `HttpOnly` and `SameSite=Lax`. Missing or invalid `X-Internal-Token` values on `/internal/v1/snapshot` return the same `401` problem. The gateway sends that token on each poll. A blank token with polling enabled fails gateway startup. Login failure logs a request id and does not log the password.

---

## Milestone 8: React dashboard and nginx

**Objective.** Same-origin admin UI; public `/api/` via nginx. Ports 80/443 only in full-stack Compose.

**Dependencies.** Milestone 7.

**Implementation tasks**

- [x] React + JavaScript + Vite; dev proxy
- [x] Production static files in the nginx image
- [x] nginx routes; block `/internal` and `/actuator`; `limit_req` on login
- [x] Frontend and backend Docker networks

**Required tests**

- [x] Thin Compose smoke (login). Browser E2E optional.

**Completion criteria.** Dashboard talks only to the Configuration Service through nginx.

**Interview checkpoints.** Same-origin vs CORS; reverse proxy.

**Verification notes (2026-12-19)**

`curl` 8.18.0 is present in `eclipse-temurin:21-jre`, so the Java healthchecks use `curl` rather than Bash `/dev/tcp`. `cd dashboard && npm test`: 8 passed. `./mvnw test` and `./mvnw verify`: **BUILD SUCCESS**. Those commands recorded snapshot-api 0 unit / 0 IT, rate-limiter-core 10 unit / 12 IT, config-service 18 unit / 25 IT, gateway 44 unit / 7 IT, and demo-service 17 unit / 0 IT. The current testing table in [README.md](README.md) is the Milestone 10 verify, not this Milestone 8 result. `docker compose config --no-env-resolution` for the full-stack file and for the infra override does not print `ADMIN_PASSWORD_BCRYPT` or `INTERNAL_TOKEN`. The full-stack file publishes port 80 only. The override adds `5432` and `6379`. `docker compose up -d --build` built the demo, config, gateway, and nginx images. Postgres, Redis, demo, config, and gateway reported healthy, and nginx published `0.0.0.0:80`. `ADMIN_PASSWORD=change-me infrastructure/docker/smoke-login.sh` printed `smoke-login: ok`.

The manual browser walkthrough at `http://localhost/` was completed successfully on 2026-12-19. All 10 checks passed: login, plan create and edit, policy create and edit, stale policy version `409` `POLICY_VERSION_CONFLICT`, client creation, one-time API key display, key revocation, client suspension, logout back to `/`, and opening `/plans` while logged out returning to the login screen.

---

## Milestone 9: Best-effort metrics

**Objective.** Allowed / denied / fail-open totals and per-policy counts.

**Dependencies.** Milestones 5 and 8.

**Implementation tasks**

- [x] Micrometer counters; flush deltas to `rl:metrics:*` about every 5 s
- [x] Metrics failures never affect `tryConsume`
- [x] Admin metrics endpoints
- [x] Snapshot age via logs/Actuator only (Redis ages optional in Milestone 10)

**Required tests**

- [x] Happy-path flush; metrics Redis failure does not change allow/deny
- [x] Do **not** claim exactly-once delivery

**Completion criteria.** The dashboard reads metrics through the authenticated Configuration Service admin API, not directly from Redis.

**Interview checkpoints.** Cardinality; lost-ACK double-count.

**Verification notes (2026-12-19)**

`./mvnw test` and `./mvnw verify`: **BUILD SUCCESS**. `cd dashboard && npm test`: 9 passed. The metrics screen was not verified in a browser.

Counts from that verify:

| Module | Unit tests | Integration tests |
|---|---|---|
| snapshot-api | 0 | 0 |
| rate-limiter-core | 15 | 14 |
| config-service | 20 | 29 |
| gateway | 49 | 7 |
| demo-service | 17 | 0 |

The gateway keeps allowed, denied, and fail-open deltas in memory and flushes them about every 5 seconds on a Redis connection that is separate from `tryConsume`. The hashes are `rl:metrics:allowed`, `rl:metrics:denied`, and `rl:metrics:fail_open`. Allowed and denied fields are policy ids. Fail-open uses the field `total`. A successful flush sets a 24-hour TTL on all three keys. An empty buffer does not call Redis.

A failed flush restores the captured deltas for the next attempt. If Redis applies an increment and the reply is lost, the retry can double-count. A gateway crash can drop deltas that have not been flushed. These counts are best-effort. They are not exactly-once, and they are not an audit log.

Recording happens only after a real consume result. Authentication failures, a missing snapshot, a missing policy, and a rate-limiter contract failure are not counted. Fail-open does not increment allowed. A metrics failure does not change authentication, the rate-limit decision, headers, or forwarding.

`GET /api/v1/admin/metrics/summary` and `GET /api/v1/admin/metrics/policies` require the existing admin session. The dashboard reads those Configuration Service endpoints. It does not read Redis or the gateway. `config-service` does not depend on `rate-limiter-core`. On this date, snapshot age stayed on the health indicator. Redis snapshot-age keys, the second gateway, and k6 are recorded under Milestone 10. TLS remains Milestone 11.

---

## Milestone 10: Two gateway instances and distributed load testing

**Objective.** Prove distributed correctness. Resume claim depends on this milestone.

**Dependencies.** Milestones **5 and 6** plus Compose (two gateways, shared Redis). **Does not** require Milestones 8 or 9.

**Implementation tasks**

- [x] `gateway-2`, same image, `GATEWAY_INSTANCE_ID`, nginx upstream or equivalent
- [x] Optional snapshot-age keys in Redis
- [x] k6 scripts in `load-tests/`

**Required tests**

- [x] Two-gateway burst: allows ≤ capacity (release bar)
- [x] Fail-open does not skip auth
- [x] Latency with healthy Redis

**Completion criteria.** Over-admission test passes against two instances.

**Interview checkpoints.** Shared Redis; two JVMs; hot keys; measured k6 numbers.

**Verification notes (2026-12-20)**

`./mvnw test` and `./mvnw verify`: **BUILD SUCCESS**. `cd dashboard && npm test`: 9 passed. Counts from that verify:

| Module | Unit tests | Integration tests |
|---|---|---|
| snapshot-api | 0 | 0 |
| rate-limiter-core | 15 | 14 |
| config-service | 21 | 29 |
| gateway | 56 | 9 |
| demo-service | 17 | 0 |

`docker compose config --no-env-resolution` for the full-stack file and for the infra override does not print `ADMIN_PASSWORD_BCRYPT` or `INTERNAL_TOKEN`. The full-stack file publishes port 80 only. The override adds `5432` and `6379`. `docker compose up -d --build` ran both gateways. `docker ps` showed `0.0.0.0:80->80/tcp` on nginx. Gateway, gateway-2, Redis, Postgres, config, and demo had no host port mapping. `infrastructure/docker/smoke-gateways.sh` printed `smoke-gateways: ok`. `ADMIN_PASSWORD=change-me infrastructure/docker/smoke-login.sh` printed `smoke-login: ok`.

k6 was not installed on the host. The scripts ran in `grafana/k6:2.4.0` on the Compose frontend network, with `BASE_URL=http://nginx`. `load-tests/prepare.sh` created a plan with capacity 20, refill 1 token, and a period of 86400 seconds.

The burst sent 40 `POST /api/orders` requests. Thresholds passed: 20 responses were `201` and 20 were `429`. Demo orders went from 0 to 20. The deny storm sent 20 requests, all `429`, and the order count stayed 20. Across those 60 `POST /api/orders` requests, nginx logged `172.20.0.3:8080` 33 times and `172.20.0.4:8080` 27 times. Those were the frontend-network addresses of `ratelimiter-gateway` (`gw-1`) and `ratelimiter-gateway-2` (`gw-2`).

With Redis stopped, one valid key returned `201` and one invalid key returned `401`. Both checks passed. Redis was started again afterward.

The latency script used a separate plan with capacity 1000, at 20 iterations per second for 15 seconds. It completed 301 requests, with `http_req_failed` at 0%. `limiter_latency` was med 8.95 ms and p99 12.98 ms. Throughput was 20.05 requests/s. These are the numbers from this Docker Desktop run. They are not a target.

After Redis was back, `rl:metrics:snapshot_age:gw-1` and `rl:metrics:snapshot_age:gw-2` were present. One read showed ages 3 and 8 seconds, and both TTLs were 86398 seconds. `rl:metrics:fail_open` field `total` was 1.

The admin UI presents those existing summary, policy, and gateway reads on Overview, Analytics, and Gateways. The Load testing page repeats this recorded Docker Desktop run. It does not add a metric, a time series, or a new measurement.

---

## Milestone 11: TLS and AWS EC2 deployment

**Objective.** HTTPS demo on a single EC2 host.

**Dependencies.** Milestone 10 for a **distributed** deployment claim.

**Implementation tasks**

- [ ] nginx TLS (Let’s Encrypt or self-signed)
- [ ] Security group: 80/443 public; SSH from your IP; no Redis/Postgres
- [ ] Host `.env` (`chmod 600`); JVM memory caps

**Required tests**

- [ ] Manual HTTPS; Actuator/internal not public

**Completion criteria.** Reachable HTTPS demo; secrets not in Git.

**Interview checkpoints.** TLS termination; security groups.

---

## Milestone 12: Optional advanced features

**Objective.** At most one or two extras after Milestone 10.

**Dependencies.** Milestone 10.

**Implementation tasks (pick later; all deferred)**

- [ ] Redis Pub/Sub + continued polling
- [ ] Resilience4j circuit breaker
- [ ] Metrics `batchId` deduplication
- [ ] Sliding Window Counter
- [ ] Per-client overrides / multi-limit / token cost
- [ ] IP anonymous limit
- [ ] `admin_users` + RBAC
- [ ] Prometheus / Grafana
- [ ] Policy audit table
- [ ] Compare built-in `RedisRateLimiter`
- [ ] On-demand API-key cache

**Required tests.** Feature-specific; add when a item is chosen.

**Completion criteria.** Only if you explicitly select an extra.

**Interview checkpoints.** Depend on the chosen extra.

---

## Out of scope (frozen)

Eureka, Spring Cloud Config Server, Kafka, Kubernetes, Redis Cluster, a separate Rate Limiter microservice.
