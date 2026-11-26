CREATE TABLE treatment_plan_revision (
    encounter_id uuid NOT NULL REFERENCES encounter(id) ON DELETE RESTRICT,
    revision_no bigint NOT NULL CHECK (revision_no > 0),
    content jsonb NOT NULL CHECK (jsonb_typeof(content) = 'object'),
    clinician_note varchar(1200) NOT NULL,
    published boolean NOT NULL,
    created_at timestamptz NOT NULL DEFAULT clock_timestamp() CHECK (isfinite(created_at)),
    created_by uuid NOT NULL REFERENCES app_user(id) ON DELETE RESTRICT,
    PRIMARY KEY (encounter_id, revision_no)
);
CREATE INDEX treatment_plan_published ON treatment_plan_revision (encounter_id, revision_no DESC) WHERE published;
DO $$
DECLARE runtime_role text := replace(current_user, '_migrator', '_app');
BEGIN
    EXECUTE format('REVOKE UPDATE, DELETE ON treatment_plan_revision FROM %I', runtime_role);
END $$;
