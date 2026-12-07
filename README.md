# Quiz Royale

**Quiz Royale** is a full-stack Computer Science practice and real-time multiplayer quiz battle platform built with **Java 25 + Spring Boot 4.2** and **React 19 + TypeScript + Vite 6 + Tailwind CSS v4**.

Every design choice across this repository is documented step-by-step from zero prior Spring Boot or WebSocket experience in [docs/](docs/00-BEGINNER-SPRINGBOOT-AND-WEBSOCKETS.md), including line-by-line file guides, real code examples, Mermaid diagrams, and explicit **Why Used vs. Why Not Alternatives** explanations.

---

## Key Features

- **Stateless JWT Authentication & Dual-Portal Role Access (`PLAYER` / `ADMIN`):** BCrypt password hashing with random per-user salt, 4-layer strong password enforcement, HMAC-signed 24h JWT tokens, and role-isolated endpoints (`/api/admin/**` requires `ROLE_ADMIN`).
- **1,000 Curated Seed Questions (`111–112` per CS Subject) + Admin CRUD & CSV Import:** Balanced across 9 subjects (`DSA`, `JAVA`, `PYTHON`, `CPP`, `OOPS`, `DBMS`, `OPERATING_SYSTEMS`, `COMPUTER_NETWORKS`, `SYSTEM_DESIGN`) and 3 difficulties (`EASY`, `MEDIUM`, `HARD`), plus client CSV template download and 1-query deduplicated batch CSV upload.
- **Solo Practice Mode:** Whole-session `TIMED` (`30s–30m`) or `UNTIMED` drills (`3–50` questions), concurrent `3 -> 2 -> 1` launch countdown running unseen-first non-repeating selection (`seenQuestions.ts` in tab-scoped `sessionStorage`), `0ms` option toggling, background-saved `Next Question` progression, snapshot-isolated reviews unlocked at completion, and cumulative per-subject accuracy stats.
- **Live Multiplayer Battle Rooms:** 6-character collision-free room codes, STOMP-over-WebSocket pub/sub broadcasts (`/ws`), synchronized `3 -> 2 -> 1` launch countdown, self-paced `Next Question` backed by a serialized FIFO queue, flat `+100` pts per correct answer hidden until completion, 3-tier tie-breaker rankings, `30s` multi-tab-safe disconnect grace recovery, `256` striped room locks, and automatic cleanup.
- **Modern UI & Diagnostics:** Light and Dark themes (no initial flash), keyboard shortcuts (`A–D` / `1–4` / `Enter`), and `/socket-test` STOMP diagnostics bench.

---

## System Topology

```mermaid
flowchart LR
    B["Browser Client (React 19 + TS + Vite)"] -->|"HTTP REST /api/* (Bearer JWT)"| SEC["SecurityConfig + Controllers"]
    B -->|"WebSocket /ws (STOMP CONNECT JWT)"| WS["WebSocketConfig + JwtStompAuthInterceptor"]
    SEC --> SVC["6 Services + PasswordPolicy"]
    WS --> SVC
    SVC -->|"Broker /topic & /user/queue"| WS
    SVC -->|"JPA / HikariCP (open-in-view=false)"| DB["H2 Memory (Dev) / PostgreSQL (Prod)"]
```

---

## Repository Structure (Every Source Folder)

