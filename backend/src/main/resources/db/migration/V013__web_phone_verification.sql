CREATE TABLE web_phone_verification (
    mobile varchar(11) PRIMARY KEY CHECK (mobile ~ '^1[0-9]{10}$'),
    code_hash text NOT NULL,
    expires_at timestamptz NOT NULL,
    failed_attempts integer NOT NULL DEFAULT 0 CHECK (failed_attempts BETWEEN 0 AND 5),
    used_at timestamptz
);
