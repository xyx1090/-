ALTER TABLE clinic ADD COLUMN registration_fee numeric(12,2) NOT NULL DEFAULT 10.00 CHECK (registration_fee>=0);

CREATE TABLE patient_charge (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    appointment_id uuid NOT NULL REFERENCES appointment(id) ON DELETE RESTRICT,
    encounter_id uuid REFERENCES encounter(id) ON DELETE RESTRICT,
    plan_revision bigint,
    kind varchar(16) NOT NULL CHECK (kind IN ('REGISTRATION','TREATMENT_PLAN')),
    total numeric(12,2) NOT NULL CHECK (total>=0),
    version bigint NOT NULL DEFAULT 1 CHECK (version>=1),
    created_at timestamptz NOT NULL DEFAULT clock_timestamp(),
    updated_at timestamptz NOT NULL DEFAULT clock_timestamp(),
    paid_at timestamptz,
    paid_clinic_id uuid REFERENCES clinic(id) ON DELETE RESTRICT,
    FOREIGN KEY (encounter_id,plan_revision)
        REFERENCES treatment_plan_revision(encounter_id,revision_no) ON DELETE RESTRICT,
    CHECK ((kind='REGISTRATION' AND encounter_id IS NULL AND plan_revision IS NULL)
        OR (kind='TREATMENT_PLAN' AND encounter_id IS NOT NULL AND plan_revision IS NOT NULL)),
    CHECK ((paid_at IS NULL AND paid_clinic_id IS NULL)
        OR (paid_at IS NOT NULL AND paid_clinic_id IS NOT NULL AND total>0))
);
CREATE UNIQUE INDEX patient_charge_registration ON patient_charge(appointment_id) WHERE kind='REGISTRATION';
CREATE UNIQUE INDEX patient_charge_plan ON patient_charge(encounter_id) WHERE kind='TREATMENT_PLAN';
CREATE INDEX patient_charge_appointment ON patient_charge(appointment_id);

CREATE TABLE patient_bill_notice (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    charge_id uuid NOT NULL REFERENCES patient_charge(id) ON DELETE RESTRICT,
    amount numeric(12,2) NOT NULL CHECK (amount>0),
    sent_at timestamptz NOT NULL DEFAULT clock_timestamp(),
    read_at timestamptz
);
CREATE INDEX patient_bill_notice_charge ON patient_bill_notice(charge_id);

CREATE TABLE patient_reimbursement (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    charge_id uuid REFERENCES patient_charge(id) ON DELETE RESTRICT,
    invoice_id uuid REFERENCES invoice(id) ON DELETE RESTRICT,
    amount numeric(12,2) NOT NULL CHECK (amount>0),
    title varchar(100) NOT NULL,
    patient_name varchar(100) NOT NULL,
    clinic_name varchar(100) NOT NULL,
    paid_at timestamptz NOT NULL,
    issued_at timestamptz NOT NULL DEFAULT clock_timestamp(),
    CHECK ((charge_id IS NULL) <> (invoice_id IS NULL)),
    UNIQUE NULLS NOT DISTINCT(charge_id,invoice_id,amount)
);

CREATE FUNCTION protect_paid_patient_charge() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    IF OLD.paid_at IS NOT NULL AND
        ROW(OLD.paid_at,OLD.paid_clinic_id,OLD.total,OLD.kind,OLD.encounter_id,OLD.plan_revision)
        IS DISTINCT FROM ROW(NEW.paid_at,NEW.paid_clinic_id,NEW.total,NEW.kind,NEW.encounter_id,NEW.plan_revision)
    THEN RAISE EXCEPTION 'Paid patient charge is immutable' USING ERRCODE='23514'; END IF;
    RETURN NEW;
END $$;
CREATE TRIGGER paid_patient_charge_guard BEFORE UPDATE ON patient_charge
FOR EACH ROW EXECUTE FUNCTION protect_paid_patient_charge();

DO $$ DECLARE runtime_role text:=replace(current_user,'_migrator','_app'); BEGIN
    EXECUTE format('REVOKE DELETE ON patient_charge,patient_bill_notice FROM %I',runtime_role);
    EXECUTE format('REVOKE UPDATE, DELETE ON patient_reimbursement FROM %I',runtime_role);
END $$;