```text
Quiz Royale/
├── README.md                              # Overview, setup, and documentation index
├── .gitignore / .gitattributes            # Secret exclusion + cross-OS LF/CRLF rules
├── backend/                               # Java 25 + Spring Boot 4.2 REST & STOMP server
│   ├── build.gradle / settings.gradle     # Gradle 9.9.2 build configuration (Java 25 + Boot 4.2.0)
│   ├── Dockerfile / .dockerignore         # Multi-stage JDK builder -> non-root JRE runtime image
│   ├── .env.example                       # Documented production backend environment variables
│   ├── src/main/java/com/quizroyale/quiz_royale/
│   │   ├── QuizRoyaleApplication.java     # Boot entry point (@SpringBootApplication + @EnableScheduling)
│   │   ├── config/                        # DatabaseUrlConfig, PostgresUrlNormalizer, SecurityConfig, WebSocketConfig, DataInitializer, GlobalExceptionHandler
│   │   ├── controllers/                   # AuthController, UserController, QuestionController, AdminQuestionController, PracticeController, BattleController, BattleWebSocketController, WebSocketPingController
│   │   ├── dto/                           # 27 immutable Java record contracts (user, question, practice, battle, websocket)
│   │   ├── entities/                      # 9 JPA SQL tables (User, Question, PracticeSession, PracticeQuestion, UserCategoryStats, BattleRoom, BattleParticipant, BattleQuestion, BattleAnswer)
│   │   ├── repositories/                  # 8 Spring Data JPA interfaces with custom JPQL / @EntityGraph queries
│   │   └── services/                      # 6 @Service beans (User, Jwt, Question, QuestionImport, Practice, Battle) + PasswordPolicy helper
│   ├── src/main/resources/
│   │   ├── application.properties         # Local H2 dev settings (auto-seeds 1,000 test questions)
│   │   ├── application-prod.properties    # PostgreSQL prod settings (SEED_QUESTIONS=false default)
│   │   └── data/                          # questions-seed.csv (1,000 rows) & quiz-royale-template.csv (9 rows)
│   └── src/test/java/com/quizroyale/quiz_royale/
│       └── ...                            # 16 automated test suites (91 tests: unit, @DataJpaTest, MockMvc, live STOMP WebSocket)
├── frontend/                              # React 19 + TypeScript 5.8 + Vite 6 + Tailwind v4 SPA
│   ├── index.html / vite.config.ts        # Zero-flash theme boot script + local /api & /ws dev proxy
│   ├── package.json / tsconfig.json       # Strict TypeScript + dependencies (@stomp/stompjs, react-router-dom, lucide-react)
│   ├── vercel.json / .env.example         # SPA route rewrite to /index.html + build-time VITE_* docs
│   └── src/
│       ├── main.tsx / App.tsx             # Route guards (RequireAuth) + Theme/Auth providers
│       ├── styles/index.css               # Tailwind v4 custom dark selector & typography tokens
│       ├── types/api.ts                   # Exact TypeScript mirrors of all backend DTO contracts
│       ├── components/                    # ui.ts, Navbar.tsx, ToastBanner.tsx, MatchCountdownOverlay.tsx
│       ├── context/                       # AuthContext.tsx, ThemeContext.tsx
│       ├── services/                      # api.ts, seenQuestions.ts, useBattleSocket.ts, useQuizControls.ts
│       └── pages/                         # AuthPage.tsx, DashboardPage.tsx, PracticePage.tsx, BattleRoomPage.tsx, AdminPage.tsx, SocketTestPage.tsx
└── docs/                                  # Beginner-to-advanced system handbook (00 through 06)
```

---

## Learning Roadmap (`docs/00` through `docs/06`)

Start from `00` if Spring Boot or WebSockets are new to you, then read sequentially through `06`:

