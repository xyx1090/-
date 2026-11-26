ALTER TABLE app_user ADD COLUMN staff_display_name varchar(50)
    CHECK (staff_display_name IS NULL OR length(btrim(staff_display_name)) > 0);
