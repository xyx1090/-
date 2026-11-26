CREATE TABLE web_credential (
    username varchar(32) PRIMARY KEY CHECK (username ~ '^[a-z0-9_.-]{4,32}$'),
    user_id uuid NOT NULL UNIQUE REFERENCES app_user(id) ON DELETE RESTRICT,
    password_hash text NOT NULL
);
CREATE TABLE web_patient_invitation (
    code_hash varchar(64) PRIMARY KEY CHECK (code_hash ~ '^[0-9a-f]{64}$'),
    mobile varchar(11) NOT NULL CHECK (mobile ~ '^1[0-9]{10}$'),
    expires_at timestamptz NOT NULL,
    used_at timestamptz
);
