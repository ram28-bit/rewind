# Surge protection

Rewind now has a shared event waiting room, distributed rate limits, shared login sessions, and bounded request processing. These controls spread booking work over time instead of allowing an arrival burst to create unlimited database work.

## Customer flow

Customers sign in and open an event. They automatically join its queue. Up to 40 accounts can use that event's booking area at once; additional accounts wait in arrival order. The screen shows their position and opens the seat map automatically when admitted. A place belongs to an account, so repeated requests or multiple tabs do not create extra places. Reloading and reopening the same event keeps a live place.

An admission pass gives access to booking; it does not reserve a seat. Seats are protected only after a successful reservation. A successful hold consumes the admission pass and leaves the customer five minutes for checkout. Customers can join again to make another reservation, subject to a maximum of two unpaid active holds.

Waiting clients must keep polling. A waiting place expires after 120 seconds without a successful heartbeat. Admitted accounts have a 90-second renewable lease, with a ten-minute maximum shopping window. Idle passes expire and the next waiting accounts are promoted on a queue request. Disconnecting or closing a tab does not hold a place forever. Leaving explicitly releases it immediately.

## Limits

| Control                                   | Default                               | Scope                                  |
| ----------------------------------------- | ------------------------------------- | -------------------------------------- |
| Booking-area admission                    | 40 accounts                           | Per event, shared in PostgreSQL        |
| Total waiting-room size                   | 10,000 accounts                       | Per event, including admitted accounts |
| Queue requests                            | 30/minute                             | Per account across API instances       |
| Booking and other authenticated mutations | 12/minute                             | Per account across API instances       |
| Authenticated reads                       | 180/minute                            | Per account across API instances       |
| Anonymous reads                           | 12,000/minute                         | Per client IP across API instances     |
| Login/registration                        | 300/minute per IP, 8/minute per email | Shared across API instances            |
| Requests being processed                  | 128                                   | Per API instance                       |
| Booking mutations being processed         | 16                                    | Per API instance                       |
| Login/registration work being processed   | 8                                     | Per API instance                       |
| Database connection pool                  | 24                                    | Per API instance                       |

Rate limits use fixed windows. Requests beyond a limit receive **HTTP 429 and Retry-After**. A full in-flight processing budget receives **HTTP 503 and Retry-After**, before loading a servlet session or performing booking work. Health checks use the same request budget and coalesce their database ping for up to one second. A full waiting room also returns 503. These responses are deliberate backpressure, not completed bookings or lost queue places. Clients must respect the delay and add jitter. Fixed windows can permit a boundary burst; the request-processing bounds remain in force.

The waiting-room client retries joins/status checks with the indicated delay and jitter. Initial/read requests retry temporary 503s a bounded number of times. Booking mutations are never blindly replayed: reservation retries reuse the same idempotency key, which can return the original result even after the admission pass has been consumed. A request without a valid pass receives **HTTP 428 / QUEUE_REQUIRED**. A different account's token, another event's token, or an expired token cannot authorize a hold.

The seat map is cached for up to one second on each API instance to coalesce repeated reads. It is advisory; every reservation still checks PostgreSQL seat ownership while holding transaction row locks. A cached available seat may already have been taken, in which case booking returns a conflict. The cache is bounded to 512 keys.

## Multiple API instances

Queue tickets, active leases, and rate-limit counters live in PostgreSQL. Event-specific row locks serialize admission decisions; account/event uniqueness prevents duplicate places. Queue mutations refuse to run outside an active transaction. Session cookies reference Spring Session JDBC records, so the same session and CSRF token work across API instances and survive an API restart. No sticky session is required.

For a two-instance Docker configuration:

```sh
docker compose -f compose.yaml -f compose.scale.yaml up --build -d
```

The scaling overlay adds `api2` and an Nginx upstream. API 2 waits for API 1 to finish initial schema setup. Queue capacity remains shared; each API adds its own request/booking/auth budgets and connection pool. Size the PostgreSQL connection limit for the total number of API pools plus operations headroom. The Docker configuration is syntax-validated, but Docker images/ingress were not run in this environment.

