-- The first two sectors and version 1 of their templates: Education (schools, colleges) and General Business.
-- Prices are left NULL until the business sets them (sector.monthly_price); the trial is 30 days.

DO $$
DECLARE
    edu uuid := gen_random_uuid();
    biz uuid := gen_random_uuid();
BEGIN
    INSERT INTO sector (id, code, name, description, sort_order) VALUES
        (gen_random_uuid(), 'EDUCATION', 'Education',
         'Schools, colleges and training centres: classroom furniture, ICT, laboratories, sports, libraries and school vehicles.', 10),
        (gen_random_uuid(), 'GENERAL_BUSINESS', 'General Business',
         'Offices, shops and service companies: office furniture, IT, vehicles, machinery and premises.', 20);

    INSERT INTO sector_template (id, sector_code, template_version, is_current, notes) VALUES
        (edu, 'EDUCATION', 1, true, 'First release'),
        (biz, 'GENERAL_BUSINESS', 1, true, 'First release');

    -- Education: categories (parents before children)
    INSERT INTO template_category (id, template_id, code, parent_code, name, sort_order)
    SELECT gen_random_uuid(), edu, c.code, c.parent, c.name, c.ord
    FROM (VALUES
        ('FURNITURE', NULL, 'Furniture', 10),
        ('ICT', NULL, 'ICT equipment', 20),
        ('LABORATORY', NULL, 'Laboratory equipment', 30),
        ('SPORTS', NULL, 'Sports equipment', 40),
        ('LIBRARY', NULL, 'Library', 50),
        ('MUSIC', NULL, 'Musical instruments', 60),
        ('KITCHEN', NULL, 'Kitchen and dining', 70),
        ('VEHICLES', NULL, 'Vehicles', 80),
        ('BUILDINGS', NULL, 'Land and buildings', 90)
    ) AS c (code, parent, name, ord);
    INSERT INTO template_category (id, template_id, code, parent_code, name, sort_order)
    SELECT gen_random_uuid(), edu, c.code, c.parent, c.name, c.ord
    FROM (VALUES
        ('STUDENT_FURNITURE', 'FURNITURE', 'Student desks and chairs', 10),
        ('STAFF_FURNITURE', 'FURNITURE', 'Staff desks and chairs', 20),
        ('STORAGE', 'FURNITURE', 'Cupboards and shelves', 30),
        ('COMPUTERS', 'ICT', 'Computers and laptops', 10),
        ('TABLETS', 'ICT', 'Tablets', 20),
        ('PROJECTORS', 'ICT', 'Projectors and displays', 30),
        ('PRINTERS', 'ICT', 'Printers and copiers', 40),
        ('NETWORK', 'ICT', 'Network equipment', 50),
        ('LIBRARY_FURNITURE', 'LIBRARY', 'Library furniture', 10),
        ('LIBRARY_COLLECTIONS', 'LIBRARY', 'Book collections', 20)
    ) AS c (code, parent, name, ord);

    INSERT INTO template_field (id, template_id, field_key, label, field_type, required, options, unit, validation,
                                help_text, category_codes, sort_order)
    SELECT gen_random_uuid(), edu, f.k, f.label, f.t, f.req, f.opts::jsonb, f.unit, f.val::jsonb, f.help, f.cats::text[], f.ord
    FROM (VALUES
        ('funding_source', 'Funding source', 'SELECT', false,
         '["Government (GES)", "Capitation grant", "PTA", "Donor", "School funds", "Other"]', NULL, '{}',
         'Who paid for the asset', '{}', 10),
        ('donor_name', 'Donor', 'TEXT', false, '[]', NULL, '{"maxLength": 120}', 'When a donor gave it', '{}', 20),
        ('material', 'Material', 'SELECT', false, '["Wood", "Metal", "Plastic", "Mixed"]', NULL, '{}', NULL,
         '{FURNITURE}', 30),
        ('seats', 'Seats', 'INTEGER', false, '[]', NULL, '{"min": 1, "max": 10}', 'Pupils one piece seats',
         '{STUDENT_FURNITURE}', 40),
        ('serial_number', 'Serial number', 'TEXT', false, '[]', NULL, '{"maxLength": 80}', NULL,
         '{ICT,LABORATORY,MUSIC}', 50),
        ('brand', 'Brand', 'TEXT', false, '[]', NULL, '{"maxLength": 60}', NULL, '{ICT,LABORATORY,MUSIC,KITCHEN,VEHICLES}', 60),
        ('model', 'Model', 'TEXT', false, '[]', NULL, '{"maxLength": 60}', NULL, '{ICT,LABORATORY,MUSIC,KITCHEN,VEHICLES}', 70),
        ('processor', 'Processor', 'TEXT', false, '[]', NULL, '{"maxLength": 80}', NULL, '{COMPUTERS}', 80),
        ('ram_gb', 'Memory', 'INTEGER', false, '[]', 'GB', '{"min": 1, "max": 1024}', NULL, '{COMPUTERS,TABLETS}', 90),
        ('storage_gb', 'Storage', 'INTEGER', false, '[]', 'GB', '{"min": 1, "max": 100000}', NULL, '{COMPUTERS,TABLETS}', 100),
        ('operating_system', 'Operating system', 'SELECT', false,
         '["Windows", "macOS", "Linux", "ChromeOS", "Android", "iPadOS", "Other"]', NULL, '{}', NULL, '{COMPUTERS,TABLETS}', 110),
        ('warranty_expiry', 'Warranty ends', 'DATE', false, '[]', NULL, '{}', NULL, '{ICT,LABORATORY}', 120),
        ('calibration_due', 'Next calibration', 'DATE', false, '[]', NULL, '{}', NULL, '{LABORATORY}', 130),
        ('volumes', 'Volumes', 'INTEGER', false, '[]', NULL, '{"min": 1, "max": 1000000}', 'Books in the collection',
         '{LIBRARY_COLLECTIONS}', 140),
        ('registration_number', 'Registration number', 'TEXT', true, '[]', NULL, '{"maxLength": 20}', NULL, '{VEHICLES}', 150),
        ('chassis_number', 'Chassis number', 'TEXT', false, '[]', NULL, '{"maxLength": 40}', NULL, '{VEHICLES}', 160),
        ('year_of_manufacture', 'Year of manufacture', 'INTEGER', false, '[]', NULL, '{"min": 1950, "max": 2100}', NULL,
         '{VEHICLES}', 170),
        ('fuel_type', 'Fuel', 'SELECT', false, '["Petrol", "Diesel", "Electric", "Hybrid", "LPG"]', NULL, '{}', NULL,
         '{VEHICLES}', 180),
        ('seating_capacity', 'Seating capacity', 'INTEGER', false, '[]', NULL, '{"min": 1, "max": 100}', NULL, '{VEHICLES}', 190),
        ('floor_area', 'Floor area', 'DECIMAL', false, '[]', 'm²', '{"min": 0}', NULL, '{BUILDINGS}', 200),
        ('year_built', 'Year built', 'INTEGER', false, '[]', NULL, '{"min": 1800, "max": 2100}', NULL, '{BUILDINGS}', 210),
        ('construction', 'Construction', 'SELECT', false, '["Block", "Brick", "Wood", "Prefabricated", "Other"]', NULL, '{}',
         NULL, '{BUILDINGS}', 220),
        ('land_title_number', 'Land title number', 'TEXT', false, '[]', NULL, '{"maxLength": 60}', NULL, '{BUILDINGS}', 230)
    ) AS f (k, label, t, req, opts, unit, val, help, cats, ord);

    -- General Business: categories
    INSERT INTO template_category (id, template_id, code, parent_code, name, sort_order)
    SELECT gen_random_uuid(), biz, c.code, c.parent, c.name, c.ord
    FROM (VALUES
        ('FURNITURE', NULL, 'Office furniture', 10),
        ('IT', NULL, 'IT equipment', 20),
        ('OFFICE_EQUIPMENT', NULL, 'Office equipment', 30),
        ('VEHICLES', NULL, 'Vehicles', 40),
        ('MACHINERY', NULL, 'Machinery and plant', 50),
        ('TOOLS', NULL, 'Tools', 60),
        ('BUILDINGS', NULL, 'Land and buildings', 70)
    ) AS c (code, parent, name, ord);
    INSERT INTO template_category (id, template_id, code, parent_code, name, sort_order)
    SELECT gen_random_uuid(), biz, c.code, c.parent, c.name, c.ord
    FROM (VALUES
        ('COMPUTERS', 'IT', 'Computers and laptops', 10),
        ('PHONES', 'IT', 'Phones and tablets', 20),
        ('PRINTERS', 'IT', 'Printers and copiers', 30),
        ('NETWORK', 'IT', 'Network equipment', 40),
        ('SERVERS', 'IT', 'Servers and storage', 50),
        ('GENERATORS', 'MACHINERY', 'Generators', 10)
    ) AS c (code, parent, name, ord);

    INSERT INTO template_field (id, template_id, field_key, label, field_type, required, options, unit, validation,
                                help_text, category_codes, sort_order)
    SELECT gen_random_uuid(), biz, f.k, f.label, f.t, f.req, f.opts::jsonb, f.unit, f.val::jsonb, f.help, f.cats::text[], f.ord
    FROM (VALUES
        ('cost_centre', 'Cost centre', 'TEXT', false, '[]', NULL, '{"maxLength": 40}', NULL, '{}', 10),
        ('serial_number', 'Serial number', 'TEXT', false, '[]', NULL, '{"maxLength": 80}', NULL,
         '{IT,OFFICE_EQUIPMENT,MACHINERY}', 20),
        ('brand', 'Brand', 'TEXT', false, '[]', NULL, '{"maxLength": 60}', NULL, '{IT,OFFICE_EQUIPMENT,VEHICLES,MACHINERY,TOOLS}', 30),
        ('model', 'Model', 'TEXT', false, '[]', NULL, '{"maxLength": 60}', NULL, '{IT,OFFICE_EQUIPMENT,VEHICLES,MACHINERY,TOOLS}', 40),
        ('processor', 'Processor', 'TEXT', false, '[]', NULL, '{"maxLength": 80}', NULL, '{COMPUTERS,SERVERS}', 50),
        ('ram_gb', 'Memory', 'INTEGER', false, '[]', 'GB', '{"min": 1, "max": 4096}', NULL, '{COMPUTERS,PHONES,SERVERS}', 60),
        ('storage_gb', 'Storage', 'INTEGER', false, '[]', 'GB', '{"min": 1, "max": 1000000}', NULL, '{COMPUTERS,PHONES,SERVERS}', 70),
        ('operating_system', 'Operating system', 'SELECT', false,
         '["Windows", "macOS", "Linux", "Android", "iOS", "Other"]', NULL, '{}', NULL, '{COMPUTERS,PHONES,SERVERS}', 80),
        ('imei', 'IMEI', 'TEXT', false, '[]', NULL, '{"pattern": "^[0-9]{15}$"}', '15 digits', '{PHONES}', 90),
        ('warranty_expiry', 'Warranty ends', 'DATE', false, '[]', NULL, '{}', NULL, '{IT,OFFICE_EQUIPMENT,MACHINERY}', 100),
        ('registration_number', 'Registration number', 'TEXT', true, '[]', NULL, '{"maxLength": 20}', NULL, '{VEHICLES}', 110),
        ('chassis_number', 'Chassis number', 'TEXT', false, '[]', NULL, '{"maxLength": 40}', NULL, '{VEHICLES}', 120),
        ('year_of_manufacture', 'Year of manufacture', 'INTEGER', false, '[]', NULL, '{"min": 1950, "max": 2100}', NULL,
         '{VEHICLES,MACHINERY}', 130),
        ('fuel_type', 'Fuel', 'SELECT', false, '["Petrol", "Diesel", "Electric", "Hybrid", "LPG"]', NULL, '{}', NULL,
         '{VEHICLES,GENERATORS}', 140),
        ('power_kva', 'Rated power', 'DECIMAL', false, '[]', 'kVA', '{"min": 0}', NULL, '{GENERATORS}', 150),
        ('insured', 'Insured', 'BOOLEAN', false, '[]', NULL, '{}', NULL, '{VEHICLES,MACHINERY,BUILDINGS}', 160),
        ('floor_area', 'Floor area', 'DECIMAL', false, '[]', 'm²', '{"min": 0}', NULL, '{BUILDINGS}', 170),
        ('land_title_number', 'Land title number', 'TEXT', false, '[]', NULL, '{"maxLength": 60}', NULL, '{BUILDINGS}', 180)
    ) AS f (k, label, t, req, opts, unit, val, help, cats, ord);
END
$$;
