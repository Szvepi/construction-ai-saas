# MIRA – Az okos asszisztens az építkezésen

Ultra-minimal AI email assistant for small construction companies (Hungary). MVP scaffold — business logic is
placeholder only.

## Stack

| Layer    | Tech                                           |
|----------|------------------------------------------------|
| Backend  | Spring Boot 3.3, Java 21, PostgreSQL 16, Redis |
| Frontend | Next.js 14 (App Router), Tailwind CSS          |
| AI       | Claude `claude-haiku-4-5` (not wired yet)      |
| Auth     | Stateless JWT (24h expiry)                     |
| Deploy   | Docker Compose + Caddy                         |

## Project layout

```
backend/          Spring Boot API (com.buildassist)
frontend/         Next.js app
deploy/           Caddy reverse proxy config
docker-compose.yml
.env.example
```

## Prerequisites

- Java 21 + Maven (local backend dev)
- Node.js 20+ (local frontend dev)
- Docker & Docker Compose (full stack)
- Anthropic API key
- SMTP credentials for account verification, password recovery, and quote delivery

Gmail is optional and disabled by default. Local email/password accounts, manual quote requests,
AI quote analysis, PDF previews, and central SMTP delivery work without Google OAuth credentials.
To test Gmail, set `GMAIL_ENABLED=true`, provide `GMAIL_CLIENT_ID`, `GMAIL_CLIENT_SECRET`,
`GMAIL_REDIRECT_URI`, and a 32-byte `TOKEN_ENCRYPTION_KEY`, then restart the backend. Set
`GMAIL_SYNC_ENABLED=true` as well to run background synchronization. Turning `GMAIL_ENABLED` off
and restarting disables Gmail endpoints and jobs without deleting stored connections or messages.
Re-enabling does not require a code change or database reset, but Google OAuth authorization and
any test-user/scope restrictions still apply; revoked or expired user consent must be renewed.
Google sign-in is not used: users always authenticate with their MIRA email/password.
The public landing page is available at `/`; its sign-in links lead to `/auth/login`.
The dashboard and other application pages still require authentication.

Configure `SMTP_HOST`, `SMTP_PORT`, `SMTP_USERNAME`, `SMTP_PASSWORD`, `AUTH_EMAIL_FROM`, and
`QUOTE_EMAIL_FROM` for verification/reset messages and quote delivery. Auth token lifetimes are
configurable using `AUTH_VERIFICATION_TOKEN_HOURS` and `AUTH_PASSWORD_RESET_TOKEN_MINUTES`.

## Quick start (local dev)

Backend and frontend run on your machine; only PostgreSQL and Redis run in Docker.

### 1. Environment

```bash
cp .env.example .env
# Edit .env with your secrets
```

Use **localhost** for DB/Redis in `.env` (defaults in `application.yml` match):