The Nginx configuration overwrites X-Forwarded-For with the connecting client's address. Keep API services private and accept forwarded headers only from trusted infrastructure. If adding another proxy/CDN, configure its trusted address chain before relying on IP limits. Shared networks/NAT may require tuning IP thresholds; account limits still apply.

Settings are listed in `.env.example` and passed by Compose. `ADMISSION_SLOTS` initializes a new event's stored capacity. Changing it does not silently rewrite an existing queue. Change an existing event's capacity through a controlled database update; do not lower it below its current active count. Rate/window settings and lease settings should be consistent across instances.

Operators can open **Recovery studio → Surge protection** to see admitted/waiting counts per event. Request/rejection counters describe the API instance responding to that metrics request; queue counts describe the shared database. `/api/admin/surge` requires the operator role.

## Reproduce the tests

Start local PostgreSQL, then create the isolated test databases:

```sh
node scripts/test-database.mjs
cd backend
mvn test
mvn -Dtest=SurgeLoadIT,ArrivalLoadIT,AuthenticationLoadIT -Dsurge.users=2000 test
```

Or run `python3 scripts/load-test.py --users 2000` from the project root after preparing the databases. The helper detects the workspace Maven/Java runtime on this computer when needed. The HTTP load tests start their own API listeners; they use **rewind_surge**, not the demo inventory. The user count can be raised for a larger machine. The anonymous-arrival and authentication scenarios remain fixed at 2,000 users each.

The fast suite covers FIFO order, duplicate joins, shared capacity, stale/expired passes, maximum lease duration, abandoned queue entries, queue size bounds, bypass attempts, token ownership, idempotent retries after admission consumption, and concurrent distributed rate limits, in addition to the original booking/recovery tests.

The HTTP suite covers:

- 2,000 simulated users starting together, each with a separate account/session, queueing, holding a distinct seat, and confirming a demo booking across two HTTP server instances.
- Database assertions for confirmed counts, owned seats, zero duplicate active allocations, and sampled admission count never exceeding 40.
- Deliberately retrying a subset of reservations on the other API instance after a successful hold, using the original idempotency key.
- Actual shared 429 responses and Retry-After behavior across the two instances.
- Keeping a session and waiting-room token across an API-instance restart.
- 2,000 new anonymous clients opening distinct sessions, browsing events, and checking health through bounded request processing.

The buyer load starts with authenticated fixtures. A separate authentication scenario exercises 2,000 real BCrypt password comparisons through the HTTP login endpoint, with login processing capped at eight requests at a time. It precreates accounts using a shared test hash and simulates distinct client IPs through trusted-loopback forwarded headers; account registration and original hash generation are excluded. The anonymous test exercises new session creation. Browser tests separately exercise real registration/login, booking, queue position preservation, bypass rejection, throttled-poll recovery, and mobile layouts.

See `surge-test-results.json`, `arrival-test-results.json`, `authentication-test-results.json`, and `VALIDATION.md` for measured outcomes. HTTP latency excludes sleeping in the queue/retry delay; total scenario duration includes them. All 503 retries are reported, not counted as successful requests. The two HTTP server instances run in one JVM on one computer with a local PostgreSQL instance; this is not a multi-host benchmark.

## Remaining boundaries

This upgrade provides tested admission control and booking correctness under a local burst. It does not certify a production capacity, payment processor, distributed database, regional failover, sustained soak behavior, or a zero-failure guarantee. PostgreSQL remains the shared dependency: if it is unavailable, the service fails closed rather than bypassing admission or rate limits. Database failover, backups, infrastructure monitoring, external traffic protection, and deployment-specific capacity testing remain necessary for a public sale.

Implementation references: [PostgreSQL locking](https://www.postgresql.org/docs/17/explicit-locking.html), [Spring Session JDBC](https://docs.spring.io/spring-session/reference/configuration/jdbc.html).
