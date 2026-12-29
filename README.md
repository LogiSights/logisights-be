# Logisights Backend

Backend API for Logisights, a parcel delivery platform for the Kenyan market. Serves the [logisights-FE](https://github.com/LogiSights/logisights-FE) Next.js frontend: sender booking and tracking, driver delivery management, pickup-point inventory, M-Pesa payments, and admin analytics across four roles (SENDER, DRIVER, PICKUP, ADMIN).

See [ARCHITECTURE.md](ARCHITECTURE.md) for how the frontend, this API, the database, and the external providers (Resend, M-Pesa) fit together, the module layout, and the key architectural decisions.

## Stack

Quarkus 3.38, PostgreSQL, Flyway migrations, JWT auth (`smallrye-jwt`), M-Pesa Daraja integration, and Resend-backed transactional email over Qute templates.

## Local development

```bash
docker compose up -d                 # starts Postgres on :5435

cp src/main/resources/example.application.properties src/main/resources/application.properties

cd src/main/resources                # generate a dev-only JWT signing keypair (gitignored)
openssl genrsa -out privateKey.pem 2048
openssl rsa -in privateKey.pem -pubout -out publicKey.pem
cd ../../..

./mvnw quarkus:dev                   # http://localhost:8080, Flyway migrates on start
```

On an empty database, dev mode creates one account per role (`sender@`, `driver@`, `pickup@` and `admin@logisights.dev`, password `logisights-dev`) and a pickup point in each city. Without a `RESEND_API_KEY`, emails are written to the log instead of sent.

SMS messages go to the log too. To send them, set `SMS_PROVIDER=africastalking`, `AT_USERNAME` and `AT_API_KEY`, plus `AT_SENDER_ID` if you have a registered sender name. For their sandbox, use the username `sandbox` and `AT_BASE_URL=https://api.sandbox.africastalking.com`.

M-Pesa is simulated in dev: every prompt is approved after three seconds, except for phone numbers ending in `0000`, which are declined. Set `MPESA_MODE=daraja` to use the Safaricom sandbox.

`application.properties` is gitignored so real local secrets never get committed. `example.application.properties` is the tracked template with placeholder defaults; copy it before first run. Required env vars (see that file for defaults/fallbacks): `DB_USERNAME`, `DB_PASSWORD`, `DB_URL`, `RESEND_API_KEY`, `MAIL_FROM_ADDRESS`, `FRONTEND_BASE_URL`, `MPESA_MODE`, `MPESA_CALLBACK_SECRET`, `MPESA_CONSUMER_KEY`, `MPESA_CONSUMER_SECRET`, `MPESA_SHORTCODE`, `MPESA_PASSKEY`, `MPESA_CALLBACK_URL`, `CORS_ORIGINS`, `TRUSTED_PROXIES`.

For delivery estimates and unusual booking flags, run the prediction service from the LogiSight repository and set the same `ML_SERVICE_KEY` for both (and `ML_SERVICE_URL` if it is not on `http://localhost:8090`). `GET /admin/deliveries/export` returns finished deliveries as CSV for retraining it.

Health check: `GET /q/health`. Flyway migration lives at `src/main/resources/db/migration/V1__init_schema.sql`. This is the schema of record; don't hand-edit tables outside a new migration.

## Testing

```bash
./mvnw test      # unit tests
./mvnw verify     # tests + JaCoCo coverage gate (90% line coverage on business logic)
```

Tests run against a **separate `logisights_test` database**, never the `logisights` dev database. `docker/init-test-db.sql` provisions it automatically on a fresh `docker compose up -d` (existing local volumes need `CREATE DATABASE logisights_test OWNER logisights;` run once manually). Each `@QuarkusTest` run empties that database and rebuilds it with the same Flyway migrations production uses, so a mismatch between the entities and the real schema fails the build. CI spins up its own throwaway Postgres service with that database name, so this isolation holds in both places. `UserRepositoryTest` asserts `current_database() = 'logisights_test'` as a regression guard on this wiring.

Coverage excludes entities, DTOs, REST resources, and generated REST client interfaces; the gate targets the service layer where the business rules live.

## CI

GitHub Actions (`.github/workflows/ci.yml`) runs `mvn verify` on every push and pull request against `main`, enforcing the coverage gate and uploading the JaCoCo report as a build artifact.

## Packaging

```bash
./mvnw package                                      # target/quarkus-app/quarkus-run.jar
./mvnw package -Dnative                              # native executable (requires GraalVM)
./mvnw package -Dnative -Dquarkus.native.container-build=true   # native build via container
```
