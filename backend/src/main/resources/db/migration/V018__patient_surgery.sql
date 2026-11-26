ALTER TABLE service_item ADD COLUMN staff_only boolean NOT NULL DEFAULT false;

ALTER TABLE appointment
    ADD COLUMN appointment_kind varchar(12) NOT NULL DEFAULT 'STANDARD' CHECK (appointment_kind IN ('STANDARD','SURGERY')),
    ADD COLUMN chair_id uuid,
    ADD CONSTRAINT appointment_chair_clinic_fk FOREIGN KEY (clinic_id,chair_id) REFERENCES dental_chair(clinic_id,id),
    ADD CONSTRAINT surgery_chair_required CHECK (appointment_kind<>'SURGERY' OR chair_id IS NOT NULL);

ALTER TABLE appointment_slot
    DROP CONSTRAINT slot_internal_schedule,
    ADD CONSTRAINT slot_internal_schedule CHECK (
        (schedule_kind IS NULL AND schedule_title IS NULL AND (chair_id IS NULL OR status IN ('OPEN','CLOSED')))
        OR (status='CLOSED' AND schedule_kind IN ('SURGERY','OTHER') AND schedule_kind IS NOT NULL
            AND schedule_title IS NOT NULL AND length(btrim(schedule_title))>0
            AND (schedule_kind<>'SURGERY' OR chair_id IS NOT NULL))
    );

CREATE OR REPLACE FUNCTION protect_appointment_history() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    IF TG_OP='DELETE' THEN RAISE EXCEPTION 'Appointment history cannot be deleted'; END IF;
    IF ROW(NEW.slot_id,NEW.clinic_id,NEW.doctor_id,NEW.patient_id,NEW.service_id,NEW.service_name_snapshot,NEW.reference_price_snapshot,NEW.start_at,NEW.end_at,NEW.rescheduled_from_id,NEW.created_at,NEW.appointment_kind)
       IS DISTINCT FROM ROW(OLD.slot_id,OLD.clinic_id,OLD.doctor_id,OLD.patient_id,OLD.service_id,OLD.service_name_snapshot,OLD.reference_price_snapshot,OLD.start_at,OLD.end_at,OLD.rescheduled_from_id,OLD.created_at,OLD.appointment_kind)
    THEN RAISE EXCEPTION 'Appointment snapshots are immutable'; END IF;
    IF NEW.chair_id IS DISTINCT FROM OLD.chair_id AND NOT (
        OLD.appointment_kind='STANDARD' AND (
            (OLD.status='BOOKED' AND NEW.status='CHECKED_IN' AND OLD.chair_id IS NULL)
            OR (OLD.status='CHECKED_IN' AND NEW.status='BOOKED' AND NEW.chair_id IS NULL)
        )
    ) THEN RAISE EXCEPTION 'Chair assignment can only change during standard appointment check-in'; END IF;
    RETURN NEW;
END $$;

-- Both internal blocks and patient appointments hold chairs through the same slot exclusion constraint.
CREATE FUNCTION sync_appointment_chair_hold() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    IF NEW.chair_id IS NOT NULL AND NEW.status IN ('BOOKED','CHECKED_IN','IN_TREATMENT') THEN
        IF TG_OP='INSERT' OR OLD.chair_id IS DISTINCT FROM NEW.chair_id
           OR OLD.status NOT IN ('BOOKED','CHECKED_IN','IN_TREATMENT') THEN
            UPDATE appointment_slot SET chair_id=NEW.chair_id,version=version+1,updated_at=clock_timestamp()
            WHERE id=NEW.slot_id AND schedule_kind IS NULL;
            IF NOT FOUND THEN RAISE EXCEPTION 'Internal block cannot hold an active patient appointment chair'; END IF;
        END IF;
    ELSIF TG_OP='UPDATE' AND OLD.chair_id IS NOT NULL AND OLD.status IN ('BOOKED','CHECKED_IN','IN_TREATMENT') THEN
        UPDATE appointment_slot SET chair_id=NULL,version=version+1,updated_at=clock_timestamp()
        WHERE id=OLD.slot_id AND schedule_kind IS NULL AND chair_id=OLD.chair_id;
    END IF;
    RETURN NULL;
END $$;
CREATE TRIGGER appointment_chair_hold AFTER INSERT OR UPDATE OF status,chair_id ON appointment
FOR EACH ROW EXECUTE FUNCTION sync_appointment_chair_hold();
