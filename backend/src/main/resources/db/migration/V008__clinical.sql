CREATE TABLE encounter (
 id uuid PRIMARY KEY,
 appointment_id uuid NOT NULL UNIQUE,
 clinic_id uuid NOT NULL,
 patient_id uuid NOT NULL,
 doctor_id uuid NOT NULL,
 status varchar(20) NOT NULL CHECK(status IN ('IN_PROGRESS','COMPLETED')),
 started_at timestamptz NOT NULL CHECK(isfinite(started_at) AND started_at<=clock_timestamp()),
 completed_at timestamptz,
 current_revision_id uuid,
 version bigint NOT NULL DEFAULT 1 CHECK(version>=1),
 FOREIGN KEY(appointment_id,clinic_id,patient_id,doctor_id) REFERENCES appointment(id,clinic_id,patient_id,doctor_id) ON DELETE RESTRICT,
 UNIQUE(id,clinic_id,patient_id),
 CHECK((status='IN_PROGRESS' AND completed_at IS NULL AND current_revision_id IS NULL)
 OR (status='COMPLETED' AND completed_at IS NOT NULL AND isfinite(completed_at) AND completed_at>=started_at AND completed_at<=clock_timestamp() AND current_revision_id IS NOT NULL))
);
CREATE INDEX encounter_patient_time ON encounter(patient_id,started_at);
CREATE INDEX encounter_doctor_clinic ON encounter(doctor_id,clinic_id,started_at);
CREATE TABLE encounter_revision (
 id uuid PRIMARY KEY,
 encounter_id uuid NOT NULL REFERENCES encounter(id) ON DELETE RESTRICT,
 revision_no integer NOT NULL CHECK(revision_no>=1),
 result_type varchar(30) NOT NULL CHECK(result_type IN ('TREATMENT','CONSULTATION_ONLY','NO_TREATMENT')),
 clinical_summary varchar(4000) NOT NULL CHECK(length(btrim(clinical_summary))>0),
 reason varchar(500) CHECK(length(btrim(reason))>0),
 created_by uuid NOT NULL REFERENCES app_user(id) ON DELETE RESTRICT,
 created_at timestamptz NOT NULL DEFAULT clock_timestamp() CHECK(isfinite(created_at)),
 supersedes_id uuid,
 UNIQUE(encounter_id,revision_no), UNIQUE(id,encounter_id),
 FOREIGN KEY(supersedes_id,encounter_id) REFERENCES encounter_revision(id,encounter_id) ON DELETE RESTRICT,
 CHECK((revision_no=1 AND supersedes_id IS NULL) OR (revision_no>1 AND supersedes_id IS NOT NULL AND reason IS NOT NULL)),
 CHECK(supersedes_id<>id)
);
ALTER TABLE encounter ADD CONSTRAINT encounter_current_revision_fk FOREIGN KEY(current_revision_id,id) REFERENCES encounter_revision(id,encounter_id) DEFERRABLE INITIALLY DEFERRED;
CREATE TABLE treatment (
 id uuid PRIMARY KEY,
 encounter_id uuid NOT NULL REFERENCES encounter(id) ON DELETE RESTRICT,
 current_revision_id uuid NOT NULL,
 created_at timestamptz NOT NULL DEFAULT clock_timestamp() CHECK(isfinite(created_at)),
 version bigint NOT NULL DEFAULT 1 CHECK(version>=1),
 UNIQUE(id,encounter_id)
);
CREATE INDEX treatment_encounter ON treatment(encounter_id,id);
CREATE TABLE treatment_revision (
 id uuid PRIMARY KEY,
 treatment_id uuid NOT NULL REFERENCES treatment(id) ON DELETE RESTRICT,
 revision_no integer NOT NULL CHECK(revision_no>=1),
 service_id uuid NOT NULL REFERENCES service_item(id) ON DELETE RESTRICT,
 service_name_snapshot varchar(100) NOT NULL CHECK(length(btrim(service_name_snapshot))>0),
 tooth_required_snapshot boolean NOT NULL,
 tooth_positions text[] NOT NULL CHECK(cardinality(tooth_positions)<=64),
 quantity integer NOT NULL CHECK(quantity BETWEEN 1 AND 10000),
 performed_at timestamptz NOT NULL CHECK(isfinite(performed_at)),
 performer_id uuid NOT NULL REFERENCES doctor(id) ON DELETE RESTRICT,
 result_note varchar(2000) NOT NULL CHECK(length(btrim(result_note))>0),
 status varchar(20) NOT NULL CHECK(status IN ('DRAFT','CONFIRMED','VOIDED')),
 reason varchar(500) CHECK(length(btrim(reason))>0),
 created_by uuid NOT NULL REFERENCES app_user(id) ON DELETE RESTRICT,
 created_at timestamptz NOT NULL DEFAULT clock_timestamp() CHECK(isfinite(created_at)),
 supersedes_id uuid,
 UNIQUE(treatment_id,revision_no), UNIQUE(id,treatment_id),
 FOREIGN KEY(supersedes_id,treatment_id) REFERENCES treatment_revision(id,treatment_id) ON DELETE RESTRICT,
 CHECK((revision_no=1 AND supersedes_id IS NULL) OR (revision_no>1 AND supersedes_id IS NOT NULL AND reason IS NOT NULL)),
 CHECK(supersedes_id<>id), CHECK(performed_at<=created_at),
 CHECK(NOT tooth_required_snapshot OR cardinality(tooth_positions)>0)
);
ALTER TABLE treatment ADD CONSTRAINT treatment_current_revision_fk FOREIGN KEY(current_revision_id,id) REFERENCES treatment_revision(id,treatment_id) DEFERRABLE INITIALLY DEFERRED;
CREATE INDEX treatment_revision_performed ON treatment_revision(performed_at);
CREATE TRIGGER immutable_encounter_revision BEFORE UPDATE OR DELETE ON encounter_revision FOR EACH ROW EXECUTE FUNCTION reject_history_change();
CREATE TRIGGER immutable_treatment_revision BEFORE UPDATE OR DELETE ON treatment_revision FOR EACH ROW EXECUTE FUNCTION reject_history_change();
CREATE FUNCTION guard_treatment_revision() RETURNS trigger LANGUAGE plpgsql AS $$
DECLARE e encounter; service_clinic uuid;
BEGIN
 SELECT enc.* INTO STRICT e FROM encounter enc JOIN treatment t ON t.encounter_id=enc.id WHERE t.id=NEW.treatment_id;
 SELECT clinic_id INTO STRICT service_clinic FROM service_item WHERE id=NEW.service_id;
 IF service_clinic<>e.clinic_id OR NEW.performer_id<>e.doctor_id OR NEW.performed_at<e.started_at
 OR (e.completed_at IS NOT NULL AND NEW.performed_at>e.completed_at)
 THEN RAISE EXCEPTION 'Treatment must belong to its encounter and actual time' USING ERRCODE='23514'; END IF;
 IF EXISTS(SELECT 1 FROM unnest(NEW.tooth_positions) t WHERE t IS NULL OR length(btrim(t)) NOT BETWEEN 1 AND 16)
 OR cardinality(NEW.tooth_positions)<>(SELECT count(DISTINCT t) FROM unnest(NEW.tooth_positions) t)
 THEN RAISE EXCEPTION 'Invalid or duplicate tooth positions' USING ERRCODE='23514'; END IF;
 RETURN NEW;
