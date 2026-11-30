# AGENTS — Guide for coding agents (concise)

Checklist for an agent starting work
- Inspect `backend/src/main/java/com/buildassist/service` → implement missing service methods (see below)
- Load env and run backend: `cd backend && mvn spring-boot:run` or on Windows `./scripts/run-backend.ps1`
- Start PostgreSQL+Redis for local dev: `docker compose up -d postgres redis`
- Run frontend: `cd frontend && npm install && npm run dev`

Big-picture architecture (what matters quickly)
- Backend: Spring Boot API (package com.buildassist). Controllers are thin and delegate to services in `backend/src/main/java/com/buildassist/service`.
- Frontend: Next.js (App Router). It uses `frontend/lib/api.ts` which calls `${API_BASE_URL}/...` (configured by `NEXT_PUBLIC_API_URL`).
- Proxy/deploy: `deploy/Caddyfile` routes `/api/*` → backend (`app:8080`) and `/` → frontend. `docker-compose.yml` wires services and sets `DATABASE_URL`, `REDIS_HOST` for containers.

Where to implement AI / Gmail work (high-impact files)
- **Local authentication**: `AuthService` handles email/password registration, email verification, login, and password recovery. Tokens are stored hashed in `auth_tokens`; login issues JWTs.
- **Optional Gmail integration**: `GmailService` contains the separate Gmail connect/callback/status flow. Gmail is disabled by default; `GMAIL_ENABLED=true` enables it after restart, and `GMAIL_SYNC_ENABLED=true` enables background sync. Google sign-in is not used.
 - Claude integration: `backend/src/main/java/com/buildassist/service/ClaudeService.java` — implement `generateReplyDraft(String subject, String fromAddress, String bodyText)`. Use the Anthropic API key configured at `app.anthropic.api-key`.
   Note: the current `AppProperties.Anthropic` only exposes an `apiKey` (no model field). If you need to select a model, add a `model` property to `AppProperties.Anthropic` and `application.yml`, or hardcode a model name when calling the Anthropic API.
- Draft orchestration: `DraftService.generateDraft(Long userId, Long emailId)` → call `ClaudeService`, query email via repositories, create `email_drafts` record, return `GenerateDraftResponse`.
- Email fetch & list: `EmailService` lists direct user-owned `Email` rows; Gmail sync persists imported rows with their direct owner and `GMAIL` source.

Note on Gmail integration details:
- Gmail access tokens are encrypted in `gmail_connections`; `GmailTokenProvider` refreshes them for background sync. Gmail endpoints and scheduled jobs must be guarded by `GmailFeatureGate`.
- The Gmail OAuth connect flow is separate from application authentication. Gmail scopes are assembled in `GmailService`; enabling the flag does not enable Google sign-in or bypass Google consent/review requirements.

Key conventions & patterns to follow
- DTOs are Java records under `backend/src/main/java/com/buildassist/dto` (e.g. `DraftDtos`, `EmailDtos`). Return shapes are strict — change controllers only when DTOs change.
- Controllers throw no logic; business code lives in services. Many services currently throw `UnsupportedOperationException` — implement there.
- Auth: JWT subject is the numeric userId (Long), with a user token-version claim for revocation. `JwtAuthenticationFilter` verifies the active user and token version on requests; use `SecurityUtils.currentUserId()` in services to get the caller id.
- Token encryption: plaintext Gmail tokens must be encrypted using `TokenEncryptionService` and `app.encryption.aes-key` from `application.yml`.
- Repository access: Use Spring Data JPA repositories (auto-wired in services) — e.g. `UserRepository`, `GmailConnectionRepository`, `EmailRepository`, `EmailDraftRepository`. Methods like `findByUserId()` return `Optional<T>`.
- Error handling: `GlobalExceptionHandler` in `controller/` catches Spring exceptions and returns proper HTTP codes. Custom exceptions (validation, auth) should be thrown from services; the handler maps them to 400/401/404 responses.

Important config & runtime notes
- All runtime config lives in `backend/src/main/resources/application.yml` and is overridable from `.env` (project root). Important keys:
  - `app.anthropic.api-key` (ANTHROPIC_API_KEY)
  - `app.gmail.client-id` / `client-secret` / `redirect-uri` (legacy OAuth)
  - `app.encryption.aes-key` (32-byte key expected)
  - `app.jwt.secret` (must be at least 32 chars for HMAC signing)
  - `app.auth.from-address`, verification/reset token lifetimes (AUTH_EMAIL_FROM, AUTH_VERIFICATION_TOKEN_HOURS, AUTH_PASSWORD_RESET_TOKEN_MINUTES)
  - `app.gmail.enabled` (GMAIL_ENABLED, defaults false), `app.gmail.sync-enabled` (GMAIL_SYNC_ENABLED), optional Gmail OAuth credentials, and the 32-byte token encryption key when Gmail is enabled
