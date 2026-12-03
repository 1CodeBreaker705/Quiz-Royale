# Quiz Royale

**Quiz Royale** is a full-stack Computer Science quiz & real-time multiplayer trivia battle platform built with **Java 25 + Spring Boot 4.2** and **React 19 + TypeScript + Vite**.

It includes:
- **JWT Authentication & Role Access (`PLAYER` / `ADMIN`)**
- **1,000 Curated Seed Questions (`111–112` per CS Subject)** across 9 domains (`DSA`, `Java`, `Python`, `C++`, `OOPS`, `DBMS`, `Operating Systems`, `Computer Networks`, `System Design`) + Admin CRUD, 9-subject CSV template & bulk upload
- **Solo Practice Mode** (Whole-session `TIMED` `30s–30m` or `UNTIMED`, up to `50` questions, `3 -> 2 -> 1` launch screen running non-repeating unseen-first question draw concurrently, instant `0ms` option toggling + background-saved `Next Question`, right/wrong & full explanations revealed at session end, and cumulative per-subject stats across all 9 domains)
- **Live Multiplayer Battle Rooms** (6-character room codes, STOMP WebSockets, synchronized `3 -> 2 -> 1` match launch screen, instant `0ms` UI progression with background-saved `Next Question`, continuous whole-battle timer `30s–30m`, up to `50` questions, flat `+100` scoring hidden until match completion, tie-broken leaderboards, 30-second disconnect grace-period recovery, and automatic finished-room cleanup)
- **Modern Dual-Theme UI** (Light & Dark modes, keyboard shortcuts, Socket Test Bench, Admin Question Workbench)

---

## Repository Structure

```text
Quiz Royale/
├── backend/                     # Spring Boot 4.2 REST + STOMP WebSocket API
│   ├── src/main/java/.../
│   │   ├── config/              # SecurityConfig, WebSocketConfig, DataInitializer, DatabaseUrlConfig, PostgresUrlNormalizer, GlobalExceptionHandler
│   │   ├── controllers/         # REST & STOMP controllers by feature
│   │   ├── dto/                 # 27 immutable Java record request/response contracts
│   │   ├── entities/            # 9 JPA entities (H2 dev / PostgreSQL prod)
│   │   ├── repositories/        # Spring Data JPA interfaces
│   │   └── services/            # 6 Spring services + PasswordPolicy (JWT, CSV importer, Battle engine, auto-cleanup)
│   ├── src/main/resources/
│   │   ├── application.properties       # Local H2 dev configuration (auto-seeds 1,000 test questions)
│   │   ├── application-prod.properties  # PostgreSQL production configuration (SEED_QUESTIONS=false by default)
│   │   └── data/                        # questions-seed.csv (1,000 curated questions) & quiz-royale-template.csv (9-subject template)
│   ├── src/test/java/...        # 16 unit, repository & full integration suites
│   └── Dockerfile               # Multi-stage Java 25 build
├── frontend/                    # React 19 + TypeScript + Vite SPA
│   ├── src/
│   │   ├── components/          # Navbar, ToastBanner, MatchCountdownOverlay (3-2-1 launch countdown)
│   │   ├── context/             # AuthContext, ThemeContext (Light & Dark)
│   │   ├── pages/               # AuthPage, DashboardPage, PracticePage, BattleRoomPage, AdminPage, SocketTestPage
│   │   ├── services/            # REST client, tab-scoped sessionStorage seenQuestions tracker, STOMP hook & quiz controls
│   │   ├── styles/              # Tailwind CSS v4 entry & base theme variant
│   │   └── types/               # TypeScript DTO interfaces
│   ├── vercel.json              # Vercel SPA route fallback (production frontend hosting)
│   └── .env.example             # Explained frontend env vars for Vercel (VITE_API_BASE_URL)
├── backend/.env.example         # Explained backend env vars for Render / Railway / Postgres
├── docs/                        # Beginner-to-advanced system & deployment docs
│   ├── 00-BEGINNER-SPRINGBOOT-AND-WEBSOCKETS.md
│   ├── 01-ARCHITECTURE-AND-FLOW.md
│   ├── 02-DATABASE-ERD.md
│   ├── 03-API-AND-WEBSOCKET-REFERENCE.md
│   ├── 04-FRONTEND-AND-REALTIME-GUIDE.md
│   ├── 05-DEPLOYMENT-GUIDE.md
│   └── 06-REALTIME-PRACTICE-AND-BATTLE-DEEP-DIVE.md
```

