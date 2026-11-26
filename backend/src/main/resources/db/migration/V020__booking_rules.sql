ALTER TABLE clinic
    ADD COLUMN booking_open time,
    ADD COLUMN booking_close time,
    ADD CONSTRAINT clinic_booking_hours CHECK (
        (booking_open IS NULL AND booking_close IS NULL)
        OR (booking_open IS NOT NULL AND booking_close IS NOT NULL AND booking_open<booking_close)
    );

CREATE FUNCTION derive_booking_hours() RETURNS trigger LANGUAGE plpgsql AS $$
DECLARE hours text[];
BEGIN
    hours := regexp_match(NEW.business_hours_text,
        '^\s*([01][0-9]:[0-5][0-9]|2[0-3]:[0-5][0-9])\s*[-–—~至]\s*([01][0-9]:[0-5][0-9]|2[0-3]:[0-5][0-9])\s*$');
    NEW.booking_open := NULL;
    NEW.booking_close := NULL;
    IF hours IS NOT NULL AND hours[1]::time < hours[2]::time THEN
        NEW.booking_open := hours[1]::time;
        NEW.booking_close := hours[2]::time;
    END IF;
    RETURN NEW;
END $$;
CREATE TRIGGER clinic_booking_hours_from_text BEFORE INSERT OR UPDATE OF business_hours_text ON clinic
FOR EACH ROW EXECUTE FUNCTION derive_booking_hours();
UPDATE clinic SET business_hours_text=business_hours_text;

ALTER TABLE service_item
    ADD COLUMN duration_minutes smallint NOT NULL DEFAULT 15 CHECK (duration_minutes BETWEEN 5 AND 240),
    ADD COLUMN restrict_doctors boolean NOT NULL DEFAULT false,
    ADD COLUMN booking_rule_configured boolean NOT NULL DEFAULT false;
CREATE TABLE service_doctor (
    service_id uuid NOT NULL,
    clinic_id uuid NOT NULL,
    doctor_id uuid NOT NULL REFERENCES doctor(id) ON DELETE RESTRICT,
    PRIMARY KEY(service_id,doctor_id),
    FOREIGN KEY(service_id,clinic_id) REFERENCES service_item(id,clinic_id) ON DELETE RESTRICT
);

CREATE TABLE booking_closure (
    clinic_id uuid NOT NULL REFERENCES clinic(id) ON DELETE RESTRICT,
    day date NOT NULL CHECK (isfinite(day)),
    doctor_id uuid REFERENCES doctor(id) ON DELETE RESTRICT,
    UNIQUE NULLS NOT DISTINCT(clinic_id,day,doctor_id)
);
