# Validation report

Verified locally on 18 December 2026 using PostgreSQL 17.12, Java 25 (compilation target 21), Node 24, and Chromium through Playwright.

## Measured surge outcomes

Each row is a separate workload, not one combined 6,000-user burst. Every simulated user starts at the same barrier; client retries honor Retry-After and add jitter.

| Workload                                                                | Simulated users | HTTP API instances | Completed | Total duration | HTTP 503 retry responses |
| ----------------------------------------------------------------------- | --------------: | -----------------: | --------: | -------------: | -----------------------: |
| Signed-in buyers: queue → distinct-seat reservation → demo confirmation |           2,000 |                  2 |     2,000 |       105.991s |                    3,166 |
| New anonymous arrivals: session → events → health                       |           2,000 |                  1 |     2,000 |         6.389s |                    2,403 |
| Existing accounts: new session → real BCrypt login                      |           2,000 |                  1 |     2,000 |        34.613s |                   12,888 |

The buyer workload produced **2,000 confirmed bookings, 2,000 owned seats, and zero duplicate active seat allocations**. The admission limit was 40; the sampled peak was 40, with up to 1,859 users waiting. Every buyer had a distinct account and session. A subset retried their original reservation on the other API instance after the admission pass was consumed; those retries returned the same booking.

All three saved workloads have empty failure lists and no HTTP 500 responses. HTTP 503 responses are deliberate backpressure and are included above, not hidden or counted as successful requests. The buyer report also includes one expected HTTP 428 from an explicit queue-bypass probe. Separate tests verified HTTP 429 plus Retry-After across API instances and through the booking API.

## Automated checks

- 21 fast database integration tests: original booking/recovery scenarios plus FIFO ordering, duplicate joins, abandoned/expired passes, maximum lease duration, queue bounds, token ownership, bypass rejection, shared capacity, idempotent retries after admission, distributed rate-limit races, and fail-closed transaction enforcement.
- 5 HTTP load/restart/rate-limit tests across SurgeLoadIT, ArrivalLoadIT, and AuthenticationLoadIT.
- 7 browser tests: India/INR/IST checkout, customer booking/cancellation, conflict-aware recovery, permissions/CSRF, mobile navigation, a real queued event retaining its place across reload, automatic recovery from a throttled status poll, and booking rate limits without allocating seats.
- TypeScript check and production frontend build passed.
- Docker Compose base and two-instance overlay syntax validated. Docker images and Nginx ingress were not run because the Docker engine was unavailable.

A repeat concurrency check caught an invalid test fixture that constructed a queue service without an enclosing transaction. The fixture now uses the real transaction boundary; queue mutations also explicitly reject execution outside a transaction. The independent-service capacity scenario and a new regression case cover that mistake. The real two-instance 2,000-buyer HTTP workload was repeated with the fail-closed guard enabled.

## Reproduction

Start local PostgreSQL, then run:

```sh
node scripts/test-database.mjs
cd backend
mvn test
mvn -Dtest=SurgeLoadIT,ArrivalLoadIT,AuthenticationLoadIT -Dsurge.users=2000 test
```

Or use `python3 scripts/load-test.py --users 2000` from the project root after preparing the databases. Browser tests require the local app running at port 5173: `cd frontend && npm run test:e2e`. The browser waiting-room fixture creates and removes its own event in the local demo database. The Java load suite uses the separate rewind_surge database.

Raw measured results: [buyer workload](surge-test-results.json), [anonymous arrivals](arrival-test-results.json), [authentication](authentication-test-results.json). Configuration and architecture: [SURGE.md](SURGE.md).

## Interpretation and boundaries

These runs demonstrate that thousands of local simulated clients can be admitted gradually and finish without double booking. They do not establish thousands of successful purchases per second. Buyer duration includes time waiting in the queue and backoff. Per-request p95 values in the JSON are for all HTTP attempts, including fast retry responses; they exclude queue/backoff sleep and are not success-only latency SLOs.

The two HTTP servers run as separate Spring application instances in one JVM on one computer, sharing local PostgreSQL. This is not a multi-host or geographically distributed benchmark. Buyer accounts/sessions were prepared before timing. The separate authentication test performs real password comparisons with precreated accounts sharing a test BCrypt hash; registration and original hash generation are excluded. It simulates distinct upstream client IPs with benchmark-range forwarded headers on trusted loopback. A real shared-IP/NAT login burst is subject to the configured per-IP limit.

Payments are simulated. Docker runtime, external ingress, real payment webhooks, sustained soak behavior, database outage/failover, backup restoration, multi-region operation, and infrastructure autoscaling are not validated. API restart persistence is validated; database failover is a separate concern. PostgreSQL remains the shared dependency, and the service fails closed when admission/rate-limit checks cannot be performed. No zero-failure or production capacity guarantee is made.

The historical load-test-results.json records the earlier one-seat contention test and is superseded by these broader workloads.

## Render deployment preparation

The root Blueprint passes Render’s official JSON schema. Three additional public-mode integration tests passed: security headers and secure session-cookie attributes, rejection of stale local demo credentials, and registration through a new-customer demo confirmation with local demo logins disabled. The frontend production build passed. A locally packaged Spring Boot JAR served the bundled React page and API together on an environment-selected port using the database host/port/name variables prepared for Render. Docker itself and an actual Render deployment still require platform verification; these local checks are not a successful cloud deployment.
