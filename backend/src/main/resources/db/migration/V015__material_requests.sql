CREATE TABLE material_item (
    code varchar(32) PRIMARY KEY CHECK (code ~ '^[A-Z0-9-]+$'),
    name varchar(100) NOT NULL CHECK (length(btrim(name)) > 0),
    unit varchar(20) NOT NULL CHECK (length(btrim(unit)) > 0),
    enabled boolean NOT NULL DEFAULT true
);

CREATE TABLE material_request (
    id uuid PRIMARY KEY,
    request_no bigint GENERATED ALWAYS AS IDENTITY UNIQUE,
    clinic_id uuid NOT NULL REFERENCES clinic(id) ON DELETE RESTRICT,
    doctor_id uuid NOT NULL REFERENCES doctor(id) ON DELETE RESTRICT,
    priority varchar(10) NOT NULL CHECK (priority IN ('NORMAL', 'URGENT')),
    purpose varchar(500) NOT NULL,
    status varchar(12) NOT NULL CHECK (status IN ('DRAFT', 'SUBMITTED', 'APPROVED', 'REJECTED')),
    version bigint NOT NULL DEFAULT 1 CHECK (version > 0),
    created_at timestamptz NOT NULL DEFAULT clock_timestamp(),
    updated_at timestamptz NOT NULL DEFAULT clock_timestamp(),
    submitted_at timestamptz,
    reviewed_at timestamptz,
    reviewed_by uuid REFERENCES app_user(id) ON DELETE RESTRICT,
    review_note varchar(500),
    CHECK ((status = 'DRAFT') = (submitted_at IS NULL)),
    CHECK (status = 'DRAFT' OR length(btrim(purpose)) > 0),
    CHECK ((status IN ('APPROVED', 'REJECTED')) = (reviewed_at IS NOT NULL)),
    CHECK ((reviewed_at IS NULL) = (reviewed_by IS NULL) AND (reviewed_at IS NULL) = (review_note IS NULL)),
    CHECK (status <> 'REJECTED' OR length(btrim(review_note)) > 0)
);
CREATE INDEX material_request_owner ON material_request (doctor_id, updated_at DESC, id);
CREATE INDEX material_request_clinic ON material_request (clinic_id, status, updated_at DESC, id);

CREATE TABLE material_request_line (
    request_id uuid NOT NULL REFERENCES material_request(id) ON DELETE RESTRICT,
    item_code varchar(32) NOT NULL REFERENCES material_item(code) ON DELETE RESTRICT,
    item_name varchar(100) NOT NULL,
    unit varchar(20) NOT NULL,
    quantity integer NOT NULL CHECK (quantity BETWEEN 1 AND 9999),
    PRIMARY KEY (request_id, item_code)
);

DO $$
DECLARE runtime_role text := replace(current_user, '_migrator', '_app');
BEGIN
    EXECUTE format('REVOKE DELETE ON material_item, material_request FROM %I', runtime_role);
    EXECUTE format('GRANT USAGE, SELECT ON SEQUENCE material_request_request_no_seq TO %I', runtime_role);
END $$;
