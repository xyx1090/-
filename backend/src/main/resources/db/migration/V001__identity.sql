CREATE TABLE app_user (
    id uuid PRIMARY KEY,
    wechat_app_id text NOT NULL CHECK (length(wechat_app_id) BETWEEN 1 AND 100),
    wechat_openid text NOT NULL CHECK (length(wechat_openid) BETWEEN 1 AND 200),
    enabled boolean NOT NULL DEFAULT true,
    created_at timestamptz NOT NULL DEFAULT clock_timestamp() CHECK (isfinite(created_at)),
    updated_at timestamptz NOT NULL DEFAULT clock_timestamp() CHECK (isfinite(updated_at)),
    UNIQUE (wechat_app_id, wechat_openid)
);
CREATE TABLE auth_session (
    id uuid PRIMARY KEY,
    user_id uuid NOT NULL REFERENCES app_user(id) ON DELETE RESTRICT,
    token_hash varchar(64) NOT NULL UNIQUE CHECK (token_hash ~ '^[0-9a-f]{64}$'),
    created_at timestamptz NOT NULL CHECK (isfinite(created_at)),
    expires_at timestamptz NOT NULL CHECK (isfinite(expires_at) AND expires_at > created_at),
    revoked_at timestamptz CHECK (revoked_at IS NULL OR (isfinite(revoked_at) AND revoked_at >= created_at))
);
CREATE INDEX auth_session_user ON auth_session(user_id);
CREATE INDEX auth_session_expiry ON auth_session(expires_at) WHERE revoked_at IS NULL;
