ALTER TABLE inspection_items
    ADD COLUMN default_min_photos integer NOT NULL DEFAULT 0,
    ADD COLUMN default_min_videos integer NOT NULL DEFAULT 0,
    ADD CHECK (default_min_photos >= 0 AND default_min_videos >= 0);

ALTER TABLE service_request_quote_items
    ADD COLUMN min_photos integer NOT NULL DEFAULT 0,
    ADD COLUMN min_videos integer NOT NULL DEFAULT 0,
    ADD CHECK (min_photos >= 0 AND min_videos >= 0);

ALTER TABLE inspections ADD COLUMN inspection_item_requirements jsonb;
