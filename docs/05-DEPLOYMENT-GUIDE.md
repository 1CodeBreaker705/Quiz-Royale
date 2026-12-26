# 05 — Testing, Docker & Putting the App Online

> **What this guide covers:** How our **88 automated tests** work, how `backend/Dockerfile` packages the server, how dev and production settings differ, and how to host Quiz Royale on **Vercel** (frontend), **Render / Railway** (backend), and **Managed PostgreSQL** (database).
>
> Written in short, plain sentences with **no analogies**. Previous: [04 — Frontend & TypeScript Guide](./04-FRONTEND-AND-REALTIME-GUIDE.md) · Next: [06 — Practice & Battle Deep Dive](./06-REALTIME-PRACTICE-AND-BATTLE-DEEP-DIVE.md)

---

## Table of Contents

1. [How the Live App Is Hosted](#1-how-the-live-app-is-hosted)
2. [Why We Chose This Setup (and Not Alternatives)](#2-why-we-chose-this-setup-and-not-alternatives)
3. [Docker, Git & Environment Files](#3-docker-git--environment-files)
4. [Local Dev vs Production Settings](#4-local-dev-vs-production-settings)
5. [How the 88 Automated Tests Work (All 16 Files)](#5-how-the-88-automated-tests-work-all-16-files)
6. [Step-by-Step Cloud Deploy](#6-step-by-step-cloud-deploy)
7. [Self-Hosted VPS Option](#7-self-hosted-vps-option)
8. [Checks & Common Problems](#8-checks--common-problems)

---

## 1. How the Live App Is Hosted

Locally, everything runs on your computer (Vite on `:5173`, Spring Boot on `:8080`, H2 database in RAM). Online, each piece runs on a service built for that job:

```mermaid
flowchart LR
    Browser["User Browser (React App)"] -->|"Loads site files (HTTPS)"| Vercel["Vercel (frontend/dist + vercel.json)"]
    Browser -->|"API requests + JWT (/api/*)"| Backend["Render or Railway Docker (Spring Boot :$PORT)"]
    Browser -->|"Live WebSocket (/ws)"| Backend
    Backend -->|"Encrypted SQL (?sslmode=require)"| Postgres["Managed PostgreSQL (9 tables)"]
```

---

## 2. Why We Chose This Setup (and Not Alternatives)

| Choice Used | Why We Used It | Why Not the Alternative |
| --- | --- | --- |
| **Frontend on Vercel** | Free global hosting for built static files. UI updates deploy separately from Java backend updates. | **Serving frontend from Nginx or inside Spring Boot:** Extra server work and slower rebuilds just to change a button. |
| **Always-on Docker server (Render / Railway)** | Battle rooms need open WebSocket connections, room locks, and active timers inside server memory. | **Serverless functions (AWS Lambda / Vercel Functions):** They shut down right after each request, so they cannot hold live WebSockets or countdown timers. |
| **Managed PostgreSQL** | Keeps user accounts, questions, and stats safe across restarts and redeploys. | **H2 in production:** Wipes on every restart and does not safely survive cloud container resets. |
| **2-stage `Dockerfile` (`25-jdk` -> `25-jre`)** | Builds the app in Stage 1, then copies only the final `.jar` into a smaller Stage 2 image running as a non-root user. | **Single JDK image:** Larger image carrying build tools and source code you do not need at runtime. |
| **JWT `Bearer` header** | Frontend (`vercel.app`) and backend (`onrender.com`) live on different domains. Sending the token in headers works for both REST and WebSockets. | **Cookies across domains:** Browsers often block third-party cookies. |

---

## 3. Docker, Git & Environment Files

### 3.1 [backend/Dockerfile](../backend/Dockerfile#L1-L29)

```dockerfile
# Stage 1: Build the runnable JAR file
FROM eclipse-temurin:25-jdk AS builder
WORKDIR /app

COPY gradlew .
COPY gradle gradle
COPY build.gradle settings.gradle ./
RUN chmod +x gradlew && ./gradlew dependencies --no-daemon

COPY src src
RUN ./gradlew bootJar -x test --no-daemon

# Stage 2: Smaller runtime image
FROM eclipse-temurin:25-jre
WORKDIR /app

RUN groupadd --system appuser && useradd --system --gid appuser appuser
COPY --from=builder /app/build/libs/*-SNAPSHOT.jar app.jar
RUN chown appuser:appuser app.jar

USER appuser
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "app.jar"]
```

Line-by-line:
- **Lines 4–10:** Copies only the Gradle files first and downloads libraries. Docker saves this step, so changing Java code later does **not** re-download everything from scratch.
- **Lines 12–13:** Copies `src` and builds one runnable `.jar`. `-x test` skips re-running tests here because we run `./gradlew test` beforehand.
- **Lines 18–26:** Starts from the smaller Java runtime image (`25-jre`), creates a restricted user (`appuser`), copies only `app.jar`, and runs as `appuser` instead of Linux `root`.
- **Lines 27–29:** Documents port `8080` and runs `java -jar app.jar`.

### 3.2 Other Key Config Files
- **[backend/.dockerignore](../backend/.dockerignore#L1-L10):** Keeps local build folders (`.gradle/`, `build/`, `bin/`, IDE files) and `.env` secrets out of Docker images. Keeps `.env.example`.
- **[.gitignore](../.gitignore#L1-L28):** Ignores build outputs, `node_modules/`, `dist/`, and secret `.env` files. Explicitly keeps `!backend/gradle/wrapper/gradle-wrapper.jar` (`Line 6`) so `./gradlew` always works after cloning.
- **[.gitattributes](../.gitattributes#L1-L4):** Forces Linux line endings (`LF`) on `backend/gradlew` and `*.sh`, and Windows line endings (`CRLF`) on `*.bat`. Without this, Windows checkouts can break `RUN ./gradlew` inside Linux Docker containers.
- **[frontend/vercel.json](../frontend/vercel.json#L1-L8):** Sends every route (`/(.*)`) to `/index.html` so refreshing `/battle/K7M2P9` does not return `404`.
- **[backend/.env.example](../backend/.env.example#L1-L27) & [frontend/.env.example](../frontend/.env.example#L1-L5):** Sample lists of all settings needed online.

---

## 4. Local Dev vs Production Settings

| Setting | Local Dev ([application.properties](../backend/src/main/resources/application.properties#L1-L71)) | Production ([application-prod.properties](../backend/src/main/resources/application-prod.properties#L1-L44)) |
| --- | --- | --- |
| **Database** | In-memory H2 (`Line 10`) | PostgreSQL via `DB_URL`, `DB_USER`, `DB_PASSWORD` (`Lines 9–12`) |
| **Tables on startup** | `create-drop` — wipes on stop (`Line 22`) | `${JPA_DDL_AUTO:update}` — keeps data (`Line 16`) |
| **SQL logs** | Printed (`show-sql=true`, `Line 26`) | Hidden (`show-sql=false`, `Line 17`) |
| **`open-in-view`** | `false` (`Line 23`) | `false` (`Line 18`) |
| **Port / CSV limit** | `8080`, max `5MB` (`Lines 33–35`) | `${PORT:8080}`, max `5MB` (`Lines 22–24`) |
| **JWT secret / TTL** | Dev secret, `24h` (`Lines 49–51`) | Required `JWT_SECRET` (no default), `24h` (`Lines 27–28`) |
| **Admin password** | `admin123`, rule relaxed (`Lines 57–60`) | Required strong `ADMIN_PASSWORD` (`Lines 31–34`) |
| **Seed 1,000 questions** | `true` (`Line 61`) | `${SEED_QUESTIONS:false}` (`Line 37`) |
| **Allowed origins** | `localhost:5173`, `localhost:3000` (`Line 65`) | `CORS_ALLOWED_ORIGINS` (`Line 40`) |
| **Grace / cleanup** | `30s` / every `15m` (`Lines 70–71`) | `BATTLE_DISCONNECT_GRACE_SECONDS` / `CLEANUP_INTERVAL_MS` (`Lines 43–44`) |

---

## 5. How the 88 Automated Tests Work (All 16 Files)

Our tests are split into **3 levels**, from fastest to most complete:

1. **Unit tests (`7` files, `56` tests):** Test one class by itself using fake (`Mockito`) dependencies. No Spring startup and no database, so they finish in milliseconds.
2. **Database tests (`2` files, `10` tests):** `@DataJpaTest` starts only H2 + repositories to test real SQL queries and CSV duplicate checks.
3. **Full integration tests (`7` files, `22` tests):** `@SpringBootTest` starts the full app:
   - HTTP tests use `MockMvc` to call endpoints through real JWT security.
   - [WebSocketFoundationIntegrationTest.java](../backend/src/test/java/com/quizroyale/quiz_royale/WebSocketFoundationIntegrationTest.java#L31-L153) starts Tomcat on a random port, connects real WebSocket clients, and waits for replies with `CompletableFuture`.
   - [BattleIntegrationTest.java](../backend/src/test/java/com/quizroyale/quiz_royale/BattleIntegrationTest.java#L61-L65) sets `battle.disconnect-grace-seconds=1` so reconnect-timeout tests finish in `1` second instead of `30`.

| Level | File | Lines | Tests | Checks |
| --- | --- | --- | --- | --- |
| **Full** | [`QuizRoyaleApplicationTests.java`](../backend/src/test/java/com/quizroyale/quiz_royale/QuizRoyaleApplicationTests.java#L1-L13) | `13` | `1` | App starts cleanly with no wiring errors. |
| **Full** | [`AuthAndUserIntegrationTest.java`](../backend/src/test/java/com/quizroyale/quiz_royale/AuthAndUserIntegrationTest.java#L1-L199) | `199` | `5` | Register, password rules, login JWT, `/api/users/me`, logout cleanup. |
| **Full** | [`AdminQuestionIntegrationTest.java`](../backend/src/test/java/com/quizroyale/quiz_royale/AdminQuestionIntegrationTest.java#L1-L202) | `202` | `3` | `PLAYER` blocked with `403`, `ADMIN` CRUD allowed, duplicate conflict `409`. |
| **Full** | [`QuestionCatalogAndImportIntegrationTest.java`](../backend/src/test/java/com/quizroyale/quiz_royale/QuestionCatalogAndImportIntegrationTest.java#L1-L140) | `140` | `3` | `/api/questions/categories` counts and CSV upload endpoint. |
| **Full** | [`PracticeIntegrationTest.java`](../backend/src/test/java/com/quizroyale/quiz_royale/PracticeIntegrationTest.java#L1-L319) | `319` | `3` | Practice flow, unseen draw, hard-delete snapshot safety, stats. |
| **Full** | [`BattleIntegrationTest.java`](../backend/src/test/java/com/quizroyale/quiz_royale/BattleIntegrationTest.java#L1-L662) | `662` | `5` | Live battle REST + STOMP flow, 1-click `/next`, `1s` disconnect grace, per-room multi-tab safety, reconnect restore, ranks. |
| **Full** | [`WebSocketFoundationIntegrationTest.java`](../backend/src/test/java/com/quizroyale/quiz_royale/WebSocketFoundationIntegrationTest.java#L1-L154) | `154` | `2` | Rejects bad JWT on `CONNECT`; echoes `/app/ping` and `/app/ping/private`. |
| **DB** | [`QuestionRepositoryTest.java`](../backend/src/test/java/com/quizroyale/quiz_royale/repositories/question/QuestionRepositoryTest.java#L1-L110) | `110` | `4` | Case-insensitive duplicate check and 1-query `GROUP BY` counts. |
| **DB** | [`QuestionImportServiceTest.java`](../backend/src/test/java/com/quizroyale/quiz_royale/services/question/QuestionImportServiceTest.java#L1-L167) | `167` | `6` | Quoted CSV fields, BOM strip, aliases, duplicates, invalid rows. |
| **Unit** | [`DataInitializerTest.java`](../backend/src/test/java/com/quizroyale/quiz_royale/config/DataInitializerTest.java#L1-L109) | `109` | `4` | Blocks weak prod admin password, skips duplicate admin, honors seed flag. |
| **Unit** | [`PostgresUrlNormalizerTest.java`](../backend/src/test/java/com/quizroyale/quiz_royale/config/PostgresUrlNormalizerTest.java#L1-L150) | `150` | `7` | Converts `postgres://` and `postgresql://` URLs and keeps `+` in passwords. |
| **Unit** | [`JwtServiceTest.java`](../backend/src/test/java/com/quizroyale/quiz_royale/services/user/JwtServiceTest.java#L1-L65) | `65` | `4` | Signs tokens, reads username, rejects edited or expired tokens. |
| **Unit** | [`UserServiceTest.java`](../backend/src/test/java/com/quizroyale/quiz_royale/services/user/UserServiceTest.java#L1-L256) | `256` | `13` | Password policy, duplicate checks, BCrypt hashing, portal role checks. |
| **Unit** | [`QuestionServiceTest.java`](../backend/src/test/java/com/quizroyale/quiz_royale/services/question/QuestionServiceTest.java#L1-L220) | `220` | `9` | Picks unseen questions first, falls back to random after running out. |
| **Unit** | [`PracticeServiceTest.java`](../backend/src/test/java/com/quizroyale/quiz_royale/services/practice/PracticeServiceTest.java#L1-L254) | `254` | `8` | 1-click `/next` + stats, `1.65s` countdown buffer, timeout finish, logout and stale cleanup. |
| **Unit** | [`BattleServiceTest.java`](../backend/src/test/java/com/quizroyale/quiz_royale/services/battle/BattleServiceTest.java#L1-L408) | `408` | `11` | Room rules (up to `16` max players), tie-breakers, 1-click `advanceQuestion`, leave and cleanup. |

### Run Tests & Build Locally

```powershell
# Backend (Windows PowerShell)
cd "E:\Quiz Royale\backend"
.\gradlew.bat test --no-daemon

# Frontend (TypeScript check + Vite build)
cd "E:\Quiz Royale\frontend"
npm.cmd run build
```

```bash
# Backend (Linux / macOS)
cd backend && ./gradlew test --no-daemon
```

---

## 6. Step-by-Step Cloud Deploy

### Step 1: Create a PostgreSQL Database (Neon, Render, Supabase, or Railway)
1. Create a PostgreSQL database and copy its host, database name, username, and password.
2. Recommended values: `DB_URL=jdbc:postgresql://<host>:5432/<db>?sslmode=require`, `DB_USER`, `DB_PASSWORD`. *(If you paste a raw `postgresql://user:pass@host/db` string instead, `DatabaseUrlConfig` + `PostgresUrlNormalizer` fix it automatically.)*

### Step 2: Deploy `backend/` as Docker (Render or Railway)
1. Create a Web Service with **Root Directory:** `backend` and **Runtime:** `Docker`.
2. Add these environment variables (from [backend/.env.example](../backend/.env.example#L1-L27)):

| Variable | Example Value | What It Does |
| --- | --- | --- |
| `SPRING_PROFILES_ACTIVE` | `prod` | Turns on `application-prod.properties`. |
| `DB_URL` | `jdbc:postgresql://host:5432/neondb?sslmode=require` | Database address. |
| `DB_USER` | `neondb_owner` | Database username. |
| `DB_PASSWORD` | `<db-password>` | Database password. |
| `JWT_SECRET` | *(generate with `openssl rand -base64 32`)* | Secret signing key for login tokens. Required. |
| `JWT_EXPIRATION_MS` | `86400000` | Token lifetime (`24` hours). |
| `ADMIN_USERNAME` | `admin` | Starter admin username. |
| `ADMIN_EMAIL` | `admin@quizroyale.com` | Starter admin email. |
| `ADMIN_PASSWORD` | `<StrongPass1!>` | Must pass `PasswordPolicy` (`8+` chars, upper, lower, digit, symbol, no spaces). |
| `SEED_QUESTIONS` | `false` *(or `true` once)* | Loads `1,000` starter CSV rows if `true` and table is empty. |
| `CORS_ALLOWED_ORIGINS` | `https://quiz-royale.vercel.app` | Exact Vercel URL (**no trailing `/`**). |
| `JPA_DDL_AUTO` | `update` | Keeps tables and data across deploys. |
| `BATTLE_DISCONNECT_GRACE_SECONDS` | `30` | Wait time before forfeiting an offline player. |
| `CLEANUP_INTERVAL_MS` | `900000` | How often stale rooms/sessions are deleted (`15m`). |

### Step 3: Deploy `frontend/` on Vercel
1. Import the repo with **Root Directory:** `frontend`, **Preset:** `Vite`, **Build Command:** `npm run build`, **Output:** `dist`.
2. Set `VITE_API_BASE_URL=https://<your-backend>.onrender.com` (**no trailing `/`**). Leave `VITE_WS_URL` blank so `useBattleSocket` builds `wss://.../ws` automatically.
3. Deploy. Make sure the backend's `CORS_ALLOWED_ORIGINS` matches your exact Vercel URL. If you change `VITE_API_BASE_URL` later, redeploy Vercel because Vite saves it during build.

---

## 7. Self-Hosted VPS Option

```bash
# Build inside backend/
cd backend
docker build -t quiz-royale-backend:latest .

# Create /etc/quiz-royale.env (chmod 600) using backend/.env.example

# Run locally behind Caddy or Nginx (HTTPS)
docker run -d \
  --name quiz-royale-api \
  --restart unless-stopped \
  -p 127.0.0.1:8080:8080 \
  --env-file /etc/quiz-royale.env \
  quiz-royale-backend:latest
```
Make sure Caddy/Nginx forwards `Upgrade` and `Connection: upgrade` for `/ws`, and allows at least `5m` upload size (`client_max_body_size 5m;` in Nginx).

---

## 8. Checks & Common Problems

### Quick Smoke Checks After Deploy
1. Open `https://<backend>/api/auth/health` -> should return `{"status":"UP"}`.
2. Sign in at `https://<vercel-app>/auth` -> confirm navbar shows `API Ready` and zero CORS errors in DevTools.
3. Open `/practice` -> confirms `GET /api/questions/categories` returns counts (`1,000` if seeded, `0` until CSV upload on `/admin`).
4. Open `/socket-test` -> confirm `STOMP Connected`, test both ping buttons.
5. Test a 2-player battle across a normal tab and an Incognito window.

### Common Errors & Fixes

| Problem | Cause | Fix |
| --- | --- | --- |
| **Crash on boot: `Weak ADMIN_PASSWORD rejected in production: ...`** | `ADMIN_PASSWORD` is too weak for `prod`. | Use `8+` chars with upper, lower, digit, symbol, and no spaces. |
| **CORS blocked in browser** | Trailing `/` in `CORS_ALLOWED_ORIGINS` or `VITE_API_BASE_URL`, or `http` vs `https`. | Remove trailing `/`, match scheme, and redeploy. |
| **Docker error: `./gradlew: not found`** | Windows saved `backend/gradlew` with CRLF endings. | Keep [`.gitattributes`](../.gitattributes#L1) (`eol=lf`) and run `git add --renormalize .`. |
| **Refresh on `/battle/K7M2P9` gives `404`** | Vercel Root Directory not set to `frontend`, or `vercel.json` missing. | Set Root Directory to `frontend` and check [vercel.json](../frontend/vercel.json#L1-L8). |
| **Login takes `30–50s` after being idle** | Render free tier sleeps after `15m` without traffic. | Normal wake-up. `App.tsx` shows a notice after `2.5s` while waiting. |
| **WebSocket fails (`403` / closes immediately)** | Origin mismatch in `CORS_ALLOWED_ORIGINS`, or `ws://` used on an `https://` site. | Fix origin (no trailing `/`) and leave `VITE_WS_URL` empty. |
