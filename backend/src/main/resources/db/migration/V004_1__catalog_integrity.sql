ALTER TABLE clinic ADD CONSTRAINT clinic_finite_times CHECK(isfinite(created_at) AND isfinite(updated_at));
ALTER TABLE doctor ADD CONSTRAINT doctor_finite_times CHECK(isfinite(created_at) AND isfinite(updated_at));
ALTER TABLE service_item ADD CONSTRAINT service_finite_times CHECK(isfinite(created_at) AND isfinite(updated_at));
ALTER TABLE service_item ADD CONSTRAINT service_price_finite CHECK(reference_price <= 9999999999.99);
ALTER TABLE appointment_slot ADD CONSTRAINT slot_finite_times CHECK(isfinite(created_at) AND isfinite(updated_at));
ALTER TABLE role_grant ADD CONSTRAINT grant_finite_times CHECK(isfinite(granted_at) AND (revoked_at IS NULL OR (isfinite(revoked_at) AND revoked_at>=granted_at)));
DO $$
DECLARE runtime_role text := replace(current_user, '_migrator', '_app');
BEGIN
    EXECUTE format('REVOKE INSERT, UPDATE, DELETE ON flyway_schema_history FROM %I',runtime_role);
END;
$$;