- Swagger UI: `http://localhost:8080/swagger-ui.html` exposes controllers/DTOs for quick inspection.

Data model & persistence pointers
- Flyway migrations begin at `V1__init_schema.sql`; `V5` adds direct email ownership/source, local auth tokens, and persistent auth rate-limit buckets.
- `GmailConnection` entity maps encrypted tokens to the `gmail_connections` row. `email_drafts` status CHECK allows only `DRAFT` or `SENT`.

Examples (API surfaces agents will call or extend)
- Generate draft: POST /api/emails/{emailId}/drafts/generate → implemented by `DraftController.generate` → implement `DraftService.generateDraft(userId,emailId)` to return `DraftDtos.GenerateDraftResponse`.
- Manual quote request: POST `/api/emails/manual` creates a user-owned `MANUAL` source email; the same analysis/review/PDF workflow applies.
- Final quote delivery uses the centrally configured SMTP account, not the user's Gmail.

Debugging & dev workflow tips
- Use `./scripts/run-backend.ps1` on Windows to load `.env` into process env before `mvn spring-boot:run`.
- For containerized full-stack: `docker compose up --build` (root). Caddy will route frontend and API as in `deploy/Caddyfile`.
- Use Swagger for request/response examples and to verify security constraints (some routes are public — e.g. `/api/auth/**`, `/api/gmail/callback`).
- Testing: Unit test services in `backend/src/test/java/com/buildassist/service/` using `@DataJpaTest` + repositories or `@SpringBootTest` for integration. Mock external calls (Gmail, Anthropic) with `@MockBean`.
- Logging: Use Spring's `@Slf4j` logger or `LoggerFactory`. No structured logging configured yet; logs output to console in dev.

Current product flows to preserve
1. Email/password registration → email verification → login/JWT; password reset invalidates existing JWTs.
2. Manual request creation → analysis → contractor review → PDF preview → central SMTP delivery.
3. Optional Gmail connect, inbox import, and background synchronization when enabled.
4. Keep Gmail endpoints and background work unavailable when `GMAIL_ENABLED=false`; do not require Google credentials or a token-encryption key in that mode.

Files to open first (fast scan)
- `backend/src/main/java/com/buildassist/service/ClaudeService.java`
- `backend/src/main/java/com/buildassist/service/DraftService.java`
- `backend/src/main/resources/application.yml`
- `backend/src/main/resources/db/migration/V1__init_schema.sql`
- `frontend/lib/api.ts` and `frontend/lib/config.ts`
 - `backend/src/main/java/com/buildassist/service/GmailService.java` (token retrieval, legacy callback)
 - `backend/src/main/java/com/buildassist/service/TokenEncryptionService.java` (AES-GCM encryption/decryption)
 - `backend/src/main/java/com/buildassist/service/AuthService.java` (email/password auth and one-use account tokens)

Data access patterns (models & repositories)
- **Models**: `User`, `GmailConnection`, `Email`, `EmailDraft` in `backend/src/main/java/com/buildassist/model/`
- **Repositories** (Spring Data JPA interfaces in `backend/.../repository/`):
  - `UserRepository.findById(Long)` → `Optional<User>`
  - `GmailConnectionRepository.findByUserId(Long)` → `Optional<GmailConnection>` (contains encrypted tokens)
  - `EmailRepository.findByGmailConnectionId(...)` and `findById(Long)`
  - `EmailDraftRepository.findById(...)` and create new `EmailDraft` entities
- Decrypt tokens from `GmailConnection`: `tokenEncryptionService.decrypt(connection.getAccessTokenEncrypted())`

Authentication and Gmail
- The application uses local email/password authentication only. Google sign-in is disabled.
- Gmail is an optional, separately connected integration controlled by `GMAIL_ENABLED`; enabling it requires valid OAuth settings, Google consent, and a 32-byte encryption key.
- JWTs are sent in the `Authorization: Bearer <token>` header and expire after the configured period. A database-backed token version invalidates tokens on password reset.

If you need more context, inspect `README.md` for environment and quick-start notes.
