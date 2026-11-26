CREATE TABLE patient (
 id uuid PRIMARY KEY,
 user_id uuid NOT NULL UNIQUE REFERENCES app_user(id) ON DELETE RESTRICT,
 name varchar(50) NOT NULL CHECK (length(btrim(name)) BETWEEN 1 AND 50),
 mobile varchar(11) NOT NULL CHECK (mobile ~ '^1[0-9]{10}$'),
 self_note varchar(500) NOT NULL,
 version bigint NOT NULL DEFAULT 1 CHECK(version>=1),
 created_at timestamptz NOT NULL DEFAULT clock_timestamp() CHECK(isfinite(created_at)),
 updated_at timestamptz NOT NULL DEFAULT clock_timestamp() CHECK(isfinite(updated_at))
);
