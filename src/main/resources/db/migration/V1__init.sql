CREATE TABLE clinic
(
    id      BIGSERIAL PRIMARY KEY,
    name    VARCHAR(120) NOT NULL,
    address VARCHAR(200) NOT NULL,
    zone_id VARCHAR(64)  NOT NULL DEFAULT 'Europe/Zagreb'
);

CREATE TABLE doctor
(
    id           BIGSERIAL PRIMARY KEY,
    clinic_id    BIGINT       NOT NULL REFERENCES clinic (id),
    name         VARCHAR(120) NOT NULL,
    specialty    VARCHAR(80)  NOT NULL,
    phone        VARCHAR(30)  NOT NULL,
    default_room VARCHAR(60),
    active       BOOLEAN      NOT NULL DEFAULT TRUE
);

CREATE TABLE slot
(
    id        BIGSERIAL PRIMARY KEY,
    doctor_id BIGINT      NOT NULL REFERENCES doctor (id),
    starts_at TIMESTAMPTZ NOT NULL,
    room      VARCHAR(60),
    CONSTRAINT uq_slot_doctor_time UNIQUE (doctor_id, starts_at)
);

CREATE INDEX ix_slot_doctor_starts ON slot (doctor_id, starts_at);
