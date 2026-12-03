# 05 — Local Setup, Deployment Architecture, Tests & Step-by-Step Cloud Deployment

Everything you need to run Quiz Royale on your own laptop, understand **why** our production deployment uses **Vercel (Frontend) + Docker (`backend/Dockerfile`) + Cloud PostgreSQL**, verify all **91 automated backend tests**, and deploy live step by step — written clearly without assuming prior Docker or DevOps experience.

---

## Table of Contents
1. [Final Production Architecture (Why Vercel + Backend Docker + Cloud PostgreSQL?)](#1-final-production-architecture-why-vercel--backend-docker--cloud-postgresql)
2. [How to Run Everything on Your Laptop (Dev & Optional Local Docker)](#2-how-to-run-everything-on-your-laptop-dev--optional-local-docker)
3. [Deployment & Container Files Explained Line-by-Line](#3-deployment--container-files-explained-line-by-line)
4. [All 16 Automated Test Suites (`91` Tests Total)](#4-all-16-automated-test-suites-91-tests-total)
5. [Step-by-Step Guide: How to Deploy Now (`Cloud PostgreSQL + Backend Docker + Vercel`)](#5-step-by-step-guide-how-to-deploy-now-cloud-postgresql--backend-docker--vercel)
6. [Complete Environment Variable Guide & Pre-Launch Checklist](#6-complete-environment-variable-guide--pre-launch-checklist)
7. [Alternative Self-Hosted Option: Single Linux VPS (`Docker + Caddy`)](#7-alternative-self-hosted-option-single-linux-vps-docker--caddy)
8. [Quick Fixes for Common Problems](#8-quick-fixes-for-common-problems)

---

## 1. Final Production Architecture (Why Vercel + Backend Docker + Cloud PostgreSQL?)

Our final live deployment uses **three separate cloud pieces** — with **no Docker and no Nginx needed for the frontend**:

```mermaid
flowchart LR
    U["User Browser (Chrome / Phone)"] -->|"1. Loads HTML / CSS / JS + vercel.json"| V["Vercel (Frontend Static Host)"]
    U -->|"2. Direct HTTPS /api/* & WSS /ws via VITE_API_BASE_URL"| B["Render / Railway (backend/Dockerfile: Java 25 + Spring Boot)"]
    B -->|"3. JDBC SSL: jdbc:postgresql://...?sslmode=require"| D["Cloud PostgreSQL (Neon / Supabase / Render Postgres)"]
```

### Every Deployment Question Explained Clearly

1. **Why do we need Cloud PostgreSQL instead of local H2 or local PostgreSQL?**
   - **Locally (`application.properties`):** When running `.\gradlew.bat bootRun` on your laptop, Spring Boot uses **H2 (`jdbc:h2:mem:quiz_royale`)** with `ddl-auto=create-drop`. H2 sits strictly in your computer's temporary RAM — stopping Java deletes every user account, score, practice stat, and uploaded CSV question.
   - **Why `localhost:5432` fails in the cloud:** In `application-prod.properties`, `DB_URL` defaults to `jdbc:postgresql://localhost:5432/quiz_royale`. Inside a deployed container, **`localhost` means inside that single container itself — NOT your laptop!** [backend/Dockerfile](../backend/Dockerfile) installs only Java 25 (`eclipse-temurin:25-jre`) + `app.jar`, with no database inside it, so connecting to `localhost:5432` online crashes immediately unless you provide a Cloud PostgreSQL `DB_URL`.
   - **Why databases stay separate from app containers:** Cloud providers destroy and replace backend containers every time you deploy new code or restart. Putting PostgreSQL in a dedicated **Cloud PostgreSQL** service (`Neon`, `Supabase`, `Render Postgres`, or `Railway Postgres`) with `JPA_DDL_AUTO=update` keeps all users, questions, and stats saved safely on persistent storage across every backend update.

2. **Why do we NOT Dockerize the Frontend (`Vercel` instead of Nginx container)?**
   - **React does NOT run inside a server container — React runs inside the user's Chrome browser!** When `npm run build` (`tsc -b && vite build`) runs, Vite compiles all `.ts`/`.tsx` files into static `HTML`, `CSS`, and `.js` files inside `frontend/dist/`.
   - Hosting those static files on **Vercel** gives automatic global HTTPS and handles page refreshes like `/practice/5` or `/battle/K7M2P9` via [frontend/vercel.json](../frontend/vercel.json) — without building or running any Docker container or Nginx server for the frontend.

3. **What Nginx is — and why our codebase doesn't even need it:**
   - **Nginx** is simply an HTTP web server with two common jobs: handing out static `dist/` files inside a container, or acting as a reverse proxy router on a single shared machine.
   - **Why we removed `frontend/Dockerfile` and `frontend/nginx.conf`:** Docker's internal `http://backend:8080` name ONLY works when both containers share the same server. In our deployment, Frontend lives on **Vercel** (`https://your-app.vercel.app`) and Backend runs in **Render/Railway** (`https://your-backend.onrender.com`). Setting `VITE_API_BASE_URL=https://your-backend.onrender.com` lets Chrome talk directly to the backend over `https://` and `wss://`, while Vercel handles static files and page refreshes (`vercel.json`) — zero frontend Docker and zero Nginx required!

4. **Why ONLY the Backend uses Docker ([backend/Dockerfile](../backend/Dockerfile)):**
   - Serverless functions (like Vercel Functions or AWS Lambda) shut down right after returning an HTTP response. Quiz Royale needs an **always-on Java 25 server** to hold live `/ws` STOMP WebSocket connections, `SimpleBroker`, `256` per-room locks, and `battle-scheduler` daemon timers in memory.
   - Packaging `backend/` as a Docker container guarantees Java 25, Gradle dependencies, and [application-prod.properties](../backend/src/main/resources/application-prod.properties) (`server.port=${PORT:8080}`) run identically on Render, Railway, or any Docker host.
5. **Why we do NOT use `docker-compose.yml`:**
   - Local development runs directly in two terminals with zero Docker overhead (Java H2 in-memory DB on `8080` + Vite hot-reload on `5173`), while production hosts use a single managed `backend/Dockerfile` service connected to external Cloud PostgreSQL (Neon/Render/Supabase) and static Vercel frontend hosting. Removing `docker-compose.yml` avoids maintaining two separate wiring paths.

---

## 2. How to Run Everything on Your Laptop (Dev & Optional Local Docker)

### What You Need Installed
- **Java `25` JDK** (`java -version`)
- **Node.js `20+` & npm** (`node -v`, `npm -v`)
- **Docker Desktop** *(optional — only needed if running Method 2 locally)*

### Method 1: Run Without Docker (Fastest When Editing Code)
1. **Terminal 1 — Start Java Backend (`8080` + H2 in-memory DB):**
   ```powershell
   cd "E:\Quiz Royale\backend"
   .\gradlew.bat bootRun
   ```
   Wait until the console says Tomcat started on `8080`. `DataInitializer` automatically creates `admin` / `admin123` (`ADMIN`) and seeds all `1,000` CS questions (`112` in `DSA` + `111` each across the other `8` subjects) from `questions-seed.csv`.

2. **Terminal 2 — Start React Frontend (`5173`):**
   ```powershell
   cd "E:\Quiz Royale\frontend"
   npm.cmd install
   npm.cmd run dev
   ```
   Open [http://localhost:5173](http://localhost:5173). Vite automatically forwards `/api` and `/ws` to `http://localhost:8080`. Click **Admin Login** (`admin` / `admin123` locally) or register a new player under **User Login → Register**.

### Method 2: Optional Local Backend Docker Build
```powershell
cd "E:\Quiz Royale\backend"
docker build -t quiz-royale-backend .
docker run --rm -p 8080:8080 --env-file .env quiz-royale-backend
```
Runs the production Java 25 container locally against whatever `DB_URL`, `JWT_SECRET`, and `ADMIN_PASSWORD` are set in `backend/.env`. Then run `npm.cmd run dev` inside `frontend/` and open [http://localhost:5173](http://localhost:5173).

---

## 3. Deployment & Container Files Explained Line-by-Line

### 3.1 Production Deployment Files
- **[backend/Dockerfile](../backend/Dockerfile) (`Lines 1–29`) & [backend/.dockerignore](../backend/.dockerignore) (`Lines 1–10`):**
  - `.dockerignore` skips `.gradle/`, `build/`, `bin/`, `.idea/`, `.vscode/`, `*.iml`, `out/`, and `.env` / `.env.*` (`!.env.example`) so secrets from your local `.env` are never copied into Docker build images.
  - **Stage 1 (`FROM eclipse-temurin:25-jdk AS builder`, `Lines 4–13`):** Copies `gradlew`, `gradle/`, `build.gradle`, and `settings.gradle` **before** copying `src/`, then runs `chmod +x gradlew && ./gradlew dependencies --no-daemon` (`Line 10`). *(Gradle's `--no-daemon` CLI flag stops Gradle from leaving a separate background build worker process running after a one-time Docker build finishes — unrelated to Java's `setDaemon(true)` timer threads in `BattleService`.)* Copying `build.gradle` before `src/` lets Docker cache downloaded libraries when only Java code changes. Line `13` packages `app.jar` via `./gradlew bootJar -x test --no-daemon`.
  - **Stage 2 (`FROM eclipse-temurin:25-jre`, `Lines 18–29`):** Uses a slim Java runtime image without JDK compiler tools, creates restricted non-root user `appuser` (`Line 21`: `groupadd`/`useradd`), `chown`s `app.jar`, switches to `USER appuser` (`Line 26`) so the container process never runs as root, exposes `8080`, and runs `["java", "-jar", "app.jar"]`. (`application-prod.properties` binds `server.port=${PORT:8080}` automatically when cloud hosts pass `$PORT`.)
- **[backend/.env.example](../backend/.env.example) (`Lines 1–27`):** Copy-pasteable backend production env vars (`SPRING_PROFILES_ACTIVE`, `DB_URL`, `DB_USER`, `DB_PASSWORD`, `JWT_SECRET`, `ADMIN_USERNAME`, `ADMIN_EMAIL`, `ADMIN_PASSWORD`, `SEED_QUESTIONS`, `CORS_ALLOWED_ORIGINS`) with brief comments.
- **[frontend/vercel.json](../frontend/vercel.json) (`Lines 1–8`):** Tells Vercel to rewrite every URL (`/(.*)`) to `/index.html` so refreshing `/practice/5` or `/battle/K7M2P9` loads React instead of `404`.
- **[frontend/.env.example](../frontend/.env.example) (`Lines 1–5`):** Copy-pasteable Vercel frontend env vars (`VITE_API_BASE_URL` required in Vercel before building; optional `VITE_WS_URL`).
- **[.gitignore](../.gitignore) (`Lines 1–28`) & [.gitattributes](../.gitattributes) (`Lines 1–4`):** `.gitignore` keeps secrets (`.env`, `.env.*`), `node_modules/`, `dist/`, `build/`, `.gradle/`, and archives out of GitHub while keeping `.env.example` tracked. `.gitattributes` enforces Linux `LF` line endings on `backend/gradlew` and `*.sh` (critical so Docker on Linux never hits `\r` syntax errors when running `./gradlew` created on Windows) and `CRLF` on `*.bat`.

---

## 4. All 16 Automated Test Suites (`91` Tests Total)

Always run all backend tests and frontend TypeScript + Vite build before pushing to deploy:
```powershell
cd "E:\Quiz Royale\backend"
.\gradlew.bat clean test

cd "E:\Quiz Royale\frontend"
npm.cmd run build
```

### Every Test File Explained (`91` `@Test` Methods)

| Test Suite | How It Runs | Tests | What It Checks |
|---|---|---|---|
| `QuizRoyaleApplicationTests` | `@SpringBootTest` | `1` | Confirms the full Spring Boot server boots cleanly with `DataInitializer` and `@EnableScheduling` |
| `AuthAndUserIntegrationTest` | `@SpringBootTest` + `MockMvc` | `5` | `/api/auth/health`, `/api/auth/logout` `401` guard, missing/invalid JWT rejection (`401`), weak password & `@Valid` form errors (`400`), register -> role-checked login (`PLAYER` / `ADMIN` tab `403` guard) -> `/api/users/me` flow |
| `AdminQuestionIntegrationTest` | `@SpringBootTest` + `MockMvc` | `3` | `ADMIN` vs `PLAYER` access rules, create/edit/delete lifecycle + `409` duplicate check, bad input errors |
| `QuestionCatalogAndImportIntegrationTest` | `@SpringBootTest` + `MockMvc` | `3` | `/api/questions/categories` difficulty breakdown counts, `/api/admin/questions/import` valid upload & empty file `400` |
| `PracticeIntegrationTest` | `@SpringBootTest` + `MockMvc` | `3` | `UNTIMED` drill & stats surviving admin question deletion (Snapshot Pattern!), `TIMED` deadline expiration & other-user `403` block, `excludeQuestionIds` non-repeating consecutive sessions, auto-cleanup on new start, and `POST /api/auth/logout` session cleanup |
| `BattleIntegrationTest` | `@SpringBootTest(RANDOM_PORT)` + real STOMP WebSockets | `5` | Live self-paced REST + WebSocket battle (`MATCH_STARTED`, spoiler-free `questions[]`, 1-step `POST /next` `{ selectedOption }` locking without option auto-lock, legacy STOMP `/answer`, duplicate rejection, flat `+100` scoring + unlocked `review[]`), `5s` whole-battle timeout finalizing unfinished players, mid-match Wi-Fi drop reconnect recovery & `1s` grace cancellation, plus `excludeQuestionIds` non-repeating battles and `/leave` deleting finished/cancelled rooms once all connected viewers exit |
| `WebSocketFoundationIntegrationTest` | `@SpringBootTest(RANDOM_PORT)` + `WebSocketStompClient` | `2` | Rejecting missing/bad JWT on STOMP `CONNECT` + verifying `/app/ping -> /topic/pong` and `/app/ping/private -> /user/queue/reply` |
| `QuestionRepositoryTest` | `@DataJpaTest` | `4` | Auto timestamps, edit duplicate check, 4 category/difficulty queries, hard delete |
| `QuestionImportServiceTest` | `@DataJpaTest` | `6` | Imports real `questions-seed.csv` (`1,000` questions — `112` in `DSA` and `111` each across all other `8` subjects, skipping duplicates on re-run), imports `quiz-royale-template.csv` (`9` rows covering all `9` backend categories), malformed quotes/BOM/duplicates + aliases (`C++`/`OS`/`OOP`/`CN`/`SYS_DESIGN`/`DB`), bad header `400`, `parseCsvLine` quotes & commas |
| `DataInitializerTest` | Mockito Unit Test | `4` | Verifies local seeding (`seedQuestions=true`), skipping CSV auto-seed in production (`seedQuestions=false`), creating `ADMIN` from env vars, skipping duplicate emails, and rejecting weak `ADMIN_PASSWORD` when enforced in `prod` |
| `PostgresUrlNormalizerTest` | Unit + Spring Binding Test | `7` | Verifies `PostgresUrlNormalizer` and `DatabaseUrlConfig` convert `postgres://`, `postgresql://`, and `jdbc:postgresql://user:pass@...` URLs into clean `org.postgresql.Driver`-accepted JDBC URLs (preserving `+`, decoding `%XX`, untouched H2 URLs, and respecting explicit `DB_USER` / `DB_PASSWORD` overrides) |
| `JwtServiceTest` | Plain Java | `4` | Token creation plus tampered, malformed, and expired token rejection |
| `UserServiceTest` | Mockito Unit Test | `13` | Username trim + email lowercase, strong password + username-substring guards (`400`), BCrypt hash, conflict checks, login by username or email, wrong password `401`, `expectedRole` `403` guards (`PLAYER` vs `ADMIN`), user lookup |
| `QuestionServiceTest` | Mockito Unit Test | `9` | Spacing cleanup, duplicate checks, 4 filter query routes, missing `404`, single-query subject summaries, `selectQuestionsWithExclusions` unseen-first + random fallback once exhausted |
| `PracticeServiceTest` | Mockito Unit Test | `9` | Default `180s` timed mode hiding scores/answers until `COMPLETED`, too-few-questions `400`, spoiler-free stats + duplicate `409`, 1-click `nextQuestion` advancement & review unlock, expired `TIMED` session auto-completion, owner `403`, prior finished-session cleanup on new start, `excludeQuestionIds` filtering, and logout/stale cleanup |
| `BattleServiceTest` | Mockito Unit Test | `13` | Room creation (`25Q` / `180s`), full room `409`, host-only / `>=2` / ready checks, host handoff on leave, cancel broadcast, invalid payload ack rejection, flat `+100` scoring + masked live ack/leaderboard, `advanceQuestion` 1-step `BattleNextRequest` submit+lock+advance, unanswered `400` & completion, post-finish `leaveRoom` deletion only when last connected player leaves, and scheduled stale-room cleanup |

#### How These Test Types Work (Fast vs. Full End-to-End)
- **Plain Java, Config & Mockito Tests (`JwtServiceTest`, `DataInitializerTest`, `PostgresUrlNormalizerTest`, `*ServiceTest` — `59` tests):** Replace SQL repositories with fake Mockito objects or isolated Spring property binding contexts. Runs in milliseconds without starting Tomcat or a live DB server.
- **Database Tests (`QuestionRepositoryTest`, `QuestionImportServiceTest` — `10` tests):** `@DataJpaTest` starts **only** Hibernate + in-memory H2 SQL (`create-drop`) to verify real SQL queries and CSV saving.
- **Full HTTP Integration Tests (`14` tests):** `@SpringBootTest` + `@AutoConfigureMockMvc` boots the whole app and sends simulated HTTP requests through Spring Security + SQL via `MockMvc`.
- **Live WebSocket Integration Tests (`8` tests incl. boot smoke test):** `@SpringBootTest(webEnvironment = RANDOM_PORT)` starts embedded Tomcat on a random port and opens real `WebSocketStompClient` connections (`BattleIntegrationTest Lines 59–61` shortens `battle.disconnect-grace-seconds=1` so reconnect/cancellation timing tests finish quickly). All integration suites clean up rows in `@AfterEach`.

---

## 5. Step-by-Step Guide: How to Deploy Now (`Cloud PostgreSQL + Backend Docker + Vercel`)

### Step 0 — Push Latest Code to GitHub
Confirm `.\gradlew.bat clean test` (`91` tests) and `npm.cmd run build` pass locally, then commit and push your repository to GitHub (Vercel and Render/Railway deploy straight from your GitHub repo).

### Step 1 — Create Your Cloud PostgreSQL Database (**Neon**, **Supabase**, or **Render PostgreSQL**)
1. Sign in to [Neon](https://neon.tech) (free tier stays available) or Render/Railway PostgreSQL and create a new PostgreSQL database (e.g., `quiz_royale`).
2. Copy the connection details (**host**, **database name**, **username**, **password**).
3. **Recommended Clean JDBC Split (Plus Automatic Normalization Fallback):** Cloud dashboards often show a connection string starting with `postgresql://`:
   ```text
   postgresql://neondb_owner:mYpAsSwOrD@ep-cool-sky-12345.us-east-2.aws.neon.tech/neondb?sslmode=require&channel_binding=require
   ```
   Standard `org.postgresql.Driver` rejects both `postgresql://...` and `jdbc:postgresql://user:pass@host/db` (`claims to not accept jdbcUrl`). While Quiz Royale's [DatabaseUrlConfig.java](../backend/src/main/java/com/quizroyale/quiz_royale/config/DatabaseUrlConfig.java) automatically normalizes pasted `postgres://`, `postgresql://`, or `jdbc:postgresql://user:pass@...` URLs at boot (and extracts credentials if `DB_USER`/`DB_PASSWORD` weren't set), splitting them cleanly into 3 separate env vars remains best practice:
   - **`DB_URL`:** `jdbc:postgresql://ep-cool-sky-12345.us-east-2.aws.neon.tech:5432/neondb?sslmode=require` *(clean host + `:5432` + `/db?sslmode=require`, with no `user:pass@` embedded in the URL)*
   - **`DB_USER`:** `neondb_owner`
   - **`DB_PASSWORD`:** `mYpAsSwOrD`

### Step 2 — Generate Strong Production Secrets
`JwtService.java` (`Lines 31–32`) decodes `JWT_SECRET` as **Base64** and requires **`>= 32` decoded bytes (`>= 256` bits)**. Generate one now:
- **Windows PowerShell:**
  ```powershell
  $b = New-Object byte[] 32; [System.Security.Cryptography.RandomNumberGenerator]::Create().GetBytes($b); [Convert]::ToBase64String($b)
  ```
- **Linux / macOS / Git Bash:**
  ```bash
  openssl rand -base64 32
  ```
Also pick a strong `ADMIN_PASSWORD` (never use `"admin123"` online).

### Step 3 — Deploy Backend Docker Container (**Render** or **Railway**)
> **Hosting note:** Render Free tier sleeps after ~15 minutes of inactivity (causing ~30–50s wake-up delays and dropping any active WebSocket battle mid-sleep). **Railway** or an always-on **Render Starter** instance is best if running uninterrupted live battles; Render Free still works for testing/demos.

On **Render** (*New → Web Service → Connect GitHub repo*):
- **Root Directory:** `backend`
- **Language / Runtime:** `Docker` (automatically uses [backend/Dockerfile](../backend/Dockerfile))
- **Health Check Path:** `/api/auth/health`
- **Environment Variables:**
  ```env
  SPRING_PROFILES_ACTIVE=prod
  DB_URL=jdbc:postgresql://<your-pg-host>:5432/<your-db>?sslmode=require
  DB_USER=<your-pg-user>
  DB_PASSWORD=<your-pg-password>
  JWT_SECRET=<your-generated-base64-secret>
  ADMIN_USERNAME=admin
  ADMIN_EMAIL=admin@quizroyale.com
  ADMIN_PASSWORD=<your-strong-admin-password>
  CORS_ALLOWED_ORIGINS=http://localhost:5173
  ```
  *(On **Railway**: New Project → Deploy from GitHub repo → Settings → Root Directory: `backend`, add the exact same environment variables, generate a public domain under Networking.)*

Deploy and wait for logs to show Tomcat started and `DataInitializer` created your `ADMIN` account (with an empty question bank ready for your own CSV upload, since `SEED_QUESTIONS` defaults to `false` in production). Verify in your browser or terminal:
```bash
curl https://<your-backend-domain>/api/auth/health
```
Expected output: `{"status":"UP"}`.

### Step 4 — Deploy Frontend on **Vercel** (`frontend/`, Zero Docker)
1. Open [Vercel](https://vercel.com) → **Add New Project** → Import your GitHub repo.
2. Configure Project Settings:
   - **Root Directory:** `frontend`
   - **Framework Preset:** `Vite`
   - **Build Command:** `npm run build`
   - **Output Directory:** `dist`
3. Add **Environment Variables** before clicking Deploy:
   - **`VITE_API_BASE_URL`** = `https://<your-backend-domain>` *(example: `https://quiz-royale-backend.onrender.com` — **NO trailing `/`!**)*
   - Leave **`VITE_WS_URL` empty** — `buildWsUrl()` automatically turns `https://` into `wss://<your-backend-domain>/ws`.
4. Click **Deploy**. Vercel builds `dist/`, applies [frontend/vercel.json](../frontend/vercel.json), and gives you your public frontend URL (e.g., `https://quiz-royale-xxx.vercel.app`).

### Step 5 — Update Backend `CORS_ALLOWED_ORIGINS` With Your Live Vercel URL
1. Copy your exact Vercel URL from Chrome's address bar (e.g., `https://quiz-royale-xxx.vercel.app`, **no trailing `/`**).
2. In **Render / Railway → Backend → Environment Variables**, change:
   ```env
   CORS_ALLOWED_ORIGINS=https://quiz-royale-xxx.vercel.app
   ```
   *(You can comma-separate multiple URLs if you also attach a custom domain later, e.g., `https://quiz-royale-xxx.vercel.app,https://quizroyale.com`.)*
3. Save / redeploy the backend service so Spring Security + `WebSocketConfig` load the new allowed origin.

### Step 6 — Live Verification Checklist (Run Right After Deploying)
1. **Health Check:** Open `https://<your-backend-domain>/api/auth/health` → confirms `{"status":"UP"}`.
2. **Admin Login & CSV Question Upload:** Open your Vercel URL, sign in with your `ADMIN_USERNAME` + `ADMIN_PASSWORD`, open **Admin Bank**, click **Download CSV Template** (`quiz-royale-template.csv`) or add questions manually, and upload your CSV into Cloud PostgreSQL.
3. **Solo Practice:** Start an Untimed or Timed practice session using your uploaded questions and refresh the page mid-quiz to confirm state restores cleanly from PostgreSQL (`vercel.json` + `PracticePage`).
4. **Live WebSocket (`wss://`) Check:** Visit `/socket-test` (`SocketTestPage`), confirm green **`STOMP Connected`**, and click Broadcast + Private Ping buttons.
5. **2-Browser Live Battle Test:** Open Chrome normal window (Player 1) + Incognito window (Player 2), create a room, mark ready, start, answer, click `Next`, and verify final podium rankings + full answer review!

---

## 6. Complete Environment Variable Guide & Pre-Launch Checklist

### Backend (`SPRING_PROFILES_ACTIVE=prod`)

| Name | Default / Required | What It Controls |
|---|---|---|
| `SPRING_PROFILES_ACTIVE` | Set to `prod` | Turns on `application-prod.properties` (PostgreSQL, strict secret checks, hides SQL logs) |
| `DB_URL` | Default `jdbc:postgresql://localhost:5432/quiz_royale` | Cloud PostgreSQL JDBC link (`jdbc:postgresql://host:5432/db?sslmode=require`; `DatabaseUrlConfig` also auto-normalizes pasted `postgresql://` or `jdbc:postgresql://user:pass@...` URLs cleanly) |
| `DB_USER` / `DB_PASSWORD` | Defaults `quizuser` / `quizpass` | Cloud PostgreSQL username & password; always set real values online |
| `JPA_DDL_AUTO` | Default `update` | Creates tables automatically on first boot without wiping saved rows on restarts |
| `PORT` | Default `8080` | Web server port (Render/Railway set `$PORT` automatically) |
| `JWT_SECRET` | **Required (no default)** | Base64 signing key (`>= 32` decoded bytes); server refuses to boot if missing |
| `JWT_EXPIRATION_MS` | Default `86400000` (`24h`) | How long login tokens remain valid (in milliseconds) |
| `ADMIN_USERNAME` / `ADMIN_EMAIL` | Defaults `admin` / `admin@quizroyale.com` | Starter `ADMIN` handle & email seeded on first boot by `DataInitializer` (change **both** plus password later to add another Admin) |
| `ADMIN_PASSWORD` | **Required (no default)** | Strong starter admin password (`PasswordPolicy`: 8–128 chars, upper, lower, number, special char, no spaces); server refuses to boot if missing or weak |
| `SEED_QUESTIONS` | Default `false` | Production defaults to `false` (upload your own CSV via Admin Bank); set `true` locally or only if you want the 1,000 starter CSV rows auto-imported |
| `CORS_ALLOWED_ORIGINS` | Default `http://localhost:5173,http://localhost:3000,http://localhost` | Comma-separated exact `https://` Vercel/custom frontend URLs (no trailing `/`) |
| `BATTLE_DISCONNECT_GRACE_SECONDS` | Default `30` | Seconds before an offline player is removed / replaced as host |
| `CLEANUP_INTERVAL_MS` | Default `900000` (`15m`) | Fixed-delay interval (ms) for `@Scheduled` cleanup of stale Practice sessions and finished/abandoned Battle rooms |

### Frontend (Vercel Build Settings)

| Name | Required in Vercel | What It Controls |
|---|---|---|
| `VITE_API_BASE_URL` | **Yes** (`https://<your-backend-domain>`) | Public backend URL baked directly into `frontend/dist/*.js` during `npm run build` |
| `VITE_WS_URL` | Optional (leave empty) | Explicit `wss://<backend>/ws` override; if blank, `buildWsUrl()` auto-builds `wss://<VITE_API_BASE_URL-host>/ws` |

> **Remember:** Vite compiles `VITE_*` variables directly into `frontend/dist/*.js` during `npm run build`. Changing `VITE_API_BASE_URL` on Vercel always requires clicking **Redeploy** so Vite rebuilds the JS bundle!

### Key Server Rules & Common Account Questions
1. **Always-On Single Backend Container (`1` Multithreaded JVM Instance):** Right now Quiz Royale deploys `1` backend container, which uses Java multithreading inside that single JVM process — Tomcat's reusable HTTP worker pool (`10–200` threads) serves parallel REST calls, Tomcat's NIO `Poller` handles open idle `/ws` WebSockets with `0` pinned threads per socket, and `BattleService` runs a `4`-thread `"battle-scheduler"` delay-queue pool for any number of active rooms (`SimpleBroker`, `256` per-room locks, `activeRoomTimers`, and `userActiveSessions`). Scaling out horizontally to **`2+` separate load-balanced backend containers** later would require moving STOMP broadcasting to Redis/RabbitMQ (`enableStompBrokerRelay`) plus shared distributed locks/timers.
2. **`https://` Requires `wss://`:** Chrome automatically blocks an `https://` Vercel site from opening insecure `http://` or `ws://` connections. Always use `https://` for `VITE_API_BASE_URL`.
3. **Adding Additional Admin Accounts via Env Vars:** Because `DataInitializer` checks `!existsByUsername && !existsByEmail`, changing **both** `ADMIN_USERNAME` AND `ADMIN_EMAIL` (plus `ADMIN_PASSWORD`) in Render/Railway and restarting creates a new `ADMIN` row in PostgreSQL without touching your earlier Admins.
4. **Can the same account be logged in on multiple devices at once?**
   - **Yes:** Authentication uses stateless JWTs (`SessionCreationPolicy.STATELESS`), so logging in from a laptop and a phone simultaneously gives each device its own valid `24h` token.
   - **Practice:** Opening `/practice/:id` on a second device reads the live state from SQL cleanly (duplicate answer picks are blocked by `409`).
   - **Battles (`BattleService.userActiveSessions`):** Tracks a set of active WebSocket session IDs per username, so two tabs/devices receive live room events together and closing one spare device/tab keeps you online as long as the other stays connected. *(Use separate accounts when testing 2-player head-to-head battles.)*
5. **Credential & Secret Hygiene (Extra Info):** Never commit `backend/.env` or paste real database passwords (`DB_PASSWORD`, `DB_URL`) into GitHub issues or shared crash logs. If a Neon or Render database password ever appears in logs or screenshots, rotate the password immediately in your database provider dashboard and update the Render/Railway env vars.

### Pre-Launch Checklist
- [ ] Cloud PostgreSQL created and converted cleanly to `jdbc:postgresql://host:5432/db?sslmode=require`
- [ ] `SPRING_PROFILES_ACTIVE=prod` enabled on backend container
- [ ] Strong Base64 `JWT_SECRET` (`>= 32` bytes) and strong `ADMIN_PASSWORD` set
- [ ] `VITE_API_BASE_URL=https://<backend-domain>` (no trailing `/`) set on Vercel before building
- [ ] `CORS_ALLOWED_ORIGINS=https://<your-app>.vercel.app` (no trailing `/`) updated on backend
- [ ] `.\gradlew.bat clean test` (`91` tests) and `npm.cmd run build` pass

---

## 7. Alternative Self-Hosted Option: Single Linux VPS (`Docker + Caddy`)

If you ever decide to self-host the backend + PostgreSQL on a single Linux VPS (`Hetzner`, `DigitalOcean`, `AWS EC2`, `Oracle Cloud`) while keeping the frontend on Vercel:
1. Install Docker and PostgreSQL (or managed DB), clone the repo, copy `backend/.env.example` into `.env` with real secrets (`JWT_SECRET`, strong `ADMIN_PASSWORD`, `DB_PASSWORD`, `CORS_ALLOWED_ORIGINS=https://your-app.vercel.app`), build [backend/Dockerfile](../backend/Dockerfile), and run the container with `--env-file .env`.
2. Put **Caddy** (`reverse_proxy localhost:8080` — gives automatic HTTPS + `wss://`) or **Nginx + Certbot** in front of port `8080`, then point Vercel's `VITE_API_BASE_URL` to that `https://` backend domain.

---

## 8. Quick Fixes for Common Problems

| Error or Symptom | Why It Happens & How to Fix It |
|---|---|
| `Driver org.postgresql.Driver claims to not accept jdbcUrl` or `No suitable driver found` | `DB_URL` still has `postgresql://...` or embedded `user:pass@` (`jdbc:postgresql://user:pass@host/...`). Quiz Royale's `DatabaseUrlConfig` automatically normalizes these URLs on startup; if hitting this on an older build, remove `user:pass@` from `DB_URL`, start with `jdbc:postgresql://`, and put credentials in `DB_USER` / `DB_PASSWORD` |
| `Could not resolve placeholder 'JWT_SECRET'` (or `'ADMIN_PASSWORD'`) | `prod` profile is active without setting required secret env vars (deliberately has no defaults). Set both env vars and restart |
| `IllegalArgumentException: Illegal base64 character` (or weak key error) | `JWT_SECRET` isn't valid Base64 or is under `32` bytes — generate a real one with PowerShell `RandomNumberGenerator` or `openssl rand -base64 32` |
| Frontend on Vercel still calls `localhost` or `/api` (`404` on Vercel) | `VITE_API_BASE_URL` was missing or edited after deploy — set `https://<backend-domain>` in Vercel Env Vars and trigger a **Redeploy** |
| Browser reports `blocked by CORS policy` | Origin mismatches `CORS_ALLOWED_ORIGINS` on backend (check exact `https://`, remove trailing `/`, check `*.vercel.app` subdomain) |
| WebSocket closes immediately on `CONNECT` | Missing/expired JWT (`JwtStompAuthInterceptor` rejected STOMP `CONNECT`), `CORS_ALLOWED_ORIGINS` missing Vercel origin (`setAllowedOriginPatterns`), or using `ws://` from an `https://` page |
| WebSocket disconnects every `~60s` behind custom VPS proxy | Proxy idle limit hit — ensure WebSocket `Upgrade` headers and long read/send timeouts (`3600s`) are enabled on any custom VPS proxy |
| CSV upload says `Missing required upload part 'file'` | FormData key must be named `"file"` (matches `@RequestParam("file")` in `AdminQuestionController`) |
| Question bank starts empty (`0` questions) in production | Expected! `SEED_QUESTIONS` defaults to `false` in `application-prod.properties` so you can add/upload your own questions via **Admin Bank → Download CSV Template / Upload CSV** (set `SEED_QUESTIONS=true` only if you want starter CSV rows loaded when `questions` is empty) |
