# Quiz Royale

**Quiz Royale** is a Computer Science quiz website with two ways to play:
- **Solo Practice:** Study on your own, timed or untimed, and review every answer with an explanation at the end.
- **Multiplayer Battle:** Create a private room, share a 6-character code, and race other players in real time.

The project is split into two apps:
- **`backend/`** — built with **Java 25** and **Spring Boot 4.2** (handles accounts, questions, timers, scoring, database storage, and live room updates).
- **`frontend/`** — built with **React 19**, **TypeScript**, **Vite 6**, and **Tailwind CSS v4** (the screens players see in the browser).

Every file in this repository is explained in simple, plain English in [docs/](docs/00-BEGINNER-SPRINGBOOT-AND-WEBSOCKETS.md). You do **not** need to know Spring Boot or WebSockets before reading.

---

## What the App Does

- **Accounts and Roles (`PLAYER` and `ADMIN`):** Players sign up with a strong password. The backend scrambles passwords with BCrypt before saving them and gives each signed-in user a 24-hour login token (JWT). Only `ADMIN` accounts can add, edit, delete, or upload questions.
- **1,000 Starter Questions Across 9 CS Topics:** Covers `DSA`, `JAVA`, `PYTHON`, `CPP`, `OOPS`, `DBMS`, `OPERATING_SYSTEMS`, `COMPUTER_NETWORKS`, and `SYSTEM_DESIGN`, evenly spread across `EASY`, `MEDIUM`, and `HARD` (`112` in DSA and `111` in each of the other 8 topics). Admins can also download a sample CSV file and upload more questions in bulk.
- **Solo Practice Mode:** Pick 3 to 50 questions, choose `TIMED` (30 seconds to 30 minutes) or `UNTIMED`, and answer at your own pace. A brief `3 -> 2 -> 1` screen plays while the backend picks questions you have not seen yet in this browser tab. Moving to the next question feels instant because the answer saves in the background. Right answers, scores, and explanations appear only when the session ends. Your overall accuracy per subject is saved permanently.
- **Live Multiplayer Battle Rooms:** Create a room with a 6-character code and invite friends (2 to 16 players; starts once 2+ players mark Ready). When the host starts the match, everyone sees a `3 -> 2 -> 1` countdown (the server shifts match timers by `1.65s` so no play time is lost). Each correct answer earns `+100` points (hidden until the end). Ties break by faster total answer time. If someone loses internet for a few seconds, they get a 30-second window to reconnect without losing their progress.
- **Extra Touches:** Light and dark themes (no white flash on refresh), keyboard shortcuts (`A–D` or `1–4` to pick an option, `Enter` to go next), and a `/socket-test` page to test live WebSocket messages by hand.

---

## How the Pieces Connect

```mermaid
flowchart LR
    B["Browser (React App)"] -->|"Normal API requests (/api/*)"| SEC["Security Check + REST Controllers"]
    B -->|"Live connection (/ws)"| WS["WebSocket Setup + Login Check"]
    SEC --> SVC["Services (Rules, Timers, Scores)"]
    WS --> SVC
    SVC -->|"Live updates to rooms and users"| WS
    SVC -->|"Save and read data"| DB["Database (H2 local / PostgreSQL online)"]
```

- **Normal API requests (`/api/*`):** Used for logging in, fetching questions, creating rooms, and saving answers.
- **Live connection (`/ws`):** Stays open so the server can push room updates right away when someone joins, toggles Ready, disconnects, or finishes.

---

## Folder Guide

```text
Quiz Royale/
├── README.md                              # Project overview, setup, and doc links
├── .gitignore / .gitattributes            # Files Git ignores + line-ending rules
├── backend/                               # Java 25 + Spring Boot 4.2 server
│   ├── build.gradle / settings.gradle     # Project name, Java version, and libraries
│   ├── Dockerfile / .dockerignore         # Steps to package the backend for cloud hosting
│   ├── .env.example                       # Sample list of production settings
│   ├── src/main/java/com/quizroyale/quiz_royale/
│   │   ├── QuizRoyaleApplication.java     # Starting point that boots the server
│   │   ├── config/                        # Startup setup (database URL, login rules, WebSocket, CSV seed, error format)
│   │   ├── controllers/                   # 8 files that receive HTTP and WebSocket requests
│   │   ├── dto/                           # 24 small Java records defining request and response JSON shapes
│   │   ├── entities/                      # 9 classes mapped to 9 database tables
│   │   ├── repositories/                  # 8 interfaces that read and write those tables
│   │   └── services/                      # 6 service classes + PasswordPolicy (all app rules)
│   ├── src/main/resources/
│   │   ├── application.properties         # Local dev settings (in-memory H2 + 1,000 starter questions)
│   │   ├── application-prod.properties    # Cloud production settings (PostgreSQL)
│   │   └── data/                          # questions-seed.csv (1,000 rows) & quiz-royale-template.csv (9 rows)
│   └── src/test/java/com/quizroyale/quiz_royale/
│       └── ...                            # 16 test files (88 automated checks)
├── frontend/                              # React 19 + TypeScript + Vite 6 browser app
│   ├── index.html / vite.config.ts        # Theme setup script + local proxy to backend :8080
│   ├── package.json / tsconfig.json       # Frontend libraries and TypeScript rules
│   ├── vercel.json / .env.example         # Cloud routing rule + sample backend URL setting
│   └── src/
│       ├── main.tsx / App.tsx             # Startup, page routes, and login/admin guards
│       ├── styles/index.css               # Fonts, colors, and dark mode setup
│       ├── types/api.ts                   # TypeScript copies of backend data shapes
│       ├── components/                    # Shared UI pieces (Navbar, ToastBanner, 3-2-1 countdown, styles)
│       ├── context/                       # Logged-in user state (AuthContext) + theme state (ThemeContext)
│       ├── services/                      # API calls, seen-question memory, WebSocket hook, hotkeys & queue
│       └── pages/                         # 6 screens (Auth, Dashboard, Practice, BattleRoom, Admin, SocketTest)
└── docs/                                  # Step-by-step learning guides (00 through 06)
```

