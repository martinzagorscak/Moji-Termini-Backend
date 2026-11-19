# Moji termini API

**Backend assignment: REST API for the "Moji termini" Android app**

---

## In short

| | |
|---|---|
| **Estimated time** | 8–12 hours for the mandatory part |
| **Mandatory** | Patient profile, appointments (list, details, book, cancel), doctors with free slots, security, validation, tests |
| **Stack** | Java 21+ (or Kotlin), Spring Boot (latest stable), PostgreSQL, Flyway |
| **Deliverables** | Git repository with a readable commit history, `README.md` (how to run), `SOLUTION.md` (decisions and trade-offs) |

## About the product

**Moji termini** ("My appointments") is a small Android app where a patient sees their doctor appointments and books
new ones. The app currently has no real backend: it reads JSON files bundled with the app and fakes server latency and
failures. Your job is to build the backend it will talk to.

The app already defines the domain. This document describes what the app needs from the server, the data it expects
and the rules it enforces locally. The server must enforce the same rules, because **the server is the final judge**:
the app's data can be stale, and other clients may exist later.

There is **no login** in this version. The app is used by one pre-provisioned patient, identified by an API token
(see [Security](#7-security-and-privacy)). The API must still be designed so that adding real login later does not
change any endpoint.

## What we look at

- **Code quality and architecture:** readable code, clear layers, decisions you can explain.
- **Correctness under concurrency:** two patients must never get the same slot.
- **Security and privacy:** the API handles health data and a national ID number (OIB). Treat it that way.
- **Validation and error handling:** every bad input gets a precise, consistent error, never a stack trace.
- **Testing:** the risky logic has automated tests, including against a real database.
- **Thinking ahead:** what you prepared for login, multiple clinics and more users, and what you deliberately left out.

---

## 1. Tech stack

| Area | Required | Notes |
|---|---|---|
| Language | Java 21+ (25 LTS recommended) or Kotlin | Use records for DTOs if Java. |
| Framework | Spring Boot (latest stable): Web MVC, Data JPA, Security, Validation, Actuator | |
| Database | PostgreSQL 16+ | H2 is **not** acceptable for tests; use Testcontainers. |
| Migrations | Flyway | `ddl-auto` must be `validate`, never `update`/`create`. |
| API docs | springdoc-openapi | Swagger UI available in the `dev` profile only. |
| Tests | JUnit 5, AssertJ, Spring Boot Test, Testcontainers, MockMvc (or RestAssured) | |
| Local run | Docker Compose (Postgres + app) | `docker compose up` must be enough to try the API. |
| Build/CI | Gradle or Maven, GitHub Actions running build + tests | |

Optional, if you can justify them: MapStruct, Bucket4j (rate limiting), Spotless/Checkstyle.
Avoid Lombok on JPA entities (`@Data` on entities breaks `equals`/`hashCode` and `toString` leaks PII).

## 2. Architecture

Package by feature, with thin controllers and the business rules in plain, unit-testable classes:

```
com.example.mojitermini
├── appointment/   AppointmentController, AppointmentService, AppointmentRules, entity, repository, dto, mapper
├── doctor/        DoctorController, DoctorService, entity, repository, dto, mapper
├── patient/       PatientController, PatientService, Oib (value object), entity, repository, dto
├── security/      SecurityConfig, ApiTokenAuthenticationFilter, CurrentPatient, token hashing
├── common/        error handling (ProblemDetail), time (Clock), pagination, request-id filter, PII masking
└── config/        Jackson, scheduling, OpenAPI, dev data seeder
```

Rules:

- Controllers only map HTTP to service calls. No business logic, no repositories in controllers.
- **Entities never leave the service layer.** Controllers return response DTOs.
- Business rules (can this be booked, can this be cancelled, is this upcoming) live in rule classes that take a
  `java.time.Clock`, so they are tested without Spring and without a database.
- Transactions are on service methods (`@Transactional`), read-only where possible.
- Inject a `Clock` bean everywhere "now" is needed. No `LocalDateTime.now()` / `Instant.now()` without a clock.

## 3. Domain model

All clinics are in Croatia today, but the time zone lives on the clinic so another zone needs no schema change.

### Clinic

| Field | Type | Notes |
|---|---|---|
| `id` | long | |
| `name` | string, 1–120 | "Poliklinika Centar" |
| `address` | string, 1–200 | "Ilica 12, Zagreb" |
| `zoneId` | string | IANA zone, default `Europe/Zagreb` |

### Doctor

| Field | Type | Notes |
|---|---|---|
| `id` | long | |
| `name` | string, 1–120 | Display name including title, "dr. Marko Babić" |
| `specialty` | string, 1–80 | "Kardiologija" (Croatian, shown as-is by the app) |
| `phone` | string, 1–30 | Clinic phone for this doctor, "01 4567 890" |
| `defaultRoom` | string?, ≤ 60 | "Ordinacija 3" |
| `clinic` | Clinic | many doctors → one clinic |
| `active` | boolean | Inactive doctors are not listed and cannot be booked |

### Slot

A time a doctor offers for booking. Slots are created by the clinic (in this task: by the seeder).

| Field | Type | Notes |
|---|---|---|
| `id` | long | |
| `doctor` | Doctor | |
| `startsAt` | instant (`timestamptz`) | Unique per doctor |
| `room` | string?, ≤ 60 | Overrides `doctor.defaultRoom` when set |

A slot is **free** when it starts in the future and has no appointment in status `BOOKED` or `DONE`.
There is no "free/taken" flag on the slot: the appointment table is the single source of truth (see
[R-07](#4-business-rules)).

### Patient

| Field | Type | Notes |
|---|---|---|
| `id` | long | Never exposed in URLs (the patient is always "me") |
| `name` | string, 1–120 | "Ivana Horvat" |
| `oib` | `Oib` value object | 11 digits, valid ISO 7064 MOD 11,10 check digit. **Encrypted at rest.** |

### Appointment

| Field | Type | Notes |
|---|---|---|
| `id` | long | |
| `patient` | Patient | |
| `slot` | Slot | |
| `doctor` | Doctor | Copied from the slot, for querying |
| `startsAt` | instant | Copied from the slot; immutable. Needed for the "patient busy" constraint. |
| `status` | enum `BOOKED`, `CANCELLED`, `DONE` | |
| `note` | string?, ≤ 500 | The patient's note for the visit ("Donijeti nalaze EKG-a") |
| `createdAt` | instant | |
| `cancelledAt` | instant? | Set when cancelled |
| `version` | long | Optimistic locking (`@Version`) |

### Appointment status lifecycle

```
            book                 cancel (only before startsAt)
  (none) ─────────▶ BOOKED ─────────────────────────────▶ CANCELLED   (final)
                       │
                       │ scheduled job, once startsAt has passed
                       ▼
                     DONE   (final)
```

## 4. Business rules

These mirror the rules the Android app already enforces (`BookingRules`, `AppointmentRules`). The server enforces all
of them on every write. IDs are referenced from tests and error codes.

| ID | Rule |
|---|---|
| **R-01** | A slot can be booked only if it exists and belongs to an active doctor. Otherwise `SLOT_NOT_OFFERED` / `DOCTOR_UNAVAILABLE`. |
| **R-02** | A slot can be booked only if `startsAt > now`. Otherwise `SLOT_IN_PAST`. |
| **R-03** | A slot can be booked only if no other `BOOKED`/`DONE` appointment uses it. Otherwise `SLOT_TAKEN`. Must hold under concurrent requests. |
| **R-04** | A patient cannot have two `BOOKED` appointments starting at the same instant (no durations exist yet, so only equal start times count as a clash). Otherwise `PATIENT_BUSY`. A cancelled appointment frees its time again. |
| **R-05** | Only a `BOOKED` appointment with `startsAt > now` can be cancelled. `CANCELLED` and `DONE` are final. Otherwise `APPOINTMENT_NOT_CANCELLABLE`. |
| **R-06** | Cancelling frees the slot: it is offered again to everyone. |
| **R-07** | **Upcoming** = `startsAt > now` and status is not `DONE`. A cancelled future appointment stays upcoming so the patient sees it was cancelled. Everything else is **past**. Every appointment is in exactly one group. An appointment starting exactly now is past. |
| **R-08** | Upcoming is sorted by `startsAt` ascending, past by `startsAt` descending; ties broken by `id` in the same direction, so order is stable between requests. |
| **R-09** | A patient can only see and change their own appointments. Another patient's appointment behaves as if it does not exist (`404`, not `403`), so ids cannot be probed. |
| **R-10** | A scheduled job marks `BOOKED` appointments whose `startsAt` has passed as `DONE` (runs every 5 minutes, interval configurable). |
| **R-11** | Doctors list only free slots (see [Slot](#slot)) inside a time window: default from now to now + 60 days, maximum window 90 days. |

## 5. Database

PostgreSQL schema, created by Flyway (`V1__init.sql`). Use this as the starting point; naming and extra indexes are
up to you.

```sql
CREATE TABLE clinic (
    id         BIGSERIAL PRIMARY KEY,
    name       VARCHAR(120) NOT NULL,
    address    VARCHAR(200) NOT NULL,
    zone_id    VARCHAR(64)  NOT NULL DEFAULT 'Europe/Zagreb'
);

CREATE TABLE doctor (
    id           BIGSERIAL PRIMARY KEY,
    clinic_id    BIGINT       NOT NULL REFERENCES clinic (id),
    name         VARCHAR(120) NOT NULL,
    specialty    VARCHAR(80)  NOT NULL,
    phone        VARCHAR(30)  NOT NULL,
    default_room VARCHAR(60),
    active       BOOLEAN      NOT NULL DEFAULT TRUE
);

CREATE TABLE slot (
    id         BIGSERIAL PRIMARY KEY,
    doctor_id  BIGINT      NOT NULL REFERENCES doctor (id),
    starts_at  TIMESTAMPTZ NOT NULL,
    room       VARCHAR(60),
    CONSTRAINT uq_slot_doctor_time UNIQUE (doctor_id, starts_at)
);

CREATE TABLE patient (
    id            BIGSERIAL PRIMARY KEY,
    name          VARCHAR(120) NOT NULL,
    oib_encrypted VARCHAR(255) NOT NULL,           -- AES-GCM ciphertext, Base64 (IV included)
    oib_hash      CHAR(64)     NOT NULL UNIQUE     -- HMAC-SHA256 for lookups/uniqueness, separate key
);

CREATE TABLE appointment (
    id           BIGSERIAL PRIMARY KEY,
    patient_id   BIGINT      NOT NULL REFERENCES patient (id),
    slot_id      BIGINT      NOT NULL REFERENCES slot (id),
    doctor_id    BIGINT      NOT NULL REFERENCES doctor (id),
    starts_at    TIMESTAMPTZ NOT NULL,
    status       VARCHAR(16) NOT NULL CHECK (status IN ('BOOKED', 'CANCELLED', 'DONE')),
    note         VARCHAR(500),
    created_at   TIMESTAMPTZ NOT NULL,
    cancelled_at TIMESTAMPTZ,
    version      BIGINT      NOT NULL DEFAULT 0
);

-- R-03: one active appointment per slot, enforced by the database, not by a check-then-insert in Java.
CREATE UNIQUE INDEX uq_appointment_active_slot
    ON appointment (slot_id) WHERE status <> 'CANCELLED';

-- R-04: a patient cannot be booked twice at the same instant.
CREATE UNIQUE INDEX uq_appointment_patient_booked_time
    ON appointment (patient_id, starts_at) WHERE status = 'BOOKED';

CREATE INDEX ix_appointment_patient_starts ON appointment (patient_id, starts_at);
CREATE INDEX ix_slot_doctor_starts         ON slot (doctor_id, starts_at);

CREATE TABLE api_token (
    id          BIGSERIAL PRIMARY KEY,
    patient_id  BIGINT      NOT NULL REFERENCES patient (id),
    token_hash  CHAR(64)    NOT NULL UNIQUE,       -- SHA-256 of the token; the token itself is never stored
    created_at  TIMESTAMPTZ NOT NULL,
    expires_at  TIMESTAMPTZ,
    revoked_at  TIMESTAMPTZ
);
```

Why the partial unique indexes: a "check the slot is free, then insert" in Java has a race window between the check and
the insert. The service still checks first (to return a precise error code in the common case), but the index is what
guarantees correctness. A `DataIntegrityViolationException` from one of these indexes is translated to `SLOT_TAKEN` or
`PATIENT_BUSY` by constraint name.

## 6. REST API

### Conventions

- Base path: **`/api/v1`**. JSON only (`application/json; charset=UTF-8`), camelCase field names.
- Every endpoint except `/actuator/health` requires `Authorization: Bearer <token>`.
- **Date-times** are ISO 8601 with offset, in the clinic's zone: `"2026-11-24T08:00:00+01:00"`. Dates in query
  parameters are ISO dates: `2026-11-24`.
- **Enums** are lowercase strings in JSON: `"booked"`, `"cancelled"`, `"done"` (the app already parses these).
- Nullable fields are always present with `null`, never omitted.
- Unknown JSON properties in requests are rejected with `400` (`FAIL_ON_UNKNOWN_PROPERTIES = true`).
- Errors use **RFC 9457 Problem Details** (Spring's `ProblemDetail`), see [Errors](#errors).
- Every response carries `X-Request-Id` (taken from the request if present and valid, otherwise generated).
- Responses with personal data send `Cache-Control: no-store`.

### Endpoint overview

| Method | Path | Purpose |
|---|---|---|
| `GET` | `/api/v1/me` | Current patient profile (OIB masked) |
| `GET` | `/api/v1/me/oib` | Current patient's full OIB (explicit, audited access) |
| `GET` | `/api/v1/me/appointments` | Patient's appointments, filterable by scope, paginated |
| `GET` | `/api/v1/me/appointments/{id}` | One appointment (details screen) |
| `POST` | `/api/v1/me/appointments` | Book a free slot |
| `POST` | `/api/v1/me/appointments/{id}/cancel` | Cancel a booked appointment |
| `GET` | `/api/v1/doctors` | Active doctors with their free slots |
| `GET` | `/api/v1/doctors/{id}` | One doctor with free slots |
| `GET` | `/api/v1/doctors/{id}/slots` | Free slots of one doctor in a time window |
| `GET` | `/actuator/health` | Liveness/readiness, no auth, no details |

The patient is always resolved from the token. **No endpoint takes a patient id.** When real login arrives, only the
way the token is issued changes; every URL stays the same.

---

### `GET /api/v1/me`

`200 OK`

```json
{
  "name": "Ivana Horvat",
  "oibMasked": "*********03"
}
```

### `GET /api/v1/me/oib`

Returns the full OIB. It is a separate endpoint on purpose: most screens do not need it (data minimisation), and a
dedicated call can be audited, rate-limited and never cached. Each call writes an audit log entry **without the
value**: `event=OIB_REVEALED patientId=… requestId=…`.

`200 OK`, `Cache-Control: no-store`

```json
{ "oib": "12345678903" }
```

### `GET /api/v1/me/appointments`

| Query param | Type | Default | Validation |
|---|---|---|---|
| `scope` | `upcoming` \| `past` \| `all` | `all` | Rules R-07 (grouping) and R-08 (sorting). `all` is sorted like `upcoming`. |
| `page` | int | `0` | `>= 0` |
| `size` | int | `50` | `1..100` |

`200 OK`

```json
{
  "items": [
    {
      "id": 105,
      "status": "booked",
      "startsAt": "2026-11-18T16:45:00+01:00",
      "doctorId": 4,
      "doctorName": "dr. Petra Jurić",
      "specialty": "Oftalmologija",
      "clinic": "Poliklinika Split",
      "address": "Poljička cesta 35, Split",
      "phone": "021 456 789",
      "room": "Ordinacija 2",
      "note": "Ne voziti nakon pregleda (kapi za širenje zjenica)",
      "cancellable": false,
      "createdAt": "2026-10-01T09:12:44+02:00",
      "cancelledAt": null
    }
  ],
  "page": 0,
  "size": 50,
  "totalItems": 9,
  "totalPages": 1
}
```

`cancellable` is computed by the server with R-05 at response time. The app may keep its own check for instant UI
feedback, but the server's answer on cancel is what counts.

### `GET /api/v1/me/appointments/{id}`

`200 OK` with one appointment object (same shape as an item above).
`404 APPOINTMENT_NOT_FOUND` if it does not exist **or belongs to another patient** (R-09).

### `POST /api/v1/me/appointments`

Headers: `Idempotency-Key: <UUID>` (required, see below).

```json
{
  "slotId": 5001,
  "note": "Donijeti nalaze EKG-a"
}
```

| Field | Validation |
|---|---|
| `slotId` | required, positive |
| `note` | optional; trimmed; blank becomes `null`; max 500 characters after trimming; no control characters except line breaks |

Responses:

| Status | Code | When |
|---|---|---|
| `201 Created` | | Body: the created appointment. `Location: /api/v1/me/appointments/{id}` |
| `400` | `VALIDATION_FAILED` | Body or header invalid |
| `409` | `SLOT_TAKEN` | R-03, including when two requests race for the same slot |
| `409` | `PATIENT_BUSY` | R-04 |
| `409` | `IDEMPOTENCY_KEY_REUSED` | Same key sent with a different body |
| `422` | `SLOT_NOT_OFFERED` | Unknown `slotId` (R-01). `422`, not `404`: the URL exists, the referenced slot does not. |
| `422` | `DOCTOR_UNAVAILABLE` | Slot belongs to an inactive doctor (R-01) |
| `422` | `SLOT_IN_PAST` | R-02 |

**Idempotency.** The mobile app may time out and retry a booking that actually succeeded. The server stores
`(patientId, idempotencyKey) → response` for 24 hours. A retry with the same key and the same body returns the original
`201` response without booking again. Store this in a table (`idempotency_record`) with a unique constraint on
`(patient_id, idempotency_key)`.

### `POST /api/v1/me/appointments/{id}/cancel`

No body. Cancel is an action, not a delete: the appointment stays in the history as `cancelled`.

| Status | Code | When |
|---|---|---|
| `200 OK` | | Body: the appointment with `status: "cancelled"` |
| `200 OK` | | **Already cancelled** by this patient: returns the current state (idempotent, safe to retry) |
| `404` | `APPOINTMENT_NOT_FOUND` | Unknown or another patient's (R-09) |
| `409` | `APPOINTMENT_NOT_CANCELLABLE` | `DONE`, or `BOOKED` but already started (R-05) |

Use optimistic locking (`@Version`) so a cancel racing with the `DONE` job cannot produce an inconsistent state;
translate `OptimisticLockingFailureException` into a retry or `409`.

### `GET /api/v1/doctors`

| Query param | Type | Default | Validation |
|---|---|---|---|
| `specialty` | string | none | ≤ 80 chars, case-insensitive exact match |
| `from` | ISO date | today (clinic zone) | not before today |
| `to` | ISO date | `from` + 60 days | `>= from`, window ≤ 90 days (R-11) |

`200 OK`, sorted by `name`, then `id`. Doctors without free slots are still listed (the app shows "no free slots").

```json
[
  {
    "id": 1,
    "name": "dr. Marko Babić",
    "specialty": "Kardiologija",
    "clinic": "Poliklinika Centar",
    "address": "Ilica 12, Zagreb",
    "phone": "01 4567 890",
    "room": "Ordinacija 3",
    "freeSlots": [
      { "id": 5001, "startsAt": "2026-11-24T08:00:00+01:00", "room": "Ordinacija 3" },
      { "id": 5002, "startsAt": "2026-11-24T08:30:00+01:00", "room": "Ordinacija 3" }
    ]
  }
]
```

Free slots are not filtered per patient: the list is the same for everyone. The app already hides slots that clash
with the patient's own bookings (`BookingRules.availableSlots`); the server enforces R-04 on booking.

The list is small (tens of doctors), so it is not paginated. Write down in `SOLUTION.md` what you would change when
there are thousands.

### `GET /api/v1/doctors/{id}` and `GET /api/v1/doctors/{id}/slots`

Same doctor shape / the `freeSlots` array alone, same `from`/`to` parameters.
`404 DOCTOR_NOT_FOUND` for an unknown or inactive doctor.

### Errors

Every error is a Problem Details body with two extensions: a stable machine-readable `code` (the app maps codes to
Croatian messages; never show `detail` to the user) and the `requestId`.

```json
{
  "type": "https://moji-termini.example/problems/slot-taken",
  "title": "Slot already taken",
  "status": 409,
  "detail": "The selected slot is no longer available.",
  "instance": "/api/v1/me/appointments",
  "code": "SLOT_TAKEN",
  "requestId": "5b0d3c1e-6a2f-4f4e-9a57-2f4c0d1b7e11"
}
```

Validation errors add a list of field errors:

```json
{
  "type": "https://moji-termini.example/problems/validation-failed",
  "title": "Validation failed",
  "status": 400,
  "code": "VALIDATION_FAILED",
  "requestId": "…",
  "errors": [
    { "field": "note", "message": "must be at most 500 characters" }
  ]
}
```

| Code | HTTP | Meaning |
|---|---|---|
| `VALIDATION_FAILED` | 400 | Bad body, query param, header, malformed JSON, unknown property |
| `UNAUTHORIZED` | 401 | Missing, unknown, expired or revoked token. Sends `WWW-Authenticate: Bearer`. |
| `APPOINTMENT_NOT_FOUND` | 404 | |
| `DOCTOR_NOT_FOUND` | 404 | |
| `METHOD_NOT_ALLOWED` | 405 | |
| `SLOT_TAKEN` | 409 | R-03 |
| `PATIENT_BUSY` | 409 | R-04 |
| `APPOINTMENT_NOT_CANCELLABLE` | 409 | R-05 |
| `IDEMPOTENCY_KEY_REUSED` | 409 | |
| `SLOT_NOT_OFFERED` | 422 | R-01 |
| `DOCTOR_UNAVAILABLE` | 422 | R-01 |
| `SLOT_IN_PAST` | 422 | R-02 |
| `RATE_LIMITED` | 429 | Optional (stretch). Sends `Retry-After`. |
| `INTERNAL_ERROR` | 500 | Generic message only. No exception text, class names, SQL or stack trace. |

Unknown routes and security errors (401, 403) must use the same format, which means custom
`AuthenticationEntryPoint`/`AccessDeniedHandler`, not Spring's default error page.

## 7. Security and privacy

The API processes health data (who sees which specialist, notes about the visit) and the OIB (Croatian personal ID).
Under GDPR both are personal data, and health data is a special category. "No login" does not mean "no security".

### Authentication (no login yet)

- Each patient has one or more **opaque API tokens** (random, ≥ 256 bits, Base64url). The app sends
  `Authorization: Bearer <token>`.
- Only the **SHA-256 hash** of a token is stored (`api_token.token_hash`). A database leak does not leak usable tokens.
  Compare hashes, not raw strings.
- In the `dev` profile the seeder creates the demo patient's token from the environment variable `DEMO_PATIENT_TOKEN`.
  The token is **never hardcoded, never committed, never logged**. Add a `.env.example` with a placeholder.
- Implement it with Spring Security: a stateless `SecurityFilterChain` with a filter that resolves the token to an
  `Authentication` whose principal is a small `CurrentPatient(id)` record. Services receive the patient id from the
  principal, never from the request.
- `SessionCreationPolicy.STATELESS`, no HTTP session, no form login, no HTTP Basic.
- CSRF protection disabled, and **explain why in `SOLUTION.md`** (stateless API, credentials in a header the browser
  does not attach automatically).
- CORS not enabled: the only client is a native app.

Later, a real login (e.g. OAuth2/OIDC with JWT access tokens via `spring-boot-starter-oauth2-resource-server`) replaces
the token filter. Because every endpoint is under `/me` and reads the patient from the principal, no controller changes.

### Authorization

- Every appointment query is scoped by the current patient's id in the repository method itself
  (`findByIdAndPatientId`), not filtered afterwards in Java.
- Another patient's resource answers `404` (R-09).
- Write a test that proves patient A cannot read or cancel patient B's appointment.

### OIB handling

| Concern | Requirement |
|---|---|
| Format | Validate with an `Oib` value object: exactly 11 digits and a valid ISO 7064 MOD 11,10 check digit. Unit-test it (`12345678903` is valid, `12345678901` is not). |
| At rest | Encrypted with **AES-256-GCM** through a JPA `AttributeConverter`; random 96-bit IV per value, stored with the ciphertext. Key from the environment (`OIB_ENCRYPTION_KEY`, Base64, 32 bytes), never in the repo. |
| Lookup | Encryption with a random IV is not searchable, so store `oib_hash` = HMAC-SHA256(OIB, `OIB_HMAC_KEY`) for uniqueness and future lookups (e.g. registration). A plain SHA-256 of an 11-digit number can be brute-forced; a keyed HMAC cannot. |
| In responses | Masked by default (`*********03`, last 2 digits). Full value only from `GET /me/oib`, with `no-store` and an audit log entry without the value. |
| In logs | Never. `Oib.toString()` returns the masked value. Entity `toString()` excludes personal fields. |

### Other requirements

- **Logging:** never log request or response bodies, tokens, OIB, names, phone numbers or notes. Log ids, codes and the
  request id (via MDC). Hibernate bind-parameter logging is off outside `dev`.
- **Error responses** never contain stack traces, exception messages, SQL or class names
  (`server.error.include-stacktrace=never`, `include-message=never`).
- **Secrets** (DB password, encryption keys, demo token) come only from environment variables. The app fails to start
  in `prod` if a required secret is missing.
- **Transport:** HTTPS is terminated at a reverse proxy in production. Document it; enable
  `server.forward-headers-strategy` and HSTS. Plain HTTP is acceptable only locally.
- **Actuator:** expose only `health` (without details) and `info`. Everything else disabled.
- **Request limits:** max request body 16 KB; reject anything larger with `413`.
- **Dependencies:** no known critical vulnerabilities (e.g. run OWASP Dependency-Check or GitHub Dependabot).

## 8. Validation

Validate at the edge (Bean Validation on DTOs), enforce invariants in the domain, guarantee them in the database. All
three layers exist on purpose; none replaces the others.

| Where | What |
|---|---|
| Request DTOs | `@NotNull`, `@Positive`, `@Size`, custom `@NoControlChars`; `@Validated` on controllers for query params (`page`, `size`, `from`, `to`, `scope`). |
| Normalisation | `note` trimmed, blank → `null`, before validation of length. |
| Domain rules | R-01 … R-05 in rule classes, returning a specific problem, never a boolean that loses the reason. |
| Database | `NOT NULL`, `CHECK`, foreign keys, the two partial unique indexes. |
| Parsing | Malformed JSON, wrong types, unknown enum values (`scope=soon`) and unknown properties → `400 VALIDATION_FAILED`, never `500`. |

## 9. Time handling

- Store every instant as `TIMESTAMPTZ` and map it to `Instant` in Java. No `LocalDateTime` in entities.
- Convert to the clinic's zone only when building responses (`startsAt` with the clinic's offset) and when resolving
  `from`/`to` dates (start of day in the clinic zone).
- A `Clock` bean (`Clock.systemUTC()` in production, a fixed clock in tests) is the only source of "now".
- Test at least one daylight saving transition (e.g. a slot on 2026-10-25 or 2027-03-28 in `Europe/Zagreb` must get the
  correct offset).

## 10. Seed data (`dev` profile)

Seed the same data the app ships with, so the app looks the same once it switches to the API. The source files are in
the Android project under `app/src/main/assets/`:

- `patient.json`: one patient, **Ivana Horvat**, OIB `12345678903` (a fake but checksum-valid OIB).
- `doctors.json`: 5 doctors at 4 clinics (Poliklinika Centar, Poliklinika Trešnjevka, Poliklinika Split,
  Poliklinika Osijek).
- `appointments.json`: appointments `101`–`109` with statuses `booked`, `cancelled`, `done`, notes and rooms.

Use a Java seeder (`@Profile("dev")`, runs once when the patient table is empty), not a Flyway SQL file, because the OIB
must be encrypted with the runtime key. Fixed slot dates go stale quickly, so generate **free slots relative to today**:
for each doctor, a few slots on working days in the next 30 days, 08:00–16:00, every 30 minutes, some days empty. The
historic appointments keep their original dates; each of them gets its own slot.

## 11. Testing

| Level | Must cover |
|---|---|
| Unit (no Spring) | Booking rules R-01–R-04, cancel rule R-05, upcoming/past split and sorting R-07/R-08 (including "starts exactly now" and "cancelled in the future"), `Oib` checksum and masking, note normalisation, the AES-GCM converter round-trip. All with a fixed `Clock`. |
| Web slice (`@WebMvcTest`) | Validation errors per field, Problem Details shape, `401` without/with a wrong token, unknown properties rejected, `scope` enum parsing. |
| Repository (`@DataJpaTest` + Testcontainers PostgreSQL) | Free-slot query, the partial unique indexes reject a second active appointment for a slot and for the patient's time. |
| Integration (`@SpringBootTest` + Testcontainers) | Full booking and cancelling flow; cancel frees the slot; patient A cannot read or cancel patient B's appointment; idempotent booking retry returns the same appointment. |
| Concurrency | Two threads book the same slot at the same time: exactly one `201`, the other `409 SLOT_TAKEN`, and exactly one row in the database. |
| Privacy | With `OutputCaptureExtension`, run a booking and a `/me/oib` call and assert the logs contain neither the token nor the OIB nor the note. |

Tests must be deterministic: no sleeps, no dependency on the real current date, no test order dependencies.

## 12. Configuration and running

- Profiles: `dev` (seed data, Swagger UI, readable logs), `test`, `prod` (JSON logs, no Swagger, strict secrets).
- Environment variables: `DB_URL`, `DB_USERNAME`, `DB_PASSWORD`, `OIB_ENCRYPTION_KEY`, `OIB_HMAC_KEY`,
  `DEMO_PATIENT_TOKEN` (dev only).
- `docker compose up` starts PostgreSQL and the app with the `dev` profile, reading secrets from a local `.env`
  (git-ignored).
- The README shows a `curl` example for every endpoint.
- The OpenAPI document (`/v3/api-docs`) documents the bearer auth scheme, every error code and example bodies.

## 13. Out of scope

Do not build these, but say in `SOLUTION.md` how the design allows them later:

- Login, registration, password reset (prepared by the `/me` design and the token filter).
- Doctor or admin side: creating slots, marking no-shows, editing doctors.
- Notifications (reminders before a visit, push on cancellation by the clinic).
- Appointment durations and real overlap detection (today only equal start times clash, like in the app).
- Multiple languages for specialty names.

## 14. Stretch goals

Pick any, if time allows:

- Rate limiting per token (Bucket4j), stricter on `POST` and on `/me/oib`.
- Server-side search `q` on appointments (doctor, specialty, clinic), case- and diacritic-insensitive
  (PostgreSQL `unaccent`), same behaviour as the app's local search.
- `ETag` / `If-None-Match` on `GET /doctors`.
- A configurable cancellation cutoff (e.g. not later than 24 h before the visit), default 0 to match the app.
- Token expiry and a `POST /api/v1/me/tokens/revoke` endpoint.
- Structured audit table instead of an audit log line.
- Metrics (Micrometer): bookings, cancellations, `SLOT_TAKEN` conflicts.

## 15. Acceptance checklist

- [ ] `docker compose up` gives a working API with seed data; the README explains how.
- [ ] All endpoints in [section 6](#6-rest-api) behave as specified, including every listed error code.
- [ ] No request without a valid token gets anything except `401` (actuator health excepted).
- [ ] No endpoint accepts a patient id; patient A cannot see or change patient B's data.
- [ ] OIB is encrypted in the database, masked in `/me`, absent from all logs.
- [ ] Double booking is impossible, proven by a concurrency test against PostgreSQL.
- [ ] Booking retries with the same `Idempotency-Key` do not create duplicates.
- [ ] Flyway owns the schema; Hibernate only validates it.
- [ ] CI runs the build and all tests on every push.
- [ ] `SOLUTION.md` explains the decisions, trade-offs, what was left out and what comes next.

## Appendix A: Mapping to the Android app

What changes in the app when it switches from the bundled JSON to this API. Only the `data` layer is affected; domain
models and rules stay the same.

| App today | API | Change in the app |
|---|---|---|
| `assets/patient.json` → `PatientDto(name, oib)` | `GET /me` + `GET /me/oib` | Profile screen calls `/me/oib`; the list header can use `oibMasked`. |
| `assets/appointments.json` `{ "appointments": [...] }` | `GET /me/appointments` `{ "items": [...], ...page }` | Wrapper renamed; page through or request `size=100`. |
| `AppointmentDto.date` `"2026-11-04 09:30"` (clinic wall clock) | `startsAt` `"2026-11-04T09:30:00+01:00"` | Parse as `Instant`, convert with `ClinicTimeZone` to the domain's `LocalDateTime`. |
| `AppointmentDto.status` `"booked"` etc. | Same values | None. |
| Flat `doctorName`, `specialty`, `clinic`, `address`, `phone`, `room`, `note` | Same names | None; new fields `doctorId`, `cancellable`, `createdAt`, `cancelledAt` are optional for the app. |
| `assets/doctors.json` with `freeSlots: ["2026-11-10 08:00"]` | `GET /doctors` with `freeSlots: [{ id, startsAt, room }]` | Domain `Doctor.freeSlots` keeps times; the data layer must remember each slot's `id` for booking. |
| `BookAppointmentRequestDto(doctorId, slot, note)` | `POST /me/appointments { slotId, note }` + `Idempotency-Key` | Send the slot id; generate one UUID per booking attempt and reuse it on retry. |
| `SlotConflictException` from the fake server | `409 SLOT_TAKEN` / `PATIENT_BUSY`, `422 SLOT_IN_PAST` / `SLOT_NOT_OFFERED` / `DOCTOR_UNAVAILABLE` | Map `code` to the existing `BookingProblem` values. |
| Cancel `cancelAppointment(id)` | `POST /me/appointments/{id}/cancel` | `409 APPOINTMENT_NOT_CANCELLABLE` maps to `AppointmentNotCancellableException`; `404` to `AppointmentNotFoundException`. |
| No auth | `Authorization: Bearer <token>` | Token from the QA/dev build config (never committed), later from login, kept in memory or encrypted storage, never in plain `SharedPreferences`. |