| Variable       | Local dev value                                |
|----------------|------------------------------------------------|
| `DATABASE_URL` | `jdbc:postgresql://localhost:5432/mira_dev` |
| `GMAIL_SYNC_WINDOW_MONTHS` | `6` (limits new Gmail imports; existing stored emails remain searchable) |
| `GMAIL_PROJECT_QUOTA_UNITS_PER_MINUTE` | `1200000` (must match this Google Cloud project's configured Gmail quota) |
| `GMAIL_USER_QUOTA_UNITS_PER_MINUTE` | `6000` (override for projects with a different per-user quota) |
| `GMAIL_QUOTA_SAFETY_MARGIN` | `0.2` (quota units held in reserve) |
| `GMAIL_GET_METADATA_QUOTA_UNITS` | `20` (Gmail `messages.get?format=metadata`) |
| `GMAIL_GET_FULL_QUOTA_UNITS` | `60` (Gmail `messages.get?format=full`) |
| `REDIS_HOST`   | `localhost`                                    |
| `REDIS_PORT`   | `6379`                                         |

The Docker `app` service overrides these to `postgres` / `redis` hostnames internally.

Email classification budgets are configurable independently of Gmail API quotas.
Defaults are 1,000 started AI calls per application per day, 150 per user per day,
five claims per scheduler run, and an estimated global cost ceiling of USD 10 per day.
Daily budget boundaries use UTC by default. The `EMAIL_CLASSIFICATION_*` variables
in `.env.example` control the limits, input/output token prices, model token limits,
fresh-email priority window, and metrics interval. The OpenAI token prices default
to USD 0.15 / 1M input tokens and USD 0.60 / 1M output tokens for the configured
`OPENAI_MODEL` (default `gpt-4o-mini`); update these values if the model or provider pricing changes.
The estimated daily cost ceiling reserves a conservative estimate before starting a model call,
then reconciles it to reported token usage (or a tokenizer estimate when usage is absent).
Because final provider usage and billing are known only after a response, tokenizer and price
differences or interrupted requests can make actual charges exceed the estimate; this is a
best-effort application budget, not a guaranteed provider-side hard spending cap. Queued emails
remain pending until capacity is available; hitting a daily limit is not counted as a
classification failure and does not consume an email retry attempt.

Classification uses a conservative AI-free prefilter only for explicit delivery-status
reports, explicit automatic-reply headers, or mailing-list messages with multiple
confirming headers (`List-Id`, `List-Unsubscribe`, and bulk or auto-generated evidence).
`noreply` senders and `List-Unsubscribe` alone are never sufficient. Each automatic
decision stores its rule ID on the email. Other messages, including web-form requests
and ambiguous marketing messages, continue to the AI. AI input is converted from HTML
to text, signatures and quoted history are separated, and the fresh message is favored
within the configured token limit; forwarded messages retain both ends of their text.
The original Gmail body is stored unchanged.

The database queue distinguishes `FRESH`, `HISTORICAL`, `RECLASSIFICATION`, and
`RETRY` work. Recent messages are prioritized, users are rotated by last claim time,
and aged work is ordered by enqueue time to prevent permanent starvation. Until
classification completes, an email has the `UNCLASSIFIED` category: it appears in
**Összes**, not **Egyéb**, with a pending, processing, or retry status. No extra Inbox
tab is added. Periodic `EMAIL_CLASSIFICATION_METRICS` and
`EMAIL_CLASSIFICATION_USER_METRICS` logs report counts, tokens, estimated USD cost,
queue size, processing delay, and limit hits without logging email content or addresses.
The Hungarian email fixtures use mocked model responses; their assertions verify
regressions and wiring, not real-model classification accuracy. Tests do not call the
paid OpenAI API.

Gmail API calls go through a Redis-coordinated quota limiter. It accounts for per-method
quota-unit costs, the configured project and per-user limits, a safety margin, and one
in-flight request per Gmail account. Configure the quota values from the actual Google
Cloud project; older projects may have different limits. The used methods cost 5 units
for `messages.list`, 20 for `messages.get?format=metadata`, 60 for
`messages.get?format=full`, 2 for `history.list`, 1 for `getProfile`, and 10 for
`drafts.create`; no `threads.get` call is used. Initial import is newest-first
within the six-month window and continues in the backend after the browser is closed.
Each background task advances one Gmail page, and the scheduler submits at most four
accounts at once so a backlog of older pages cannot fill an unbounded worker queue.
Rate-limit responses are checkpointed and resumed with `Retry-After`-aware exponential
backoff and jitter. After eight consecutive transient failures, a retry cycle is logged
as an operational error and automatically resumes after the capped 15-minute delay
(or a longer Gmail `Retry-After`, if supplied);
successful progress resets the retry counter. Authentication failures wait for Gmail
reconnection instead. Gmail `messages.get` requests use one `format=full` fetch per new
message, which includes the metadata needed for filtering and categorization.

The six-month initial query is restricted to `label:INBOX category:primary`, excluding
Promotions, Social, Updates, spam, and trash; archived and Sent messages are not part of
this inbox import. The Gmail `nextPageToken` is the authoritative continuation marker:
short pages, already-imported IDs, and `resultSizeEstimate` do not end a scan. A page
checkpoint advances only after every returned ID was imported or explicitly skipped and
the database writes succeeded. Invalid or interrupted pages leave the current token in
place so a retry can safely resume without duplicating stored messages.

Sync events (`SYNC_STARTED`, page request/receipt/save, message skip/failure, retry,
resume, completion, and failure) are written to the Spring Boot console at INFO/WARN/
ERROR. The logs include the Gmail connection ID and cursor-presence/offset state, but
never full page tokens, message content, addresses, or OAuth tokens. A completed
six-month initial import is reported separately from a later History refresh that found
no new messages.

### 2. Database & Redis (Docker)

```bash
docker compose up -d postgres redis
```

Exposed on the host (bind `127.0.0.1` only):

- PostgreSQL → `localhost:5432` (override with `POSTGRES_PORT`)
- Redis → `localhost:6379` (override with `REDIS_PORT`)

Verify:

```bash
docker compose ps
# psql: docker compose exec postgres psql -U buildassist -d mira_dev
# redis: docker compose exec redis redis-cli ping
```

### 3. Backend

```bash
cd backend
mvn spring-boot:run
```

Windows (loads `.env` automatically):

```powershell
.\scripts\run-backend.ps1
```

Or set env vars in your IDE run configuration from the root `.env` file.

API: `http://localhost:8080` — Swagger: `http://localhost:8080/swagger-ui.html`

### 4. Frontend

```bash
cd frontend
npm install
npm run dev
```

App: `http://localhost:3000`

## Docker Compose (full stack)

```bash
cp .env.example .env
# Set DOMAIN, secrets, Gmail, OpenAi keys

docker compose up --build
```

Caddy serves the frontend on `/` and proxies `/api/*` to the backend.

## API routes

| Method | Path                                     | Purpose                  |
|--------|------------------------------------------|--------------------------|
| POST   | `/api/auth/register`                     | Register; sends verification email |
| POST   | `/api/auth/login`                        | Email/password login → JWT |
| POST   | `/api/auth/verify-email`                 | Confirm email             |
| POST   | `/api/auth/resend-verification`           | Resend confirmation email |
| POST   | `/api/auth/forgot-password`              | Request password reset    |
| POST   | `/api/auth/reset-password`               | Set a new password        |
| GET    | `/api/features`                          | Read enabled app features |
| POST   | `/api/emails/manual`                     | Create a manual quote request |
| GET    | `/api/gmail/connect`                     | Optional Gmail OAuth URL (requires `GMAIL_ENABLED=true`) |
| GET    | `/api/gmail/callback`                    | Optional Gmail OAuth callback |
| GET    | `/api/gmail/status`                      | Optional Gmail connection status |
| GET    | `/api/emails`                            | List emails              |
| GET    | `/api/emails/{id}`                       | Email detail             |
| POST   | `/api/emails/refresh`                    | Fetch last 50 from Gmail (when enabled) |
| POST   | `/api/emails/{id}/drafts/generate`       | Claude draft             |
| PUT    | `/api/emails/{id}/drafts/{draftId}`      | Save draft               |
| POST   | `/api/drafts/analyze/{emailId}`          | AI quote analysis and requested-work coverage |
| POST   | `/api/drafts/{draftId}/save`             | Save quote lines and notes |
| GET    | `/api/drafts/{draftId}/coverage`         | Read current quote coverage and unresolved checks |
| PUT    | `/api/drafts/{draftId}/coverage/{issueId}` | Persist a coverage decision and current quote |
| POST   | `/api/drafts/{draftId}/finalize`         | Send quote email with PDF; unresolved checks require `confirmIncomplete: true` |
| POST   | `/api/drafts/{draftId}/preview`          | Save quote and render its PDF preview |

The quote analysis response includes `coverageItems`, `coverageWarnings`, and `analysisFresh`. Coverage decisions are stored per draft and recognized work. A `coverageItems` entry can be marked `INCLUDED`, `NEEDS_REVIEW`, `MISSING`, or `EXCLUDED`; an included user decision is linked to a line item ID and its scope fingerprint. The finalize endpoint recalculates unresolved checks from the saved draft before sending the quote email and requires explicit confirmation when unresolved checks remain.

Quote emails are sent through the centrally configured SMTP account, not through the user's Gmail connection. Configure `SMTP_HOST`, `SMTP_PORT`, `SMTP_USERNAME`, `SMTP_PASSWORD`, and `QUOTE_EMAIL_FROM` in the environment. `QUOTE_EMAIL_FROM` defaults to `noreply@mira.hu`; the SMTP account must be authorized to send from that address. STARTTLS is enabled and required by default and can be configured with `SMTP_STARTTLS_ENABLE` and `SMTP_STARTTLS_REQUIRED`.

The registration and recovery endpoints rate-limit requests. Verification and password-reset tokens
are single-use, short-lived, and stored as hashes; password changes invalidate existing JWTs. Manual
requests belong directly to the authenticated user and do not require or create a Gmail connection.
The customer email address may be added when creating a request or edited before central SMTP send.

## Database

The current schema is created by the Flyway migrations in `backend/src/main/resources/db/migration/`. Hibernate uses `ddl-auto: validate`; schema creation and updates are owned by Flyway, not by Hibernate.

The current schema includes `users`, `gmail_connections`, `emails`, `email_drafts`, `auth_tokens`, `auth_rate_limits`, `company_profiles`, `catalog_items`, and `email_classification_daily_budget`. Later migrations add direct email ownership/source, local authentication, Gmail backfill/history/retry state, email classification state, company tax/VAT settings, catalog pricing and calculation configuration, and snapshot-backed draft, coverage, fingerprint, and optimistic-version fields. `email_drafts.quote_snapshot` is the sole quote-line/work representation. The old `line_items`, `unmapped_requests`, `requested_work_items`, and `catalog_items.calculation_strategy` columns are not part of this schema.

The consolidation into V1 and the development-database rebuild were intentional. The supported migration chain is the current V1 followed by V2; do not restore superseded migrations or rewrite applied history. A database with a different migration history needs a separately planned forward-only migration, not Flyway repair, clean, or an ad hoc reset.

### Create a clean local database

The commands below create the `mira_dev` database and do not drop or reset an existing database. If the name already exists, stop and inspect it rather than deleting it.

```powershell
docker compose up -d postgres redis
docker compose exec -T postgres psql -U buildassist -d postgres -v ON_ERROR_STOP=1 `
  -c "CREATE DATABASE mira_dev OWNER buildassist;"
$env:DATABASE_URL = "jdbc:postgresql://localhost:5432/mira_dev"
mvn -f backend\pom.xml spring-boot:run
```

Flyway applies V1 and subsequent migrations at startup and Hibernate validates the resulting schema. To apply the optional development catalog fixture, first register and verify an email/password account so the application creates a local user, then run the fixture against this database with that user's email:

```powershell
$seedEmail = Read-Host "Verified account email used for local sign-in"
$seed = Get-Content backend\src\test\resources\db\seed\phase4_catalog_seed.sql -Raw
$seed | docker compose exec -T postgres psql -U buildassist -d mira_dev `
  -v ON_ERROR_STOP=1 -v "seed_email=$seedEmail"
```

The fixture explicitly adds 14 net-priced paving, painting, and electrical catalog items only to the selected existing user's catalog. These prices and defaults (including 15 cm crushed-stone thickness and paint coverage/package-size settings) are development examples, not real contractor prices. First register and verify an account at `http://localhost:3000`; then run the fixture against `mira_dev`, passing that account's email as `seed_email`. It is not run at application startup; repeated runs do not add another copy of a fixture item with the same name.

### Backend tests

The `test` Spring profile connects only to `jdbc:postgresql://localhost:5432/mira_test`
using the isolated `mira_test_ai_classification_v3` schema, requires explicit
`TEST_DATABASE_USERNAME` and `TEST_DATABASE_PASSWORD`, and runs Flyway with Hibernate schema
validation. It does not use `DATABASE_URL` or fall back to `mira_dev`; the separate schema also
keeps any older test-schema migration history untouched.

```powershell
$env:TEST_DATABASE_USERNAME = "<test-only-role>"
$env:TEST_DATABASE_PASSWORD = "<test-only-password>"
mvn -f backend\pom.xml '-Dspring.profiles.active=test' test
```

The current Flyway chain is the consolidated `V1__init_schema.sql` followed by
`V2__classification_optimization.sql`; a V3 can follow for future changes. Do not edit an
applied migration, run Flyway `repair` or `clean`, or reset a database to work around a
validation mismatch. The test profile uses its isolated schema instead of changing an
existing schema.

### Manual verification: quote coverage and email sending

1. Analyze a quote-request email for 45 m² of paving and add a separate 15 m² sidewalk in the supplementary notes. With the `WASTE_PERCENTAGE_10` strategy, a 49.5 m² paving line should still cover the 45 m² request, while the separate 15 m² sidewalk remains under review; confirm that each work shows its source.
2. Add a missing work from the coverage panel. Confirm its name is prefilled, any quantity is shown only when the analysis returned one, and its unit price starts at zero for manual entry.
3. Select an existing quote line for “Másik tétel tartalmazza,” exclude a work, and leave another for review. Save, reload the email, and confirm that all three decisions persist.
4. Change or delete a linked line and confirm that its prior coverage decision becomes review-required. Change supplementary notes without reanalysis and confirm that the analysis is marked stale; reanalysis should replace the work list with fresh IDs and clear old decisions for that new analysis.
5. Save and preview while checks remain unresolved. Start quote email sending and verify the accessible confirmation dialog lists the current unresolved checks. Return to the quote and confirm edits are preserved; confirm sending and verify the customer receives a central-sender email with the PDF attached.
6. Repeat the send action after success and verify the UI prevents another send. Verify an API finalize call without `confirmIncomplete: true` is rejected when any check remains unresolved.

Activate paid users manually: `UPDATE users SET is_active = true WHERE email = '...';`

## Hardcoded MVP constants

- Claude model: `claude-haiku-4-5`
- Max emails per refresh: `50`
- JWT expiry: `24` hours
- Email sync: manual refresh only

## Security checklist (implement next)

- [ ] BCrypt password hashing in `AuthService`
- [ ] AES-256-GCM for Gmail tokens in `TokenEncryptionService`
- [ ] `is_active` gate on login
- [ ] CORS via `CORS_ALLOWED_ORIGINS`
- [ ] JWT secret from env (min 32 chars)

## License

Private — solo MVP project.
