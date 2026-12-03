CREATE TABLE appointment
(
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

CREATE UNIQUE INDEX uq_appointment_active_slot ON appointment (slot_id) WHERE status <> 'CANCELLED';

CREATE UNIQUE INDEX uq_appointment_patient_booked_time ON appointment (patient_id, starts_at) WHERE status = 'BOOKED';

CREATE INDEX ix_appointment_patient_starts ON appointment (patient_id, starts_at);
