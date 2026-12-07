-- V91: Persistent polygon airspace zones and polygon asset boundaries

CREATE TABLE airspace_zones (
    id UUID PRIMARY KEY,
    code VARCHAR(64) NOT NULL UNIQUE,
    name VARCHAR(255) NOT NULL,
    region VARCHAR(128) NOT NULL,
    zone_type VARCHAR(24) NOT NULL CHECK (zone_type IN ('NO_FLY_ZONE', 'RESTRICTED_ZONE')),
    geometry_type VARCHAR(16) NOT NULL DEFAULT 'POLYGON' CHECK (geometry_type IN ('POLYGON', 'CIRCLE')),
    polygon_coordinates JSONB NOT NULL DEFAULT '[]'::jsonb,
    center_latitude NUMERIC(9,6) NOT NULL,
    center_longitude NUMERIC(9,6) NOT NULL,
    radius_meters INTEGER NOT NULL DEFAULT 0,
    max_altitude_meters_agl INTEGER NOT NULL DEFAULT 0,
    authority VARCHAR(255) NOT NULL,
    legal_basis VARCHAR(500) NOT NULL,
    description VARCHAR(2000),
    is_active BOOLEAN NOT NULL DEFAULT TRUE,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

ALTER TABLE assets
    ADD COLUMN IF NOT EXISTS boundary_polygon JSONB NOT NULL DEFAULT '[]'::jsonb;

INSERT INTO airspace_zones (
    id,
    code,
    name,
    region,
    zone_type,
    geometry_type,
    polygon_coordinates,
    center_latitude,
    center_longitude,
    radius_meters,
    max_altitude_meters_agl,
    authority,
    legal_basis,
    description,
    is_active,
    created_at,
    updated_at
)
SELECT
    z.id,
    z.code,
    z.name,
    z.region,
    z.zone_type,
    'POLYGON',
    (
        SELECT jsonb_agg(
            jsonb_build_object(
                'latitude',
                ROUND((z.center_latitude::double precision
                    + (z.radius_meters / 6371000.0) * COS(RADIANS(k * 22.5)) * (180.0 / PI()))::numeric, 6),
                'longitude',
                ROUND((z.center_longitude::double precision
                    + (z.radius_meters / (6371000.0 * COS(RADIANS(z.center_latitude::double precision))))
                        * SIN(RADIANS(k * 22.5)) * (180.0 / PI()))::numeric, 6)
            )
            ORDER BY k
        )
        FROM generate_series(0, 15) AS k
    ),
    z.center_latitude,
    z.center_longitude,
    z.radius_meters,
    z.max_altitude_meters_agl,
    z.authority,
    z.legal_basis,
    z.description,
    TRUE,
    NOW(),
    NOW()
FROM (
    VALUES
        (
            'a1000000-0000-4000-8000-000000000001'::uuid,
            'VN-NFZ-SGN-TSN-CORE',
            'Cảng HKQT Tân Sơn Nhất — Vùng Cấm Bay Tuyệt Đối',
            'TP. Hồ Chí Minh',
            'NO_FLY_ZONE',
            10.818800::numeric(9,6),
            106.651900::numeric(9,6),
            3500,
            0,
            'Cục Tác chiến - Bộ Tổng Tham mưu (Bộ Quốc phòng)',
            'Quyết định 18/2020/QĐ-TTg & Nghị định 288/2025/NĐ-CP',
            'Khu vực đường băng và vùng phụ cận trực tiếp sân bay quốc tế Tân Sơn Nhất.'
        ),
        (
            'a1000000-0000-4000-8000-000000000002'::uuid,
            'VN-RES-SGN-TSN-CTR',
            'Vùng Kiểm Soát Tiếp Cận Tân Sơn Nhất (CTR)',
            'TP. Hồ Chí Minh',
            'RESTRICTED_ZONE',
            10.818800::numeric(9,6),
            106.651900::numeric(9,6),
            8000,
            50,
            'Cục Tác chiến & Sư đoàn Không quân 370',
            'Quyết định 18/2020/QĐ-TTg & Luật Phòng không nhân dân 2024',
            'Hành lang tiếp cận hạ cánh sân bay Tân Sơn Nhất; bắt buộc có giấy phép hiệp đồng tác chiến.'
        ),
        (
            'a1000000-0000-4000-8000-000000000003'::uuid,
            'VN-NFZ-SGN-GOV-CORE',
            'Khu Trung Tâm Hành Chính - Dinh Độc Lập & Quân Khu 7',
            'TP. Hồ Chí Minh',
            'NO_FLY_ZONE',
            10.776900::numeric(9,6),
            106.695300::numeric(9,6),
            1100,
            0,
            'Bộ Tư lệnh TP. Hồ Chí Minh',
            'Quyết định 18/2020/QĐ-TTg & Nghị định 288/2025/NĐ-CP',
            'Khu vực cơ quan trọng yếu, Dinh Độc Lập và trụ sở quốc phòng trung tâm Quận 1.'
        ),
        (
            'a1000000-0000-4000-8000-000000000004'::uuid,
            'VN-RES-SGN-SAIGON-RIVER',
            'Hành Lang An Toàn Hàng Không & Cầu Trọng Điểm Sông Sài Gòn',
            'TP. Hồ Chí Minh',
            'RESTRICTED_ZONE',
            10.778900::numeric(9,6),
            106.708200::numeric(9,6),
            2200,
            120,
            'Bộ Tư lệnh TP. Hồ Chí Minh',
            'Nghị định 288/2025/NĐ-CP (Khu vực hạn chế bay đô thị)',
            'Khu vực cầu Thủ Thiêm, cầu Ba Son và luồng tàu thủy sông Sài Gòn; yêu cầu giấy phép bay hợp lệ trước khi vận hành.'
        ),
        (
            'a1000000-0000-4000-8000-000000000005'::uuid,
            'VN-RES-SGN-CATLAI-500KV',
            'Hành Lang Bảo Vệ Lưới Điện Cao Thế 500kV & Cảng Cát Lái',
            'TP. Hồ Chí Minh',
            'RESTRICTED_ZONE',
            10.761500::numeric(9,6),
            106.775400::numeric(9,6),
            1800,
            100,
            'Bộ Tư lệnh TP.HCM & Đơn vị Quản lý Lưới điện',
            'Nghị định 288/2025/NĐ-CP & Quy định an toàn hành lang lưới điện cao áp',
            'Hành lang trạm và trụ vượt sông 500kV Cát Lái; yêu cầu giấy phép bay và phương án chống nhiễu từ trường.'
        ),
        (
            'a1000000-0000-4000-8000-000000000006'::uuid,
            'VN-NFZ-HAN-BADINH',
            'Khu Vực Cấm Bay Đặc Biệt Ba Đình - Trung Tâm Chính Trị Quốc Gia',
            'Hà Nội',
            'NO_FLY_ZONE',
            21.036900::numeric(9,6),
            105.834200::numeric(9,6),
            2500,
            0,
            'Cục Tác chiến - Bộ Tổng Tham mưu (Bộ Quốc phòng)',
            'Quyết định 18/2020/QĐ-TTg & Luật Phòng không nhân dân 2024',
            'Khu vực Lăng Chủ tịch Hồ Chí Minh, Tòa nhà Quốc hội, Phủ Chủ tịch và trụ sở Bộ Quốc phòng.'
        ),
        (
            'a1000000-0000-4000-8000-000000000007'::uuid,
            'VN-NFZ-HAN-NOIBAI-CORE',
            'Cảng HKQT Nội Bài — Vùng Cấm Bay Tuyệt Đối',
            'Hà Nội',
            'NO_FLY_ZONE',
            21.218700::numeric(9,6),
            105.804200::numeric(9,6),
            4000,
            0,
            'Cục Tác chiến & Sư đoàn Không quân 371',
            'Quyết định 18/2020/QĐ-TTg',
            'Khu vực đường cất hạ cánh và đài chỉ huy Cảng hàng không quốc tế Nội Bài.'
        ),
        (
            'a1000000-0000-4000-8000-000000000008'::uuid,
            'VN-NFZ-DAD-AIRPORT-CORE',
            'Cảng HKQT Đà Nẵng & Khu Quân Sự Sư Đoàn 372',
            'Đà Nẵng',
            'NO_FLY_ZONE',
            16.053900::numeric(9,6),
            108.199400::numeric(9,6),
            3500,
            0,
            'Cục Tác chiến & Sư đoàn Không quân 372',
            'Quyết định 18/2020/QĐ-TTg & Nghị định 288/2025/NĐ-CP',
            'Khu vực sân bay hỗn hợp dân sự - quân sự Đà Nẵng.'
        )
) AS z(id, code, name, region, zone_type, center_latitude, center_longitude, radius_meters, max_altitude_meters_agl, authority, legal_basis, description)
ON CONFLICT (code) DO NOTHING;
