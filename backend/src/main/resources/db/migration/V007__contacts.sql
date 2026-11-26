CREATE TABLE contact_log (
 id uuid PRIMARY KEY,
 appointment_id uuid NOT NULL REFERENCES appointment(id) ON DELETE RESTRICT,
 actor_id uuid NOT NULL REFERENCES app_user(id) ON DELETE RESTRICT,
 occurred_at timestamptz NOT NULL CHECK(isfinite(occurred_at)),
 recorded_at timestamptz NOT NULL DEFAULT clock_timestamp() CHECK(isfinite(recorded_at)),
 channel varchar(20) NOT NULL CHECK(channel IN ('PHONE','IN_PERSON','OTHER')),
 outcome varchar(30) NOT NULL CHECK(outcome IN ('UNREACHABLE','CONTACTED','CONFIRMED','RESCHEDULE_INTENT','DECLINED')),
 note varchar(500), CHECK(occurred_at<=recorded_at)
);
CREATE INDEX contact_log_appointment_time ON contact_log(appointment_id,occurred_at DESC,recorded_at DESC);
CREATE TRIGGER immutable_contact BEFORE UPDATE OR DELETE ON contact_log FOR EACH ROW EXECUTE FUNCTION reject_history_change();
CREATE UNIQUE INDEX appointment_one_valid_checkin ON appointment_event(appointment_id) WHERE event_type='CHECKED_IN' AND valid;
DO $$ DECLARE runtime_role text := replace(current_user,'_migrator','_app');
BEGIN EXECUTE format('REVOKE UPDATE, DELETE ON contact_log FROM %I',runtime_role); END $$;
