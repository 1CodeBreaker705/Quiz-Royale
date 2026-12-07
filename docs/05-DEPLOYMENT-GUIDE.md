# Testing, Docker & Production Deployment Guide

> **Who this guide is for:** Developers running Quiz Royale's automated test suite locally, learning how multi-stage Docker builds package a Spring Boot JAR, or deploying Quiz Royale live across **Vercel** (frontend), **Render / Railway** (backend Docker container), and **Neon** (managed PostgreSQL). Every configuration file and test suite is linked and explained line by line.
>
> **Previous:** [Frontend & Realtime STOMP Guide](./04-FRONTEND-AND-REALTIME-GUIDE.md) · **Next:** [Real-Time Practice & Battle Deep Dive](./06-REALTIME-PRACTICE-AND-BATTLE-DEEP-DIVE.md)

---

## Table of Contents

1. [Production Topology & Architecture](#1-production-topology--architecture)
2. [Why This Deployment Stack & Why Not Alternatives](#2-why-this-deployment-stack--why-not-alternatives)
3. [Docker, Git & Environment Files Line-by-Line](#3-docker-git--environment-files-line-by-line)
4. [Dev vs Production Properties Side-by-Side (`application.properties` vs `application-prod.properties`)](#4-dev-vs-production-properties-side-by-side-applicationproperties-vs-application-prodproperties)
5. [Automated Test Suite Inventory (`16` Suites, `91` Tests)](#5-automated-test-suite-inventory-16-suites-91-tests)
6. [Step-by-Step Cloud Deployment (Neon + Render/Railway + Vercel)](#6-step-by-step-cloud-deployment-neon--renderrailway--vercel)
7. [Self-Hosted Linux VPS Option (Single Container + Reverse Proxy)](#7-self-hosted-linux-vps-option-single-container--reverse-proxy)
8. [Verification Checklist & Troubleshooting Matrix](#8-verification-checklist--troubleshooting-matrix)

---

## 1. Production Topology & Architecture

In local development, Vite runs on `:5173`, proxies `/api` and `/ws` to Spring Boot on `:8080`, and Spring Boot uses an in-memory H2 database. In production, those three responsibilities live cleanly on managed services optimized for each workload:

```mermaid
flowchart LR
    Browser["User Browser (React 19 SPA + STOMP Client)"] -->|"HTTPS GET static JS/CSS/HTML"| Vercel["Vercel Edge CDN (frontend/dist + vercel.json SPA rewrite)"]
    Browser -->|"HTTPS REST + Bearer JWT (/api/*)"| Backend["Docker Container on Render/Railway (Spring Boot JAR :$PORT)"]
    Browser -->|"WSS Full-Duplex STOMP (/ws)"| Backend
    Backend -->|"PostgresUrlNormalizer + JDBC SSL (?sslmode=require)"| Neon["Neon Managed PostgreSQL (9 tables, persistent storage)"]
```

---

## 2. Why This Deployment Stack & Why Not Alternatives

| Decision in Quiz Royale | Alternative Rejected | Technical Reason for Choice |
| --- | --- | --- |
| **Separate Vercel Static Host for `frontend/`** | **Nginx container serving `dist/` or bundling JS inside Spring Boot `resources/static/`** | Hosting static Vite builds on Vercel serves immutable hashed assets from global edge POPs with zero server CPU load and automatic PR previews, while keeping Java rebuilds isolated from UI iterations. |
| **Persistent Docker JVM Container (Render / Railway)** | **Serverless Functions (AWS Lambda / Vercel Serverless)** | STOMP battles require long-lived TCP WebSocket connections, in-memory `SimpleBroker` room subscription maps, a `4`-thread `ScheduledExecutorService` (`battle-scheduler`), and `256` per-room JVM locks. Stateless functions freeze/destroy process memory after HTTP completion and cannot hold persistent WebSocket sockets or scheduled timeouts. |
| **Neon Cloud PostgreSQL (`prod` profile)** | **H2 file/memory DB in production** | H2 in-memory wipes every restart/container deploy, and container local disks on PaaS hosts are ephemeral unless attached to paid block volumes. Neon separates durable storage cleanly over TLS (`?sslmode=require`). |
| **Two-Stage `Dockerfile` (`25-jdk` -> `25-jre`)** | **Single-stage JDK image or shipping raw source** | Building the fat JAR inside `eclipse-temurin:25-jdk` and copying only `app.jar` into `eclipse-temurin:25-jre` removes Gradle caches, source files, and compilers from runtime while executing under unprivileged `appuser`. |
| **`Bearer` JWT Auth across separate domains** | **Same-site `httpOnly` session cookies** | Frontend (`*.vercel.app`) and API (`*.onrender.com`) sit on distinct domains. Third-party cookie blocking and CSRF complexities vanish when sending explicit `Authorization: Bearer <token>` headers on REST calls and `STOMP CONNECT` headers. |

---

## 3. Docker, Git & Environment Files Line-by-Line

### Multi-Stage Docker Build — [`backend/Dockerfile`](../backend/Dockerfile#L1-L29)

```mermaid
flowchart LR
    S1["Stage 1: eclipse-temurin:25-jdk (Copy Gradle wrapper + dependencies -> bootJar -x test)"] -->|"Copy only *-SNAPSHOT.jar"| S2["Stage 2: eclipse-temurin:25-jre (Non-root appuser + java -jar app.jar)"]
```

Line-by-line inspection of [`backend/Dockerfile`](../backend/Dockerfile#L1-L29):
- **Stage 1 (`builder`, [`L4-L13`](../backend/Dockerfile#L4-L13)):**
  - `L4`: Uses `eclipse-temurin:25-jdk AS builder` to match Gradle's Java 25 toolchain.
  - `L7–L10`: Copies ONLY `gradlew`, `gradle/`, `build.gradle`, and `settings.gradle` first, then executes `chmod +x gradlew && ./gradlew dependencies --no-daemon`. **Why:** Docker caches filesystem layers top-to-bottom. As long as dependencies do not change, editing `.java` files reuses this cached dependency layer instead of re-downloading Spring Boot and Postgres JARs on every push.
  - `L12–L13`: Copies `src/` and executes `./gradlew bootJar -x test --no-daemon` (`-x test` skips re-running unit tests during image assembly because CI/local runs execute `./gradlew test` beforehand).
- **Stage 2 (`runtime`, [`L18-L29`](../backend/Dockerfile#L18-L29)):**
  - `L18`: Starts fresh from `eclipse-temurin:25-jre` (smaller JRE image without `javac` or Gradle).
  - `L21–L26`: Creates system user/group `appuser`, copies the built fat JAR from `builder` as `app.jar`, fixes ownership, and switches to `USER appuser` so the JVM never executes as Linux `root`.
  - `L27–L29`: Documents container port `8080` and runs `ENTRYPOINT ["java", "-jar", "app.jar"]`. Spring Boot dynamically binds to `${PORT:8080}` injected by Render/Railway.

### Docker Build Context Filter — [`backend/.dockerignore`](../backend/.dockerignore#L1-L10)
- `L1–L7`: Excludes `.gradle/`, `build/`, `bin/`, IDE configs (`.idea/`, `.vscode/`, `*.iml`), and `out/` so local Windows build caches never pollute Linux Docker image builds.
- `L8–L10`: Blocks `.env` and `.env.*` secrets from accidentally being baked inside Docker images while preserving `!.env.example`.

### Repository Ignore & Line-Ending Rules — [`.gitignore`](../.gitignore#L1-L28) & [`.gitattributes`](../.gitattributes#L1-L4)
- **[`.gitignore`](../.gitignore#L1-L28):** Ignores Gradle (`L2–6`) except `!backend/gradle/wrapper/gradle-wrapper.jar` (`L6` — required so CI and Docker can run `./gradlew` without pre-installed Gradle), Node outputs (`L9–11`), secret `.env*` files while keeping `.env.example` templates (`L14–19`), and OS/IDE files (`L22–28`).
- **[`.gitattributes`](../.gitattributes#L1-L4):** Forces LF (`\n`) on `backend/gradlew` and `*.sh` (`L1–2`), CRLF (`\r\n`) on Windows `*.bat` (`L3`), and binary handling on `*.jar` (`L4`). Without `eol=lf` on `gradlew`, Windows Git checkouts can turn `./gradlew` into CRLF, breaking Linux Docker `RUN ./gradlew` with `no such file or directory`.

### SPA Rewrite & Environment Templates
- **[`frontend/vercel.json`](../frontend/vercel.json#L1-L8):** Rewrites all paths (`"source": "/(.*)"`) to `"destination": "/index.html"` so browser reloads on `/battle/K7M2P9` or `/practice/42` resolve through React Router instead of `404`.
- **[`frontend/.env.example`](../frontend/.env.example#L1-L5):** Documents `VITE_API_BASE_URL` (required in cross-origin Vercel deploys, no trailing `/`) and optional `VITE_WS_URL` (leave empty to auto-derive `wss://<backend-host>/ws` in [`useBattleSocket.ts`](../frontend/src/services/useBattleSocket.ts#L16-L31)).
- **[`backend/.env.example`](../backend/.env.example#L1-L27):** Full template listing `SPRING_PROFILES_ACTIVE=prod`, `DB_URL`, `DB_USER`, `DB_PASSWORD`, `JWT_SECRET`, `JWT_EXPIRATION_MS=86400000`, `ADMIN_USERNAME`, `ADMIN_EMAIL`, `ADMIN_PASSWORD`, `SEED_QUESTIONS=false`, `CORS_ALLOWED_ORIGINS`, `PORT=8080`, `JPA_DDL_AUTO=update`, and `BATTLE_DISCONNECT_GRACE_SECONDS=30`.

---

## 4. Dev vs Production Properties Side-by-Side (`application.properties` vs `application-prod.properties`)

| Key / Setting | Dev Default ([`application.properties`](../backend/src/main/resources/application.properties#L1-L71)) | Production (`SPRING_PROFILES_ACTIVE=prod`, [`application-prod.properties`](../backend/src/main/resources/application-prod.properties#L1-L44)) |
| --- | --- | --- |
| **Database URL** | `jdbc:h2:mem:quiz_royale;DB_CLOSE_DELAY=-1` (`L10`) | `${DB_URL:jdbc:postgresql://localhost:5432/quiz_royale}` (`L9`, auto-normalized by `DatabaseUrlConfig`) |
| **Hibernate DDL Mode** | `create-drop` (`L22`, wipes DB on exit) | `${JPA_DDL_AUTO:update}` (`L16`, preserves tables across deploys) |
| **SQL Console Logging** | `show-sql=true`, `DEBUG`, SQL bind `TRACE` (`L26–L27`, `L41–L42`) | `show-sql=false` (`L17`, hides sensitive values and boosts throughput) |
| **`open-in-view`** | `false` (`L23`) | `false` (`L18`, closes JDBC connections before view/JSON serialization) |
| **HTTP Port & Multipart Cap** | `server.port=8080`, `max-file-size=5MB`, `max-request-size=5MB` (`L33–L35`) | `server.port=${PORT:8080}`, `max-file-size=5MB`, `max-request-size=5MB` (`L22–L24`) |
| **JWT Signing & TTL** | Static dev hex secret (`L49`), `86400000` (`24h`, `L51`) | `${JWT_SECRET}` required (`L27`), `${JWT_EXPIRATION_MS:86400000}` (`L28`) |
| **Admin Seed Policy** | `admin` / `admin123`, `enforce-strong-password=false` (`L57–L60`) | `${ADMIN_USERNAME:admin}`, `${ADMIN_PASSWORD}` required, `enforce-strong-password=${ENFORCE_STRONG_ADMIN_PASSWORD:true}` (`L31–L34`) |
| **CSV Starter Seed** | `app.seed.questions=true` (`L61`, seeds 1,000 starter rows if empty) | `app.seed.questions=${SEED_QUESTIONS:false}` (`L37`) |
| **CORS Origins** | `http://localhost:5173,http://localhost:3000` (`L65`) | `${CORS_ALLOWED_ORIGINS:http://localhost:5173,http://localhost:3000,http://localhost}` (`L40`) |
| **Disconnect Grace & Stale Cleanup** | `30s` (`L70`), cleanup every `900000ms` (`15m`, `L71`) | `${BATTLE_DISCONNECT_GRACE_SECONDS:30}` (`L43`), `${CLEANUP_INTERVAL_MS:900000}` (`L44`) |

---

## 5. Automated Test Suite Inventory (`16` Suites, `91` Tests)

Quiz Royale separates backend verification into three distinct test tiers so fast logic failures catch quickly while Hibernate SQL queries and live WebSocket STOMP frames are verified against a real Spring server:

1. **Unit & Config Tests (`7` suites, `59` tests):** Plain JUnit 5 + Mockito (no Spring context boot), validating lock logic, scoring, JWT claims, URL normalization, CSV parsing, and password rules in milliseconds.
2. **JPA Slice Tests (`2` suites, `10` tests):** `@DataJpaTest` boots only H2 + Hibernate repositories (`QuestionRepository` aggregate queries & `QuestionImportService` DB deduplication) without controllers or security filters.
3. **Full End-to-End Integration Tests (`7` suites, `22` tests):** `@SpringBootTest` boots the full security filter chain, MockMvc endpoints, and real Tomcat + WebSocket STOMP connections (`WebSocketFoundationIntegrationTest`, `BattleIntegrationTest`).

### Every Backend Test Suite (`16` Files = `91` Tests Total)

| Tier | Test Suite File | Lines | Tests | What It Verifies |
| --- | --- | --- | --- | --- |
| **Integration** | [`QuizRoyaleApplicationTests.java`](../backend/src/test/java/com/quizroyale/quiz_royale/QuizRoyaleApplicationTests.java#L1-L13) | `13` | `1` | Full Spring Boot context loads cleanly with zero wiring conflicts. |
| **Integration** | [`AuthAndUserIntegrationTest.java`](../backend/src/test/java/com/quizroyale/quiz_royale/AuthAndUserIntegrationTest.java#L1-L199) | `199` | `5` | Registration password rules, login JWT generation, `/api/users/me`, logout, invalid credentials. |
| **Integration** | [`AdminQuestionIntegrationTest.java`](../backend/src/test/java/com/quizroyale/quiz_royale/AdminQuestionIntegrationTest.java#L1-L202) | `202` | `3` | Role isolation (`403` for `USER`, `200/201` for `ADMIN`), CRUD lifecycle, duplicate prompt checks. |
| **Integration** | [`QuestionCatalogAndImportIntegrationTest.java`](../backend/src/test/java/com/quizroyale/quiz_royale/QuestionCatalogAndImportIntegrationTest.java#L1-L140) | `140` | `3` | Public `/api/questions/summary` counts + multipart CSV upload endpoint validation & limits. |
| **Integration** | [`PracticeIntegrationTest.java`](../backend/src/test/java/com/quizroyale/quiz_royale/PracticeIntegrationTest.java#L1-L333) | `333` | `3` | Solo practice HTTP flow, seen-question exclusion prioritization, answer recording, completion stats. |
| **Integration** | [`BattleIntegrationTest.java`](../backend/src/test/java/com/quizroyale/quiz_royale/BattleIntegrationTest.java#L1-L686) | `686` | `5` | End-to-end multiplayer REST + live STOMP WebSocket flow, disconnect grace, host reassignment, ranking. |
| **Integration** | [`WebSocketFoundationIntegrationTest.java`](../backend/src/test/java/com/quizroyale/quiz_royale/WebSocketFoundationIntegrationTest.java#L1-L154) | `154` | `2` | STOMP JWT connect handshake enforcement + `/app/ping` & `/app/ping/private` echoes. |
| **`@DataJpaTest`** | [`QuestionRepositoryTest.java`](../backend/src/test/java/com/quizroyale/quiz_royale/repositories/question/QuestionRepositoryTest.java#L1-L110) | `110` | `4` | Case-insensitive duplicate prompt queries & single `GROUP BY` category/difficulty aggregation. |
| **`@DataJpaTest`** | [`QuestionImportServiceTest.java`](../backend/src/test/java/com/quizroyale/quiz_royale/services/question/QuestionImportServiceTest.java#L1-L167) | `167` | `6` | RFC CSV parsing, duplicate skipping across DB + intra-file, malformed row rejection. |
| **Unit** | [`DataInitializerTest.java`](../backend/src/test/java/com/quizroyale/quiz_royale/config/DataInitializerTest.java#L1-L109) | `109` | `4` | Admin password policy guard on boot, idempotent admin creation, starter CSV seeding toggle. |
| **Unit** | [`PostgresUrlNormalizerTest.java`](../backend/src/test/java/com/quizroyale/quiz_royale/config/PostgresUrlNormalizerTest.java#L1-L150) | `150` | `7` | Translates `postgresql://user:pass@host/db` + percent-encoded passwords into clean JDBC props. |
| **Unit** | [`JwtServiceTest.java`](../backend/src/test/java/com/quizroyale/quiz_royale/services/user/JwtServiceTest.java#L1-L65) | `65` | `4` | Token signing, username & `role` claim extraction, signature tamper/expiration rejection. |
| **Unit** | [`UserServiceTest.java`](../backend/src/test/java/com/quizroyale/quiz_royale/services/user/UserServiceTest.java#L1-L256) | `256` | `13` | PasswordPolicy strength checks, duplicate username/email checks, BCrypt hashing & login matching. |
| **Unit** | [`QuestionServiceTest.java`](../backend/src/test/java/com/quizroyale/quiz_royale/services/question/QuestionServiceTest.java#L1-L220) | `220` | `9` | Unseen-first question selection prioritization + random fallback when seen pool covers bank. |
| **Unit** | [`PracticeServiceTest.java`](../backend/src/test/java/com/quizroyale/quiz_royale/services/practice/PracticeServiceTest.java#L1-L282) | `282` | `9` | Answer immutability, timeout expiration auto-finalize, logout cleanup, stale TTL removal. |
| **Unit** | [`BattleServiceTest.java`](../backend/src/test/java/com/quizroyale/quiz_royale/services/battle/BattleServiceTest.java#L1-L471) | `471` | `13` | Room creation/join rules, ready state, tie-break leaderboard sorting, multi-tab disconnect grace, host promotion, logout/stale cleanup. |

### Running All Checks Locally

```powershell
# Backend full Gradle test suite (Windows PowerShell)
cd "E:\Quiz Royale\backend"
.\gradlew.bat test --no-daemon

# Frontend TypeScript compilation + Vite production bundle
cd "E:\Quiz Royale\frontend"
npm run build
```

```bash
# Backend on Linux / macOS
cd backend && ./gradlew test --no-daemon
```

---

## 6. Step-by-Step Cloud Deployment (Neon + Render/Railway + Vercel)

### Step 1: Provision Managed PostgreSQL (Neon)
1. Create a free PostgreSQL database project on Neon.
2. Copy the PostgreSQL connection details (host, database name, role, password).
   - Preferred clean values: `DB_URL=jdbc:postgresql://<host>:5432/<db>?sslmode=require`, `DB_USER`, `DB_PASSWORD`.
   - Even if you paste a raw `postgresql://user:pass@host:5432/db?sslmode=require` connection string into `DB_URL`, [`DatabaseUrlConfig`](../backend/src/main/java/com/quizroyale/quiz_royale/config/DatabaseUrlConfig.java#L1-L80) and [`PostgresUrlNormalizer`](../backend/src/main/java/com/quizroyale/quiz_royale/config/PostgresUrlNormalizer.java#L1-L125) automatically extract credentials and construct a clean `jdbc:postgresql://` datasource before Hibernate connects.

### Step 2: Deploy Backend Docker Service (Render or Railway)
1. Create a **Web Service** linked to your GitHub repository with:
   - **Root Directory:** `backend`
   - **Runtime / Environment:** `Docker` (uses [`backend/Dockerfile`](../backend/Dockerfile#L1-L29))
2. Set every required environment variable before triggering the deploy:

| Environment Variable | Example Production Value | Purpose |
| --- | --- | --- |
| `SPRING_PROFILES_ACTIVE` | `prod` | Activates `application-prod.properties` (PostgreSQL, hides SQL logs, enforces strong secrets). |
| `DB_URL` | `jdbc:postgresql://ep-xxx.aws.neon.tech:5432/neondb?sslmode=require` | Neon database connection string. |
| `DB_USER` | `neondb_owner` | PostgreSQL role name. |
| `DB_PASSWORD` | `<neon-password>` | PostgreSQL role password. |
| `JWT_SECRET` | `<32-byte base64 string>` | Signing key for JWTs (`openssl rand -base64 32`). Never reuse dev defaults! |
| `JWT_EXPIRATION_MS` | `86400000` | JWT validity duration in milliseconds (`24` hours). |
| `ADMIN_USERNAME` | `admin` | Bootstrapped admin handle created by `DataInitializer`. |
| `ADMIN_EMAIL` | `admin@quizroyale.com` | Bootstrapped admin email. |
| `ADMIN_PASSWORD` | `<StrongPass1!>` | Must satisfy `PasswordPolicy` (`8–128` chars, upper, lower, digit, special char, no spaces) because `ENFORCE_STRONG_ADMIN_PASSWORD` defaults `true` in `prod`. |
| `SEED_QUESTIONS` | `false` (`true` for first deploy if you want all `1,000` CSV starter rows) | Auto-populates empty question bank at boot when `true`. |
| `CORS_ALLOWED_ORIGINS` | `https://quiz-royale.vercel.app` | Comma-separated frontend origins allowed by both REST CORS and WebSocket `setAllowedOriginPatterns`. **No trailing `/`.** |
| `BATTLE_DISCONNECT_GRACE_SECONDS` | `30` | Delay before marking a disconnected live player forfeited. |
| `CLEANUP_INTERVAL_MS` | `900000` | Periodic stale match/session sweep cadence (`15` minutes). |

### Step 3: Deploy Frontend on Vercel
1. Import the same repository in **Vercel** with:
   - **Root Directory:** `frontend`
   - **Framework Preset:** `Vite`
   - **Build Command:** `npm run build` (`tsc -b && vite build`)
   - **Output Directory:** `dist`
2. Add environment variable under Vercel Project Settings:
   - `VITE_API_BASE_URL=https://<your-backend>.onrender.com` (exact HTTPS backend root URL, **NO trailing `/`**).
   - Leave `VITE_WS_URL` unset unless terminating WebSockets on a custom host (`useBattleSocket` derives `wss://<your-backend>.onrender.com/ws` automatically).
3. Deploy Vercel, copy its assigned `https://<your-app>.vercel.app` domain, and ensure `CORS_ALLOWED_ORIGINS` on your backend matches it verbatim (then redeploy the backend if updated).
4. **Important:** Because Vite bakes `VITE_*` variables statically into compiled JS files during `npm run build`, editing `VITE_API_BASE_URL` later requires triggering a new Vercel deployment.

---

## 7. Self-Hosted Linux VPS Option (Single Container + Reverse Proxy)

To host the backend container directly on your own Ubuntu/Debian VPS:

```bash
# 1. Build backend image from backend/
cd backend
docker build -t quiz-royale-backend:latest .

# 2. Create /etc/quiz-royale.env (mode 600) with all variables from backend/.env.example

# 3. Run detached container bound locally behind Caddy or Nginx TLS reverse proxy
docker run -d \
  --name quiz-royale-api \
  --restart unless-stopped \
  -p 127.0.0.1:8080:8080 \
  --env-file /etc/quiz-royale.env \
  quiz-royale-backend:latest
```

Make sure your reverse proxy (Caddy/Nginx) sets `Upgrade` and `Connection: upgrade` headers and client body size `>= 5m` on `/ws` and `/api/admin/questions/import` so WebSocket STOMP frames and CSV uploads pass cleanly.

---

## 8. Verification Checklist & Troubleshooting Matrix

### Post-Deploy Smoke Checks
1. **Health Endpoint:** `GET https://<backend>/api/auth/health` returns `200 OK` (`{"status":"UP"}`).
2. **Navbar & Auth Check:** Open `https://<vercel-app>/auth` -> confirm zero CORS errors in DevTools -> register a player or log into Admin portal -> Navbar green `API Ready` indicator appears.
3. **Question Bank Seed / Import:** Open `/practice` -> check question summary totals (`0` if `SEED_QUESTIONS=false` until CSV uploaded via `/admin`).
4. **STOMP Diagnostic:** Open `/socket-test` -> verify connection switches cleanly to connected -> send Public & Private Ping -> observe immediate echo frames.
5. **Multiplayer Room Test:** Create room on Tab 1 -> join room code from an Incognito window (different player account) -> verify Ready toggle, `3 -> 2 -> 1` launch countdown, synced timer, and final leaderboard.

### Common Failure Diagnosis

| Symptom | Root Cause | Fix |
| --- | --- | --- |
| **Container crashes at startup: `Admin seed password ... must satisfy PasswordPolicy`** | `ADMIN_PASSWORD` is missing, weak (e.g. `admin123`), or contains spaces while `prod` profile enforces `ENFORCE_STRONG_ADMIN_PASSWORD=true`. | Update `ADMIN_PASSWORD` to an `8+` char password containing uppercase, lowercase, number, and symbol (no spaces). |
| **CORS blocked in browser console despite setting `CORS_ALLOWED_ORIGINS`** | Trailing `/` included in `CORS_ALLOWED_ORIGINS` (e.g. `https://app.vercel.app/`) or missing `https://` scheme. | Remove trailing `/` from both `CORS_ALLOWED_ORIGINS` (backend) and `VITE_API_BASE_URL` (Vercel) and redeploy. |
| **Container fails on build/boot: `./gradlew: not found`** | Windows checked out `backend/gradlew` with CRLF (`\r\n`). | Ensure [`.gitattributes`](../.gitattributes#L1) stays committed (`backend/gradlew text eol=lf`) and run `git add --renormalize .`. |
| **`/battle/K7M2P9` reload returns `404 NOT_FOUND` on Vercel** | Static SPA fallback rewrite missing. | Verify [`frontend/vercel.json`](../frontend/vercel.json#L1-L8) sits inside `frontend/` and Root Directory in Vercel is set to `frontend`. |
| **Initial login / session restore spins for `30–50s` then succeeds** | Render free tier spun down the idle backend container after 15 minutes of inactivity. | Normal cold-start behavior; `SessionRestoreFallback` ([`App.tsx`](../frontend/src/App.tsx#L14-L41)) displays a wakeup explanation at `2.5s`, and `apiFetch` waits patiently without premature timeouts. |
| **SocketTestPage / BattleRoomPage fails WebSocket upgrade (`403` / `1006`)** | `CORS_ALLOWED_ORIGINS` rejects the Origin header during HTTP `101 Upgrade`, or `VITE_WS_URL` has typo (`ws://` on `https://` page triggers Mixed Content block). | Ensure Origin matches `CORS_ALLOWED_ORIGINS` without trailing slash, and leave `VITE_WS_URL` blank so `useBattleSocket` auto-selects `wss://`. |
