CREATE TABLE correction_group (
 id uuid PRIMARY KEY,actor_id uuid NOT NULL REFERENCES app_user(id) ON DELETE RESTRICT,
 reason varchar(500) NOT NULL CHECK(length(btrim(reason))>0),recorded_at timestamptz NOT NULL DEFAULT clock_timestamp() CHECK(isfinite(recorded_at)),
 operation_key uuid NOT NULL,result jsonb NOT NULL CHECK(jsonb_typeof(result)='object')
);
CREATE TABLE receipt (
 id uuid PRIMARY KEY,invoice_id uuid NOT NULL,clinic_id uuid NOT NULL,
 amount numeric(12,2) NOT NULL CHECK(amount>0 AND amount<=9999999999.99),
 method varchar(30) NOT NULL CHECK(method IN ('CASH','BANK_TRANSFER','OTHER_OFFLINE')),method_note varchar(200) NOT NULL,
 occurred_at timestamptz NOT NULL CHECK(isfinite(occurred_at)),recorded_at timestamptz NOT NULL DEFAULT clock_timestamp() CHECK(isfinite(recorded_at)),
 actor_id uuid NOT NULL REFERENCES app_user(id) ON DELETE RESTRICT,valid boolean NOT NULL DEFAULT true,
 revoked_at timestamptz,correction_group_id uuid REFERENCES correction_group(id) ON DELETE RESTRICT,
 FOREIGN KEY(invoice_id,clinic_id) REFERENCES invoice(id,clinic_id) ON DELETE RESTRICT,
 UNIQUE(id,invoice_id,clinic_id),CHECK(occurred_at<=recorded_at),CHECK(method<>'OTHER_OFFLINE' OR length(btrim(method_note))>0),
 CHECK((valid AND revoked_at IS NULL) OR (NOT valid AND revoked_at IS NOT NULL AND correction_group_id IS NOT NULL))
);
CREATE UNIQUE INDEX receipt_one_valid ON receipt(invoice_id) WHERE valid;
CREATE INDEX receipt_clinic_actual ON receipt(clinic_id,occurred_at) WHERE valid;
CREATE TABLE refund (
 id uuid PRIMARY KEY,receipt_id uuid NOT NULL,invoice_id uuid NOT NULL,clinic_id uuid NOT NULL,
 amount numeric(12,2) NOT NULL CHECK(amount>0 AND amount<=9999999999.99),reason varchar(500) NOT NULL CHECK(length(btrim(reason))>0),
 occurred_at timestamptz NOT NULL CHECK(isfinite(occurred_at)),recorded_at timestamptz NOT NULL DEFAULT clock_timestamp() CHECK(isfinite(recorded_at)),
 actor_id uuid NOT NULL REFERENCES app_user(id) ON DELETE RESTRICT,valid boolean NOT NULL DEFAULT true,
 revoked_at timestamptz,correction_group_id uuid REFERENCES correction_group(id) ON DELETE RESTRICT,
 FOREIGN KEY(receipt_id,invoice_id,clinic_id) REFERENCES receipt(id,invoice_id,clinic_id) ON DELETE RESTRICT,
 CHECK(occurred_at<=recorded_at),CHECK((valid AND revoked_at IS NULL) OR (NOT valid AND revoked_at IS NOT NULL AND correction_group_id IS NOT NULL))
);
CREATE INDEX refund_clinic_actual ON refund(clinic_id,occurred_at) WHERE valid;
CREATE INDEX refund_invoice ON refund(invoice_id,receipt_id);
CREATE TABLE correction_link (
 id uuid PRIMARY KEY,group_id uuid NOT NULL REFERENCES correction_group(id) ON DELETE RESTRICT,
 entity_type varchar(20) NOT NULL CHECK(entity_type IN ('RECEIPT','REFUND')),original_id uuid NOT NULL,replacement_id uuid,
 replacement_local_id varchar(40),before_values jsonb NOT NULL,after_values jsonb NOT NULL,
 UNIQUE(group_id,entity_type,original_id),CHECK(jsonb_typeof(before_values)='object'),CHECK(jsonb_typeof(after_values) IN ('object','null'))
);
CREATE TRIGGER immutable_correction_group BEFORE UPDATE OR DELETE ON correction_group FOR EACH ROW EXECUTE FUNCTION reject_history_change();
CREATE TRIGGER immutable_correction_link BEFORE UPDATE OR DELETE ON correction_link FOR EACH ROW EXECUTE FUNCTION reject_history_change();
CREATE FUNCTION protect_financial_event() RETURNS trigger LANGUAGE plpgsql AS $$ BEGIN
 IF TG_OP='DELETE' THEN RAISE EXCEPTION 'Financial events cannot be deleted' USING ERRCODE='23514'; END IF;
 IF NOT OLD.valid OR NEW.valid OR NEW.revoked_at IS NULL OR NEW.correction_group_id IS NULL
 OR (to_jsonb(NEW)-ARRAY['valid','revoked_at','correction_group_id']) IS DISTINCT FROM (to_jsonb(OLD)-ARRAY['valid','revoked_at','correction_group_id'])
 THEN RAISE EXCEPTION 'Financial events allow only explained invalidation' USING ERRCODE='23514'; END IF; RETURN NEW;
