ALTER TABLE email_drafts
    ADD COLUMN quote_response_status VARCHAR(20),
    ADD CONSTRAINT email_drafts_quote_response_status_check
        CHECK (quote_response_status IS NULL OR quote_response_status IN ('ACCEPTED', 'REJECTED'));
