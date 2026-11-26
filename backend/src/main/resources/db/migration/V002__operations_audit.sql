CREATE TABLE idempotent_operation (
    id uuid PRIMARY KEY,
    actor_id uuid NOT NULL REFERENCES app_user(id) ON DELETE RESTRICT,
    operation_scope varchar(300) NOT NULL CHECK (length(operation_scope) > 0),
    key uuid NOT NULL,
    request_hash varchar(64) NOT NULL CHECK (request_hash ~ '^[0-9a-f]{64}$'),
    http_status integer NOT NULL CHECK (http_status BETWEEN 200 AND 299),
    result_resource_ids jsonb NOT NULL CHECK (jsonb_typeof(result_resource_ids) = 'array'),
    result_summary jsonb NOT NULL CHECK (jsonb_typeof(result_summary) = 'object'),
    created_at timestamptz NOT NULL DEFAULT clock_timestamp() CHECK (isfinite(created_at)),
    UNIQUE(actor_id, operation_scope, key)
);
CREATE TABLE audit_event (
    id uuid PRIMARY KEY,
    actor_id uuid REFERENCES app_user(id) ON DELETE RESTRICT,
    action varchar(100) NOT NULL,
    entity_type varchar(100) NOT NULL,
    entity_id uuid,
    clinic_id uuid,
    occurred_at timestamptz NOT NULL DEFAULT clock_timestamp() CHECK (isfinite(occurred_at)),
    request_id uuid NOT NULL,
    outcome varchar(20) NOT NULL CHECK (outcome IN ('SUCCESS','DENIED','FAILURE')),
    reason_code varchar(100),
    change_summary jsonb NOT NULL CHECK (jsonb_typeof(change_summary) = 'object')
);
CREATE INDEX audit_event_clinic_time ON audit_event(clinic_id,occurred_at);
CREATE INDEX audit_event_entity ON audit_event(entity_type,entity_id);
CREATE FUNCTION reject_history_change() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    RAISE EXCEPTION 'History is append-only' USING ERRCODE = '23514';
END;
$$;
CREATE TRIGGER immutable_audit BEFORE UPDATE OR DELETE ON audit_event
FOR EACH ROW EXECUTE FUNCTION reject_history_change();
CREATE TRIGGER immutable_operation BEFORE UPDATE OR DELETE ON idempotent_operation
FOR EACH ROW EXECUTE FUNCTION reject_history_change();
DO $$
DECLARE runtime_role text := replace(current_user, '_migrator', '_app');
BEGIN
    EXECUTE format('REVOKE UPDATE, DELETE ON audit_event, idempotent_operation FROM %I', runtime_role);
END;
$$;
