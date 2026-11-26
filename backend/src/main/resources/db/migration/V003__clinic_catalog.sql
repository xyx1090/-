CREATE TABLE clinic (
    id uuid PRIMARY KEY,
    name varchar(100) NOT NULL CHECK(length(btrim(name)) BETWEEN 1 AND 100),
    address varchar(300) NOT NULL CHECK(length(btrim(address)) BETWEEN 1 AND 300),
    contact_phone varchar(30) NOT NULL CHECK(length(btrim(contact_phone))>0),
    business_hours_text varchar(300) NOT NULL CHECK(length(btrim(business_hours_text))>0),
    enabled boolean NOT NULL,
    version bigint NOT NULL DEFAULT 1 CHECK(version>=1),
    created_at timestamptz NOT NULL DEFAULT clock_timestamp(),
    updated_at timestamptz NOT NULL DEFAULT clock_timestamp()
);
CREATE TABLE role_grant (
    id uuid PRIMARY KEY,
    user_id uuid NOT NULL REFERENCES app_user(id) ON DELETE RESTRICT,
    role varchar(30) NOT NULL CHECK(role IN ('CHAIN_ADMIN','CLINIC_MANAGER','DOCTOR')),
    clinic_id uuid REFERENCES clinic(id) ON DELETE RESTRICT,
    granted_by uuid NOT NULL REFERENCES app_user(id) ON DELETE RESTRICT,
    granted_at timestamptz NOT NULL DEFAULT clock_timestamp(),
    revoked_by uuid REFERENCES app_user(id) ON DELETE RESTRICT,
    revoked_at timestamptz,
    revoke_reason varchar(500),
    CHECK ((role='CHAIN_ADMIN' AND clinic_id IS NULL) OR (role<>'CHAIN_ADMIN' AND clinic_id IS NOT NULL)),
    CHECK ((revoked_at IS NULL AND revoked_by IS NULL AND revoke_reason IS NULL)
        OR (revoked_at IS NOT NULL AND revoked_by IS NOT NULL AND length(btrim(revoke_reason))>0))
);
CREATE UNIQUE INDEX role_grant_active_unique ON role_grant(user_id,role,clinic_id) NULLS NOT DISTINCT WHERE revoked_at IS NULL;
CREATE INDEX role_grant_clinic ON role_grant(clinic_id,user_id) WHERE revoked_at IS NULL;
CREATE TABLE doctor (
    id uuid PRIMARY KEY,
    user_id uuid NOT NULL UNIQUE REFERENCES app_user(id) ON DELETE RESTRICT,
    display_name varchar(50) NOT NULL CHECK(length(btrim(display_name))>0),
    title varchar(80) NOT NULL CHECK(length(btrim(title))>0),
    enabled boolean NOT NULL,
    version bigint NOT NULL DEFAULT 1 CHECK(version>=1),
    created_at timestamptz NOT NULL DEFAULT clock_timestamp(),
    updated_at timestamptz NOT NULL DEFAULT clock_timestamp()
);
CREATE TABLE service_item (
    id uuid PRIMARY KEY,
    clinic_id uuid NOT NULL REFERENCES clinic(id) ON DELETE RESTRICT,
    name varchar(100) NOT NULL CHECK(length(btrim(name))>0),
    description varchar(1000) NOT NULL,
    reference_price numeric(12,2) NOT NULL CHECK(reference_price>=0),
    tooth_required boolean NOT NULL,
    enabled boolean NOT NULL,
    version bigint NOT NULL DEFAULT 1 CHECK(version>=1),
    created_at timestamptz NOT NULL DEFAULT clock_timestamp(),
    updated_at timestamptz NOT NULL DEFAULT clock_timestamp(),
    UNIQUE(id,clinic_id)
);
CREATE INDEX service_item_clinic ON service_item(clinic_id,enabled);
ALTER TABLE audit_event ADD CONSTRAINT audit_clinic_fk FOREIGN KEY(clinic_id) REFERENCES clinic(id) ON DELETE RESTRICT;
