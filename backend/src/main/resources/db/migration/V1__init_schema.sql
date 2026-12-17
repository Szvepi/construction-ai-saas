CREATE EXTENSION IF NOT EXISTS pg_trgm;

CREATE TABLE users
(
    id                    BIGSERIAL PRIMARY KEY,
    email                 VARCHAR(255) NOT NULL UNIQUE,
    password_hash         VARCHAR(255),
    is_active             BOOLEAN      NOT NULL DEFAULT FALSE,
    token_version         BIGINT       NOT NULL DEFAULT 1,
    primary_trade_profile VARCHAR(32),
    created_at    TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    CONSTRAINT users_primary_trade_profile_check CHECK (
        primary_trade_profile IS NULL
        OR primary_trade_profile IN (
            'PAVING',
            'ELECTRICAL',
            'PAINTING',
            'PLUMBING',
            'MASONRY',
            'TILING',
            'GENERAL'
        )
    )
);

CREATE TABLE gmail_connections
(
    id                              BIGSERIAL PRIMARY KEY,
    user_id                         BIGINT       NOT NULL UNIQUE REFERENCES users (id) ON DELETE CASCADE,
    gmail_address                   VARCHAR(255) NOT NULL,
    access_token_encrypted          TEXT         NOT NULL,
    refresh_token_encrypted         TEXT         NOT NULL,
    token_expires_at                TIMESTAMPTZ  NOT NULL,
    backfill_page_token             TEXT,
    backfill_query                  TEXT,
    backfill_completed              BOOLEAN      NOT NULL DEFAULT FALSE,
    backfill_lock_id                UUID,
    backfill_lock_until             TIMESTAMPTZ,
    backfill_cutoff                 TIMESTAMPTZ,
    backfill_policy_months          INTEGER,
    history_sync_cursor             TEXT,
    history_sync_phase              VARCHAR(32),
    history_sync_baseline_id        TEXT,
    history_sync_cutoff             TIMESTAMPTZ,
    history_sync_policy_months      INTEGER,
    history_sync_query              TEXT,
    history_sync_page_token         TEXT,
    history_sync_pending_page_token TEXT,
    history_sync_pending_history_id TEXT,
    history_sync_message_ids        TEXT,
    history_sync_message_offset     INTEGER      NOT NULL DEFAULT 0,
    history_sync_lock_id            UUID,
    history_sync_lock_until         TIMESTAMPTZ,
    gmail_sync_retry_at             TIMESTAMPTZ,
    gmail_sync_retry_attempts       INTEGER      NOT NULL DEFAULT 0,
    gmail_sync_retry_exhausted      BOOLEAN      NOT NULL DEFAULT FALSE,
    gmail_sync_auth_required        BOOLEAN      NOT NULL DEFAULT FALSE,
    gmail_sync_auth_error_category  VARCHAR(64),
    gmail_sync_auth_required_at     TIMESTAMPTZ,
    CONSTRAINT gmail_connections_backfill_policy_months_check
        CHECK (backfill_policy_months IS NULL OR backfill_policy_months > 0),
    CONSTRAINT gmail_connections_history_policy_months_check
        CHECK (history_sync_policy_months IS NULL OR history_sync_policy_months > 0),
    CONSTRAINT gmail_connections_history_message_offset_check
        CHECK (history_sync_message_offset >= 0),
    CONSTRAINT gmail_connections_sync_retry_attempts_check
        CHECK (gmail_sync_retry_attempts >= 0)
);

