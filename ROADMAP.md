# Learning Roadmap: Moji termini API

A step-by-step plan for building the API described in [`SPEC.md`](SPEC.md) while learning Spring Boot and backend
development from scratch. Each module introduces 2–3 new concepts and ends with something that runs and can be
committed.

Study notes for each module (theory, task, questions and answers) are in [`learning/`](learning).

> **Note:** this project uses **Spring Boot 4**. Most tutorials online are still for Boot 3. The differences are small
> (some starter names, Jackson 3), but if something from a tutorial doesn't work, check the version first.

---

## Phase 0: Spring fundamentals

### - [x] M1. How Spring works + first endpoint
- **Learn:** what `@SpringBootApplication` does, the IoC container, beans, dependency injection (like Hilt/Koin, except
  here everything is DI), Gradle starters, `application.properties`.
- **Build:** add the web starter and create a `GET /hello` endpoint that returns JSON. Run it and test it with `curl` or
  the IntelliJ HTTP Client.

### - [x] M2. REST controllers and DTOs
- **Learn:** `@RestController`, `@GetMapping`, `@PathVariable`, `@RequestParam`, `ResponseEntity`, status codes, how
  Jackson turns Kotlin classes into JSON.
- **Build:** `GET /api/v1/doctors` and `GET /api/v1/doctors/{id}` with a **hardcoded** list of doctors, in the exact JSON
  shape from the spec.

### - [x] M3. Layers and package-by-feature
- **Learn:** controller → service → repository, constructor injection, `@Service`, why controllers contain no logic.
- **Build:** a `doctor/` package with a controller, a service and an in-memory "repository". An unknown doctor throws an
  exception (a crude 500 for now, fixed in M11).

## Phase 1: Database

### - [x] M4. PostgreSQL in Docker + configuration
- **Learn:** `docker compose` (database only for now), datasource properties, environment variables (`DB_URL`, …),
  profiles (`dev`).
- **Build:** start Postgres and connect the application to it.

### - [x] M5. Flyway migrations
- **Learn:** why Flyway owns the schema and Hibernate doesn't, versioned migrations, `ddl-auto=validate`.
- **Build:** `V1__init.sql` with the `clinic`, `doctor` and `slot` tables from the spec. The remaining tables come later
  as new migrations (V2, V3, …), just like in a real project.

### - [x] M6. JPA entities and Spring Data repositories
- **Learn:** `@Entity`, `@ManyToOne`, lazy loading, `Instant` ↔ `TIMESTAMPTZ`, the `kotlin("plugin.jpa")` plugin, why
  entities must **not** be `data class`es, derived query methods (`findByActiveTrueOrderByNameAsc`).
- **Build:** replace the in-memory repository with the real database. Add a simple dev seeder (`@Profile("dev")`) for
  test data.

### - [x] M7. Transactions, mapping and N+1
- **Learn:** `@Transactional(readOnly = true)`, why entities never leave the service layer, entity → DTO mapping, the
  N+1 problem and `JOIN FETCH`, SQL logging in the `dev` profile.
- **Build:** doctors are returned through a DTO mapper. Use the SQL log to check how many queries each request runs.

### - [x] M8. Time and free slots (R-11)
- **Learn:** the `Clock` bean, `Instant` vs `ZonedDateTime`, the clinic's time zone, `@Query` (JPQL or native SQL).
- **Build:** a free-slot query with `from`/`to` parameters, `GET /doctors/{id}/slots`, `startsAt` with the clinic's
  offset.

## Phase 2: Patient and reading appointments

### - [x] M9. Patient, `/me` and first unit tests
- **Learn:** value objects (`Oib`), JUnit 5 + AssertJ **without Spring**, masking personal data in `toString()`.
- **Build:** the `patient` table (OIB unencrypted for now), `GET /me`, and `Oib` with checksum validation and tests. The
  patient is temporarily hardcoded behind `CurrentPatient`; security replaces it in M17.

### - [x] M10. Appointment list and details (R-07, R-08)
- **Learn:** rule classes that take a `Clock`, pagination (`Pageable`/`Page`), enums as lowercase JSON, queries scoped
  to the patient (`findByIdAndPatientId`).
- **Build:** the `appointment` table, `GET /me/appointments?scope=...`, `GET /me/appointments/{id}`, plus unit tests for
  the upcoming/past split and sorting.

## Phase 3: Errors, validation, writes

### - [x] M11. Error handling (ProblemDetail)
- **Learn:** `@RestControllerAdvice`, `ProblemDetail` (RFC 9457), a hierarchy of your own exceptions with error codes.
- **Build:** `DOCTOR_NOT_FOUND`, `APPOINTMENT_NOT_FOUND`, and `INTERNAL_ERROR` without a stack trace. Write a first
  `@WebMvcTest` that checks the error shape.

