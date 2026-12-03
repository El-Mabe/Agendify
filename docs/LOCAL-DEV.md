# Local development

Run the backend against a local Postgres before pushing to Railway.

## 1. Start Postgres (Docker)

Requires Docker Desktop running.

```bash
docker compose up -d postgres        # Postgres 16 on localhost:5432, db/user/password: mediagenda
docker compose ps                    # wait until it shows "healthy"
```

Data persists in the `mediagenda_pgdata` volume. To start from an empty database:

```bash
docker compose down -v && docker compose up -d postgres
```

Tip: check the Postgres version of the Railway service (`select version();`) and use the same major
version in `docker-compose.yml`.

## 2. Run the app with the `local` profile

```bash
./mvnw spring-boot:run -Dspring-boot.run.profiles=local
```

On Windows PowerShell: `./mvnw spring-boot:run "-Dspring-boot.run.profiles=local"`.
The app needs JDK 21 (`JAVA_HOME`).

On start, Flyway creates every table (`V1` to `V7`). The `local` profile also:

- creates the panel user `admin` / `admin12345` (role ADMIN);
- uses a fixed JWT secret, so tokens survive restarts;
- turns WhatsApp reminders off (`REMINDER_ENABLED=true` to turn them on);
- leaves Google Sheets off unless `GOOGLE_SHEETS_ENABLED=true`.

## 3. Load sample data (optional)

`scripts/seed-local.sql` fills the tables with about 10 fake records each (panel users, appointments,
events, patients, lab orders, holidays). Dates are relative to the day you run it, and it can be run
again at any time: it first deletes what it created before.

```bash
docker exec -i mediagenda-postgres psql -U mediagenda -d mediagenda < scripts/seed-local.sql
```

Or open the file in DBeaver and run it as a script (Alt+X). Panel users created (password `panel12345`):
`doctor.a` (DOCTOR, office A), `doctor.b` (DOCTOR, office B), `reception` (RECEPTIONIST), `orders` (ORDER_MANAGER).

## 4. Try it

```bash
TOKEN=$(curl -s localhost:8080/api/v1/auth/login -H 'Content-Type: application/json' \
  -d '{"username":"admin","password":"admin12345"}' | sed 's/.*"token":"\([^"]*\)".*/\1/')

curl -s "localhost:8080/api/v1/auth/me" -H "Authorization: Bearer $TOKEN"
curl -s "localhost:8080/api/v1/panel/appointments?from=2026-12-07" -H "Authorization: Bearer $TOKEN"
```

The front (`ocnilentes-web`) can use it with its dev proxy `/api → http://localhost:8080`.

## Other panel users

There is no user admin screen yet. Create users with SQL (password hashed with BCrypt):

```sql
-- connect: docker exec -it mediagenda-postgres psql -U mediagenda -d mediagenda
INSERT INTO panel_users (id, username, password_hash, display_name, role, consultorio)
VALUES (gen_random_uuid()::text, 'doctora.a', '<bcrypt hash>', 'Doctora A', 'DOCTOR', 'A');
```

Generate the hash with any BCrypt tool (cost 10), e.g. `htpasswd -bnBC 10 "" 'password' | tr -d ':\n'`.
Roles: `ADMIN`, `DOCTOR` (needs `consultorio` A or B), `RECEPTIONIST`, `ORDER_MANAGER`.

## Testing closer to production: Railway dev environment

For a shared, production-like test (real Google Sheets test files, a test WhatsApp number), create a
second environment in Railway (Project → Environments → New, duplicating `production`). It gets its own
Postgres and variables. Point it to test spreadsheets and never to the production WhatsApp number.

## Production data

Do not copy the Railway production database to a laptop: it holds patient health data (Ley 1581 de 2012).
If you need realistic volume, generate fake data or anonymize names, document numbers and phones first.