---

## Documentation Reading Order (`docs/00` to `docs/06`)

If Spring Boot or WebSockets are new to you, start at **00** and read in order:

| Guide | What You Will Learn |
|---|---|
| **[00 — Beginner Guide](docs/00-BEGINNER-SPRINGBOOT-AND-WEBSOCKETS.md)** | What Java 25, Spring Boot, databases, JWT tokens, and WebSockets/STOMP do, starting from zero. |
| **[01 — Backend Architecture & Startup](docs/01-ARCHITECTURE-AND-FLOW.md)** | How the backend boots, checks logins, handles errors, connects to PostgreSQL, and reads uploaded CSV files. |
| **[02 — Database Tables & Queries](docs/02-DATABASE-ERD.md)** | All 9 tables, why questions are copied into each match, how old rows auto-delete, and all 8 repositories. |
| **[03 — API & WebSocket Reference](docs/03-API-AND-WEBSOCKET-REFERENCE.md)** | Every URL, every live message channel, sample JSON data, all 24 DTOs, and a summary of all 7 service files. |
| **[04 — Frontend & TypeScript Guide](docs/04-FRONTEND-AND-REALTIME-GUIDE.md)** | React hooks and TypeScript basics, how API calls and live sockets stay stable, and what each of the 6 pages does. |
| **[05 — Testing, Docker & Deployment](docs/05-DEPLOYMENT-GUIDE.md)** | How the 88 tests work, how the Dockerfile builds the backend, and how to deploy on Vercel, Render/Railway, and PostgreSQL. |
| **[06 — Practice & Battle Deep Dive](docs/06-REALTIME-PRACTICE-AND-BATTLE-DEEP-DIVE.md)** | How Practice and Battle actually run step by step, how simultaneous answers stay safe, and how 30s reconnect recovery works. |

---

## Quick Start (Run on Your Computer)

### You Need
- **Java 25 JDK** (check with `java -version`)
- **Node.js 20 or newer** and **npm** (check with `node -v` and `npm -v`)

### 1. Start the Backend (Port `8080`)
```powershell
cd "E:\Quiz Royale\backend"
.\gradlew.bat bootRun
```
Wait until you see Tomcat started on port `8080`. The app automatically creates an `ADMIN` account (`admin` / `admin123`) and loads `1,000` starter questions into memory.

### 2. Start the Frontend (Port `5173`)
```powershell
cd "E:\Quiz Royale\frontend"
npm.cmd install
npm.cmd run dev
```
Open [http://localhost:5173](http://localhost:5173). In local mode, Vite forwards `/api` and `/ws` calls straight to port `8080` for you.

### 3. Run the Checks
```powershell
# Backend: runs all 88 automated tests across 16 test files
cd "E:\Quiz Royale\backend"
.\gradlew.bat clean test

# Frontend: checks TypeScript types and builds production files
cd "E:\Quiz Royale\frontend"
npm.cmd run build
```

---

## How It Runs Online (Production Overview)

- **Frontend on Vercel:** Runs the built static files from `frontend/dist/`. `vercel.json` sends page refreshes back to `index.html`, and `VITE_API_BASE_URL` tells the browser where the backend lives.
- **Backend on Render or Railway (Docker):** Stays running so it can hold open `/ws` live connections, room timers, and locks. Built from `backend/Dockerfile` with `SPRING_PROFILES_ACTIVE=prod`.
- **Database on Managed PostgreSQL (Neon, Supabase, Render, or Railway):** Keeps user accounts, questions, and lifetime stats saved permanently outside the backend container.
