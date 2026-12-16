# 05 — Automated Testing, Docker & Production Deployment Guide

> **Who this guide is for:** Developers running Quiz Royale's automated test suite locally, learning how Spring Boot test slices (`Mockito`, `@DataJpaTest`, `@SpringBootTest` + `WebSocketStompClient`) work from zero, inspecting the multi-stage Docker build line by line, or deploying Quiz Royale across **Vercel** (frontend), **Render / Railway** (backend Docker container), and **Managed Cloud PostgreSQL** (`Neon` / `Render` / `Supabase` / `Railway`). Zero analogies anywhere.
>
> **Previous:** [Frontend & Realtime STOMP Guide](./04-FRONTEND-AND-REALTIME-GUIDE.md) · **Next:** [Real-Time Practice & Battle Deep Dive](./06-REALTIME-PRACTICE-AND-BATTLE-DEEP-DIVE.md)

---

## Table of Contents

1. [Production Topology & Architecture](#1-production-topology--architecture)
2. [Why This Deployment Stack & Why Not Alternatives](#2-why-this-deployment-stack--why-not-alternatives)
3. [Docker, Git & Environment Configs Inspected Line-by-Line](#3-docker-git--environment-configs-inspected-line-by-line)
4. [Dev vs Production Properties Side-by-Side (`application.properties` vs `application-prod.properties`)](#4-dev-vs-production-properties-side-by-side-applicationproperties-vs-application-prodproperties)
5. [Testing From Zero & All 16 Automated Suites (`91` Tests)](#5-testing-from-zero--all-16-automated-suites-91-tests)
6. [Step-by-Step Cloud Deployment (Managed PostgreSQL + Render/Railway + Vercel)](#6-step-by-step-cloud-deployment-managed-postgresql--renderrailway--vercel)
7. [Self-Hosted Linux VPS Option (Single Container + Reverse Proxy)](#7-self-hosted-linux-vps-option-single-container--reverse-proxy)
8. [Verification Checklist & Troubleshooting Matrix](#8-verification-checklist--troubleshooting-matrix)

---

## 1. Production Topology & Architecture

In local development, Vite runs on `:5173`, proxies `/api` and `/ws` to Spring Boot on `:8080`, and Spring Boot runs against an in-memory H2 database. In production, those three responsibilities split cleanly across managed services tuned for each role:

```mermaid
flowchart LR
    Browser["User Browser (React 19 SPA + STOMP Client)"] -->|"HTTPS GET static JS/CSS/HTML"| Vercel["Vercel Edge CDN (frontend/dist + vercel.json SPA rewrite)"]
    Browser -->|"HTTPS REST + Bearer JWT (/api/*)"| Backend["Docker Container on Render/Railway (Spring Boot JAR :$PORT)"]
    Browser -->|"WSS Full-Duplex STOMP (/ws)"| Backend
    Backend -->|"PostgresUrlNormalizer + JDBC SSL (?sslmode=require)"| Postgres["Managed PostgreSQL (9 tables, persistent storage)"]
```

---

## 2. Why This Deployment Stack & Why Not Alternatives

| Decision in Quiz Royale | Alternative Rejected | Technical Reason for Choice |
| --- | --- | --- |
| **Separate Vercel Static Host for `frontend/`** | **Nginx container serving `dist/` or bundling JS into Spring `static/`** | Hosting compiled Vite outputs on Vercel serves hashed JS/CSS from global CDN edges with zero backend CPU load, isolates UI deploys from Java container rebuilds, and handles SPA history rewrites cleanly in `vercel.json`. |
| **Always-On Docker JVM Container (Render / Railway)** | **Serverless Functions (AWS Lambda / Vercel Functions)** | STOMP rooms hold long-lived TCP WebSockets, an in-memory `SimpleBroker` subscriber registry, a `4`-thread daemon `battle-scheduler`, and `256` per-room JVM locks. Stateless functions freeze/destroy process memory after HTTP completion and cannot preserve WebSockets or match timeout futures. |
| **Managed Cloud PostgreSQL (`prod` profile)** | **H2 file/memory DB in production** | H2 in-memory wipes every container restart, and ephemeral container local filesystems disappear on redeploy unless attached to paid persistent disks. Cloud PostgreSQL separates durable relational storage over TLS (`?sslmode=require`). |
| **Two-Stage `Dockerfile` (`25-jdk` -> `25-jre`)** | **Single-stage JDK image** | Compiling inside `eclipse-temurin:25-jdk` and copying only `*-SNAPSHOT.jar` into `eclipse-temurin:25-jre` drops compilers, Gradle wrapper caches, and Java sources from the runtime image while executing as non-root `appuser`. |
| **`Bearer` JWT Auth across separate domains** | **Same-site `httpOnly` session cookies** | `*.vercel.app` and `*.onrender.com` live on separate root domains where cross-site cookies encounter browser privacy blocks and CSRF issues; explicit `Authorization: Bearer <token>` headers work uniformly in REST `fetch` and STOMP `CONNECT`. |

---

## 3. Docker, Git & Environment Configs Inspected Line-by-Line

### 3.1 Multi-Stage Build — [`backend/Dockerfile`](../backend/Dockerfile#L1-L29)

```dockerfile
# Stage 1: Build executable JAR with Gradle
FROM eclipse-temurin:25-jdk AS builder
WORKDIR /app

COPY gradlew .
COPY gradle gradle
COPY build.gradle settings.gradle ./
RUN chmod +x gradlew && ./gradlew dependencies --no-daemon

COPY src src
RUN ./gradlew bootJar -x test --no-daemon

# Stage 2: Minimal Java 25 Runtime Image
FROM eclipse-temurin:25-jre
WORKDIR /app

RUN groupadd --system appuser && useradd --system --gid appuser appuser
COPY --from=builder /app/build/libs/*-SNAPSHOT.jar app.jar
RUN chown appuser:appuser app.jar

USER appuser
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "app.jar"]
```

**Why each instruction exists:**
- **Dependency Layer Split (`Lines 7–10` before `Lines 12–13`):** Docker caches layers top-down. Copying `build.gradle`, `settings.gradle`, and `gradle/` and resolving dependencies *before* `COPY src src` means changing `.java` application code reuses all cached Maven Central JARs instead of re-downloading Spring Boot on every cloud deploy.
- **`-x test` (`Line 13`):** Cloud image assembly runs `./gradlew bootJar -x test --no-daemon` because running the full integration suite happens in local/CI checks (`./gradlew test`), keeping container builds fast.
- **Unprivileged User `appuser` (`Lines 21–26`):** Even if an exploit compromises a library inside the JVM, the container process runs without Linux `root` privileges.

### 3.2 Build Ignore, Git Line-Ending & SPA Rewrite Files
- **[`backend/.dockerignore`](../backend/.dockerignore#L1-L10):** Excludes `.gradle/`, `build/`, `bin/`, `.idea/`, `.vscode/`, `*.iml`, `out/`, `.env`, `.env.*` while keeping `!.env.example` so local Windows Gradle artifacts and secret keys never enter Docker images.
- **[`.gitignore`](../.gitignore#L1-L28):** Ignores build/IDE outputs and `.env*` secrets, explicitly un-ignoring `!backend/gradle/wrapper/gradle-wrapper.jar` (`L6`) and `!.env.example` (`L16, L19`) so fresh checkouts can always execute `./gradlew`.
- **[`.gitattributes`](../.gitattributes#L1-L4):** Forces LF (`\n`) on `backend/gradlew` and `*.sh` (`L1–2`), CRLF (`\r\n`) on Windows `*.bat` (`L3`), and binary handling on `*.jar` (`L4`). Without `eol=lf` on `gradlew`, Windows Git checkouts can emit `\r\n`, causing Linux Docker `RUN ./gradlew` to fail with `not found`.
- **[`frontend/vercel.json`](../frontend/vercel.json#L1-L8):** Rewrites every path (`/(.*)`) to `/index.html` so refreshing deep routes like `/battle/K7M2P9` resolves through React Router instead of `404`.
- **[`frontend/.env.example`](../frontend/.env.example#L1-L5) & [`backend/.env.example`](../backend/.env.example#L1-L27):** Reference templates for all required production env variables.

---

## 4. Dev vs Production Properties Side-by-Side (`application.properties` vs `application-prod.properties`)

| Key / Setting | Dev Default ([`application.properties`](../backend/src/main/resources/application.properties#L1-L71)) | Production (`SPRING_PROFILES_ACTIVE=prod`, [`application-prod.properties`](../backend/src/main/resources/application-prod.properties#L1-L44)) |
| --- | --- | --- |
| **Database URL** | `jdbc:h2:mem:quiz_royale;DB_CLOSE_DELAY=-1` (`L10`) | `${DB_URL:jdbc:postgresql://localhost:5432/quiz_royale}` (`L9`, auto-normalized by `DatabaseUrlConfig`) |
| **Hibernate DDL Mode** | `create-drop` (`L22`, wipes H2 on exit) | `${JPA_DDL_AUTO:update}` (`L16`, preserves persistent data across deploys) |
| **SQL Console Logging** | `show-sql=true`, `DEBUG`, SQL bind `TRACE` (`L26–L27`, `L41–L42`) | `show-sql=false` (`L17`, hides SQL parameters and raises throughput) |
| **`open-in-view`** | `false` (`L23`) | `false` (`L18`, closes DB connections immediately when `@Service` returns) |
| **HTTP Port & Multipart Cap** | `server.port=8080`, `max-file-size=5MB`, `max-request-size=5MB` (`L33–L35`) | `server.port=${PORT:8080}`, `max-file-size=5MB`, `max-request-size=5MB` (`L22–L24`) |
| **JWT Signing & TTL** | Static dev Base64 secret (`L49`), `86400000` (`24h`, `L51`) | `${JWT_SECRET}` required with zero fallback (`L27`), `${JWT_EXPIRATION_MS:86400000}` (`L28`) |
| **Admin Seed Policy** | `admin` / `admin123`, `enforce-strong-password=false` (`L57–L60`) | `${ADMIN_USERNAME:admin}`, `${ADMIN_PASSWORD}` required (`L31–L33`), `enforce-strong-password=${ENFORCE_STRONG_ADMIN_PASSWORD:true}` (`L34`) |
| **CSV Starter Seed** | `app.seed.questions=true` (`L61`, loads 1,000 starter rows if empty) | `app.seed.questions=${SEED_QUESTIONS:false}` (`L37`) |
| **CORS Origins** | `http://localhost:5173,http://localhost:3000` (`L65`) | `${CORS_ALLOWED_ORIGINS:http://localhost:5173,http://localhost:3000,http://localhost}` (`L40`) |
| **Disconnect Grace & Stale Cleanup** | `30s` (`L70`), cleanup every `900000ms` (`15m`, `L71`) | `${BATTLE_DISCONNECT_GRACE_SECONDS:30}` (`L43`), `${CLEANUP_INTERVAL_MS:900000}` (`L44`) |

---

## 5. Testing From Zero & All 16 Automated Suites (`91` Tests)

If you have never worked with Spring Boot testing before, Quiz Royale splits automated tests into **three distinct speed-vs-fidelity tiers**:

1. **Unit & Config Tests (`7` suites, `59` tests):** Instantiate services directly with `Mockito` mocks (zero Spring startup, zero SQL database) so comparator ordering, JWT crypto, URL normalization, CSV parsing, and password checks complete in milliseconds.
2. **JPA Slice Tests (`2` suites, `10` tests):** `@DataJpaTest` boots **only** H2 + Hibernate repositories (skipping controllers, Security, and WebSockets) to verify custom SQL `GROUP BY` queries and duplicate detection directly against real H2 SQL.
3. **Full Integration Tests (`7` suites, `22` tests):** `@SpringBootTest` boots Tomcat + SecurityFilterChain + H2 + STOMP WebSockets together:
   - `MockMvc` drives HTTP requests through real JWT filters (`AuthAndUserIntegrationTest`, `PracticeIntegrationTest`).
   - [`WebSocketFoundationIntegrationTest.java`](../backend/src/test/java/com/quizroyale/quiz_royale/WebSocketFoundationIntegrationTest.java#L31-L153) opens real `WebSocketStompClient` connections to `ws://localhost:$port/ws` (`@SpringBootTest.WebEnvironment.RANDOM_PORT`) and awaits asynchronous frames using `CompletableFuture.get(5, SECONDS)`.
   - [`BattleIntegrationTest.java`](../backend/src/test/java/com/quizroyale/quiz_royale/BattleIntegrationTest.java#L61-L65) uses `@TestPropertySource(properties = { "battle.disconnect-grace-seconds=1" })` so full disconnect grace expiration tests run deterministically in `1` second instead of `30` seconds!

### Every Backend Test Suite (`16` Files = `91` Tests Total)

| Tier | Test Suite File | Lines | Tests | What It Verifies |
| --- | --- | --- | --- | --- |
| **Integration** | [`QuizRoyaleApplicationTests.java`](../backend/src/test/java/com/quizroyale/quiz_royale/QuizRoyaleApplicationTests.java#L1-L13) | `13` | `1` | Full Spring Boot context loads cleanly with zero bean conflicts. |
| **Integration** | [`AuthAndUserIntegrationTest.java`](../backend/src/test/java/com/quizroyale/quiz_royale/AuthAndUserIntegrationTest.java#L1-L199) | `199` | `5` | Registration password rules, login JWT creation, `/api/users/me`, logout cleanup, invalid login rejections. |
| **Integration** | [`AdminQuestionIntegrationTest.java`](../backend/src/test/java/com/quizroyale/quiz_royale/AdminQuestionIntegrationTest.java#L1-L202) | `202` | `3` | Role isolation (`403` for `PLAYER`, `200`/`201` for `ADMIN`), full CRUD lifecycle, duplicate prompt conflicts (`409`). |
| **Integration** | [`QuestionCatalogAndImportIntegrationTest.java`](../backend/src/test/java/com/quizroyale/quiz_royale/QuestionCatalogAndImportIntegrationTest.java#L1-L140) | `140` | `3` | Authenticated `/api/questions/categories` counts + multipart CSV upload endpoint validation and error reports. |
| **Integration** | [`PracticeIntegrationTest.java`](../backend/src/test/java/com/quizroyale/quiz_royale/PracticeIntegrationTest.java#L1-L333) | `333` | `3` | End-to-end Practice flow, `excludeQuestionIds` unseen draw, hard-delete snapshot safety, completion stats. |
| **Integration** | [`BattleIntegrationTest.java`](../backend/src/test/java/com/quizroyale/quiz_royale/BattleIntegrationTest.java#L1-L686) | `686` | `5` | Live HTTP + STOMP WebSocket flow, private acks, `1s` disconnect grace forfeit, host reassignment, ranking. |
| **Integration** | [`WebSocketFoundationIntegrationTest.java`](../backend/src/test/java/com/quizroyale/quiz_royale/WebSocketFoundationIntegrationTest.java#L1-L154) | `154` | `2` | STOMP `CONNECT` JWT rejection + `/app/ping` (`/topic/pong`) and `/app/ping/private` (`/user/queue/reply`) echoes. |
| **`@DataJpaTest`** | [`QuestionRepositoryTest.java`](../backend/src/test/java/com/quizroyale/quiz_royale/repositories/question/QuestionRepositoryTest.java#L1-L110) | `110` | `4` | Case-insensitive duplicate queries & single `GROUP BY` category/difficulty aggregation. |
| **`@DataJpaTest`** | [`QuestionImportServiceTest.java`](../backend/src/test/java/com/quizroyale/quiz_royale/services/question/QuestionImportServiceTest.java#L1-L167) | `167` | `6` | RFC-4180 quote handling, BOM stripping, category aliases, duplicate skipping, invalid row reporting. |
| **Unit** | [`DataInitializerTest.java`](../backend/src/test/java/com/quizroyale/quiz_royale/config/DataInitializerTest.java#L1-L109) | `109` | `4` | Strong admin password check in prod, idempotent admin creation, CSV starter seed toggle. |
| **Unit** | [`PostgresUrlNormalizerTest.java`](../backend/src/test/java/com/quizroyale/quiz_royale/config/PostgresUrlNormalizerTest.java#L1-L150) | `150` | `7` | Translates `postgres://` / `postgresql://user:pass@host/db` + percent-encoded passwords preserving `+`. |
| **Unit** | [`JwtServiceTest.java`](../backend/src/test/java/com/quizroyale/quiz_royale/services/user/JwtServiceTest.java#L1-L65) | `65` | `4` | HMAC signing, username claim extraction, signature tamper & expiration rejection. |
| **Unit** | [`UserServiceTest.java`](../backend/src/test/java/com/quizroyale/quiz_royale/services/user/UserServiceTest.java#L1-L256) | `256` | `13` | `PasswordPolicy` checks, duplicate email/username (`409`), BCrypt hashing & expectedRole portal checks. |
| **Unit** | [`QuestionServiceTest.java`](../backend/src/test/java/com/quizroyale/quiz_royale/services/question/QuestionServiceTest.java#L1-L220) | `220` | `9` | Unseen-first question selection prioritization + random fallback after exhausting unseen pool. |
| **Unit** | [`PracticeServiceTest.java`](../backend/src/test/java/com/quizroyale/quiz_royale/services/practice/PracticeServiceTest.java#L1-L282) | `282` | `9` | Answer immutability, deadline expiration auto-finalize, logout cleanup, stale TTL removal. |
| **Unit** | [`BattleServiceTest.java`](../backend/src/test/java/com/quizroyale/quiz_royale/services/battle/BattleServiceTest.java#L1-L471) | `471` | `13` | Room rules, 3-tier tie-breaker sorting, multi-tab active sessions, `30s` grace, host transfer, logout/stale cleanup. |

### Running Local Verification Commands

```powershell
# Backend full Gradle test suite (Windows PowerShell)
cd "E:\Quiz Royale\backend"
.\gradlew.bat test --no-daemon

# Frontend TypeScript compilation + Vite production bundle
cd "E:\Quiz Royale\frontend"
npm.cmd run build
```

```bash
# Backend on Linux / macOS
cd backend && ./gradlew test --no-daemon
```

---

## 6. Step-by-Step Cloud Deployment (Managed PostgreSQL + Render/Railway + Vercel)

### Step 1: Provision Managed PostgreSQL (Neon / Render / Supabase / Railway)
1. Create a PostgreSQL instance and obtain its host, database name, username, and password.
   - Clean standard values: `DB_URL=jdbc:postgresql://<host>:5432/<db>?sslmode=require`, `DB_USER`, `DB_PASSWORD`.
   - Note: Even if you paste a raw `postgresql://user:pass@host:5432/db?sslmode=require` connection string into `DB_URL`, [`DatabaseUrlConfig`](../backend/src/main/java/com/quizroyale/quiz_royale/config/DatabaseUrlConfig.java#L1-L80) and [`PostgresUrlNormalizer`](../backend/src/main/java/com/quizroyale/quiz_royale/config/PostgresUrlNormalizer.java#L1-L125) automatically extract credentials and normalize it into `jdbc:postgresql://` before HikariCP initializes.

### Step 2: Deploy Backend Docker Service (Render or Railway)
1. Connect your GitHub repository with:
   - **Root Directory:** `backend`
   - **Runtime:** `Docker` (uses [`backend/Dockerfile`](../backend/Dockerfile#L1-L29))
2. Set every required environment variable matching [`backend/.env.example`](../backend/.env.example#L1-L27):

| Environment Variable | Example Production Value | Purpose |
| --- | --- | --- |
| `SPRING_PROFILES_ACTIVE` | `prod` | Enables `application-prod.properties` (PostgreSQL, hides SQL logs, enforces strong secrets). |
| `DB_URL` | `jdbc:postgresql://ep-xxx.aws.neon.tech:5432/neondb?sslmode=require` | Cloud PostgreSQL JDBC URL. |
| `DB_USER` | `neondb_owner` | PostgreSQL role name. |
| `DB_PASSWORD` | `<db-password>` | PostgreSQL password. |
| `JWT_SECRET` | `<32-byte base64 string>` | Base64 signing key (`openssl rand -base64 32`). Required (`application-prod.properties` has no fallback!). |
| `JWT_EXPIRATION_MS` | `86400000` | JWT lifespan in milliseconds (`24h`). |
| `ADMIN_USERNAME` | `admin` | Bootstrapped `ADMIN` account handle created by `DataInitializer`. |
| `ADMIN_EMAIL` | `admin@quizroyale.com` | Bootstrapped `ADMIN` email. |
| `ADMIN_PASSWORD` | `<StrongPass1!>` | Must pass `PasswordPolicy` (`8–128` chars, upper, lower, digit, symbol, no spaces) because `ENFORCE_STRONG_ADMIN_PASSWORD` defaults `true` in `prod`. |
| `SEED_QUESTIONS` | `false` (or `true` for initial boot) | When `true` and `questions` is empty, seeds all `1,000` starter CSV questions. |
| `CORS_ALLOWED_ORIGINS` | `https://quiz-royale.vercel.app` | Comma-separated allowed frontend origins for both HTTP CORS and WebSocket `/ws`. **No trailing `/`.** |
| `JPA_DDL_AUTO` | `update` | Hibernate DDL strategy (preserves tables across redeploys). |
| `BATTLE_DISCONNECT_GRACE_SECONDS` | `30` | Grace timeout before forfeiting an offline participant. |
| `CLEANUP_INTERVAL_MS` | `900000` | Background `@Scheduled` stale room/session cleanup period (`15m`). |

### Step 3: Deploy Frontend on Vercel
1. Import the repository in **Vercel** with:
   - **Root Directory:** `frontend`
   - **Framework Preset:** `Vite`
   - **Build Command:** `npm run build` (`tsc -b && vite build`)
   - **Output Directory:** `dist`
2. Add environment variable under Vercel Project Settings:
   - `VITE_API_BASE_URL=https://<your-backend>.onrender.com` (exact HTTPS backend root URL, **NO trailing `/`**).
   - Leave `VITE_WS_URL` empty so [`buildWsUrl()`](../frontend/src/services/useBattleSocket.ts#L16-L31) automatically translates `https://` -> `wss://<your-backend>.onrender.com/ws`.
3. Deploy Vercel, verify its `https://<your-app>.vercel.app` domain, ensure backend `CORS_ALLOWED_ORIGINS` matches verbatim, and redeploy Vercel whenever editing `VITE_*` variables (Vite bakes them at build time!).

---

## 7. Self-Hosted Linux VPS Option (Single Container + Reverse Proxy)

```bash
# 1. Build backend Docker image from backend/
cd backend
docker build -t quiz-royale-backend:latest .

# 2. Populate /etc/quiz-royale.env (chmod 600) from backend/.env.example

# 3. Start container on loopback behind TLS Caddy or Nginx reverse proxy
docker run -d \
  --name quiz-royale-api \
  --restart unless-stopped \
  -p 127.0.0.1:8080:8080 \
  --env-file /etc/quiz-royale.env \
  quiz-royale-backend:latest
```

Ensure your reverse proxy sets `Upgrade` / `Connection: upgrade` headers for `/ws` and allows `>= 5m` request bodies (`client_max_body_size 5m;` in Nginx) so CSV uploads do not fail before reaching Spring Boot.

---

## 8. Verification Checklist & Troubleshooting Matrix

### Post-Deploy Smoke Checks
1. **Health Endpoint:** `GET https://<backend>/api/auth/health` returns `200 OK` (`{"status":"UP"}`).
2. **Login + Category Catalog:** Sign in at `https://<vercel-app>/auth` -> confirm zero CORS console errors -> Navbar displays `API Ready` -> `/practice` calls `GET /api/questions/categories` (`1,000` questions if `SEED_QUESTIONS=true`, or `0` until Admin CSV import at `/admin`).
3. **STOMP Foundation Diagnostic:** Open `/socket-test` -> verify **`STOMP Connected`** -> test `/app/ping` & `/app/ping/private`.
4. **Live Battle Flow:** Open Normal Chrome (`Player 1`) + Incognito (`Player 2`) -> create room -> join -> toggle Ready -> verify `3 -> 2 -> 1` countdown, synchronized countdown clock, and final leaderboard.

### Common Failure Diagnosis

| Symptom | Exact Root Cause | Fix |
| --- | --- | --- |
| **Container crashes on boot: `Weak ADMIN_PASSWORD rejected in production: ...`** | `ADMIN_PASSWORD` violates `PasswordPolicy` (`min 8`, upper, lower, digit, symbol, no spaces) while `ENFORCE_STRONG_ADMIN_PASSWORD=true` in `prod`. | Update `ADMIN_PASSWORD` in Render/Railway env vars and restart. |
| **CORS blocked in browser console** | Trailing `/` in `CORS_ALLOWED_ORIGINS` or `VITE_API_BASE_URL`, or mismatched scheme (`http` vs `https`). | Strip trailing `/` from both variables and redeploy affected service. |
| **Docker build error: `./gradlew: not found`** | Windows checked out `backend/gradlew` with CRLF (`\r\n`) endings. | Keep [`.gitattributes`](../.gitattributes#L1) (`eol=lf`) and run `git add --renormalize .`. |
| **`/battle/K7M2P9` refresh returns `404` on Vercel** | Vercel Root Directory not set to `frontend` or `vercel.json` missing. | Verify Root Directory = `frontend` containing [`vercel.json`](../frontend/vercel.json#L1-L8). |
| **Login / session restore spins `30–50s` then succeeds** | Render free tier hibernates containers after `15m` idle traffic. | Expected warmup; [`SessionRestoreFallback`](../frontend/src/App.tsx#L14-L41) displays explanation after `2.5s` while `apiFetch` waits without aborting. |
| **WebSocket fails (`403` / immediate close)** | Origin mismatch in `CORS_ALLOWED_ORIGINS`, or `ws://` configured on an `https://` Vercel page (Mixed Content block). | Match exact HTTPS origin in `CORS_ALLOWED_ORIGINS` and leave `VITE_WS_URL` unset so `buildWsUrl` uses `wss://`. |
