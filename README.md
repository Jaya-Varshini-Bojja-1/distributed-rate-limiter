# Distributed Rate Limiter

Two gateway instances enforce per-client API rate limits with a **Token Bucket** stored in Redis and evaluated atomically with a Lua script.

**Current status:** Milestone 10 — Two gateway instances and k6. The gateway checks `X-API-Key`, applies the Redis Token Bucket, and forwards `/api/**` to `demo-service`. It polls the Configuration Service for a snapshot about every 10 seconds and sends `X-Internal-Token`. Until the first valid snapshot arrives, `/api/**` returns `503`. Readiness reports whether a snapshot is loaded and does not check Redis. The admin API requires a session and CSRF. nginx serves the dashboard at `/` and publishes port 80. Exact `/login` and `/logout`, plus `/api/v1/admin/`, go to the Configuration Service. Other `/api/` paths are round-robin across two gateway instances that share one Redis. `/internal/` and `/actuator/` are not proxied. Allowed, denied, and fail-open counts are buffered in each gateway and flushed to Redis. Each gateway also writes its own snapshot age. The dashboard reads those cumulative counters through the authenticated Configuration Service admin API. It has Overview, Analytics, Gateways, and Load testing views. Light and dark themes save the browser preference and fall back to the system preference. Pages use semantic breadcrumbs and route-specific document titles. Skip navigation, keyboard-accessible mobile navigation, and an accessible current-page state are included. It does not show throughput, a time series, Redis health, or gateway process status. TLS is **planned, not implemented**.

| Area | Status |
|---|---|
| Maven multi-module skeleton | Implemented |
| Spring Boot entry points | Implemented |
| PostgreSQL 16 + Redis 7 via Docker Compose | Implemented and verified (see Testing) |
| Plans, clients, API keys, and policies in PostgreSQL | Implemented (Milestone 1) |
| Admin API on `config-service` | Implemented (Milestone 1) and protected by a session and CSRF (Milestone 7). Do not expose it publicly |
| `GET /internal/v1/snapshot` and ETag | Implemented (Milestone 2). Requires `X-Internal-Token` (Milestone 7) |
| Token Bucket / Redis Lua | Implemented in `rate-limiter-core` (Milestone 3) and enforced by the gateway (Milestone 5) |
| Demo service orders API | Implemented (Milestone 4). In memory. Full-stack Compose runs it on the backend network with no published port. The gateway forwards `/api/**` to it |
| Gateway request path, snapshot refresh, and readiness | Implemented (Milestones 5–6) |
| Admin session, CSRF, and internal snapshot token | Implemented (Milestone 7) |
| React dashboard and nginx on port 80 | Implemented (Milestone 8). Login screen is `/`. TLS is still Milestone 11 |
| Best-effort metrics | Implemented (Milestone 9). Counts can be lost or double-counted. They are not an audit log |
| Two gateway instances sharing Redis | Implemented (Milestone 10). nginx round-robin. k6 scripts are in `load-tests/` |
| EC2 and TLS | Planned (Milestone 11) |

---

## Project overview

### What this project does

API clients send requests through an API gateway with an `X-API-Key` header. The gateway identifies the client, chooses the most specific rate-limit policy for that client’s plan, and asks Redis whether a token is available. Allowed requests are forwarded to a demo backend. Excess requests receive `429 Too Many Requests`. A Redis outage after a valid key and a matching policy still forwards the request. An invalid key is rejected.

### Objectives

- Enforce one shared token bucket per client and policy across gateway instances.
- Keep configuration in PostgreSQL and hot limiter state in Redis.
- Keep three Spring Boot apps, one shared limiter library, and a same-origin admin UI.

### Problems it solves

- **Unfair or abusive traffic:** one client cannot consume unbounded backend capacity.
- **Inconsistent limits across instances:** two gateways share one Redis bucket per client and policy, so they cannot each grant a full burst.
- **Race conditions:** Redis runs the read-refill-consume-write steps in one Lua script so two requests cannot both spend the last token.

### Intended use cases

- Server-to-server API clients (not browsers calling the gateway).
- An admin managing plans, policies, clients, and API keys from a dashboard.
- Local development and a later single-host Docker Compose / EC2 demo.

---

## Architecture

**Implemented now:** Configuration Service admin API and `GET /internal/v1/snapshot`, the Redis Lua Token Bucket library, the in-memory demo orders API, two gateway instances with snapshot refresh, best-effort metrics, per-instance snapshot age, and a same-origin dashboard behind nginx. The admin API requires a session and CSRF. The snapshot endpoint requires `X-Internal-Token` and is not reachable through nginx. PostgreSQL and Redis stay on the backend Docker network. Each gateway keeps its own snapshot and polls the Configuration Service. nginx sends `/api/` to both instances. Both use the same Redis bucket per client and policy. Each gateway records consume results in its own memory and flushes those deltas to Redis. The dashboard reads metrics through the authenticated Configuration Service admin API.