| Guide | What You Will Learn (Zero Unexplained Jargon, Zero Analogies) |
|---|---|
| **[00 — Beginner Guide: Java 25, Spring Boot, SQL & WebSockets](docs/00-BEGINNER-SPRINGBOOT-AND-WEBSOCKETS.md)** | Spring IoC/Beans, constructor DI vs `@Autowired`, Gradle vs Maven, Tomcat thread pool vs NIO `Poller`, Java `record` / `Optional` / `volatile` / locks, BCrypt + JWT math, raw WebSocket HTTP `101 Upgrade` vs STOMP frames, `SimpleBroker`, `ChannelInterceptor`, `Principal`, heartbeats, and end-to-end Battle sequence |
| **[01 — Backend Architecture, Startup, Security & CSV Pipeline](docs/01-ARCHITECTURE-AND-FLOW.md)** | Full system diagram, 6-phase boot order, `build.gradle` & `application*.properties` line by line, `DatabaseUrlConfig` + `PostgresUrlNormalizer`, `SecurityConfig` & `JwtAuthenticationFilter`, `JwtService`, `WebSocketConfig`, `DataInitializer`, `QuestionImportService` CSV quote parser, `GlobalExceptionHandler`, and architecture trade-offs |
| **[02 — Database Schema, Entities & Repository Queries](docs/02-DATABASE-ERD.md)** | Full 9-table Mermaid ERD, column-by-column inspection of all 9 entities, Snapshot Pattern without FK constraints, `open-in-view=false`, `@EntityGraph`, `JOIN FETCH`, `orphanRemoval`, all 8 repositories, auto-cleanup hygiene vs `24h` JWT, and real SQL query traces |
| **[03 — Complete REST API, STOMP Channels, DTOs & Services](docs/03-API-AND-WEBSOCKET-REFERENCE.md)** | Every REST route across all 6 HTTP controllers, every STOMP destination across both WebSocket controllers, full JSON payloads, all 27 DTO records with `@Valid` rules, `BattleRoom` & `PracticeSession` state diagrams, and method-by-method breakdown of all 7 service files |
| **[04 — Frontend, TypeScript Course & UI Architecture](docs/04-FRONTEND-AND-REALTIME-GUIDE.md)** | TypeScript from scratch using Quiz Royale code, Tailwind v4 + zero-flash theme boot, `AuthContext` JWT lifecycle, `apiFetch` `FormData` upload handling, `useBattleSocket` callback refs & reconnect timer, `seenQuestions` `sessionStorage` tracker, `useSerializedStepQueue`, `MatchCountdownOverlay`, and all 6 pages line by line |
| **[05 — Testing Suite, Docker & Production Cloud Deployment](docs/05-DEPLOYMENT-GUIDE.md)** | Why Vercel + Backend Docker + Cloud PostgreSQL (and why not frontend Nginx or serverless backends), multi-stage `Dockerfile`, `.dockerignore`, `.gitattributes`, all 16 test suites (`91` tests), step-by-step Neon/Render/Railway/Vercel deploy, env vars, and troubleshooting |
| **[06 — Real-Time Practice & Battle Engine Deep Dive](docs/06-REALTIME-PRACTICE-AND-BATTLE-DEEP-DIVE.md)** | Deep code walkthrough of `PracticeService` (`324` lines) & `BattleService` (`1,410` lines): `256` striped locks, `TransactionTemplate` vs `@Transactional`, `4`-thread daemon scheduler, broadcast `viewerUserId = null` isolation, `30s` disconnect grace recovery, and millisecond 2-player & 4-player battle timelines |

---

## Quick Start (Local Development)

### Prerequisites
- **Java 25 JDK** (`java -version`)
- **Node.js 20+ & npm** (`node -v`, `npm -v`)

### 1. Start the Backend (Port `8080`, In-Memory H2 Database)
```powershell
cd "E:\Quiz Royale\backend"
.\gradlew.bat bootRun
```
Wait until Spring logs that Tomcat started on port `8080`. `DataInitializer` automatically seeds `admin` / `admin123` (`ADMIN`) and `1,000` curated questions (`112` DSA + `111` each in the other 8 subjects).

### 2. Start the Frontend (Port `5173`, Auto-Proxies `/api` and `/ws` to `8080`)
```powershell
cd "E:\Quiz Royale\frontend"
npm.cmd install
npm.cmd run dev
```
Open [http://localhost:5173](http://localhost:5173).

### 3. Run Verification Suite
```powershell
# Backend: 91 tests across 16 suites (Unit, @DataJpaTest, MockMvc, Live STOMP WebSocket)
cd "E:\Quiz Royale\backend"
.\gradlew.bat clean test

# Frontend: strict TypeScript check + Vite production bundle
cd "E:\Quiz Royale\frontend"
npm.cmd run build
```

---

## Production Strategy Summary

- **Frontend (`frontend/` on Vercel):** Vite compiles React into static assets inside `dist/`. Chrome downloads and runs that JS directly; `frontend/vercel.json` rewrites client routes back to `/index.html`, and `VITE_API_BASE_URL` points REST and WebSocket traffic (`wss://`) straight to the backend container.
- **Backend (`backend/Dockerfile` on Render / Railway):** An always-on multi-stage Java 25 container holding `/ws` WebSocket connections, `SimpleBroker`, `256` room locks, and `battle-scheduler` daemon timers, running under a dedicated non-root `appuser` user (`SPRING_PROFILES_ACTIVE=prod`).
- **Database (Managed Cloud PostgreSQL — Neon / Supabase / Render):** Persistent external storage separated from container lifecycles, connected over TLS (`sslmode=require`) with HikariCP (`open-in-view=false`) and auto-normalized JDBC URLs (`DatabaseUrlConfig`).
