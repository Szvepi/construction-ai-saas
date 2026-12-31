ALTER TABLE email_drafts
    ADD COLUMN updated_at TIMESTAMPTZ;

UPDATE email_drafts
SET updated_at = created_at
WHERE updated_at IS NULL;

ALTER TABLE email_drafts
    ALTER COLUMN updated_at SET NOT NULL;

CREATE INDEX email_drafts_email_updated_idx
    ON email_drafts (email_id, updated_at DESC, id DESC);

ALTER TABLE emails
    ADD COLUMN updated_at TIMESTAMPTZ;

UPDATE emails
SET updated_at = email_received_at
WHERE updated_at IS NULL;

ALTER TABLE emails
    ALTER COLUMN updated_at SET NOT NULL;

CREATE INDEX emails_user_updated_idx
    ON emails (user_id, updated_at DESC, id DESC);

