# FleetFlow | Checkpoint 02 | 21 Dec 2026

Waseeyur Rahman is building a Java backend for the Tomato Live competition due 27 Dec 2026. Aim for a tested release on 26 Dec. Exact cutoff unknown. Teach each module in practical steps. Do not restart the project. First inspect the latest source and tests. Prefer any newer user changes over this snapshot. At each chat boundary save an updated source checkpoint and handoff with tests run, failures, assumptions and next task.

## Current implementation

Source archive FleetFlow-02.zip. Java 21, Maven, Spring Boot 3.5.16, Spring JDBC for direct SQL and locking, Flyway, PostgreSQL, Redis GEO and RabbitMQ planned in one deployable. SSE selected. A single actors table replaces separate profile tables for now. IDs are JWT subjects, roles are uppercase. The evaluation endpoint seeds all actors at the supplied coordinates. Do not use these as live rider heartbeats. Tokens expire after 24 hours. Public actor counts are bounded at 1000 per type as an implementation choice.

AuthController provides POST /api/auth/register (customer only), POST /api/auth/login and GET /api/auth/me. Accounts uses V2 credentials and BCrypt. Optional ADMIN_EMAIL and ADMIN_PASSWORD seed an admin once. Tokens is shared with POST /api/eval/actors. SecurityConfiguration checks rider role and matching path ID. Swagger /docs is enabled. See README for local steps. No public rider or restaurant signup. No GitHub repo, deployment or business endpoints yet. M1 still needs ownership enforced for each new resource and consistent errors tested as routes are added.

## Next chats

1. Start Chat 03 with M2 and order ownership. Add V3 orders, status history and customer-scoped idempotency. Test two simultaneous creates, different payload under same key, forbidden access and illegal transitions. Verify on real PostgreSQL. Order request fields and cancellation rules are unspecified. Document assumptions and keep seeded actors usable without manually creating menu data.
2. M6 and M2. Payment event uniqueness, timestamp freshness, exact raw bytes, amount checks and atomic payment updates. Gate restaurant acceptance on successful payment. Permit only the signed webhook outside JWT. Proposed cancellation before READY only.
3. M3 and M4. Redis GEO plus last-seen times, durable READY outbox, RabbitMQ worker, pending offers and expiry retries. Recheck freshness at acceptance. Serialize on order, enforce unique assignment, conditionally increment load and release once on delivery. Retry when all riders are full.
4. M5 and G1. Customer-owned SSE snapshot, status, GPS, ETA, disconnect cleanup. Concurrent acceptance and capacity tests against PostgreSQL.
5. M7 and G2. Authorized tool calls, deterministic factual responses, unknown delay fallback. Two simulator presets. Run end to end.
6. Deploy, test public URLs, verify docs and README, meet GitHub timing and visibility rules, then bonus work if time permits.

## Competition contract and scoring

One city, 50,000 orders/day. Backend API evaluated. Frontend optional. One modular deployable allowed. Dispatch must run within seconds via an asynchronous queue worker, never inside the HTTP request. Preserve paths, casing and JSON keys.

- M1 (10) JWT roles customer, restaurant, rider, admin. Validate input, one error format, OpenAPI at /docs.
- M2 (15) POST /api/orders with Idempotency-Key, POST /api/orders/:id/status, GET /api/orders/:id. Include id, status and total. PLACED → ACCEPTED → READY → PICKED_UP → DELIVERED with legal cancellation rules.
- M3 (10) POST /api/riders/:id/location every 5 seconds. Efficient geospatial storage. Exclude silent riders at 60 seconds.
- M4 (20) READY triggers nearest available rider within radius. Move to next after 30 seconds. POST /api/riders/:id/offers/:offerId/accept. GET /api/riders/:id/offers returns {"offers":[{"offer_id":1,"order_id":1}]} scoped to authenticated rider. Never double assign or exceed capacity. Evaluator runs 100 riders, 300 orders in 120 seconds. At capacity two only 200 can be active concurrently.
- M5 (15) GET /api/orders/:id/track via SSE for live status, rider movement and updated ETA.
- M6 (10) POST /api/payments/webhook with {"id":"evt_1","type":"payment.succeeded","data":{"order_id":1,"amount":350}}. X-Signature: t=<unix seconds>,v1=<hex HMAC-SHA256(secret, "<t>.<raw body>")>. Reject forged and replayed events without duplicate effects. Use the competition secret from the private handoff via environment.
- M7 (10) POST /api/support/ask answers "where is my order?" and "why is it late?" through real data tools. Never invent status. Classify delays for ops.
- Engineering (10) tests, deployment and docs. G1 dispatch race integration tests. G2 script for 200 orders and 100 moving riders. Bonus (+30 per rubric for working live bonus area) route batching of two orders, surge-aware assignment, rate limiting.
- POST /api/eval/actors with {"riders":1,"restaurants":1,"customers":1,"near":{"lat":17.44,"lng":78.5},"rider_capacity":2} returns {"riders":[{"id":1,"token":"...","capacity":2}],"restaurants":[{"id":2,"token":"..."}],"customers":[{"id":3,"token":"..."}]}. Set EVAL_ENABLED=true on evaluation deployment.
- Public GitHub repo must be created after brief unlock. Confirm actual timing and external publication before submission. Keep credentials out of Git.

## Verification

Seven MockMvc tests passed. Six used a disposable PostgreSQL 16.4 database with V1 and V2 migrations and one used H2 for the disabled evaluation hook. Tests cover customer registration despite a supplied ADMIN role, duplicate email, bad password, login and identity, admin login, rider ownership denial, actor hook, docs and invalid requests. Docker, Windows startup, Redis and RabbitMQ remain unverified. No load test yet.

The default H2-only run also passed all seven tests.
