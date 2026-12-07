ALTER TABLE media_assets
    ADD COLUMN content_sha256 CHAR(64);

CREATE UNIQUE INDEX uq_media_assets_content_sha256
    ON media_assets (content_sha256)
    WHERE content_sha256 IS NOT NULL;
