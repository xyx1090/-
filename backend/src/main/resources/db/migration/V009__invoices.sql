CREATE TABLE invoice (
 id uuid PRIMARY KEY, encounter_id uuid NOT NULL, clinic_id uuid NOT NULL, patient_id uuid NOT NULL,
 document_status varchar(20) NOT NULL CHECK(document_status IN ('CONFIRMED','VOIDED')),
 total_amount numeric(12,2) NOT NULL CHECK(total_amount BETWEEN 0 AND 9999999999.99),
 needs_review boolean NOT NULL DEFAULT false, review_reason varchar(500),
 reviewed_by uuid REFERENCES app_user(id) ON DELETE RESTRICT, reviewed_at timestamptz,
 replaces_invoice_id uuid UNIQUE REFERENCES invoice(id) ON DELETE RESTRICT CHECK(replaces_invoice_id<>id),
 version bigint NOT NULL DEFAULT 1 CHECK(version>=1), confirmed_by uuid NOT NULL REFERENCES app_user(id) ON DELETE RESTRICT,
 confirmed_at timestamptz NOT NULL DEFAULT clock_timestamp() CHECK(isfinite(confirmed_at)),
 voided_at timestamptz, void_reason varchar(500),
 FOREIGN KEY(encounter_id,clinic_id,patient_id) REFERENCES encounter(id,clinic_id,patient_id) ON DELETE RESTRICT,
 UNIQUE(id,clinic_id),
 CHECK((document_status='CONFIRMED' AND voided_at IS NULL AND void_reason IS NULL) OR (document_status='VOIDED' AND voided_at IS NOT NULL AND isfinite(voided_at) AND length(btrim(void_reason))>0)),
 CHECK((reviewed_by IS NULL AND reviewed_at IS NULL) OR (reviewed_by IS NOT NULL AND reviewed_at IS NOT NULL AND isfinite(reviewed_at) AND length(btrim(review_reason))>0))
);
CREATE INDEX invoice_patient_time ON invoice(patient_id,confirmed_at);
CREATE INDEX invoice_clinic_time ON invoice(clinic_id,confirmed_at);
CREATE INDEX invoice_encounter ON invoice(encounter_id,id);
CREATE TABLE invoice_item (
 id uuid PRIMARY KEY, invoice_id uuid NOT NULL REFERENCES invoice(id) ON DELETE RESTRICT,
 treatment_id uuid NOT NULL REFERENCES treatment(id) ON DELETE RESTRICT, treatment_revision_id uuid NOT NULL,
 service_name_snapshot varchar(100) NOT NULL CHECK(length(btrim(service_name_snapshot))>0),
 unit_price numeric(12,2) NOT NULL CHECK(unit_price BETWEEN 0 AND 9999999999.99),
 quantity integer NOT NULL CHECK(quantity BETWEEN 1 AND 10000),
 amount numeric(12,2) NOT NULL CHECK(amount BETWEEN 0 AND 9999999999.99 AND amount=unit_price*quantity),
 price_reason varchar(500) CHECK(length(btrim(price_reason))>0),
 FOREIGN KEY(treatment_revision_id,treatment_id) REFERENCES treatment_revision(id,treatment_id) ON DELETE RESTRICT,
 UNIQUE(invoice_id,treatment_id), UNIQUE(id,treatment_id,invoice_id)
);
CREATE TABLE treatment_charge_claim (
 treatment_id uuid PRIMARY KEY, invoice_item_id uuid NOT NULL UNIQUE, invoice_id uuid NOT NULL,
 FOREIGN KEY(invoice_item_id,treatment_id,invoice_id) REFERENCES invoice_item(id,treatment_id,invoice_id) ON DELETE RESTRICT
);
CREATE TRIGGER immutable_invoice_item BEFORE UPDATE OR DELETE ON invoice_item FOR EACH ROW EXECUTE FUNCTION reject_history_change();
CREATE FUNCTION protect_invoice_header() RETURNS trigger LANGUAGE plpgsql AS $$ BEGIN
 IF TG_OP='DELETE' THEN RAISE EXCEPTION 'Invoice history cannot be deleted' USING ERRCODE='23514'; END IF;
 IF ROW(NEW.id,NEW.encounter_id,NEW.clinic_id,NEW.patient_id,NEW.total_amount,NEW.replaces_invoice_id,NEW.confirmed_by,NEW.confirmed_at)
 IS DISTINCT FROM ROW(OLD.id,OLD.encounter_id,OLD.clinic_id,OLD.patient_id,OLD.total_amount,OLD.replaces_invoice_id,OLD.confirmed_by,OLD.confirmed_at)
 OR (OLD.document_status='VOIDED' AND (NEW.document_status<>OLD.document_status OR NEW.voided_at IS DISTINCT FROM OLD.voided_at OR NEW.void_reason IS DISTINCT FROM OLD.void_reason))
 THEN RAISE EXCEPTION 'Invoice facts are immutable' USING ERRCODE='23514'; END IF; RETURN NEW;
