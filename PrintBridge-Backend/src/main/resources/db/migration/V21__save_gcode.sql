-- Save G-code (#112): keep the G-code of server and web slicer slices so the admin can download it.
ALTER TABLE app_settings
    ADD COLUMN slicing_save_gcode BOOLEAN NOT NULL DEFAULT FALSE;
