ALTER TABLE emails
    DROP CONSTRAINT emails_classification_queue_type_check,
    ADD CONSTRAINT emails_classification_queue_type_check
        CHECK (classification_queue_type IN ('FRESH', 'HISTORICAL', 'RECLASSIFICATION', 'RETRY', 'MANUAL')),
    DROP CONSTRAINT emails_classification_origin_check,
    ADD CONSTRAINT emails_classification_origin_check
        CHECK (classification_origin IN ('FRESH', 'HISTORICAL', 'RECLASSIFICATION', 'MANUAL'));