```mermaid
flowchart LR
    Client --> Nginx[nginx]
    Browser --> Nginx
    Nginx --> GW1[Gateway gw-1]
    Nginx --> GW2[Gateway gw-2]
    Nginx --> Config[Configuration Service]
    GW1 --> Redis[(Redis token buckets and metrics)]
    GW2 --> Redis
    Config --> Redis
    Config --> PG[(PostgreSQL)]
    GW1 --> Demo[Demo service]
    GW2 --> Demo
```

### Component responsibilities

| Component | Role | Status |
|---|---|---|
| **Gateway** | Authenticate API keys, refresh the snapshot, apply Token Bucket, record best-effort metrics, publish snapshot age, and forward `/api/**` to the demo service | Two instances, `gw-1` and `gw-2`, share Redis and keep separate snapshots (Milestone 10) |
| **rate-limiter-core** | Redis Lua Token Bucket and the in-memory metrics delta buffer used by the gateway | Token Bucket implemented (Milestone 3). Metrics buffer implemented (Milestone 9) |
| **Configuration Service** | Admin CRUD, PostgreSQL, the snapshot endpoint, and admin reads of the Redis metric hashes | Admin API, snapshot endpoint, and metrics reads implemented |
| **snapshot-api** | Shared snapshot records (no Redis / HTTP) | Records implemented |
| **Demo service** | In-memory orders API the gateway forwards to | Implemented (Milestone 4). No rate limiting. Full-stack Compose runs it with no published port |
| **PostgreSQL 16** | Durable plans, clients, keys, policies | Schema applied by Flyway when `config-service` starts |
| **Redis 7** | Token buckets and best-effort metric hashes | Bucket library and metric hashes implemented. Compose Redis has no published port in the full-stack file |
| **React dashboard** | Admin UI for plans, policies, clients, API keys, and cumulative metrics | Implemented (Milestone 8). Overview, Analytics, Gateways, and Load testing read the authenticated Configuration Service admin API. Light and dark themes save the browser preference and fall back to the system preference. Semantic breadcrumbs, route-specific document titles, skip navigation, keyboard-accessible mobile navigation, and accessible current-page navigation state |
| **nginx** | Same-origin admin UI and public `/api/` | Implemented on port 80 (Milestone 8). `/api/` round-robin to both gateways (Milestone 10). Access logs include `upstream`. TLS is Milestone 11 |

### Request flow

