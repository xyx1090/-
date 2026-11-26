CREATE TABLE dental_chair (
    id uuid PRIMARY KEY,
    clinic_id uuid NOT NULL REFERENCES clinic(id) ON DELETE RESTRICT,
    code varchar(24) NOT NULL CHECK (length(btrim(code))>0),
    enabled boolean NOT NULL DEFAULT true,
    UNIQUE (clinic_id, code),
    UNIQUE (clinic_id, id)
);

ALTER TABLE appointment_slot
    ADD COLUMN schedule_kind varchar(12),
    ADD COLUMN schedule_title varchar(100),
    ADD COLUMN chair_id uuid,
    ADD CONSTRAINT slot_chair_clinic_fk FOREIGN KEY (clinic_id, chair_id)
        REFERENCES dental_chair(clinic_id, id) ON DELETE RESTRICT,
    ADD CONSTRAINT slot_internal_schedule CHECK (
        (schedule_kind IS NULL AND schedule_title IS NULL AND chair_id IS NULL)
        OR (status='CLOSED' AND schedule_kind IS NOT NULL AND schedule_kind IN ('SURGERY','OTHER')
            AND schedule_title IS NOT NULL AND length(btrim(schedule_title))>0
            AND (schedule_kind<>'SURGERY' OR chair_id IS NOT NULL))
    ),
    ADD CONSTRAINT slot_chair_time_exclusion EXCLUDE USING gist (
        chair_id WITH =, tstzrange(start_at,end_at,'[)') WITH &&
    ) WHERE (chair_id IS NOT NULL);
