CREATE FUNCTION protect_clinical_header() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
 IF TG_OP='DELETE' THEN RAISE EXCEPTION 'Clinical history cannot be deleted' USING ERRCODE='23514'; END IF;
 IF TG_TABLE_NAME='encounter' THEN
  IF ROW(NEW.id,NEW.appointment_id,NEW.clinic_id,NEW.patient_id,NEW.doctor_id,NEW.started_at)
    IS DISTINCT FROM ROW(OLD.id,OLD.appointment_id,OLD.clinic_id,OLD.patient_id,OLD.doctor_id,OLD.started_at)
    OR (OLD.status='COMPLETED' AND (NEW.status<>OLD.status OR NEW.completed_at IS DISTINCT FROM OLD.completed_at))
  THEN RAISE EXCEPTION 'Encounter ownership and completed facts are immutable' USING ERRCODE='23514'; END IF;
 ELSE
  IF ROW(NEW.id,NEW.encounter_id,NEW.created_at) IS DISTINCT FROM ROW(OLD.id,OLD.encounter_id,OLD.created_at)
  THEN RAISE EXCEPTION 'Treatment ownership is immutable' USING ERRCODE='23514'; END IF;
 END IF;
 RETURN NEW;
END $$;
CREATE TRIGGER encounter_header_guard BEFORE UPDATE OR DELETE ON encounter FOR EACH ROW EXECUTE FUNCTION protect_clinical_header();
CREATE TRIGGER treatment_header_guard BEFORE UPDATE OR DELETE ON treatment FOR EACH ROW EXECUTE FUNCTION protect_clinical_header();
