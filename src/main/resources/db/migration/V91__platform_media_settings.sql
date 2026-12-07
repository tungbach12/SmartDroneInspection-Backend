CREATE TABLE platform_media_settings (
    id uuid DEFAULT gen_random_uuid() NOT NULL PRIMARY KEY,
    image_compression_enabled boolean NOT NULL DEFAULT true,
    image_max_long_edge integer NOT NULL DEFAULT 1920,
    image_jpeg_quality integer NOT NULL DEFAULT 85,
    image_reencode_threshold_kb integer NOT NULL DEFAULT 500,
    thumbnail_long_edge integer NOT NULL DEFAULT 480,
    thumbnail_jpeg_quality integer NOT NULL DEFAULT 80,
    pdf_image_max_long_edge integer NOT NULL DEFAULT 1024,
    pdf_image_jpeg_quality integer NOT NULL DEFAULT 80,
    video_compression_enabled boolean NOT NULL DEFAULT true,
    video_max_width integer NOT NULL DEFAULT 1920,
    video_max_height integer NOT NULL DEFAULT 1080,
    video_crf integer NOT NULL DEFAULT 23,
    video_preset character varying(20) NOT NULL DEFAULT 'veryfast',
    video_audio_bitrate_kbps integer NOT NULL DEFAULT 128,
    updated_by_user_id uuid REFERENCES users(id) ON DELETE SET NULL,
    updated_at timestamp with time zone NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT ck_platform_media_settings_image_max_long_edge
        CHECK (image_max_long_edge BETWEEN 720 AND 4096),
    CONSTRAINT ck_platform_media_settings_image_jpeg_quality
        CHECK (image_jpeg_quality BETWEEN 40 AND 95),
    CONSTRAINT ck_platform_media_settings_image_reencode_threshold_kb
        CHECK (image_reencode_threshold_kb BETWEEN 50 AND 10240),
    CONSTRAINT ck_platform_media_settings_thumbnail_long_edge
        CHECK (thumbnail_long_edge BETWEEN 160 AND 1080),
    CONSTRAINT ck_platform_media_settings_thumbnail_jpeg_quality
        CHECK (thumbnail_jpeg_quality BETWEEN 40 AND 95),
    CONSTRAINT ck_platform_media_settings_pdf_image_max_long_edge
        CHECK (pdf_image_max_long_edge BETWEEN 480 AND 1920),
    CONSTRAINT ck_platform_media_settings_pdf_image_jpeg_quality
        CHECK (pdf_image_jpeg_quality BETWEEN 40 AND 95),
    CONSTRAINT ck_platform_media_settings_video_max_width
        CHECK (video_max_width BETWEEN 640 AND 3840),
    CONSTRAINT ck_platform_media_settings_video_max_height
        CHECK (video_max_height BETWEEN 360 AND 2160),
    CONSTRAINT ck_platform_media_settings_video_crf
        CHECK (video_crf BETWEEN 18 AND 35),
    CONSTRAINT ck_platform_media_settings_video_preset
        CHECK (video_preset IN ('ultrafast', 'superfast', 'veryfast', 'faster', 'fast', 'medium', 'slow')),
    CONSTRAINT ck_platform_media_settings_video_audio_bitrate_kbps
        CHECK (video_audio_bitrate_kbps BETWEEN 64 AND 320),
    CONSTRAINT ck_platform_media_settings_thumbnail_not_larger_than_primary
        CHECK (thumbnail_long_edge <= image_max_long_edge)
);

INSERT INTO platform_media_settings (
    image_compression_enabled,
    image_max_long_edge,
    image_jpeg_quality,
    image_reencode_threshold_kb,
    thumbnail_long_edge,
    thumbnail_jpeg_quality,
    pdf_image_max_long_edge,
    pdf_image_jpeg_quality,
    video_compression_enabled,
    video_max_width,
    video_max_height,
    video_crf,
    video_preset,
    video_audio_bitrate_kbps
) VALUES (
    true,
    1920,
    85,
    500,
    480,
    80,
    1024,
    80,
    true,
    1920,
    1080,
    23,
    'veryfast',
    128
);
