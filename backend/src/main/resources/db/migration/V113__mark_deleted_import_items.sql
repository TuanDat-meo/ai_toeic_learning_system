ALTER TABLE import_items
    DROP CONSTRAINT ck_import_items_status,
    ADD CONSTRAINT ck_import_items_status
        CHECK (status IN ('SUCCESS', 'FAILED', 'DUPLICATE', 'MERGED', 'VALID', 'INVALID', 'PUBLISHED', 'DELETED'));