### - [x] M12. Validation
- **Learn:** Bean Validation (`@NotNull`, `@Size`, `@Positive`), `@Validated` for query params, a custom
  `@NoControlChars` annotation, `FAIL_ON_UNKNOWN_PROPERTIES`, malformed JSON → 400.
- **Build:** `VALIDATION_FAILED` with an `errors` list, plus validation of `page`, `size`, `scope`, `from` and `to`.

### - [x] M13. Booking an appointment (R-01 to R-04)
- **Learn:** `POST`, `201 Created` + `Location`, rule classes that return a specific problem, partial unique indexes,
  translating `DataIntegrityViolationException` into `SLOT_TAKEN` / `PATIENT_BUSY`.
- **Build:** `POST /me/appointments` (without idempotency for now), plus unit tests for the rules.

### - [ ] M14. Cancelling + optimistic locking (R-05, R-06)
- **Learn:** `@Version`, `OptimisticLockingFailureException`, modelling an action as an endpoint (`/cancel`) instead of
  `DELETE`.
- **Build:** the cancel endpoint, idempotent when the appointment is already cancelled.

### - [ ] M15. Scheduled job (R-10)
- **Learn:** `@Scheduled`, `@EnableScheduling`, `@ConfigurationProperties` for the interval.
- **Build:** a job that marks `BOOKED` appointments as `DONE` once their `startsAt` has passed.

## Phase 4: Serious testing

### - [ ] M16. Testcontainers and integration tests
- **Learn:** `@DataJpaTest` vs `@WebMvcTest` vs `@SpringBootTest`, Testcontainers PostgreSQL, a fixed `Clock` in tests,
  deterministic tests.
- **Build:**
  - Tests for the free-slot query and the unique indexes.
  - The full flow: book → cancel → the slot is free again.
  - A **concurrency test**: two threads book the same slot, and exactly one gets `201`.

## Phase 5: Security and privacy

### - [ ] M17. Spring Security with an API token
- **Learn:** `SecurityFilterChain`, how the filter chain works, a custom authentication filter, `SecurityContext`,
  stateless setup, why CSRF is disabled, `AuthenticationEntryPoint` for 401 responses as ProblemDetail.
- **Build:** the `api_token` table with SHA-256 hashes, a token from `DEMO_PATIENT_TOKEN`, the real `CurrentPatient`.
  Write a test proving patient A cannot see patient B's appointments (R-09).

### - [ ] M18. OIB encryption
- **Learn:** AES-256-GCM, JPA `AttributeConverter`, HMAC (and why plain SHA-256 is not enough here), keys from
  environment variables.
- **Build:** an encrypted `oib`, `GET /me/oib` with `Cache-Control: no-store` and an audit log line, and a seeder that
  encrypts the OIB.

### - [ ] M19. Profiles, secrets and the full dev seeder
- **Learn:** `dev` / `test` / `prod` profiles, failing fast when a secret is missing, `.env` and `.env.example`.
- **Build:** the full seeder from the spec: the patient, 5 doctors, appointments 101–109, and slots relative to today.

## Phase 6: Robustness

### - [ ] M20. Idempotency-Key
- **Learn:** why mobile clients retry, how to store a response and replay it.
- **Build:** the `idempotency_record` table, `IDEMPOTENCY_KEY_REUSED`, and a test for the retry.

### - [ ] M21. Cross-cutting concerns
- **Learn:** servlet filters, MDC in logs, Actuator, request size limits.
- **Build:**
  - `X-Request-Id` on every response, and `requestId` in errors.
  - 404 and 405 as ProblemDetail.
  - A 16 KB request body limit.
  - Actuator exposing only `health` and `info`.
  - A test that the logs contain no token, OIB or note.

## Phase 7: Delivery

### - [ ] M22. Docker image + compose for the whole app
`docker compose up` should be all it takes to run the API.

### - [ ] M23. OpenAPI / Swagger
Swagger UI in the `dev` profile only, with the bearer auth scheme and error codes documented.

### - [ ] M24. CI and documentation
GitHub Actions running the build and tests, `README.md` with a `curl` example for every endpoint, and `SOLUTION.md`.

### - [ ] Stretch goals (optional)
Rate limiting, ETag, metrics and the rest of [SPEC.md §14](SPEC.md#14-stretch-goals).

---

## How to work through this

- Start each module by naming it (e.g. *"let's start M1"*). Concepts get explained first, with Android comparisons where
  useful. **You write the code**, then it gets reviewed.
- Commit at the end of every module, e.g. `M6: JPA entities for doctor and slot`.
- Write unit tests along the way from M9 on. M16 is where testing gets serious.