END $$;
CREATE TRIGGER treatment_revision_guard BEFORE INSERT ON treatment_revision FOR EACH ROW EXECUTE FUNCTION guard_treatment_revision();
CREATE FUNCTION verify_completed_encounter() RETURNS trigger LANGUAGE plpgsql AS $$
DECLARE e encounter; target uuid; kind text; confirmed integer; drafts integer; latest timestamptz;
BEGIN
 IF TG_TABLE_NAME='encounter' THEN target:=NEW.id; ELSE target:=NEW.encounter_id; END IF;
 SELECT * INTO STRICT e FROM encounter WHERE id=target;
 IF e.status<>'COMPLETED' THEN RETURN NULL; END IF;
 SELECT result_type INTO STRICT kind FROM encounter_revision WHERE id=e.current_revision_id AND encounter_id=e.id;
 SELECT count(*) FILTER(WHERE r.status='CONFIRMED'),count(*) FILTER(WHERE r.status='DRAFT'),max(r.performed_at) FILTER(WHERE r.status='CONFIRMED')
 INTO confirmed,drafts,latest FROM treatment t JOIN treatment_revision r ON r.id=t.current_revision_id WHERE t.encounter_id=e.id;
 IF drafts>0 OR (kind='TREATMENT' AND confirmed=0) OR (kind<>'TREATMENT' AND confirmed>0) OR latest>e.completed_at
 THEN RAISE EXCEPTION 'Completed encounter must match actual confirmed treatment' USING ERRCODE='23514'; END IF;
 RETURN NULL;
END $$;
CREATE CONSTRAINT TRIGGER completed_encounter_guard AFTER INSERT OR UPDATE ON encounter DEFERRABLE INITIALLY DEFERRED FOR EACH ROW EXECUTE FUNCTION verify_completed_encounter();
CREATE CONSTRAINT TRIGGER completed_treatment_guard AFTER INSERT OR UPDATE ON treatment DEFERRABLE INITIALLY DEFERRED FOR EACH ROW EXECUTE FUNCTION verify_completed_encounter();
DO $$ DECLARE runtime_role text:=replace(current_user,'_migrator','_app');
BEGIN
 EXECUTE format('REVOKE DELETE ON encounter,treatment,encounter_revision,treatment_revision FROM %I',runtime_role);
 EXECUTE format('REVOKE UPDATE ON encounter_revision,treatment_revision FROM %I',runtime_role);
END $$;
