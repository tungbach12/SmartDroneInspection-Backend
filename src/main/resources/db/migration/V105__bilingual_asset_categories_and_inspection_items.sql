-- Bilingual (English primary + Vietnamese translation) normalization for asset categories
-- and their standard category inspection checkpoints, matching checklist_templates convention.

ALTER TABLE asset_categories
    ADD COLUMN IF NOT EXISTS name_vi VARCHAR(160),
    ADD COLUMN IF NOT EXISTS description_vi VARCHAR(2000);

ALTER TABLE inspection_items
    ADD COLUMN IF NOT EXISTS label_vi VARCHAR(300);

UPDATE asset_categories AS c
SET name = v.name_en,
    name_vi = v.name_vi,
    description = v.desc_en,
    description_vi = v.desc_vi
FROM (
    VALUES
        (
            'COMMERCIAL_MALL',
            'Commercial Mall & Podium',
            'Trung tâm thương mại & Khối đế',
            'Commercial complexes, glass skylights, aluminum composite facades (ACP), and large-format signage',
            'Tổ hợp thương mại, mái kính giếng trời (Skylight), mặt dựng nhôm Alu và biển hiệu khổ lớn'
        ),
        (
            'HIGH_RISE_OFFICE',
            'High-Rise Office & Curtain Wall',
            'Tòa tháp Văn phòng & Kính mặt dựng',
            'Office towers, glass curtain walls, shading louvers, and rooftop MEP systems',
            'Cao ốc văn phòng, vách kính mặt dựng (Curtain Wall), lam chắn nắng và hệ thống MEP đỉnh mái'
        ),
        (
            'HOTEL_HOSPITAL_COMPLEX',
            'Hotel, Hospital & Public Complex',
            'Tổ hợp Khách sạn, Bệnh viện & Công trình công cộng',
            'Hotels, hospitals, university campuses, architectural domes, chiller plant zones, and rooftop helipads',
            'Khách sạn, bệnh viện, trường đại học, mái vòm kiến trúc, khu kỹ thuật Chiller và bãi đáp trực thăng'
        ),
        (
            'INDUSTRIAL_FACTORY',
            'Industrial Factory & Logistics Warehouse',
            'Nhà xưởng công nghiệp & Kho vận',
            'Pre-engineered steel factories, industrial metal roofs, rainwater gutters, chimneys, and rooftop solar arrays',
            'Nhà máy kết cấu thép, mái tôn công nghiệp, máng xối thoát nước, ống khói và điện mặt trời áp mái'
        ),
        (
            'RESIDENTIAL_TOWER',
            'Residential Apartment Tower',
            'Tòa chung cư cao tầng',
            'High-rise apartment buildings, balconies, loggias, waterproofed exterior walls, and safety railings',
            'Tòa nhà căn hộ cao tầng, ban công, lô-gia, tường ngoài chống thấm và lan can an toàn'
        ),
        (
            'TELECOM_ROOFTOP_TOWER',
            'Rooftop Telecom Tower & Antenna Mast',
            'Tháp viễn thông & Cột Anten trên mái tòa nhà',
            'Rooftop BTS antenna masts, anchor base plates, steel lattice bracing, feeder cables, and lightning rods',
            'Cột thu phát sóng BTS trên mái cao ốc, chân đế neo, khung giằng thép, cáp feeder và kim thu sét'
        ),
        (
            'BUILDING',
            'Commercial & Industrial Buildings',
            'Công trình Thương mại & Công nghiệp',
            'Facades, roofs, parapets, and structural joints',
            'Mặt dựng, sàn mái, tường chắn mái và khe co giãn kết cấu'
        ),
        (
            'BRIDGE',
            'Bridge & Highway Infrastructure',
            'Cầu & Hạ tầng Giao thông',
            'Bridges, viaducts, and overpasses',
            'Cầu, cầu vượt và nút giao thông'
        ),
        (
            'ENERGY',
            'Renewable Energy Facilities',
            'Cơ sở Năng lượng Tái tạo',
            'Wind turbines, solar farms, and transmission substations',
            'Tua-bin gió, trang trại điện mặt trời và trạm biến áp truyền tải'
        )
) AS v(code, name_en, name_vi, desc_en, desc_vi)
WHERE c.code = v.code;

