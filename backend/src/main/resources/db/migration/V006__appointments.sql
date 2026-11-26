CREATE TABLE appointment (
 id uuid PRIMARY KEY,
 slot_id uuid NOT NULL,
 clinic_id uuid NOT NULL REFERENCES clinic(id) ON DELETE RESTRICT,
 doctor_id uuid NOT NULL REFERENCES doctor(id) ON DELETE RESTRICT,
 patient_id uuid NOT NULL REFERENCES patient(id) ON DELETE RESTRICT,
 service_id uuid NOT NULL,
 service_name_snapshot varchar(100) NOT NULL CHECK(length(btrim(service_name_snapshot))>0),
 reference_price_snapshot numeric(12,2) NOT NULL CHECK(reference_price_snapshot BETWEEN 0 AND 9999999999.99),
 start_at timestamptz NOT NULL,
 end_at timestamptz NOT NULL,
 status varchar(30) NOT NULL CHECK(status IN ('BOOKED','CHECKED_IN','IN_TREATMENT','COMPLETED','PATIENT_CANCELLED','CLINIC_CANCELLED','RESCHEDULED','NO_SHOW')),
 confirmation_status varchar(20) NOT NULL DEFAULT 'UNCONFIRMED' CHECK(confirmation_status IN ('UNCONFIRMED','CONFIRMED')),
 confirmed_at timestamptz,
 confirmation_source varchar(30) CHECK(confirmation_source IN ('PATIENT_SELF','STAFF_EXPLICIT_RESPONSE')),
 rescheduled_from_id uuid UNIQUE REFERENCES appointment(id) ON DELETE RESTRICT CHECK(rescheduled_from_id<>id),
 version bigint NOT NULL DEFAULT 1 CHECK(version>=1),
 created_at timestamptz NOT NULL DEFAULT clock_timestamp() CHECK(isfinite(created_at)),
 updated_at timestamptz NOT NULL DEFAULT clock_timestamp() CHECK(isfinite(updated_at)),
 CHECK(isfinite(start_at) AND isfinite(end_at) AND end_at>start_at),
 CHECK((confirmation_status='UNCONFIRMED' AND confirmed_at IS NULL AND confirmation_source IS NULL)
   OR (confirmation_status='CONFIRMED' AND confirmed_at IS NOT NULL AND isfinite(confirmed_at) AND confirmation_source IS NOT NULL)),
 FOREIGN KEY(slot_id,clinic_id,doctor_id,start_at,end_at) REFERENCES appointment_slot(id,clinic_id,doctor_id,start_at,end_at) ON DELETE RESTRICT,
 FOREIGN KEY(service_id,clinic_id) REFERENCES service_item(id,clinic_id) ON DELETE RESTRICT,
 UNIQUE(id,clinic_id,patient_id,doctor_id),
 CONSTRAINT appointment_patient_time_exclusion EXCLUDE USING gist(patient_id WITH =,tstzrange(start_at,end_at,'[)') WITH &&)
   WHERE(status IN ('BOOKED','CHECKED_IN','IN_TREATMENT','COMPLETED'))
);
CREATE UNIQUE INDEX appointment_slot_occupied_unique ON appointment(slot_id) WHERE(status IN ('BOOKED','CHECKED_IN','IN_TREATMENT','COMPLETED'));
CREATE INDEX appointment_patient_time ON appointment(patient_id,start_at);
CREATE INDEX appointment_doctor_clinic_time ON appointment(doctor_id,clinic_id,start_at);
CREATE INDEX appointment_clinic_time_status ON appointment(clinic_id,start_at,status);
CREATE INDEX appointment_contact_queue ON appointment(clinic_id,start_at) WHERE status='BOOKED' AND confirmation_status='UNCONFIRMED';
CREATE TABLE appointment_event (
 id uuid PRIMARY KEY,
 appointment_id uuid NOT NULL REFERENCES appointment(id) ON DELETE RESTRICT,
 event_type varchar(60) NOT NULL CHECK(length(event_type)>0),
 from_status varchar(30) CHECK(from_status IN ('BOOKED','CHECKED_IN','IN_TREATMENT','COMPLETED','PATIENT_CANCELLED','CLINIC_CANCELLED','RESCHEDULED','NO_SHOW')),
 to_status varchar(30) CHECK(to_status IN ('BOOKED','CHECKED_IN','IN_TREATMENT','COMPLETED','PATIENT_CANCELLED','CLINIC_CANCELLED','RESCHEDULED','NO_SHOW')),
 occurred_at timestamptz NOT NULL CHECK(isfinite(occurred_at)),
 recorded_at timestamptz NOT NULL DEFAULT clock_timestamp() CHECK(isfinite(recorded_at)),
 actor_id uuid NOT NULL REFERENCES app_user(id) ON DELETE RESTRICT,
 reason_code varchar(60) CHECK(length(reason_code)>0),
 reason_text varchar(500) CHECK(length(btrim(reason_text))>0),
 corrects_event_id uuid,
 valid boolean NOT NULL DEFAULT true,
 details jsonb NOT NULL DEFAULT '{}'::jsonb CHECK(jsonb_typeof(details)='object'),
 UNIQUE(id,appointment_id),
 FOREIGN KEY(corrects_event_id,appointment_id) REFERENCES appointment_event(id,appointment_id) ON DELETE RESTRICT,
 CHECK(corrects_event_id<>id), CHECK(occurred_at<=recorded_at)
);
CREATE INDEX appointment_event_history ON appointment_event(appointment_id,recorded_at);
CREATE INDEX appointment_event_valid ON appointment_event(appointment_id,event_type,valid);
CREATE FUNCTION protect_appointment_history() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
 IF TG_OP='DELETE' THEN RAISE EXCEPTION 'Appointment history cannot be deleted'; END IF;
 IF ROW(NEW.slot_id,NEW.clinic_id,NEW.doctor_id,NEW.patient_id,NEW.service_id,NEW.service_name_snapshot,NEW.reference_price_snapshot,NEW.start_at,NEW.end_at,NEW.rescheduled_from_id,NEW.created_at)
    IS DISTINCT FROM ROW(OLD.slot_id,OLD.clinic_id,OLD.doctor_id,OLD.patient_id,OLD.service_id,OLD.service_name_snapshot,OLD.reference_price_snapshot,OLD.start_at,OLD.end_at,OLD.rescheduled_from_id,OLD.created_at)
 THEN RAISE EXCEPTION 'Appointment snapshots are immutable'; END IF;
 RETURN NEW;
END $$;
CREATE TRIGGER appointment_history_guard BEFORE UPDATE OR DELETE ON appointment FOR EACH ROW EXECUTE FUNCTION protect_appointment_history();
CREATE FUNCTION protect_appointment_event() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
 IF TG_OP='DELETE' THEN RAISE EXCEPTION 'Appointment events cannot be deleted'; END IF;
 IF NOT OLD.valid OR NEW.valid OR (to_jsonb(NEW)-'valid') IS DISTINCT FROM (to_jsonb(OLD)-'valid')
 THEN RAISE EXCEPTION 'Only invalidation of an original event is allowed'; END IF;
 RETURN NEW;
END $$;
CREATE TRIGGER appointment_event_guard BEFORE UPDATE OR DELETE ON appointment_event FOR EACH ROW EXECUTE FUNCTION protect_appointment_event();