CREATE TABLE emails
(
    id                             BIGSERIAL PRIMARY KEY,
    user_id                        BIGINT       NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    source                         VARCHAR(20)  NOT NULL DEFAULT 'GMAIL',
    customer_email                 VARCHAR(255),
    gmail_connection_id            BIGINT REFERENCES gmail_connections (id) ON DELETE CASCADE,
    gmail_message_id               VARCHAR(255),
    subject                        VARCHAR(500),
    from_address                   VARCHAR(255),
    body_text                      TEXT,
    email_received_at              TIMESTAMPTZ  NOT NULL,
    synced_at                      TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    is_replied                     BOOLEAN      NOT NULL DEFAULT FALSE,
    category                       VARCHAR(50)  NOT NULL DEFAULT 'OTHER',
    classification_metadata        TEXT,
    classification_status          VARCHAR(20)  NOT NULL DEFAULT 'LEGACY',
    classification_source          VARCHAR(20)  NOT NULL DEFAULT 'LEGACY',
    classification_version         VARCHAR(32),
    classification_reason          VARCHAR(500),
    classification_evidence        VARCHAR(500),
    classification_attempts        INTEGER      NOT NULL DEFAULT 0,
    classification_retry_at        TIMESTAMPTZ,
    classification_last_attempt_at TIMESTAMPTZ,
    classification_queue_type      VARCHAR(24)  NOT NULL DEFAULT 'HISTORICAL',
    classification_origin          VARCHAR(24)  NOT NULL DEFAULT 'HISTORICAL',
    classification_rule_id         VARCHAR(64),
    classification_queued_at       TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    classification_started_at      TIMESTAMPTZ,
    classification_completed_at    TIMESTAMPTZ,
    classification_active_attempt_id BIGINT,
    CONSTRAINT emails_source_check CHECK (source IN ('GMAIL', 'MANUAL')),
    CONSTRAINT emails_source_connection_check CHECK (
        (source = 'GMAIL' AND gmail_connection_id IS NOT NULL AND gmail_message_id IS NOT NULL)
        OR (source = 'MANUAL' AND gmail_connection_id IS NULL AND gmail_message_id IS NULL)
    ),
    CONSTRAINT emails_category_check
        CHECK (category IN ('QUOTE_REQUEST', 'SPAM', 'OTHER', 'CLASSIFICATION_REVIEW', 'UNCLASSIFIED')),
    CONSTRAINT emails_classification_status_check
        CHECK (classification_status IN ('PENDING', 'RETRY', 'PROCESSING', 'CLASSIFIED', 'REVIEW', 'FAILED', 'LEGACY')),
    CONSTRAINT emails_classification_source_check
        CHECK (classification_source IN ('PENDING', 'AI', 'RULE', 'MANUAL', 'LEGACY')),
    CONSTRAINT emails_classification_queue_type_check
        CHECK (classification_queue_type IN ('FRESH', 'HISTORICAL', 'RECLASSIFICATION', 'RETRY', 'MANUAL')),
    CONSTRAINT emails_classification_origin_check
        CHECK (classification_origin IN ('FRESH', 'HISTORICAL', 'RECLASSIFICATION', 'MANUAL')),
    CONSTRAINT emails_classification_attempts_check CHECK (classification_attempts >= 0)
);

CREATE UNIQUE INDEX emails_gmail_message_unique
    ON emails (gmail_connection_id, gmail_message_id)
    WHERE source = 'GMAIL';

CREATE TABLE email_drafts
(
    id                      BIGSERIAL PRIMARY KEY,
    draft_version           BIGINT      NOT NULL DEFAULT 0,
    email_id                BIGINT      NOT NULL REFERENCES emails (id) ON DELETE CASCADE,
    draft_body              TEXT        NOT NULL,
    client_name             VARCHAR(255),
    additional_notes        TEXT,
    include_additional_notes BOOLEAN     NOT NULL DEFAULT FALSE,
    status                  VARCHAR(20) NOT NULL DEFAULT 'DRAFT',
    created_at              TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    sent_at                 TIMESTAMPTZ,
    review_warnings         TEXT,
    coverage_decisions      TEXT,
    acknowledged_warnings   TEXT,
    analysis_fingerprint    VARCHAR(64),
    quote_snapshot          TEXT,
    quote_response_status   VARCHAR(20),
    CONSTRAINT email_drafts_status_check
        CHECK (status IN ('DRAFT', 'PENDING_REVIEW', 'READY', 'SENT')),
    CONSTRAINT email_drafts_quote_snapshot_object_check
        CHECK (quote_snapshot IS NULL OR jsonb_typeof(quote_snapshot::jsonb) = 'object'),
    CONSTRAINT email_drafts_draft_version_check CHECK (draft_version >= 0),
    CONSTRAINT email_drafts_quote_response_status_check
        CHECK (quote_response_status IS NULL OR quote_response_status IN ('ACCEPTED', 'REJECTED'))
);