UPDATE inspection_items AS i
SET label = v.en_label,
    label_vi = v.vi_label,
    updated_at = CURRENT_TIMESTAMP
FROM (
    VALUES
        -- HIGH_RISE_OFFICE
        (
            'Hệ vách kính mặt dựng (Curtain Wall) & Kính cường lực ngoài trời',
            'Curtain Wall Glass Facade & Exterior Tempered Glazing',
            'Hệ vách kính mặt dựng (Curtain Wall) & Kính cường lực ngoài trời'
        ),
        (
            'Đường keo Silicone chống thấm & Gioăng cao su liên kết kính',
            'Waterproof Silicone Sealant Joints & Glass Retaining Gaskets',
            'Đường keo Silicone chống thấm & Gioăng cao su liên kết kính'
        ),
        (
            'Khung nhôm định hình (Mullion / Transom) & Lam chắn nắng (Louvers)',
            'Extruded Aluminum Framing (Mullion / Transom) & Sun Louvers',
            'Khung nhôm định hình (Mullion / Transom) & Lam chắn nắng (Louvers)'
        ),
        (
            'Sàn mái thượng, Tường chắn mái (Parapet) & Hệ thống chống sét',
            'Main Rooftop Deck, Parapet Wall & Lightning Protection System',
            'Sàn mái thượng, Tường chắn mái (Parapet) & Hệ thống chống sét'
        ),
        (
            'Cụm tháp giải nhiệt (Cooling Tower), Chiller & Dàn nóng VRV/VRF trên mái',
            'Rooftop Cooling Towers, Chillers & VRV/VRF Condensing Units',
            'Cụm tháp giải nhiệt (Cooling Tower), Chiller & Dàn nóng VRV/VRF trên mái'
        ),
        (
            'Hệ thống ray tời Gondola bảo trì tòa nhà & Móc neo an toàn',
            'Building Maintenance Gondola Rail Track & Safety Anchors',
            'Hệ thống ray tời Gondola bảo trì tòa nhà & Móc neo an toàn'
        ),
        -- RESIDENTIAL_TOWER
        (
            'Tường ngoài bê tông, Lớp sơn chống thấm & Vết nứt chân chim mặt đứng',
            'Exterior Concrete Walls, Waterproof Coating & Facade Hairline Cracks',
            'Tường ngoài bê tông, Lớp sơn chống thấm & Vết nứt chân chim mặt đứng'
        ),
        (
            'Hệ thống ban công, Lan can sắt/kính & Lưới an toàn các tầng căn hộ',
            'Apartment Balconies, Steel/Glass Guardrails & Safety Mesh',
            'Hệ thống ban công, Lan can sắt/kính & Lưới an toàn các tầng căn hộ'
        ),
        (
            'Khu vực Lô-gia, Dàn nóng điều hòa treo tường & Ống thoát nước ngoài trời',
            'Loggia Areas, Exterior AC Condensing Units & Outdoor Drain Pipes',
            'Khu vực Lô-gia, Dàn nóng điều hòa treo tường & Ống thoát nước ngoài trời'
        ),
        (
            'Khe co giãn nhiệt giữa các nguyên đơn (Block) tòa chung cư',
            'Thermal Expansion Joints Between Residential Building Blocks',
            'Khe co giãn nhiệt giữa các nguyên đơn (Block) tòa chung cư'
        ),
        (
            'Mái Bê tông cốt thép, Bồn nước mái, Quạt tăng áp cầu thang & Chống sét',
            'Reinforced Concrete Roof Deck, Rooftop Water Tanks, Stairwell Pressurization & Lightning Arresters',
            'Mái Bê tông cốt thép, Bồn nước mái, Quạt tăng áp cầu thang & Chống sét'
        ),
        -- COMMERCIAL_MALL
        (
            'Mái kính giếng trời (Skylight / Canopy) & Khung thép chịu lực mái',
            'Skylight / Canopy Glazing & Structural Steel Roof Framing',
            'Mái kính giếng trời (Skylight / Canopy) & Khung thép chịu lực mái'
        ),
        (
            'Tấm ốp nhôm Aluminium (ACP) mặt tiền & Mối ghép chống thấm',
            'Facade Aluminum Composite Panels (ACP) & Weatherproof Seams',
            'Tấm ốp nhôm Aluminium (ACP) mặt tiền & Mối ghép chống thấm'
        ),
        (
            'Hệ thống khung biển quảng cáo, Màn hình LED & Logo khổ lớn mặt ngoài',
            'Exterior Signage Framing, LED Screens & Facade Logo Mounts',
            'Hệ thống khung biển quảng cáo, Màn hình LED & Logo khổ lớn mặt ngoài'
        ),
        (
            'Máng thu nước mưa mái khối đế (Podium) & Phễu thoát nước Siphonic',
            'Podium Roof Rainwater Gutters & Siphonic Drainage Outlets',
            'Máng thu nước mưa mái khối đế (Podium) & Phễu thoát nước Siphonic'
        ),
        (
            'Hệ thống ống gió xả khí thải & Cụm AHU/Chiller trên mái',
            'Rooftop Exhaust Ductwork & AHU/Chiller Plant Units',
            'Hệ thống ống gió xả khí thải & Cụm AHU/Chiller trên mái'
        ),
        -- INDUSTRIAL_FACTORY
        (
            'Mái tôn công nghiệp, Đinh vít lợp mái & Các điểm rỉ sét / dột nước',
            'Industrial Metal Roofing, Fasteners & Rust / Leakage Points',
            'Mái tôn công nghiệp, Đinh vít lợp mái & Các điểm rỉ sét / dột nước'
        ),
        (
            'Hệ thống máng xối thu nước mưa (Gutter) & Ống thoát nước đứng',
            'Industrial Rainwater Gutters & Vertical Downspouts',
            'Hệ thống máng xối thu nước mưa (Gutter) & Ống thoát nước đứng'
        ),
        (
            'Khung vì kèo thép tiền chế, Cột biên & Quạt thông gió mái (Louvers)',
            'Pre-Engineered Steel Roof Trusses, Perimeter Columns & Roof Louvers',
            'Khung vì kèo thép tiền chế, Cột biên & Quạt thông gió mái (Louvers)'
        ),
        (
            'Tấm Pin năng lượng mặt trời áp mái (Rooftop Solar Panels) & Điểm nóng',
            'Rooftop Solar PV Arrays & Thermal Hotspot Checks',
            'Tấm Pin năng lượng mặt trời áp mái (Rooftop Solar Panels) & Điểm nóng'
        ),
        (
            'Ống khói công nghiệp, Silo chứa & Đường ống kỹ thuật ngoài trời',
            'Industrial Chimneys, Storage Silos & Exterior Utility Piping',
            'Ống khói công nghiệp, Silo chứa & Đường ống kỹ thuật ngoài trời'
        ),
        -- HOTEL_HOSPITAL_COMPLEX
        (
            'Mặt dựng kiến trúc, Mái vòm sảnh chính & Ban công phòng nghỉ',
            'Architectural Facade, Main Lobby Canopy Arch & Guestroom Balconies',
            'Mặt dựng kiến trúc, Mái vòm sảnh chính & Ban công phòng nghỉ'
        ),
        (
            'Hệ thống xử lý khí thải y tế / ống thông hơi & Cụm bơm nhiệt trên mái',
            'Medical Exhaust / Vent Risers & Rooftop Heat Pump Units',
            'Hệ thống xử lý khí thải y tế / ống thông hơi & Cụm bơm nhiệt trên mái'
        ),
        (
            'Bãi đáp trực thăng sân thượng (Helipad), Đèn hiệu & Lưới bảo vệ',
            'Rooftop Helipad Deck, Beacon Lighting & Perimeter Safety Netting',
            'Bãi đáp trực thăng sân thượng (Helipad), Đèn hiệu & Lưới bảo vệ'
        ),
        (
            'Hồ bơi vô cực trên mái / Sân vườn thượng uyển & Chống thấm cổ ống',
            'Rooftop Infinity Pool / Sky Garden & Pipe-Penetration Waterproofing',
            'Hồ bơi vô cực trên mái / Sân vườn thượng uyển & Chống thấm cổ ống'
        ),
        -- TELECOM_ROOFTOP_TOWER
        (
            'Bệ móng bê tông & Bản mã bu-lông neo chân cột Anten trên mái tòa nhà',
            'Concrete Pedestal & Anchor-Bolt Baseplates on Rooftop Telecom Mast',
            'Bệ móng bê tông & Bản mã bu-lông neo chân cột Anten trên mái tòa nhà'
        ),
        (
            'Thân tháp thép tự đứng / Dây co cáp giằng (Guy Wires) & Tăng-đơ',
            'Self-Supporting Steel Mast / Guy Wires & Turnbuckles',
            'Thân tháp thép tự đứng / Dây co cáp giằng (Guy Wires) & Tăng-đơ'
        ),
        (
            'Cụm Anten phát sóng RRU, Chảo viba & Giá đỡ (Mounting Brackets)',
            'RRU Antenna Arrays, Microwave Dishes & Mounting Brackets',
            'Cụm Anten phát sóng RRU, Chảo viba & Giá đỡ (Mounting Brackets)'
        ),
        (
            'Thang leo cáp, Máng cáp Feeder & Hộp tiếp địa chống sét lan truyền',
            'Cable Ladder, Feeder Cable Trays & Surge Grounding Box',
            'Thang leo cáp, Máng cáp Feeder & Hộp tiếp địa chống sét lan truyền'
        ),
        (
            'Kim thu sét đỉnh tháp & Đèn báo không chướng ngại vật ban đêm (Aviation Light)',
            'Tower-Top Lightning Rod & Night Aviation Obstruction Warning Light',
            'Kim thu sét đỉnh tháp & Đèn báo không chướng ngại vật ban đêm (Aviation Light)'
        ),
        -- BUILDING
        (
            'Mặt dựng kính & Tường bao ngoài tòa nhà (Exterior Facade & Curtain Wall)',
            'Exterior Facade & Curtain Wall',
            'Mặt dựng kính & Tường bao ngoài tòa nhà'
        ),
        (
            'Kết cấu sàn mái, Tường chắn mái & Hệ thống thoát nước mưa',
            'Roof Slab Structure, Parapet Wall & Rainwater Drainage',
            'Kết cấu sàn mái, Tường chắn mái & Hệ thống thoát nước mưa'
        ),
        (
            'Ban công, Lan can bảo vệ & Khe co giãn kết cấu',
            'Balconies, Guardrails & Structural Expansion Joints',
            'Ban công, Lan can bảo vệ & Khe co giãn kết cấu'
        ),
        (
            'Hệ thống cơ điện trên mái (Chiller, Cooling Tower, Thông gió & Chống sét)',
            'Rooftop MEP Systems (Chiller, Cooling Tower, Ventilation & Lightning Protection)',
            'Hệ thống cơ điện trên mái (Chiller, Cooling Tower, Thông gió & Chống sét)'
        ),
        -- BRIDGE
        (
            'Mố cầu & Trụ đỡ (Abutments & Piers)',
            'Bridge Abutments & Piers',
            'Mố cầu & Trụ đỡ (Abutments & Piers)'
        ),
        (
            'Dầm chính & Dầm biên (Girders & Beams)',
            'Main Girders & Edge Beams',
            'Dầm chính & Dầm biên (Girders & Beams)'
        ),
        (
            'Khe co giãn & Khớp nối (Expansion Joints)',
            'Bridge Expansion Joints & Bearings',
            'Khe co giãn & Khớp nối (Expansion Joints)'
        ),
        (
            'Hệ cáp văng / Cáp treo (Stay Cables)',
            'Stay Cables & Hanger Assemblies',
            'Hệ cáp văng / Cáp treo (Stay Cables)'
        ),
        (
            'Mặt đường & Lan can hộ lan (Deck Surface & Railings)',
            'Bridge Deck Surface & Safety Railings',
            'Mặt đường & Lan can hộ lan (Deck Surface & Railings)'
        )
) AS v(old_vi, en_label, vi_label)
WHERE BTRIM(i.label) = v.old_vi
   OR BTRIM(i.label) = v.en_label;
