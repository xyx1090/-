CREATE TABLE patient_call_read (
    event_id uuid PRIMARY KEY REFERENCES appointment_event(id) ON DELETE RESTRICT,
    read_at timestamptz NOT NULL DEFAULT clock_timestamp() CHECK (isfinite(read_at))
);
