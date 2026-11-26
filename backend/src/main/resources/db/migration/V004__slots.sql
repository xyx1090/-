CREATE TABLE appointment_slot (
    id uuid PRIMARY KEY,
    clinic_id uuid NOT NULL REFERENCES clinic(id) ON DELETE RESTRICT,
    doctor_id uuid NOT NULL REFERENCES doctor(id) ON DELETE RESTRICT,
    start_at timestamptz NOT NULL,
    end_at timestamptz NOT NULL,
    status varchar(20) NOT NULL CHECK(status IN ('OPEN','CLOSED','RETIRED')),
    version bigint NOT NULL DEFAULT 1 CHECK(version>=1),
    created_by uuid NOT NULL REFERENCES app_user(id) ON DELETE RESTRICT,
    created_at timestamptz NOT NULL DEFAULT clock_timestamp(),
    updated_at timestamptz NOT NULL DEFAULT clock_timestamp(),
    CHECK(isfinite(start_at) AND isfinite(end_at) AND end_at>start_at),
    UNIQUE(id,clinic_id,doctor_id,start_at,end_at),
    EXCLUDE USING gist (doctor_id WITH =,tstzrange(start_at,end_at,'[)') WITH &&) WHERE(status<>'RETIRED')
);
CREATE INDEX appointment_slot_clinic_time ON appointment_slot(clinic_id,start_at);
