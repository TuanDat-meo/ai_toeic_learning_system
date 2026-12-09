CREATE TABLE IF NOT EXISTS mock_test_collections (
    id VARCHAR(64) PRIMARY KEY,
    name VARCHAR(120) NOT NULL,
    description TEXT NOT NULL DEFAULT '',
    release_year INTEGER,
    badge_color VARCHAR(32) NOT NULL DEFAULT 'blue',
    display_order INTEGER NOT NULL DEFAULT 1,
    is_visible_to_students BOOLEAN NOT NULL DEFAULT TRUE,
    created_at TIMESTAMP NOT NULL DEFAULT now(),
    updated_at TIMESTAMP NOT NULL DEFAULT now()
);

-- Chuẩn hóa dữ liệu cũ trong mock_test_items về đúng mã bộ sưu tập đang dùng
INSERT INTO mock_test_collections (id, name, description, release_year, badge_color, display_order, is_visible_to_students)
VALUES
    ('vol1', 'ETS 2024', 'Bộ đề TOEIC chuẩn format ETS 2024 gồm 10 đề thi thử đầy đủ 7 Part.', 2024, 'blue', 1, TRUE),
    ('ets2023', 'ETS 2023', 'Bộ đề TOEIC ETS 2023 sát đề thi thật giúp rèn tốc độ và độ chính xác.', 2023, 'indigo', 2, TRUE),
    ('ets2022', 'ETS 2022', 'Bộ đề TOEIC ETS 2022 tổng hợp luyện phản xạ Listening & Reading.', 2022, 'emerald', 3, TRUE)
ON CONFLICT (id) DO NOTHING;

-- Đồng bộ mọi vol_id đã tồn tại trong mock_test_items nếu có mã mới
INSERT INTO mock_test_collections (id, name, description, release_year, badge_color, display_order, is_visible_to_students)
SELECT DISTINCT
    t.vol_id,
    CASE
        WHEN t.vol_id IN ('vol1', 'ets2024') THEN 'ETS 2024'
        WHEN t.vol_id IN ('vol2', 'ets2023') THEN 'ETS 2023'
        WHEN t.vol_id IN ('vol3', 'ets2022') THEN 'ETS 2022'
        ELSE upper(replace(t.vol_id, '_', ' '))
    END,
    'Bộ sưu tập đề thi thử TOEIC.',
    CASE
        WHEN t.vol_id ~ '20[0-9]{2}' THEN substring(t.vol_id FROM '20[0-9]{2}')::INTEGER
        ELSE NULL
    END,
    'blue',
    10,
    TRUE
FROM mock_test_items t
WHERE t.vol_id IS NOT NULL AND trim(t.vol_id) <> ''
ON CONFLICT (id) DO NOTHING;

CREATE TABLE IF NOT EXISTS mock_test_scoring_config (
    id INTEGER PRIMARY KEY CHECK (id = 1),
    scoring_mode VARCHAR(32) NOT NULL DEFAULT 'FIXED_5_PT',
    points_per_correct INTEGER NOT NULL DEFAULT 5,
    listening_max_score INTEGER NOT NULL DEFAULT 495,
    reading_max_score INTEGER NOT NULL DEFAULT 495,
    total_max_score INTEGER NOT NULL DEFAULT 990,
    listening_conversion JSONB NOT NULL,
    reading_conversion JSONB NOT NULL,
    updated_at TIMESTAMP NOT NULL DEFAULT now()
);

INSERT INTO mock_test_scoring_config (
    id,
    scoring_mode,
    points_per_correct,
    listening_max_score,
    reading_max_score,
    total_max_score,
    listening_conversion,
    reading_conversion
)
VALUES (
    1,
    'FIXED_5_PT',
    5,
    495,
    495,
    990,
    '[5,5,5,5,5,5,5,10,15,20,25,30,35,40,45,50,55,60,65,70,75,80,85,90,95,100,105,110,115,120,125,135,140,145,150,155,160,165,170,175,180,185,190,195,200,205,215,220,225,230,235,240,245,255,260,265,270,275,280,285,295,300,305,310,315,325,330,335,340,345,350,360,365,370,375,380,390,395,400,405,410,420,425,430,435,440,450,455,460,465,470,475,480,485,490,495,495,495,495,495,495]'::jsonb,
    '[5,5,5,5,5,5,5,5,5,5,10,15,20,25,30,35,40,45,50,55,60,65,70,75,80,85,90,95,100,105,110,115,120,125,130,135,140,145,150,155,160,165,170,175,180,185,190,195,200,205,210,215,220,225,230,235,240,245,250,255,260,265,270,275,280,285,290,295,300,305,310,315,320,325,330,335,340,345,350,355,360,365,370,375,380,385,395,400,405,415,420,430,435,445,455,460,470,480,485,490,495]'::jsonb
)
ON CONFLICT (id) DO NOTHING;
