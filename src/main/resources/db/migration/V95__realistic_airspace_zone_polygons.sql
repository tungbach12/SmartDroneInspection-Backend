-- V95: Replace 16-sided circular approximations with realistic Decision 18/2020/QD-TTg corridor & urban block polygons

UPDATE airspace_zones
SET
    geometry_type = 'POLYGON',
    polygon_coordinates = CASE code
        -- 1. Tan Son Nhat Runway Corridor (072 / 252 deg heading, ~14 km x 6.66 km rectangle; north edge passes 10.850276 at lon 106.6519)
        WHEN 'VN-NFZ-SGN-TSN-CORE' THEN '[
            {"latitude": 10.827817, "longitude": 106.581530},
            {"latitude": 10.866724, "longitude": 106.703437},
            {"latitude": 10.809783, "longitude": 106.722272},
            {"latitude": 10.770876, "longitude": 106.600363}
        ]'::jsonb
        -- 2. Tan Son Nhat Extended Approach Corridor CTR (~24 km x 10 km aligned along 072 / 252 deg runway axis)
        WHEN 'VN-RES-SGN-TSN-CTR' THEN '[
            {"latitude": 10.828217, "longitude": 106.533252},
            {"latitude": 10.894914, "longitude": 106.742250},
            {"latitude": 10.809383, "longitude": 106.770548},
            {"latitude": 10.742686, "longitude": 106.561550}
        ]'::jsonb
        -- 3. Dinh Doc Lap / Quan Khu 7 District 1 security perimeter (angled street-grid hexagon, stays west of Dong Khoi / riverfront assets)
        WHEN 'VN-NFZ-SGN-GOV-CORE' THEN '[
            {"latitude": 10.783200, "longitude": 106.693600},
            {"latitude": 10.779400, "longitude": 106.700800},
            {"latitude": 10.773600, "longitude": 106.700200},
            {"latitude": 10.771400, "longitude": 106.694800},
            {"latitude": 10.775200, "longitude": 106.688200},
            {"latitude": 10.781000, "longitude": 106.689400}
        ]'::jsonb
        -- 4. Saigon River & Thu Thiem / Ba Son bridges curved river corridor polygon
        WHEN 'VN-RES-SGN-SAIGON-RIVER' THEN '[
            {"latitude": 10.791500, "longitude": 106.716800},
            {"latitude": 10.789800, "longitude": 106.723500},
            {"latitude": 10.782600, "longitude": 106.714500},
            {"latitude": 10.772000, "longitude": 106.714200},
            {"latitude": 10.763800, "longitude": 106.714800},
            {"latitude": 10.763200, "longitude": 106.706500},
            {"latitude": 10.773500, "longitude": 106.704200},
            {"latitude": 10.783000, "longitude": 106.705200}
        ]'::jsonb
        -- 5. Cat Lai 500kV powerline & container port diagonal river-crossing corridor
        WHEN 'VN-RES-SGN-CATLAI-500KV' THEN '[
            {"latitude": 10.768500, "longitude": 106.762500},
            {"latitude": 10.774200, "longitude": 106.791800},
            {"latitude": 10.761800, "longitude": 106.794500},
            {"latitude": 10.754500, "longitude": 106.765200}
        ]'::jsonb
        -- 6. Ba Dinh National Political Center urban security block polygon
        WHEN 'VN-NFZ-HAN-BADINH' THEN '[
            {"latitude": 21.045500, "longitude": 105.826000},
            {"latitude": 21.046800, "longitude": 105.838500},
            {"latitude": 21.038500, "longitude": 105.844200},
            {"latitude": 21.028800, "longitude": 105.842500},
            {"latitude": 21.027800, "longitude": 105.827500},
            {"latitude": 21.036500, "longitude": 105.822800}
        ]'::jsonb
        -- 7. Noi Bai Runway Corridor (110 / 290 deg ESE-WNW heading, ~14 km x 5 km)
        WHEN 'VN-NFZ-HAN-NOIBAI-CORE' THEN '[
            {"latitude": 21.261400, "longitude": 105.749000},
            {"latitude": 21.218300, "longitude": 105.875800},
            {"latitude": 21.176000, "longitude": 105.859400},
            {"latitude": 21.219100, "longitude": 105.732600}
        ]'::jsonb
        -- 8. Da Nang Airport & Air Division 372 Runway Corridor (175 / 355 deg N-S heading, ~8.4 km x 3.6 km)
        WHEN 'VN-NFZ-DAD-AIRPORT-CORE' THEN '[
            {"latitude": 16.090100, "longitude": 108.179200},
            {"latitude": 16.093000, "longitude": 108.212700},
            {"latitude": 16.017700, "longitude": 108.219600},
            {"latitude": 16.014800, "longitude": 108.186100}
        ]'::jsonb
        ELSE polygon_coordinates
    END,
    updated_at = NOW()
WHERE code IN (
    'VN-NFZ-SGN-TSN-CORE',
    'VN-RES-SGN-TSN-CTR',
    'VN-NFZ-SGN-GOV-CORE',
    'VN-RES-SGN-SAIGON-RIVER',
    'VN-RES-SGN-CATLAI-500KV',
    'VN-NFZ-HAN-BADINH',
    'VN-NFZ-HAN-NOIBAI-CORE',
    'VN-NFZ-DAD-AIRPORT-CORE'
);
