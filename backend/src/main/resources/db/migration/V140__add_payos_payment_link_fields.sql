CREATE SEQUENCE payos_order_code_seq START WITH 1000000000;

ALTER TABLE payment_transactions
    ADD COLUMN payos_order_code BIGINT UNIQUE,
    ADD COLUMN payos_checkout_url TEXT,
    ADD COLUMN payment_provider VARCHAR(20) NOT NULL DEFAULT 'SEPAY';
