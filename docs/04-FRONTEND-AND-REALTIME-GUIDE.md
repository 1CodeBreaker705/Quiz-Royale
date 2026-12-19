# 04 — Frontend, React 19, TypeScript & Live Sockets Guide

> **What this guide covers:** How the browser app (`frontend/`) works from the ground up — React hooks, TypeScript basics, every config file, how logins and live WebSockets stay connected, how seen questions are tracked per tab, and what each of the **6 pages** does.
>
> Written in short, plain sentences with **no analogies**. Previous: [03 — API & WebSocket Reference](./03-API-AND-WEBSOCKET-REFERENCE.md) · Next: [05 — Testing, Docker & Deployment](./05-DEPLOYMENT-GUIDE.md)

---

## Table of Contents

1. [What Runs in the Browser](#1-what-runs-in-the-browser)
2. [Why We Chose These Tools (and Not Alternatives)](#2-why-we-chose-these-tools-and-not-alternatives)
3. [React & TypeScript Basics Used in This Project](#3-react--typescript-basics-used-in-this-project)
4. [Every File Inside `frontend/`](#4-every-file-inside-frontend)
5. [Startup, Dark Mode & Route Guards (`index.html`, `main.tsx`, `App.tsx`)](#5-startup-dark-mode--route-guards-indexhtml-maintsx-apptsx)
6. [Shared State & UI Pieces (`AuthContext`, `ThemeContext`, `Navbar`, `ToastBanner`, `MatchCountdownOverlay`)](#6-shared-state--ui-pieces-authcontext-themecontext-navbar-toastbanner-matchcountdownoverlay)
7. [API Helper, Seen Questions, Live Socket & Keyboard Shortcuts](#7-api-helper-seen-questions-live-socket--keyboard-shortcuts)
8. [All 6 Pages Explained Simply](#8-all-6-pages-explained-simply)

---

## 1. What Runs in the Browser

The frontend is a **Single Page Application (SPA)**. The browser loads one HTML file (`index.html`) and one built JavaScript file. After that, clicking between pages never reloads the whole site — it swaps React components in memory and exchanges small JSON or STOMP messages with Spring Boot.

| Tool | Version | What It Does |
| --- | --- | --- |
| **React & React DOM** | `19.1.0` | Draws screens and updates them automatically when data changes. |
| **React Router DOM** | `7.6.0` | Handles page URLs (`/auth`, `/`, `/practice`, `/battle/:roomCode`, `/admin`, `/socket-test`). |
| **TypeScript** | `5.8.3` | Checks field names and data types *before* building so typos fail early. |
| **Vite** | `6.3.5` | Runs the fast local dev server (`:5173`) and builds production files into `dist/`. |
| **Tailwind CSS v4** | `4.3.5` | Style classes written directly in JSX, plus custom dark-mode rules. |
| **`@stomp/stompjs`** | `7.1.1` | Opens the live WebSocket connection (`/ws`), sends STOMP messages, pings every `10s`, and reconnects automatically. |
| **`lucide-react`** | `0.511.0` | Clean SVG icons bundled into the app. |

---

## 2. Why We Chose These Tools (and Not Alternatives)

| Choice Used | Why We Used It | Why Not the Alternative |
| --- | --- | --- |
| **React + Vite SPA** | Fast local reloads and compiles to plain static files hosted free on Vercel. | **Next.js (server-rendered):** Pages are behind logins with live sockets, so we do not need search-engine pre-rendering or an extra Node server. |
| **TypeScript (`strict: true`)** | Catches misspelled field names (like `totalResponseTimeMs`) and missing `null` checks before deploying. | **Plain JavaScript:** Mistakes only show up when a user hits that screen during a match. |
| **Context + local page state** | Only two things are shared app-wide: logged-in user (`AuthContext`) and theme (`ThemeContext`). | **Redux / Zustand:** Extra setup and boilerplate this app does not need. |
| **Tailwind CSS v4 + `ui.ts`** | Keeps button, card, and badge styles consistent without separate `.css` files for every page. | **Large UI kits (MUI/Bootstrap):** Heavier bundles and harder to match custom light/dark colors. |
| **Native `@stomp/stompjs`** | Works directly with Spring Boot's `/ws` STOMP endpoint and modern browsers. | **SockJS / Socket.IO:** Adds extra fallback handshakes and proxy complications in the cloud. |
| **`Bearer` JWT + `sessionStorage` seen IDs** | Works cleanly when frontend (`vercel.app`) and backend (`onrender.com`) live on different domains. Tab-scoped seen IDs vanish when you close the tab. | **Cross-site cookies + DB seen tables:** Cross-site cookies get blocked by browsers, and storing seen IDs in SQL wastes database rows. |

---

## 3. React & TypeScript Basics Used in This Project

### 5 React Hooks You Will See Everywhere

1. **`useState`:** Stores data for one component (`selectedOption`). When you call `setSelectedOption('B')`, React redraws that component. In [AuthContext.tsx Line 43](../frontend/src/context/AuthContext.tsx#L43), passing a function `useState(() => readValidStoredToken())` runs it only once on startup.
2. **`useEffect` (+ cleanup):** Runs work *after* the screen draws — fetching data, starting timers, or opening a WebSocket. Returning a cleanup function stops old timers or closes the socket when you leave the page.
3. **`useRef`:** Stores a value that stays across redraws **without** causing the screen to redraw (timer IDs, latest callback functions, queued background saves).
4. **`useCallback` & `useMemo`:** Reuses a function or calculated list so React does not redo work unnecessarily on every redraw.
5. **`Context`:** Shares `user`, `token`, `logout`, and `theme` with any page without passing them through props manually.

### Key TypeScript Patterns in `frontend/src/`

- **Exact allowed words (`types/api.ts` Lines 1–14):**
  - `UserRole = 'PLAYER' | 'ADMIN'`
  - `Category = 'DSA' | 'JAVA' | 'PYTHON' | 'CPP' | 'OOPS' | 'DBMS' | 'OPERATING_SYSTEMS' | 'COMPUTER_NETWORKS' | 'SYSTEM_DESIGN'`
  - Typing a wrong string like `'USER'` or `'SCIENCE'` fails the build right away.
- **Matching backend shapes (`interface`):** Every backend Java `record` has a matching TypeScript interface in [src/types/api.ts](../frontend/src/types/api.ts#L16-L246).
- **Generic fetch (`apiFetch<T>`):** Lets callers say what shape the reply has (for example `apiFetch<BattleRoomStateResponse>(...)`).
- **`T | null` vs `prop?: T`:** `sessionDeadline: string | null` means the key is always sent (text or `null`). `errors?: Record<string, string>` means the key may be missing unless a `400` validation error happened.
- **`Record<Category, string>`:** Guarantees every one of the 9 subjects has a display label in [AdminPage.tsx Lines 25–35](../frontend/src/pages/AdminPage.tsx#L25-L35).
- **`import type`:** Tells TypeScript to drop type-only imports from the final browser JS file.
- **Strict checks in [tsconfig.json](../frontend/tsconfig.json#L14-L16):** `strict`, `noUnusedLocals`, and `noUnusedParameters` catch bugs and dead code during `npm.cmd run build`.
- **Custom `ApiError`:** Keeps the HTTP status code and field errors attached to thrown errors ([api.ts Lines 23–33](../frontend/src/services/api.ts#L23-L33)).
- **[src/vite-env.d.ts](../frontend/src/vite-env.d.ts#L1):** Gives TypeScript types for `import.meta.env.VITE_*` settings.

---

## 4. Every File Inside `frontend/`

| File | Lines | What It Does |
| --- | --- | --- |
| [`package.json`](../frontend/package.json#L1-L27) | `27` | Libraries and scripts (`dev`, `build` = `tsc -b && vite build`, `preview`). |
| [`index.html`](../frontend/index.html#L1-L25) | `25` | Loads fonts, sets dark/light theme before paint, provides `<div id="root">`. |
| [`vite.config.ts`](../frontend/vite.config.ts#L1-L21) | `21` | Dev port `5173`; forwards `/api` and `/ws` to backend `:8080`. |
| [`vercel.json`](../frontend/vercel.json#L1-L8) | `8` | Sends all page URLs to `/index.html` so refreshing works on Vercel. |
| [`tsconfig.json`](../frontend/tsconfig.json#L1-L19) | `19` | Strict TypeScript rules (`ES2022`, `react-jsx`). |
| [`.env.example`](../frontend/.env.example#L1-L5) | `5` | Shows `VITE_API_BASE_URL` and optional `VITE_WS_URL`. |
| [`src/vite-env.d.ts`](../frontend/src/vite-env.d.ts#L1) | `1` | Types for Vite environment variables. |
| [`src/styles/index.css`](../frontend/src/styles/index.css#L1-L26) | `26` | Tailwind v4 import, `dark` selector (`[data-theme=dark]`), fonts, base colors. |
| [`src/main.tsx`](../frontend/src/main.tsx#L1-L10) | `10` | Starts React inside `#root`. |
| [`src/App.tsx`](../frontend/src/App.tsx#L1-L130) | `130` | Wraps providers, shows slow-wake helper after `2.5s`, guards routes. |
| [`src/types/api.ts`](../frontend/src/types/api.ts#L1-L246) | `246` | TypeScript copies of all backend JSON and STOMP payloads. |
| [`src/context/ThemeContext.tsx`](../frontend/src/context/ThemeContext.tsx#L1-L39) | `39` | Switches and saves light/dark mode (`localStorage['qr_theme']`). |
| [`src/context/AuthContext.tsx`](../frontend/src/context/AuthContext.tsx#L1-L120) | `120` | Checks `24h` token expiry, verifies login on startup, handles login/register/logout. |
| [`src/components/ui.ts`](../frontend/src/components/ui.ts#L1-L53) | `53` | Shared Tailwind style classes for cards, buttons, inputs, options, and badges. |
| [`src/components/Navbar.tsx`](../frontend/src/components/Navbar.tsx#L1-L130) | `130` | Top bar, pings `/api/auth/health` every `30s`, shows `Admin Bank` for admins only. |
| [`src/components/ToastBanner.tsx`](../frontend/src/components/ToastBanner.tsx#L1-L43) | `43` | Small pop-up notices in the bottom-right corner. |
| [`src/components/MatchCountdownOverlay.tsx`](../frontend/src/components/MatchCountdownOverlay.tsx#L1-L95) | `95` | `3 -> 2 -> 1` loading screen while match questions are prepared. |
| [`src/services/api.ts`](../frontend/src/services/api.ts#L1-L172) | `172` | Central `fetch` helper plus `authApi`, `questionApi`, `practiceApi`, `battleApi`. |
| [`src/services/seenQuestions.ts`](../frontend/src/services/seenQuestions.ts#L1-L111) | `111` | Remembers recent question IDs in `sessionStorage` so matches avoid repeats. |
| [`src/services/useBattleSocket.ts`](../frontend/src/services/useBattleSocket.ts#L1-L190) | `190` | Connects STOMP WebSocket, handles reconnects, sends Ready/Start/Answer. |
| [`src/services/useQuizControls.ts`](../frontend/src/services/useQuizControls.ts#L1-L100) | `100` | Keyboard shortcuts (`A–D`, `1–4`, `Enter`) and ordered background save queue. |
| [`src/pages/AuthPage.tsx`](../frontend/src/pages/AuthPage.tsx#L1-L354) | `354` | Login and Register screen (`User Login` and `Admin Login` tabs). |
| [`src/pages/DashboardPage.tsx`](../frontend/src/pages/DashboardPage.tsx#L1-L363) | `363` | Multiplayer lobby: join by code, create room, view open rooms. |
| [`src/pages/PracticePage.tsx`](../frontend/src/pages/PracticePage.tsx#L1-L773) | `773` | Practice hub, bank totals, timed/untimed quiz screen, and answer review. |
| [`src/pages/BattleRoomPage.tsx`](../frontend/src/pages/BattleRoomPage.tsx#L1-L1168) | `1168` | Full battle room: waiting lobby, countdown, live quiz, podium, review, activity rail. |
| [`src/pages/AdminPage.tsx`](../frontend/src/pages/AdminPage.tsx#L1-L496) | `496` | Admin question CRUD, filters, CSV upload, and sample CSV download. |
| [`src/pages/SocketTestPage.tsx`](../frontend/src/pages/SocketTestPage.tsx#L1-L146) | `146` | Simple test page for `/app/ping` and `/app/ping/private`. |

---

## 5. Startup, Dark Mode & Route Guards (`index.html`, `main.tsx`, `App.tsx`)

### Preventing a White Flash on Refresh
If React waited to load before turning on dark mode, users would see a quick white flash on every refresh. A tiny inline `<script>` in [index.html Lines 13–19](../frontend/index.html#L13-L19) reads `localStorage.getItem('qr_theme')` immediately while the HTML parses and sets `data-theme` on `<html>`. [index.css Line 3](../frontend/src/styles/index.css#L3) tells Tailwind's `dark:` styles to follow that `data-theme` attribute.

### Page Tree & Guards ([App.tsx](../frontend/src/App.tsx#L1-L130))

```mermaid
flowchart TD
    Main["src/main.tsx"] --> ThemeP["ThemeProvider"]
    ThemeP --> AuthP["AuthProvider (checks saved token)"]
    AuthP --> Router["BrowserRouter"]
    Router --> Nav["Navbar (hidden when logged out)"]
    Router --> Routes["Routes"]
    Routes -->|"Public"| Auth["/auth -> AuthPage"]
    Routes -->|"Logged in"| Dash["/ -> DashboardPage"]
    Routes -->|"Logged in"| PracHub["/practice -> PracticePage (Hub)"]
    Routes -->|"Logged in"| PracRun["/practice/:sessionId -> PracticePage (Quiz / Review)"]
    Routes -->|"Logged in"| Battle["/battle/:roomCode -> BattleRoomPage"]
    Routes -->|"Logged in"| Sock["/socket-test -> SocketTestPage"]
    Routes -->|"ADMIN only"| Admin["/admin -> AdminPage"]
    Routes -->|"Anything else (*)"| Home["Redirect to /"]
```

- **`SessionRestoreFallback` ([Lines 14–41](../frontend/src/App.tsx#L14-L41)):** Shown while checking a saved token with `/api/users/me`. If the backend takes longer than `2.5` seconds (for example, Render free tier waking from sleep), it shows a note and a **`Go to Sign In Instead`** button.
- **`RequireAuth` ([Lines 43–56](../frontend/src/App.tsx#L43-L56)):** If `!user`, sends you to `/auth`. If `adminOnly` and `user.role !== 'ADMIN'`, sends you back to `/`.
- **Provider order ([Lines 120–130](../frontend/src/App.tsx#L120-L130)):** `ThemeProvider` wraps `AuthProvider`, which wraps `BrowserRouter`, so even the loading message uses your chosen theme.

---

## 6. Shared State & UI Pieces (`AuthContext`, `ThemeContext`, `Navbar`, `ToastBanner`, `MatchCountdownOverlay`)

### [AuthContext.tsx](../frontend/src/context/AuthContext.tsx#L1-L120)
- **`isTokenExpired` ([Lines 17–28](../frontend/src/context/AuthContext.tsx#L17-L28)):** Decodes the middle part of the JWT and checks whether `exp * 1000 <= Date.now()`.
- **`readValidStoredToken` ([Lines 30–39](../frontend/src/context/AuthContext.tsx#L30-L39)):** If the saved token is older than `24` hours, deletes it and calls `clearSeenQuestionIds()` immediately.
- **`logout` ([Lines 46–56](../frontend/src/context/AuthContext.tsx#L46-L56)):** Calls `authApi.logout()` in the background if the token is still valid (cleans up backend sessions), wipes seen question IDs, deletes the token from `localStorage`, and clears React state.
- **Global `401` hook ([Lines 58–60](../frontend/src/context/AuthContext.tsx#L58-L60)):** Tells `api.ts` to run `logout()` whenever any protected API call returns `401`.
- **Startup check ([Lines 62–91](../frontend/src/context/AuthContext.tsx#L62-L91)):** Calls `GET /api/users/me` with a simple `let active = true` flag so leaving the page cancels stale state updates.
- **`login` / `register` ([Lines 93–107](../frontend/src/context/AuthContext.tsx#L93-L107)):** Saves the new token and updates `user` and `token`.

### [Navbar.tsx](../frontend/src/components/Navbar.tsx#L1-L130)
- Returns `null` when logged out (`Line 31`).
- Calls `GET /api/auth/health` right away and every `30` seconds (`Lines 15–29`) to display **`API Ready`**, **`Offline`**, or **`Checking`**.
- Shows **`Admin Bank`** only when `user.role === 'ADMIN'` (`Lines 70–75`).

### [MatchCountdownOverlay.tsx](../frontend/src/components/MatchCountdownOverlay.tsx#L1-L95) & [ToastBanner.tsx](../frontend/src/components/ToastBanner.tsx#L1-L43)
- **`useLaunchCountdown(stepMs = 550)` (`Lines 11–51`):** Steps `3 -> 2 -> 1` every `550ms` (`1.65s` total) and returns a `Promise<boolean>` (`true` if it finished, `false` if cancelled). Cancels pending timers automatically if the page closes.
- **`MatchCountdownOverlay` (`Lines 53–94`):** Takes `{ count, title, subtitle, accentLabel }` and shows the countdown while the backend picks unseen questions in the background.
- **`ToastBanner` (`Lines 1–43`):** Shows small dismissible messages (`info`, `success`, `warn`, `error`) in the bottom-right corner.

---

## 7. API Helper, Seen Questions, Live Socket & Keyboard Shortcuts

### [api.ts](../frontend/src/services/api.ts#L1-L172)

```typescript
// frontend/src/services/api.ts (Lines 52-85)
async function apiFetch<T>(path: string, options: RequestInit = {}): Promise<T> {
  const token = getStoredToken();
  const headers = new Headers(options.headers);

  if (token) {
    headers.set('Authorization', `Bearer ${token}`);
  }
  if (!(options.body instanceof FormData) && options.body && !headers.has('Content-Type')) {
    headers.set('Content-Type', 'application/json');
  }

  const response = await fetch(`${API_BASE_URL}${path}`, { ...options, headers });

  if (!response.ok) {
    let parsed: ApiErrorBody | null = null;
    try { parsed = (await response.json()) as ApiErrorBody; } catch {}

    if (response.status === 401 && unauthorizedListener && !path.startsWith('/api/auth/')) {
      unauthorizedListener();
    }
    throw new ApiError(response.status, parsed?.message || `Request failed with status ${response.status}`, parsed?.errors);
  }

  if (response.status === 204) return undefined as T;
  return (await response.json()) as T;
}
```
Line-by-line:
- **Lines 56–58:** Adds your saved JWT token automatically to every call.
- **Lines 59–61:** Skips setting `Content-Type: application/json` when uploading a CSV file (`FormData`), so the browser sets the multipart file boundary properly.
- **Line 63:** Calls `fetch` with no forced timeout, so sleeping free cloud servers (`30–50s` to wake up) are not cut off early.
- **Lines 73–75:** Logs you out on `401` errors — **except** on `/api/auth/` calls (so typing a wrong password shows an error message instead of resetting the page).
- **Line 81:** Returns cleanly on `204 No Content` (logout, delete, leave) without trying to parse empty JSON.

**Grouped API helpers (`Lines 87–172`):**
- `authApi`: `health`, `register`, `login`, `logout`, `me`.
- `questionApi`: `getCategories`, `listAdmin`, `createAdmin`, `updateAdmin`, `deleteAdmin`, `importCsv`.
- `practiceApi`: `start`, `getSession`, `submitAnswer`, `nextQuestion`, `getStats`.
- `battleApi`: `listRooms`, `createRoom`, `getRoom`, `joinRoom`, `leaveRoom`, `toggleReady`, `startMatch`, `nextQuestion`, `cancelRoom`. *(Note: Battle REST sends answers through `nextQuestion`. Sending a single answer over WebSocket uses `useBattleSocket.sendAnswer`.)*

### [seenQuestions.ts](../frontend/src/services/seenQuestions.ts#L1-L111)
- Keeps up to `25` recent games' question IDs per `(userId, category, difficulty)` bucket inside **`window.sessionStorage`**.
- **Why `sessionStorage`?** When the user closes the tab, the browser clears `sessionStorage` automatically — no leftover junk on the user's device and zero extra rows in the database.
- **Why it also deletes old `localStorage` keys (`Line 34`, `Lines 103, 107`):** Earlier builds stored `qr_seen_questions_*` in `localStorage`. `readState` and `clearSeenQuestionIds` remove any old keys left behind.
- **Automatic reset (`Line 92`):** Once you have seen every question in a topic and the backend starts picking random repeats, `recordSeenQuestionIds` sees overlap with previously saved IDs and resets that bucket cleanly.

### [useBattleSocket.ts](../frontend/src/services/useBattleSocket.ts#L1-L190)

```mermaid
stateDiagram-v2
    [*] --> disconnected
    disconnected --> connecting : "enabled = true + roomCode + token"
    connecting --> connected : "STOMP CONNECTED + 3 subscriptions active"
    connected --> reconnecting : "Browser offline OR closed for 1500ms"
    reconnecting --> connected : "2500ms retry succeeds"
    connected --> disconnected : "Match ends or page closes"
```

```typescript
// frontend/src/services/useBattleSocket.ts (Lines 44-49)
const onEventRef = useRef(onEvent);
const onAckRef = useRef(onAck);
const onWsErrorRef = useRef(onWsError);
onEventRef.current = onEvent;
onAckRef.current = onAck;
onWsErrorRef.current = onWsError;
```
- **Why use `useRef` for callbacks?** React creates new function copies on every redraw. If we put `onEvent` inside the socket's `useEffect` dependencies, the WebSocket would disconnect and reconnect every time a countdown digit ticked! Refs keep one steady connection while always calling the latest handler.
- **URL setup (`buildWsUrl`, `Lines 16–31`):** Uses `VITE_WS_URL` if set; otherwise builds `wss://` or `ws://` automatically from `VITE_API_BASE_URL` or the current browser host + `/ws`.
- **Smooth reconnect notices (`Lines 69–87`):** Shows `reconnecting` immediately if the browser fires `'offline'`, or waits `1.5` seconds after an unexpected close so tiny blips do not flash warnings.
- **Settings (`Lines 89–96`):** Retries every `2500ms`, heartbeats every `10000ms` both ways, sends `Authorization: Bearer <token>` on `CONNECT`.
- **3 subscriptions (`Lines 103–121`):** `/topic/room/${roomCode}` (`BattleRoomEvent`), `/user/queue/battle` (`BattleSubmissionAck`), `/user/queue/errors` (`{ message }`).
- **3 send helpers (`Lines 150–187`):** `sendReady(ready)` -> `/app/room/${roomCode}/ready`, `sendStart(excludeQuestionIds?)` -> `/app/room/${roomCode}/start`, `sendAnswer(questionNumber, selectedOption)` -> `/app/room/${roomCode}/answer` (`questionNumber` starts at `1`).

### [useQuizControls.ts](../frontend/src/services/useQuizControls.ts#L1-L100)
- **`useQuizHotkeys` (`Lines 8–43`):** Listens for `A–D` or `1–4` (calls `onSelect`) and `Enter` (calls `onNext` when ready). Ignores typing inside text boxes or when holding Ctrl/Meta/Alt.
- **`useSerializedStepQueue` (`Lines 49–100`):** Keeps a strict one-at-a-time chain of background API saves (`queueRef`). When you click `Next Question`, the screen switches **instantly (`0ms`)** to the next question already in memory, while your previous answer saves safely in the background. If a save fails, `generationRef` stops queued follow-ups and reloads fresh data from the server.

---

## 8. All 6 Pages Explained Simply

### 1. [AuthPage.tsx](../frontend/src/pages/AuthPage.tsx#L1-L354)
- Two tabs: `User Login` (`expectedRole: 'PLAYER'`) and `Admin Login` (`expectedRole: 'ADMIN'`). Internal `portal` state is `'user' | 'admin'` (`Line 32`).
- Register mode shows a live checklist (`getPasswordChecks`, `Lines 9–25`) for **5 rules** (`8–128` chars, upper & lower, number, special char, no spaces) **plus** blocking your username (`3+` chars).
- On success, navigates to `'/'` (`Line 70`).

### 2. [DashboardPage.tsx](../frontend/src/pages/DashboardPage.tsx#L1-L363)
- Loads `questionApi.getCategories()` and `battleApi.listRooms()` together on mount (`Lines 56–67`).
- Lets you join a room by entering its 6-character code (`Lines 73–87`) or create a new room (`Lines 89–107` calling `battleApi.createRoom`).
- *(Seen-question IDs are not sent when creating the lobby — they are sent later in `BattleRoomPage` when the host clicks `Start Match Now`.)*
- Shows open `WAITING` rooms and active matches you already joined (`Lines 273–332`).

### 3. [PracticePage.tsx](../frontend/src/pages/PracticePage.tsx#L1-L773)
- **Helpers (`Lines 31–49`):** `formatClock` (`MM:SS`) and `getScoreBadgeClasses(score, totalQuestions)` (emerald `>= 75%`, purple `>= 40%`, amber `> 0`, red `0`).
- **Start with countdown (`Lines 274–303`):** Calls `Promise.all([practiceApi.start(...), startCountdown()])` so unseen selection finishes behind the `3 -> 2 -> 1` screen.
- **Saves seen IDs (`Lines 108–114`):** Records returned question IDs under `p:${res.sessionId}`.
- **Timer (`Lines 150–177`):** Updates remaining seconds every `250ms` from `session.sessionDeadline`. `350ms` after time runs out, finishes any queued saves and calls `practiceApi.getSession` so the server reveals the review.
- **Instant Next (`Lines 195–265`):** Steps to the next question right away and sends one `practiceApi.nextQuestion(targetSessionId, choiceToSend)` call via `useSerializedStepQueue`. On the last question, waits for the queue to finish before showing results.
- **3 views:** Hub & CS Bank with accuracy bars + Quick Drill (`L338–542`), Active Quiz (`L672–772`), and `COMPLETED` Review (`L544–670`).

### 4. [BattleRoomPage.tsx](../frontend/src/pages/BattleRoomPage.tsx#L1-L1168)
- **Color & rank helpers (`Lines 44–147`):** Assigns steady player colors, formats `1st`/`2nd`/`3rd`, formats clocks, and picks crown/medal/award icons.
- **Keeping your questions safe on room updates (`handleRoomEvent`, `Lines 300–313`):**
  ```typescript
  return {
    ...next,
    currentQuestion: next.status === 'IN_PROGRESS' ? prev.currentQuestion : null,
    questions: next.status === 'IN_PROGRESS' ? prev.questions : [],
    viewerFinished: next.status === 'IN_PROGRESS' ? prev.viewerFinished : next.viewerFinished,
    review: next.status === 'COMPLETED' ? prev.review : [],
  };
  ```
  - Public room broadcasts arrive with `questions: []` and `review: []` so nothing leaks. This merge updates the leaderboard and room status **without** wiping out the questions already on your screen.
- **Key events (`Lines 315–333`):** `MATCH_STARTED` starts the `3 -> 2 -> 1` countdown and calls `battleApi.joinRoom` to load your questions. `MATCH_COMPLETED` stops any countdown and calls `battleApi.getRoom` to load your review. `PLAYER_DISCONNECTED`, `PLAYER_RECONNECTED`, and `ROOM_CANCELLED` show toast alerts.
- **Auto reconnect & timeout backup (`Lines 353–381`):** When `wsStatus` becomes `'connected'`, calls `joinRoom` to catch up on missed updates. Reads `room.matchDeadline` every `250ms`; if it is `800ms` past `00:00` with no finish message yet, fetches `getRoom` over REST.
- **Lobby & gameplay (`Lines 387–578`):** `handleToggleReady` and `handleStartMatch` try STOMP first and fall back to REST if the socket is offline. `handleStartMatch` attaches `excludeQuestionIds`. `handleNextClick` steps instantly and sends `battleApi.nextQuestion` in the background queue.
- **Header & views (`Lines 606–1162`):** Shows **`STOMP Live`**, **`Reconnecting (30s grace)`**, or **`Connecting...`**, `WAITING` lobby, active prompt, `COMPLETED` podium (2 slots for 2 players, 3 slots for 3+), full leaderboard (`totalResponseTimeMs ms`), review cards, and right-rail activity log.

### 5. [AdminPage.tsx](../frontend/src/pages/AdminPage.tsx#L1-L496)
- Filters on the server by category/difficulty (`Lines 69–83`) and instantly in memory by search text (`Lines 89–98`).
- Supports Add, Edit, Hard Delete (warns that old match copies stay safe), CSV upload showing `totalRows`, `importedCount`, `duplicateCount`, `invalidCount`, and `invalidRows[]`, plus a browser-generated `quiz-royale-template.csv` download (`Lines 176–195`).

### 6. [SocketTestPage.tsx](../frontend/src/pages/SocketTestPage.tsx#L1-L146)
- Opens its own simple STOMP client (`reconnectDelay: 3000`), subscribes to `/topic/pong` and `/user/queue/reply`, and sends `{ message }` to `/app/ping` or `/app/ping/private`.
- Uses `Date.now() + Math.random()` (`Lines 35, 42`) so fast repeated clicks never share React list keys.