---

## Quick Start

### Local Development (H2 In-Memory DB + Vite Hot Reload)

1. **Start Backend** (port `8080`, uses H2 in-memory DB automatically):
   ```powershell
   cd "E:\Quiz Royale\backend"
   .\gradlew.bat bootRun
   ```
   Wait until Spring logs that Tomcat started on `8080`. `DataInitializer` automatically seeds `1,000` questions and the local admin account (`admin` / `admin123`).

2. **Start Frontend** (port `5173`, proxies `/api` and `/ws` to `8080`):
   ```powershell
   cd "E:\Quiz Royale\frontend"
   npm install
   npm run dev
   ```
   Open [http://localhost:5173](http://localhost:5173).

3. **Run Backend Tests** (`91` tests across `16` suites):
   ```powershell
   cd "E:\Quiz Royale\backend"
   .\gradlew.bat clean test
   ```

4. **Type-Check & Build Frontend**:
   ```powershell
   cd "E:\Quiz Royale\frontend"
   npm run build
   ```

---

### Production Strategy: Vercel (Frontend) + Backend Docker + Cloud PostgreSQL

Online deployment uses **no Docker or Nginx on the frontend**:
1. **Cloud PostgreSQL** (Neon, Supabase, Render, or Railway Postgres) stores permanent users, questions, and stats outside app containers.
2. **Backend Container** ([backend/Dockerfile](backend/Dockerfile)) runs Java 25 + Spring Boot on Render or Railway (`SPRING_PROFILES_ACTIVE=prod`). `ADMIN_USERNAME`, `ADMIN_EMAIL`, and a strong `ADMIN_PASSWORD` bootstrap your Admin account(s) (weak passwords are rejected in `prod`), while `SEED_QUESTIONS` defaults to `false` so you upload your own question CSVs via Admin Bank.
3. **Frontend Static Host** (`frontend/` on **Vercel**) serves compiled React files using [vercel.json](frontend/vercel.json) and calls the backend's public `https://` + `wss://` URL directly via `VITE_API_BASE_URL`.

See [docs/05-DEPLOYMENT-GUIDE.md](docs/05-DEPLOYMENT-GUIDE.md) for full step-by-step cloud setup instructions.

> **Security Note:** Default credentials (`admin` / `admin123` and dev `JWT_SECRET`) are strictly for local development. Override `JWT_SECRET`, `ADMIN_PASSWORD`, `DB_PASSWORD`, and `CORS_ALLOWED_ORIGINS` before deploying anywhere public.

---

## Learning & Architecture Docs

Read the docs in order if you are new to Spring Boot, WebSockets, or the codebase:
0. [Spring Boot & WebSockets From Scratch (Start Here!)](docs/00-BEGINNER-SPRINGBOOT-AND-WEBSOCKETS.md)
1. [Architecture & Complete System Flow](docs/01-ARCHITECTURE-AND-FLOW.md)
2. [Database Schema & Entity Relationship Diagram (ERD)](docs/02-DATABASE-ERD.md)
3. [REST API & STOMP WebSocket Reference](docs/03-API-AND-WEBSOCKET-REFERENCE.md)
4. [Frontend, TypeScript & UI Architecture Guide](docs/04-FRONTEND-AND-REALTIME-GUIDE.md)
5. [Production Readiness & Deployment Guide](docs/05-DEPLOYMENT-GUIDE.md)
6. [Real-Time Practice & Multiplayer Battle Deep Dive](docs/06-REALTIME-PRACTICE-AND-BATTLE-DEEP-DIVE.md)