END $$;
CREATE TRIGGER invoice_header_guard BEFORE UPDATE OR DELETE ON invoice FOR EACH ROW EXECUTE FUNCTION protect_invoice_header();
CREATE FUNCTION verify_invoice_items() RETURNS trigger LANGUAGE plpgsql AS $$
DECLARE target uuid; bill invoice; item_count integer; amount_sum numeric; predecessor invoice;
BEGIN
 IF TG_TABLE_NAME='invoice' THEN target:=NEW.id;
 ELSIF TG_OP='DELETE' THEN target:=OLD.invoice_id; ELSE target:=NEW.invoice_id; END IF;
 SELECT * INTO STRICT bill FROM invoice WHERE id=target;
 SELECT count(*),coalesce(sum(amount),0) INTO item_count,amount_sum FROM invoice_item WHERE invoice_id=target;
 IF item_count=0 OR amount_sum<>bill.total_amount THEN RAISE EXCEPTION 'Invoice total must match items' USING ERRCODE='23514'; END IF;
 IF EXISTS(SELECT 1 FROM invoice_item i JOIN treatment t ON t.id=i.treatment_id WHERE i.invoice_id=target AND t.encounter_id<>bill.encounter_id)
 OR (bill.document_status='CONFIRMED' AND EXISTS(SELECT 1 FROM invoice_item i WHERE i.invoice_id=target AND NOT EXISTS(SELECT 1 FROM treatment_charge_claim c WHERE c.invoice_item_id=i.id AND c.invoice_id=target)))
 OR (bill.document_status='VOIDED' AND EXISTS(SELECT 1 FROM treatment_charge_claim WHERE invoice_id=target))
 THEN RAISE EXCEPTION 'Invoice charge ownership is inconsistent' USING ERRCODE='23514'; END IF;
 IF bill.replaces_invoice_id IS NOT NULL THEN
  SELECT * INTO STRICT predecessor FROM invoice WHERE id=bill.replaces_invoice_id;
  IF predecessor.document_status<>'VOIDED' OR predecessor.encounter_id<>bill.encounter_id THEN RAISE EXCEPTION 'Replacement must follow a void invoice for the same encounter' USING ERRCODE='23514'; END IF;
 END IF; RETURN NULL;
END $$;
CREATE CONSTRAINT TRIGGER invoice_total_guard AFTER INSERT OR UPDATE ON invoice DEFERRABLE INITIALLY DEFERRED FOR EACH ROW EXECUTE FUNCTION verify_invoice_items();
CREATE CONSTRAINT TRIGGER invoice_items_guard AFTER INSERT ON invoice_item DEFERRABLE INITIALLY DEFERRED FOR EACH ROW EXECUTE FUNCTION verify_invoice_items();
CREATE CONSTRAINT TRIGGER invoice_claim_guard AFTER INSERT OR UPDATE OR DELETE ON treatment_charge_claim DEFERRABLE INITIALLY DEFERRED FOR EACH ROW EXECUTE FUNCTION verify_invoice_items();
DO $$ DECLARE runtime_role text:=replace(current_user,'_migrator','_app'); BEGIN
 EXECUTE format('REVOKE DELETE ON invoice,invoice_item FROM %I',runtime_role); EXECUTE format('REVOKE UPDATE ON invoice_item FROM %I',runtime_role);
END $$;