1. The client calls `/api/...` with the `X-API-Key` header.
2. The gateway keeps or replaces `X-Request-Id`, hashes the API key, and loads the client from its in-memory configuration snapshot.
3. The gateway selects the most specific matching policy and executes one atomic Redis Lua rate-limit operation. It uses `EVALSHA` normally and falls back to `EVAL` if Redis returns `NOSCRIPT`.
4. If allowed, or if Redis is unavailable after authentication and client checks, the gateway forwards the request with the API key stripped and trusted `X-Client-Id` set. A denied request returns `429` and is not forwarded.
5. After an allowed, denied, or fail-open result, the gateway adds one delta to its in-memory metrics buffer. This cannot change the response or forwarding decision. The buffer is flushed to Redis separately. See [Best-effort metrics](#best-effort-metrics).

The decision order is: key check, policy match, atomic Redis Lua rate-limit operation, forward or `429`, then the in-memory metrics delta. The metrics delta cannot change that decision.

The gateway does **not** query PostgreSQL. It polls `GET /internal/v1/snapshot` on the Configuration Service (`CONFIG_BASE_URL`, default `http://localhost:8081`) about every 10 seconds, plus or minus 2 seconds, and sends the stored `ETag` as `If-None-Match`. A `200` is validated and replaces the in-memory snapshot. A `304` keeps that snapshot and records a successful refresh. A failed refresh keeps the last valid snapshot, so a key revoked only in PostgreSQL stays accepted until the next successful refresh. Until the first valid snapshot is loaded, `/api/**` returns `503` and Redis is not called. Other paths return `404`, except `/actuator/**`. The catch-all route excludes that prefix, so Actuator serves its health endpoints on this process. `/actuator/health/liveness` stays up. `/actuator/health/readiness` is down until a snapshot is loaded and does not check Redis.

### Best-effort metrics

The gateway counts three outcomes after a real Token Bucket result: allowed, denied, and fail-open. It adds each one to an in-memory delta buffer. One background thread flushes that buffer about every 5 seconds (`gateway.metrics.flush-interval`, default 5 seconds). The flush uses its own Redis connection, with the same host, port, password, and 100 ms / 500 ms timeouts as the bucket client. It does not run inside `tryConsume`.

Redis stores three counter hashes and one snapshot-age string per gateway. These are separate from `rl:bucket:<clientId>:<policyId>`.

| Key | Fields |
|---|---|
| `rl:metrics:allowed` | Policy id. The value is the allowed count flushed for that policy |
| `rl:metrics:denied` | Policy id. The value is the denied count flushed for that policy |
| `rl:metrics:fail_open` | One field, `total` |
| `rl:metrics:snapshot_age:<instanceId>` | One string, the age in seconds. Not a counter |

Allowed and denied are grouped by policy id. Fail-open is the single field `total`. Snapshot age is one key per gateway instance. `gw-1` and `gw-2` do not share that key. The value is overwritten with `SET`, and the 24-hour TTL is part of that same command. It is refreshed after a successful snapshot `200` or `304`, and again on every metrics flush, including an empty buffer and a failed delta flush. A failed age write is logged and ignored. It does not change authentication, the rate-limit decision, snapshot refresh, or the delta buffer. No age is written before the first successful refresh. The summary totals for allowed and denied are the sums of those policy fields when the admin API reads them. A successful counter flush refreshes a 24-hour TTL on all three hashes. An empty counter buffer does not refresh those hashes. The snapshot-age write still runs on that flush.

These numbers are best-effort. They are not exactly-once, and they are not an audit log.

- A failed flush restores the captured deltas so the next flush can retry them.
- If Redis applies an increment and its reply is lost, the retry can double-count that delta.
- If the gateway process crashes, deltas still sitting in memory are lost.

Metrics do not affect the request decision. A failure while recording or flushing leaves authentication, the rate-limit result, headers, and forwarding unchanged. The gateway does not count an authentication failure (`401` or `403`), a missing snapshot (`503`), a missing policy (`500`), or a rate-limiter contract failure (`500`). Fail-open does not increment allowed.

The gateway also increments local Micrometer counters for the same three outcomes. The flush reads the in-memory buffer. `/actuator/metrics` is not exposed.

The Configuration Service reads the three hashes for the admin API. It does not depend on `rate-limiter-core`, so it keeps its own copy of the key names. Both the gateway flush and that read use `REDIS_HOST`, `REDIS_PORT`, and `REDIS_PASSWORD`. The IDE default is `localhost:6379`. Full-stack Compose sets the Configuration Service host to `redis`. The Configuration Service still starts when Redis is down. Readiness still reports snapshot age for that process. The Redis key is the cross-instance view.

`GET /api/v1/admin/metrics/summary` returns `allowed`, `denied`, and `failOpen`. Snapshot age is not included in those totals. `GET /api/v1/admin/metrics/gateways` returns `instanceId` and `snapshotAgeSeconds`, sorted by instance id. A non-numeric value is ignored. An empty scan returns an empty list. `GET /api/v1/admin/metrics/policies` returns one row per numeric policy id, sorted by `policyId`, with `planCode`, `pathPattern`, `httpMethod`, `allowed`, and `denied`. A policy id that is not in PostgreSQL is still returned, and those three metadata fields are null. A non-numeric hash field is ignored. Empty hashes return `200`, zero totals, and an empty policy list. All three calls need the admin session. A GET does not need a CSRF token. If Redis cannot be read, all three return `503` `application/problem+json` with `code` `INTERNAL_ERROR` and detail `Metrics are temporarily unavailable.` Other admin routes still succeed.

The dashboard calls those Configuration Service endpoints through the same session as the rest of the admin UI. It does not read Redis, and it does not call the gateway for metrics.

- **Overview** (`/metrics`) shows the cumulative allowed, denied, and fail-open totals, the allow and deny shares of those two counts, and each published snapshot age. Fail-open is not part of the share. Throughput is not measured.
- **Analytics** (`/analytics`) shows the same cumulative totals as bars and the policy rows. The counters are not a time series.
- **Gateways** (`/gateways`) lists `instanceId` and `snapshotAgeSeconds`. A missing row means no age has been published. It does not report process liveness.
- **Load testing** (`/load-tests`) describes the k6 scripts and repeats the Docker Desktop measurements from 2026-12-20. It does not start a test and it does not accept a secret.

A failed metric read shows the `503` problem detail. That means the Configuration Service could not read the metric keys. It is not a separate Redis health status.

### Maven modules

| Module | Depends on | Must not depend on |
|---|---|---|
| `snapshot-api` | `jackson-annotations` (JSON field order only) | Spring Web, JPA, Redis |
| `rate-limiter-core` | `spring-data-redis` and Lettuce (optional). The gateway declares both directly | HTTP, MVC, JPA, `config-service` |
| `config-service` | `snapshot-api` | `rate-limiter-core` |
| `gateway` | `snapshot-api`, `rate-limiter-core` | PostgreSQL / JPA |
| `demo-service` | — | Limiter and config modules |

---

## Technology stack

| Technology | Why we use it |
|---|---|
| **Java 21** | Gateway request handling uses virtual threads |
| **Maven multi-module** | One repo, one version, clear module boundaries |
| **Spring Boot 3.5.16** | Standard way to build production Java services |
| **Spring Cloud 2025.0.3** | Official release train for Boot 3.5.x ([compatibility table](https://spring.io/projects/spring-cloud)) |
| **Spring Cloud Gateway Server MVC** | Servlet / thread-per-request gateway (`spring-cloud-starter-gateway-server-webmvc`), not the reactive WebFlux gateway |
| **PostgreSQL 16** | Source of truth for configuration |
| **Redis 7** | Shared, atomic limiter state (`TIME` + Lua) |
| **Docker Compose** | Local Postgres, Redis, and the full stack behind nginx |
| **React + Vite** | Admin UI (Milestone 8), JavaScript, same origin as the admin API |
| **nginx** | Serves the dashboard and reverse-proxies admin and `/api/` traffic. TLS is Milestone 11 |
| **AWS EC2** | Future single-host deploy (Milestone 11) |

**Intentionally out of scope:** Eureka, Spring Cloud Config Server, Kafka, Kubernetes, Redis Cluster, a separate rate-limiter microservice.

---

## Key features

- Token Bucket rate limiting with lazy refill — **implemented in `rate-limiter-core` (Milestone 3) and enforced by the gateway (Milestone 5)**
- Atomic Redis Lua (`EVALSHA`, write on allow only) — **implemented in `rate-limiter-core` (Milestone 3)**
- Two gateway instances sharing Redis — **implemented (Milestone 10)**
- API-key authentication (`X-API-Key`, SHA-256 stored) — **implemented on the gateway (Milestone 5)**
- Admin session login, CSRF, and `X-Internal-Token` — **implemented (Milestone 7)**
- Plans and policies in PostgreSQL — **implemented (Milestone 1)**
- Admin API for plans, policies, clients, and API keys — **implemented (Milestone 1)** and protected (Milestone 7)
- Configuration snapshots + `ETag` / `304` — **implemented (Milestone 2)**. Gateway polling, validation, and readiness are implemented (Milestone 6)
- Admin dashboard — **implemented (Milestone 8)**. The browser talks only to nginx. `/login` stays the Config Service endpoint, and the login screen is `/`. Overview, Analytics, Gateways, and Load testing present the existing metric reads and the recorded k6 run. Light and dark themes save the browser preference and fall back to the system preference. Semantic breadcrumbs, route-specific document titles, skip navigation, keyboard-accessible mobile navigation, and accessible current-page navigation state
- Best-effort metrics flushed to Redis — **implemented (Milestone 9)**. A lost reply can double-count, and a crash can drop unflushed deltas. These counts are not an audit log
- Maven multi-module + Compose infra — **implemented (Milestone 0)**
- In-memory demo orders API — **implemented (Milestone 4)**. Gateway forwarding is implemented (Milestone 5)

---

## Algorithm

Token Bucket, lazy refill. The production math is only in `rate-limiter-core/src/main/resources/redis/token_bucket.lua`. Java loads that script with Spring Data Redis, which sends `EVALSHA` and reloads it after `NOSCRIPT`.

- Each client+policy has a Redis hash `rl:bucket:<clientId>:<policyId>` with `tokens` and `ts`.
- On a request, the script uses Redis `TIME`, refills `min(capacity, tokens + elapsed × rate)`, and consumes one token if available. The first request starts from a full bucket.
- Redis executes the script atomically (single-threaded), which prevents two gateways from over-admitting.
- Denied requests do not write and do not refresh the TTL. Idle keys expire after the time to refill from empty to full, plus 1 second.
- The script returns integers: allowed, remaining, retry-after milliseconds, and reset milliseconds. A Redis outage returns `UNAVAILABLE` from the library. After a valid active key and a matching policy, the gateway forwards that request and adds no rate-limit headers. A denied request is `429` and is not forwarded.

---

## API documentation

### Implemented

`config-service` on port **8081** serves the admin API and `GET /internal/v1/snapshot`. Run the service only on localhost, with Postgres already up. Admin calls need a session. Snapshot calls need `X-Internal-Token`.

`GET /login` returns `204` and sets a readable `XSRF-TOKEN` cookie. `POST /login` is `application/x-www-form-urlencoded` with fields `username` and `password`, and it sends that cookie value in `X-XSRF-TOKEN`. Success is `204` and sets `JSESSIONID` as `HttpOnly` and `SameSite=Lax`. The login response replaces `XSRF-TOKEN`; the next state-changing request uses the new cookie value. `POST /logout` requires the session and the same header and returns `204`. A missing or invalid internal token is the same `401`. A safe admin request without a session returns `401`. A state-changing admin request without a valid CSRF token returns `403`. A state-changing admin request with a valid CSRF token but no session returns `401`.

| Method and path | Success |
|---|---|
| `GET /api/v1/admin/plans` | `200` |
| `POST /api/v1/admin/plans` | `201` and `Location`. Creates the plan and its default `/**` + `ANY` policy together |
| `GET /api/v1/admin/plans/{planId}` | `200` |
| `PATCH /api/v1/admin/plans/{planId}` | `200`. Name and description only |
| `DELETE /api/v1/admin/plans/{planId}` | `204`, or `409` when clients still use it |
| `GET /api/v1/admin/plans/{planId}/policies` | `200` |
| `POST /api/v1/admin/plans/{planId}/policies` | `201` |
| `GET /api/v1/admin/plans/{planId}/policies/{policyId}` | `200` |
| `PUT /api/v1/admin/plans/{planId}/policies/{policyId}` | `200`. Body includes `version`. Stale version is `409` |
| `DELETE /api/v1/admin/plans/{planId}/policies/{policyId}` | `204`, or `409` for the default policy |
| `GET /api/v1/admin/clients?planId=&status=&page=0&size=20` | `200` page |
| `POST /api/v1/admin/clients` | `201` |
| `GET /api/v1/admin/clients/{clientId}` | `200` |
| `PATCH /api/v1/admin/clients/{clientId}` | `200`. Name, plan, or `ACTIVE` / `SUSPENDED` |
| `GET /api/v1/admin/clients/{clientId}/api-keys` | `200`. Prefix and dates only |
| `POST /api/v1/admin/clients/{clientId}/api-keys` | `201`, raw key once, `Cache-Control: no-store` |
| `POST /api/v1/admin/clients/{clientId}/api-keys/{keyId}/revoke` | `200`. Safe to call again |
| `GET /api/v1/admin/metrics/summary` | `200`. `allowed`, `denied`, and `failOpen` |
| `GET /api/v1/admin/metrics/policies` | `200` array, sorted by `policyId` |
| `GET /login` | `204` and an `XSRF-TOKEN` cookie |
| `POST /login` | `204` and a session cookie, or `401` |
| `POST /logout` | `204` |
| `GET /internal/v1/snapshot` | `200` and `ETag`, or `304` when `If-None-Match` matches. Requires `X-Internal-Token` |

Errors use `application/problem+json` with a stable `code` (`VALIDATION_FAILED`, `NOT_FOUND`, `DUPLICATE`, `PLAN_IN_USE`, `DEFAULT_POLICY_PROTECTED`, `POLICY_VERSION_CONFLICT`, `CLIENT_SUSPENDED`, `UNAUTHORIZED`, `FORBIDDEN`, `INTERNAL_ERROR`). Security failures include `requestId`, which matches `X-Request-Id`. If PostgreSQL cannot be reached, the snapshot endpoint returns `503` with `INTERNAL_ERROR`. If Redis cannot be read, `GET /api/v1/admin/metrics/summary` and `GET /api/v1/admin/metrics/policies` return `503` with `INTERNAL_ERROR` and detail `Metrics are temporarily unavailable.` The hashes, the five-second flush, and the lost-reply behavior are described in [Best-effort metrics](#best-effort-metrics).

The snapshot body is configuration only. There is no `generatedAt`. `plans` lists each plan id and code with its enabled policies (`policyId`, `pathPattern`, `httpMethod`, `capacity`, `refillTokens`, `refillPeriodSeconds`). `apiKeys` lists non-revoked keys, including keys of suspended clients, as `keyHash`, `clientId`, `planId`, and `clientStatus`. The `ETag` is a strong quoted SHA-256 of those exact response bytes. Send it back as `If-None-Match` to receive `304` with an empty body when nothing changed.

`demo-service` on port **8082** serves an in-memory orders API. It does not use PostgreSQL, Redis, or the Configuration Service. Full-stack Compose runs it on the backend network and does not publish `8082`. Orders disappear when the process stops. The gateway forwards `/api/**` to this service after the API-key and rate-limit checks.

| Method and path | Success |
|---|---|
| `POST /api/orders` | `201` and `Location` |
| `GET /api/orders` | `200` array, ascending `id` |
| `GET /api/orders/{orderId}` | `200`, or `404` when the id is unknown |

Create body: `{ "sku": "WIDGET", "quantity": 2 }`. `sku` is required, trimmed, and at most 64 characters. `quantity` is an integer from 1 to 1000. The response fields are `id`, `sku`, `quantity`, `clientId`, and `createdAt` (UTC).

`X-Client-Id` is optional. When present it must be a positive integer, and that value is stored and returned as `clientId`. When it is absent, `clientId` is null. The service does not check `X-API-Key` and does not prove that the client id is genuine. Trusting the header is safe only when this process is reached through the gateway and is not published on a public port. A direct call to localhost can set any client id.

A valid `X-Request-Id` UUID is kept and echoed. Any other value is replaced with a new UUID and is not logged.

Errors use `application/problem+json` with a stable `code` (`VALIDATION_FAILED`, `NOT_FOUND`, `INTERNAL_ERROR`), plus `requestId`. Validation failures also include `errors`.

`gateway` on port **8080** checks `X-API-Key` and forwards `/api/**` to `DEMO_BASE_URL` (default `http://localhost:8082`). Redis is `REDIS_HOST`, `REDIS_PORT`, and `REDIS_PASSWORD` (default `localhost:6379`, no password). The snapshot is loaded from `CONFIG_BASE_URL` (default `http://localhost:8081`). Virtual threads are enabled. The gateway polls `GET /internal/v1/snapshot` and sends `X-Internal-Token` from `INTERNAL_TOKEN`. If polling is enabled and that token is blank, the gateway fails at startup. The first poll runs at startup. Further polls before the first accepted snapshot use exponential backoff from 1 second, capped at 30 seconds, with ±20% jitter. After the first success, the delay is 10 seconds ± 2 seconds, including after later failures. Connect timeout is 2 seconds and read timeout is 5 seconds. A `200` is parsed and validated as a whole before it replaces the snapshot. A missing or blank `ETag` on that `200` clears the stored tag. A `304` updates the success time only. Any other status, a timeout, malformed JSON, or a snapshot that fails validation leaves the view, the stored `ETag`, and the success time unchanged. A snapshot that stays unsuccessful for 5 minutes logs one stale warning; the next successful `200` or `304` allows that warning again. Before the first valid snapshot, `/api/**` returns `503` `SERVICE_UNAVAILABLE` with `Retry-After: 1` and does not call Redis. `/actuator/health/readiness` is `DOWN` in that state and `UP` once a snapshot is loaded, even when Redis is down. `/actuator/health/liveness` stays `UP`. An old snapshot does not by itself return `503`.

Once a snapshot is present, the gateway uses one snapshot read per request:

| Result | HTTP | `code` |
|---|---|---|
| Missing, unknown, or revoked key | `401`, `WWW-Authenticate: ApiKey` | `UNAUTHORIZED` |
| Client is not `ACTIVE` | `403` | `CLIENT_SUSPENDED` |
| No matching policy | `500` | `INTERNAL_ERROR` |
| Token denied | `429` | `RATE_LIMIT_EXCEEDED` |
| No snapshot loaded | `503`, `Retry-After: 1` | `SERVICE_UNAVAILABLE` |
| Backend cannot be reached | `502` | `BAD_GATEWAY` |
| Backend read times out | `504` | `GATEWAY_TIMEOUT` |
| Path is outside `/api/**` | `404` | `NOT_FOUND` |

`401` uses one body for a missing, unknown, or revoked key. Redis is not called for `401`, `403`, `404`, or a missing snapshot. A Redis outage after those checks forwards the request and adds no `X-RateLimit-*` headers. An allowed or denied response sets `X-RateLimit-Limit`, `X-RateLimit-Remaining`, and `X-RateLimit-Reset`. `Retry-After` is added only on `429`. Before forwarding, the gateway removes `X-API-Key` and any client-supplied `X-Client-Id`, then sets `X-Client-Id` to the snapshot client id. A UUID `X-Request-Id` is kept. Any other value is replaced with a new UUID and is not logged.

Redis keeps the Milestone 3 timeouts: 100 ms command and 500 ms connect. Backend HTTP connect timeout is 2 seconds and read timeout is 10 seconds. A backend failure does not refund the token.

| Application | Default local port | Endpoints |
|---|---|---|
| `gateway` | 8080 | `/api/**` after API-key and rate-limit checks. `503` until the first snapshot. `/actuator/health/liveness` and `/actuator/health/readiness` |
| `config-service` | 8081 | Admin API and `GET /internal/v1/snapshot` |
| `demo-service` | 8082 | `GET` and `POST /api/orders` |

---

## Database design

Flyway migration `config-service/src/main/resources/db/migration/V1__init.sql` creates the tables. Hibernate uses `ddl-auto: validate`, so the application refuses to start if the entities and the schema disagree.

| Table | Purpose |
|---|---|
| `plans` | Tiers. Seeded `FREE`, `PRO`, and `ENTERPRISE` |
| `clients` | API customers assigned to a plan. `ACTIVE` or `SUSPENDED` |
| `api_keys` | SHA-256 hashes and display prefixes. `revoked_at` revokes a key without deleting the row |
| `rate_limit_policies` | Path, method (`ANY`, `GET`, `HEAD`, `POST`, `PUT`, `PATCH`, `DELETE`, `OPTIONS`), capacity, refill, and `@Version` |

Seeded default policies (`/**`, method `ANY`):

| Plan | Capacity | Refill tokens | Period |
|---|---|---|---|
| FREE | 20 | 100 | 60 seconds |
| PRO | 100 | 600 | 60 seconds |
| ENTERPRISE | 1000 | 6000 | 60 seconds |

The default policy can be edited. The database rejects disabling it. The service rejects deleting it.

---

## Configuration

Copy `.env.example` to `.env` and change the passwords.

| Variable | Purpose | Used now |
|---|---|---|
| `POSTGRES_DB` | Database name | Yes |
| `POSTGRES_USER` | Database user | Yes |
| `POSTGRES_PASSWORD` | Database password | Yes |
| `REDIS_PASSWORD` | Redis `requirepass` | Yes |
| `REDIS_MAXMEMORY` | Redis memory cap (default `256mb`) | Yes |
| `INTERNAL_TOKEN` | Gateway and config-service shared secret | Yes |
| `ADMIN_USERNAME` | Admin session username | Yes |
| `ADMIN_PASSWORD_BCRYPT` | Bcrypt hash of the admin password | Yes |
| `POSTGRES_HOST` | Postgres hostname. Unset means `localhost` for the IDE. Compose sets `postgres` | Yes, in Compose |
| `GATEWAY_INSTANCE_ID` | Distinguishes `gw-1` / `gw-2` in the snapshot-age key and readiness details | Yes. Compose sets it per service. An unset IDE process defaults to `gw-1` |

Never commit `.env`. Compose interpolates variables from `--env-file`; it does not hardcode secrets.

---

## Local setup

### Prerequisites

- Java 21
- Maven Wrapper is committed (`./mvnw`); a local Maven install is optional
- Docker Desktop (or another Docker Engine + Compose v2)
- Git
- Node.js 22 or newer, for the dashboard (`npm test` and `npm run dev`)

If `java` is not on your `PATH`, set `JAVA_HOME` to a JDK 21 installation.

### Environment file

```bash
cp .env.example .env
# Edit the local placeholders. Keep ADMIN_PASSWORD_BCRYPT single-quoted.
```

The example admin hash is only the bcrypt hash of the local placeholder password `change-me`. Replace the username, hash, and internal token before any shared or deployed use. Do not put those values in Compose interpolation: a bcrypt hash contains `$`. The Java services read them from `env_file`. Validate Compose with `--no-env-resolution` so `docker compose config` does not inline that file.

---

## Execution instructions

Commands below assume the **repository root**.

### Start PostgreSQL and Redis (IDE-accessible ports)

This uses the **override** file so you can reach `localhost:5432` and `localhost:6379` from IntelliJ / DataGrip / `redis-cli`. The base file also starts nginx on port 80.

```bash
docker compose --env-file .env \
  -f infrastructure/docker/docker-compose.yml \
  -f infrastructure/docker/docker-compose.infra.yml \
  up -d
```

### Start the full stack

This publishes **port 80 only**. PostgreSQL, Redis, the Configuration Service, both gateways, and the demo service stay off the host. The dashboard is `http://localhost/`. API clients call `http://localhost/api/...`. nginx round-robin sends `/api/` to `gateway` (`GATEWAY_INSTANCE_ID=gw-1`) and `gateway-2` (`GATEWAY_INSTANCE_ID=gw-2`). Both use the same Redis. Leave `GATEWAY_INSTANCE_ID` unset in `.env`. Compose sets a different id on each service.

```bash
docker compose --env-file .env \
  -f infrastructure/docker/docker-compose.yml \
  up -d --build
```

```bash
ADMIN_PASSWORD=change-me infrastructure/docker/smoke-login.sh
```

The smoke script uses the documented local placeholder password and does not print it. It checks login, CSRF, a session-protected plans request, and that nginx returns `404` for `/internal/v1/snapshot` and `/actuator/health`.

```bash
infrastructure/docker/smoke-gateways.sh
```

That script checks liveness and readiness inside both gateway containers, expects `instanceId` `gw-1` and `gw-2`, and checks the same nginx `404`s. It does not print secrets.

### k6

Install [k6](https://k6.io/) and run it on the host against `http://127.0.0.1`. The scripts do not contain expected latency numbers. `load-tests/prepare.sh` logs in, creates a plan whose default policy is capacity 20, refill 1 token, period 86400 seconds, creates one client and API key, waits 15 seconds for both gateways to refresh, and prints `API_KEY`, `CLIENT_ID`, and `CAPACITY`. It does not write the key to disk.

```bash
ADMIN_PASSWORD=change-me load-tests/prepare.sh
# export the printed API_KEY and CAPACITY, then:
k6 run --include-system-env-vars load-tests/burst.js
k6 run --include-system-env-vars load-tests/deny-storm.js
k6 run --include-system-env-vars load-tests/latency.js
API_KEY="$API_KEY" load-tests/run-fail-open.sh
```

`burst.js` sends `CAPACITY * 2` concurrent `POST /api/orders` calls. It passes when every status is `201` or `429`, the `201` count equals `CAPACITY`, and the `429` count equals `CAPACITY`. `deny-storm.js` then expects every request to be `429`. Compare demo order counts around those runs with `docker exec ratelimiter-demo curl -fsS http://127.0.0.1:8082/api/orders`. The increase should equal the `201` count, and the deny storm should add no orders.

`latency.js` sends about 20 requests per second for 15 seconds and prints latency. It has no pass/fail threshold. `run-fail-open.sh` stops Redis, checks that the valid key is forwarded and an invalid key is `401`, then starts Redis again. A non-zero k6 status, SIGINT, or SIGTERM still attempts that start. The k6 or signal status is kept when Redis does start. SIGKILL cannot be trapped. If the script is killed that way, start Redis with `docker compose --env-file .env -f infrastructure/docker/docker-compose.yml start redis`.

nginx access logs include `upstream=$upstream_addr`. After a burst, both gateway addresses should appear. `docker inspect` shows which address belongs to `ratelimiter-gateway` and `ratelimiter-gateway-2`.

If k6 is not installed, the same scripts run in the Grafana k6 image on the Compose frontend network:

```bash
docker run --rm --network distributed-rate-limiter_frontend \
  --env-file /path/to/env-with-API_KEY \
  -e BASE_URL=http://nginx \
  -v "$PWD/load-tests:/scripts:ro" \
  grafana/k6:2.4.0 run --include-system-env-vars /scripts/burst.js
```

`--include-system-env-vars` is what gives the script those container variables through `__ENV`. The env file must contain `API_KEY`. `burst.js` also needs `CAPACITY`. Use the same `docker run` form for `deny-storm.js`, `latency.js`, and `fail-open.js`; those three need `API_KEY` and do not need `CAPACITY`. Do not commit the env file. The Docker command does not stop Redis. `run-fail-open.sh` is the host command that does.

The IDE override above still publishes `5432` and `6379`. Combined with this file, it also publishes port 80.

### Validate Compose files

`--no-env-resolution` keeps `ADMIN_PASSWORD_BCRYPT` and `INTERNAL_TOKEN` out of the rendered config.

```bash
docker compose --env-file .env \
  -f infrastructure/docker/docker-compose.yml \
  config --no-env-resolution

docker compose --env-file .env \
  -f infrastructure/docker/docker-compose.yml \
  -f infrastructure/docker/docker-compose.infra.yml \
  config --no-env-resolution
```

### Stop infrastructure

```bash
docker compose --env-file .env \
  -f infrastructure/docker/docker-compose.yml \
  -f infrastructure/docker/docker-compose.infra.yml \
  down
```

Add `-v` only if you also want to delete the Postgres volume.

### Build and unit-test (no Docker required)

```bash
./mvnw -version
./mvnw test
```

What `./mvnw test` and `./mvnw verify` run is described in [Testing](#testing).

### Run a Spring Boot app from the IDE (optional)

Start infra with the override first. `config-service` connects to `localhost:5432` and applies Flyway on startup. `gateway` connects to Redis and does not use Postgres. `demo-service` uses neither. Load the same `.env` into the process environment. The bcrypt hash must stay quoted so the shell does not expand `$`.

```bash
set -a
source .env
set +a
```

### Run the configuration service

Postgres must already be up. The process listens on `http://localhost:8081` and requires `ADMIN_USERNAME`, `ADMIN_PASSWORD_BCRYPT`, and `INTERNAL_TOKEN`. Metrics reads use `REDIS_HOST`, `REDIS_PORT`, and `REDIS_PASSWORD` (default `localhost:6379`). The process still starts when Redis is down. Plan, client, and policy routes then keep working, and the two metrics routes return `503`.

```bash
./mvnw -pl config-service spring-boot:run
```

### Run the gateway

Start `config-service` so the gateway can load a snapshot. Redis should be reachable to enforce rate limits. Start `demo-service` as well when a forwarded call should reach the orders API. The gateway and config-service must use the same `INTERNAL_TOKEN`. Until the first snapshot arrives, `/api/**` returns `503`.

```bash
./mvnw -pl gateway spring-boot:run
```

### Run the demo service

No Docker is required. The process listens on `http://localhost:8082`. Orders stay in memory until it stops.

```bash
./mvnw -pl demo-service spring-boot:run
```

```bash
curl -i -X POST http://localhost:8082/api/orders \
  -H 'Content-Type: application/json' \
  -H 'X-Client-Id: 42' \
  -d '{"sku":"WIDGET","quantity":2}'

curl -i http://localhost:8082/api/orders
```

### Run the dashboard in development

Start `config-service` on `localhost:8081` first. The Vite server proxies `/api`, `/login`, and `/logout` to that process. The login screen is `http://localhost:5173/`.

```bash
cd dashboard
npm install
npm run dev
```

```bash
cd dashboard
npm test
```

---

## Testing

### Current tests

`./mvnw test` runs the unit tests in the table below and does not need Docker. `./mvnw verify` runs those unit tests and the integration tests. Docker must be running. `./mvnw -pl config-service test` and `./mvnw -pl gateway test` need `-am` until the sibling SNAPSHOT modules are installed.

Verification notes under earlier milestones in [PROJECT_PLAN.md](PROJECT_PLAN.md) record the counts from that milestone's date. `./mvnw test` and `./mvnw verify` on 2026-12-20, after the Milestone 10 gateway files, finished with **BUILD SUCCESS**. The counts below are from that verify. `cd dashboard && npm test` on 2026-12-24 ran 68 Vitest tests across 13 test files, all passing.

| Module | Unit tests | Integration tests |
|---|---|---|
| snapshot-api | 0 | 0 |
| rate-limiter-core | 15 | 14 |
| config-service | 21 | 29 |
| gateway | 56 | 9 |
| demo-service | 17 | 0 |

The five additional Milestone 5 scenarios are under Milestone 5 in [PROJECT_PLAN.md](PROJECT_PLAN.md). The Milestone 6 refresh, validation, and readiness scenarios are under Milestone 6. Milestone 9 added the in-memory buffer tests, the Redis 7 flush tests, the gateway recording tests, and the Configuration Service metrics API tests, including a stopped Redis container. Those flush tests do not treat a lost Redis reply as exactly-once.

### Future strategy (approved)

- **Lua is the only production Token Bucket math.** Concurrent `CountDownLatch` tests against real Redis.
- The Milestone 8 login smoke is `infrastructure/docker/smoke-login.sh`. The Milestone 10 gateway smoke is `infrastructure/docker/smoke-gateways.sh`.
- k6 scripts live under `load-tests/`. The two-gateway over-admission run on 2026-12-20 is recorded under Milestone 10 in [PROJECT_PLAN.md](PROJECT_PLAN.md). Those numbers are that run, not a target for later runs.

---

## Deployment

**Pending.** The full stack listens on HTTP port 80. Milestone 11 covers TLS at nginx and AWS EC2. There are no deploy scripts or cloud resources in this milestone.

---

## Project plan

See [PROJECT_PLAN.md](PROJECT_PLAN.md) for milestones and dependencies.

---

## License

Educational / personal project. Add a license file if you publish the repository.