CREATE TABLE company_profiles
(
    id             BIGSERIAL PRIMARY KEY,
    user_id        BIGINT       NOT NULL UNIQUE REFERENCES users (id) ON DELETE CASCADE,
    company_name   VARCHAR(255) NOT NULL,
    legal_form     VARCHAR(255) NOT NULL,
    tax_number     VARCHAR(255) NOT NULL,
    eu_tax_number  VARCHAR(255),
    country        VARCHAR(100) NOT NULL DEFAULT 'Magyarország',
    postal_code    VARCHAR(255) NOT NULL,
    city           VARCHAR(255) NOT NULL,
    street_name    VARCHAR(255) NOT NULL,
    street_type    VARCHAR(100) NOT NULL,
    house_number   VARCHAR(50)  NOT NULL,
    building       VARCHAR(100),
    staircase      VARCHAR(100),
    floor_number   VARCHAR(50),
    door           VARCHAR(50),
    offeror_name   VARCHAR(255),
    offeror_phone  VARCHAR(100),
    contact_email  VARCHAR(320),
    vat_registered BOOLEAN      NOT NULL DEFAULT FALSE,
    tax_regime     VARCHAR(32)  NOT NULL DEFAULT 'AAM',
    vat_rate       NUMERIC(5, 2),
    offer_terms    TEXT         DEFAULT (
        'Ajánlatunk a megküldéstől számított 15 naptári napig érvényes.' || E'\n\n' ||
        'Az ajánlatot a rendelkezésünkre bocsátott információk, a megadott mennyiségek és az ismert műszaki követelmények alapján állítottuk össze.' || E'\n\n' ||
        'A helyszíni adottságok, a tényleges mennyiségek vagy a műszaki tartalom változása esetén az ajánlat módosítása válhat szükségessé. Az esetleges változásokat a kivitelezés megkezdése előtt egyeztetjük a megrendelővel.'),
    CONSTRAINT company_profiles_tax_regime_check
        CHECK (tax_regime IN ('AAM', 'VAT_REGISTERED', 'REVERSE_CHARGE_UNSUPPORTED')),
    CONSTRAINT company_profiles_vat_rate_check
        CHECK (vat_rate IS NULL OR (vat_rate > 0 AND vat_rate <= 100)),
    CONSTRAINT company_profiles_tax_rate_pair_check
        CHECK (tax_regime = 'VAT_REGISTERED' OR vat_rate IS NULL)
);

CREATE TABLE catalog_items
(
    id                         BIGSERIAL PRIMARY KEY,
    user_id                    BIGINT         NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    name                       VARCHAR(255)   NOT NULL,
    unit_price                 NUMERIC(10, 2) NOT NULL,
    unit                       VARCHAR(50)    NOT NULL,
    created_at                 TIMESTAMPTZ    NOT NULL DEFAULT NOW(),
    item_type                  VARCHAR(20)    NOT NULL DEFAULT 'OTHER',
    net_procurement_unit_cost  NUMERIC(12, 2),
    estimated_own_labor_unit_cost NUMERIC(12, 2),
    calculation_config         TEXT,
    CONSTRAINT catalog_items_item_type_check
        CHECK (item_type IN ('MATERIAL', 'LABOR', 'COMBINED', 'OTHER')),
    CONSTRAINT catalog_items_non_negative_prices_check
        CHECK (unit_price >= 0
            AND (net_procurement_unit_cost IS NULL OR net_procurement_unit_cost >= 0)
            AND (estimated_own_labor_unit_cost IS NULL OR estimated_own_labor_unit_cost >= 0)),
    CONSTRAINT catalog_items_costs_match_type_check
        CHECK ((item_type IN ('LABOR', 'OTHER') AND net_procurement_unit_cost IS NULL)
            OR item_type IN ('MATERIAL', 'COMBINED')),
    CONSTRAINT catalog_items_labor_cost_match_type_check
        CHECK ((item_type IN ('MATERIAL', 'OTHER') AND estimated_own_labor_unit_cost IS NULL)
            OR item_type IN ('LABOR', 'COMBINED')),
    CONSTRAINT catalog_items_calculation_config_object_check
        CHECK (calculation_config IS NULL OR jsonb_typeof(calculation_config::jsonb) = 'object')
);

CREATE INDEX idx_emails_gmail_connection ON emails (gmail_connection_id);
CREATE INDEX idx_emails_email_received_at ON emails (email_received_at DESC);
CREATE INDEX idx_emails_category ON emails (category);
CREATE INDEX emails_user_received_idx ON emails (user_id, email_received_at DESC, id DESC);
CREATE INDEX idx_gmail_connections_sync_retry
    ON gmail_connections (gmail_sync_retry_at)
    WHERE gmail_sync_retry_at IS NOT NULL;
CREATE INDEX idx_email_drafts_email_id ON email_drafts (email_id);
CREATE INDEX idx_catalog_items_user_id ON catalog_items (user_id);
CREATE INDEX idx_emails_classification_due
    ON emails (classification_status, classification_retry_at, email_received_at, id);
CREATE INDEX idx_emails_classification_queue
    ON emails (classification_status, classification_queue_type, classification_queued_at, email_received_at, id);
CREATE INDEX idx_emails_connection_received_id
    ON emails (gmail_connection_id, email_received_at DESC, id DESC);
CREATE INDEX idx_emails_connection_category_received_id
    ON emails (gmail_connection_id, category, email_received_at DESC, id DESC);
CREATE INDEX idx_email_drafts_email_created_id
    ON email_drafts (email_id, created_at DESC, id DESC);
