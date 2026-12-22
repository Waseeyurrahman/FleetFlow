# FleetFlow

Java 21 and Spring Boot backend for the Tomato Live competition. Checkpoint 02 includes authentication, actor creation and API documentation. Business endpoints are pending.

## Start locally on Windows

Start Docker Desktop. In PowerShell, open the extracted fleetflow directory and run

```powershell
.\start-local.ps1
```

The script generates local credentials in .env on first use, enables evaluation seeding locally and starts PostgreSQL, Redis, RabbitMQ and the API. Keep .env private. To stop, run `docker compose down`. The database volume persists. Keep existing credentials when reusing it.

Open http://localhost:8080/docs or http://localhost:8080/actuator/health. Use a second PowerShell window to try the seed endpoint.

```powershell
$body = '{"riders":2,"restaurants":1,"customers":1,"near":{"lat":17.44,"lng":78.5},"rider_capacity":2}'
$actors = Invoke-RestMethod -Method Post -Uri http://localhost:8080/api/eval/actors -ContentType 'application/json' -Body $body
$actors.riders | Select-Object id,capacity
```

Each rider should have a different ID and capacity 2. Tokens last 24 hours. EVAL_ENABLED defaults to false in the app. Enable it on the evaluation deployment only and during local testing. The public seeding endpoint issues real tokens and must never run against real customer data. It cannot mint admins.

## Development

Run `mvn test` with Maven 3.9 and JDK 21. MockMvc tests use H2 in PostgreSQL compatibility mode. PostgreSQL tests are still required. Java sources live under src/main/java/com/fleetflow. Flyway migrations are under src/main/resources/db/migration. Add new migrations rather than changing applied migrations.

Seed coordinates are starting points. A rider needs a fresh ping for matching. Redis and RabbitMQ are provisioned for subsequent modules. See HANDOFF.md before continuing.

## Checkpoint 02 | Authentication walkthrough

Open pom.xml in IntelliJ as a Maven project and choose JDK 21. Run the stack from the project terminal using the Windows command above. Compose starts the API inside Docker. Avoid launching a second copy on port 8080.

1. In Postman send POST http://localhost:8080/api/auth/register as JSON with an email and a new local password of at least 12 characters and at most 72 UTF-8 bytes. Only CUSTOMER is available through signup.
2. Send the same credentials to POST /api/auth/login. Expect id, role and token. A second registration for the same email returns 409.
3. Use Bearer Token in Postman with that token on GET /api/auth/me. Check that id matches. Repeat with a missing token for 401.
4. Use the actor hook for RIDER and RESTAURANT tokens. Rider URLs check both role and ID. Future order routes must additionally check ownership in SQL.
5. For a private admin, add ADMIN_EMAIL and ADMIN_PASSWORD to .env before first startup. Keep them out of Git. The startup runner only creates a missing account. It will never upgrade a customer or change an existing password. Remove both variables after provisioning and use /api/auth/login.

Follow AuthController → Accounts → Tokens → SecurityConfiguration. Registration writes actors and credentials in one transaction. Login compares the BCrypt hash and issues a signed token. A protected request validates the token before the controller reads its subject. (0,0) on registered accounts is a placeholder, never a delivery address.

For PostgreSQL tests, set TEST_DB_URL to a disposable JDBC PostgreSQL database owned by fleetflow and TEST_DB_PASSWORD to its password. Run mvn test. Tests seed a known admin and must never point at a deployed database. Without the URL the suite uses H2.