END $$;
CREATE TRIGGER receipt_history_guard BEFORE UPDATE OR DELETE ON receipt FOR EACH ROW EXECUTE FUNCTION protect_financial_event();
CREATE TRIGGER refund_history_guard BEFORE UPDATE OR DELETE ON refund FOR EACH ROW EXECUTE FUNCTION protect_financial_event();
CREATE FUNCTION verify_settlement() RETURNS trigger LANGUAGE plpgsql AS $$
DECLARE target uuid;bill invoice;paid numeric;returned numeric;
BEGIN
 IF TG_TABLE_NAME='invoice' THEN target:=NEW.id; ELSE target:=NEW.invoice_id; END IF;
 SELECT * INTO STRICT bill FROM invoice WHERE id=target FOR UPDATE;
 SELECT coalesce(sum(amount),0) INTO paid FROM receipt WHERE invoice_id=target AND valid;
 SELECT coalesce(sum(amount),0) INTO returned FROM refund WHERE invoice_id=target AND valid;
 IF (paid>0 AND (bill.document_status<>'CONFIRMED' OR paid<>bill.total_amount)) OR returned>paid
 OR EXISTS(SELECT 1 FROM refund f JOIN receipt r ON r.id=f.receipt_id WHERE f.invoice_id=target AND f.valid AND (NOT r.valid OR f.occurred_at<r.occurred_at))
 THEN RAISE EXCEPTION 'Settlement requires full valid receipt and bounded refunds' USING ERRCODE='23514'; END IF; RETURN NULL;
END $$;
CREATE CONSTRAINT TRIGGER receipt_settlement_guard AFTER INSERT OR UPDATE ON receipt DEFERRABLE INITIALLY DEFERRED FOR EACH ROW EXECUTE FUNCTION verify_settlement();
CREATE CONSTRAINT TRIGGER refund_settlement_guard AFTER INSERT OR UPDATE ON refund DEFERRABLE INITIALLY DEFERRED FOR EACH ROW EXECUTE FUNCTION verify_settlement();
CREATE CONSTRAINT TRIGGER invoice_settlement_guard AFTER UPDATE ON invoice DEFERRABLE INITIALLY DEFERRED FOR EACH ROW EXECUTE FUNCTION verify_settlement();
DO $$ DECLARE runtime_role text:=replace(current_user,'_migrator','_app'); BEGIN
 EXECUTE format('REVOKE DELETE ON receipt,refund,correction_group,correction_link FROM %I',runtime_role);
 EXECUTE format('REVOKE UPDATE ON correction_group,correction_link FROM %I',runtime_role);
END $$;