CREATE INDEX idx_emails_subject_trgm ON emails USING GIN (LOWER(subject) gin_trgm_ops);
CREATE INDEX idx_emails_from_address_trgm ON emails USING GIN (LOWER(from_address) gin_trgm_ops);

CREATE TABLE email_classification_daily_budget
(
    budget_date DATE PRIMARY KEY,
    attempts    INTEGER NOT NULL DEFAULT 0 CHECK (attempts >= 0),
    successful_calls INTEGER NOT NULL DEFAULT 0 CHECK (successful_calls >= 0),
    failed_calls INTEGER NOT NULL DEFAULT 0 CHECK (failed_calls >= 0),
    classification_failures INTEGER NOT NULL DEFAULT 0 CHECK (classification_failures >= 0),
    prefiltered_emails INTEGER NOT NULL DEFAULT 0 CHECK (prefiltered_emails >= 0),
    input_tokens BIGINT NOT NULL DEFAULT 0 CHECK (input_tokens >= 0),
    output_tokens BIGINT NOT NULL DEFAULT 0 CHECK (output_tokens >= 0),
    estimated_cost_usd NUMERIC(18, 9) NOT NULL DEFAULT 0 CHECK (estimated_cost_usd >= 0),
    limit_hits INTEGER NOT NULL DEFAULT 0 CHECK (limit_hits >= 0)
);

CREATE TABLE email_classification_user_daily_budget
(
    budget_date              DATE           NOT NULL,
    user_id                  BIGINT         NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    attempts                 INTEGER        NOT NULL DEFAULT 0 CHECK (attempts >= 0),
    successful_calls         INTEGER        NOT NULL DEFAULT 0 CHECK (successful_calls >= 0),
    failed_calls             INTEGER        NOT NULL DEFAULT 0 CHECK (failed_calls >= 0),
    classification_failures INTEGER        NOT NULL DEFAULT 0 CHECK (classification_failures >= 0),
    prefiltered_emails       INTEGER        NOT NULL DEFAULT 0 CHECK (prefiltered_emails >= 0),
    input_tokens             BIGINT         NOT NULL DEFAULT 0 CHECK (input_tokens >= 0),
    output_tokens            BIGINT         NOT NULL DEFAULT 0 CHECK (output_tokens >= 0),
    estimated_cost_usd       NUMERIC(18, 9) NOT NULL DEFAULT 0 CHECK (estimated_cost_usd >= 0),
    limit_hits               INTEGER        NOT NULL DEFAULT 0 CHECK (limit_hits >= 0),
    last_claimed_at          TIMESTAMPTZ,
    PRIMARY KEY (budget_date, user_id)
);

CREATE TABLE email_classification_ai_attempt
(
    id                 BIGSERIAL PRIMARY KEY,
    email_id           BIGINT         NOT NULL REFERENCES emails (id) ON DELETE CASCADE,
    user_id            BIGINT         NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    budget_date        DATE           NOT NULL,
    attempt_number     INTEGER        NOT NULL CHECK (attempt_number > 0),
    queue_type         VARCHAR(24)    NOT NULL
        CHECK (queue_type IN ('FRESH', 'HISTORICAL', 'RECLASSIFICATION', 'RETRY')),
    origin_type        VARCHAR(24)    NOT NULL
        CHECK (origin_type IN ('FRESH', 'HISTORICAL', 'RECLASSIFICATION')),
    outcome            VARCHAR(16)    NOT NULL
        CHECK (outcome IN ('STARTED', 'SUCCEEDED', 'FAILED', 'STALE')),
    input_tokens       INTEGER        NOT NULL DEFAULT 0 CHECK (input_tokens >= 0),
    output_tokens      INTEGER        NOT NULL DEFAULT 0 CHECK (output_tokens >= 0),
    estimated_cost_usd NUMERIC(18, 9) NOT NULL DEFAULT 0 CHECK (estimated_cost_usd >= 0),
    usage_reported     BOOLEAN        NOT NULL DEFAULT FALSE,
    failure_category   VARCHAR(64),
    started_at         TIMESTAMPTZ    NOT NULL DEFAULT NOW(),
    completed_at       TIMESTAMPTZ
);

CREATE INDEX idx_email_classification_user_budget_fairness
    ON email_classification_user_daily_budget (budget_date, last_claimed_at, user_id);
CREATE INDEX idx_email_classification_ai_attempt_user_date
    ON email_classification_ai_attempt (user_id, budget_date, outcome);
CREATE INDEX idx_email_classification_ai_attempt_email
    ON email_classification_ai_attempt (email_id, started_at DESC);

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
