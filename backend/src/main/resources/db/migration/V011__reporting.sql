CREATE TABLE export_record (
 id uuid PRIMARY KEY,actor_id uuid NOT NULL REFERENCES app_user(id) ON DELETE RESTRICT,
 clinic_ids uuid[] NOT NULL CHECK(cardinality(clinic_ids)>0),
 period_start timestamptz NOT NULL CHECK(isfinite(period_start)),period_end timestamptz NOT NULL CHECK(isfinite(period_end)),
 metric_version varchar(20) NOT NULL CHECK(metric_version='v1'),
 generated_at timestamptz NOT NULL CHECK(isfinite(generated_at)),row_count integer NOT NULL CHECK(row_count>=0),
 content_hash char(64) NOT NULL CHECK(content_hash ~ '^[0-9a-f]{64}$'),status varchar(20) NOT NULL CHECK(status='COMPLETED'),
 CHECK(period_end>period_start)
);
CREATE TRIGGER immutable_export_record BEFORE UPDATE OR DELETE ON export_record FOR EACH ROW EXECUTE FUNCTION reject_history_change();
CREATE INDEX appointment_valid_arrival ON appointment_event(appointment_id) WHERE valid AND event_type='CHECKED_IN';
CREATE INDEX encounter_clinic ON encounter(clinic_id,id);
DO $$ DECLARE runtime_role text:=replace(current_user,'_migrator','_app'); BEGIN
 EXECUTE format('REVOKE UPDATE,DELETE ON export_record FROM %I',runtime_role);
END $$;
