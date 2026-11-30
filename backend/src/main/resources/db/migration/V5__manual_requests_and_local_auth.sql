ALTER TABLE emails
    ADD COLUMN user_id BIGINT,
    ADD COLUMN source VARCHAR(20) NOT NULL DEFAULT 'GMAIL',
    ADD COLUMN customer_email VARCHAR(255);

UPDATE emails e
SET user_id = gc.user_id
FROM gmail_connections gc
WHERE e.gmail_connection_id = gc.id;

ALTER TABLE emails
    ALTER COLUMN user_id SET NOT NULL,
    ALTER COLUMN gmail_connection_id DROP NOT NULL,
    ALTER COLUMN gmail_message_id DROP NOT NULL,
    DROP CONSTRAINT emails_connection_message_unique,
    ADD CONSTRAINT emails_user_id_fkey FOREIGN KEY (user_id) REFERENCES users (id) ON DELETE CASCADE,
    ADD CONSTRAINT emails_source_check CHECK (source IN ('GMAIL', 'MANUAL')),
    ADD CONSTRAINT emails_source_connection_check CHECK (
        (source = 'GMAIL' AND gmail_connection_id IS NOT NULL AND gmail_message_id IS NOT NULL)
        OR (source = 'MANUAL' AND gmail_connection_id IS NULL AND gmail_message_id IS NULL)
    );

CREATE UNIQUE INDEX emails_gmail_message_unique
    ON emails (gmail_connection_id, gmail_message_id)
    WHERE source = 'GMAIL';
CREATE INDEX emails_user_received_idx ON emails (user_id, email_received_at DESC, id DESC);

ALTER TABLE users
    ALTER COLUMN password_hash DROP NOT NULL,
    ADD COLUMN token_version BIGINT NOT NULL DEFAULT 1;

UPDATE users SET email = LOWER(BTRIM(email));
CREATE UNIQUE INDEX users_email_lower_unique ON users (LOWER(email));

CREATE TABLE auth_tokens
(
    id         BIGSERIAL PRIMARY KEY,
    user_id    BIGINT       NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    token_hash VARCHAR(64)  NOT NULL UNIQUE,
    token_type VARCHAR(24)  NOT NULL,
    expires_at TIMESTAMPTZ  NOT NULL,
    created_at TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    CONSTRAINT auth_tokens_type_check CHECK (token_type IN ('VERIFY_EMAIL', 'RESET_PASSWORD'))
);
CREATE INDEX auth_tokens_user_type_idx ON auth_tokens (user_id, token_type);

CREATE TABLE auth_rate_limits
(
    bucket_key        VARCHAR(180) PRIMARY KEY,
    window_started_at TIMESTAMPTZ NOT NULL,
    request_count     INTEGER     NOT NULL CHECK (request_count > 0)
);
