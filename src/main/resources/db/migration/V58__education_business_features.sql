-- Phase 9: the shared building blocks for the first two sectors. Their templates were seeded in SQL (V19) and have no
-- template file, so the loader leaves their sector rows alone; their features are set here.
--   Education: the map, inspections, bookings (halls, buses, equipment) and biological assets (school farms).
--   General Business: the map, inspections, bookings and assets at customer sites.
UPDATE sector SET features = ARRAY['MAP', 'INSPECTIONS', 'BOOKINGS', 'BIOLOGICAL_ASSETS'], updated_at = now(),
                  updated_by = 'V58', version = version + 1
WHERE code = 'EDUCATION';

UPDATE sector SET features = ARRAY['MAP', 'INSPECTIONS', 'BOOKINGS', 'THIRD_PARTY_SITES'], updated_at = now(),
                  updated_by = 'V58', version = version + 1
WHERE code = 'GENERAL_BUSINESS';
