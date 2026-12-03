# 04 — Frontend, TypeScript Beginner's Course & UI Architecture Guide

This guide walks through the entire `frontend/` app from top to bottom. It starts with a gentle **TypeScript from Scratch** lesson using Quiz Royale's own files, then explains Vite setup, styling/dark mode, page routes, login memory (`AuthContext`), API calls, WebSockets, all 6 React pages, and production Vercel hosting config.

> Want to see how **Practice** and **Battle** timers, STOMP messages, locking, self-paced `Next` controls, flat battle points, reconnect recovery, and 2-player / 4-player games work step by step? Read **[06 — Real-Time Practice & Multiplayer Battle Deep Dive](06-REALTIME-PRACTICE-AND-BATTLE-DEEP-DIVE.md)** right after this file.

---

## Quick Navigation

- [Part 1 — TypeScript From Scratch (Using Quiz Royale's Own Code)](#part-1--typescript-from-scratch-using-quiz-royales-own-code)
- [Part 2 — Project Setup, Build Tools & Theme Colors](#part-2--project-setup-build-tools--theme-colors)
- [Part 3 — Page Routes, Login Memory (`AuthContext`) & Navigation Bar](#part-3--page-routes-login-memory-authcontext--navigation-bar)
- [Part 4 — API Types, HTTP Fetch Helper & Live WebSocket Hook](#part-4--api-types-http-fetch-helper--live-websocket-hook)
- [Part 5 — Every React Page Explained Top-to-Bottom](#part-5--every-react-page-explained-top-to-bottom)
- [Part 6 — Production Hosting Config (`Vercel`)](#part-6--production-hosting-config-vercel)
- [Common Questions & Answers](#common-questions--answers)

---

## Part 1 — TypeScript From Scratch (Using Quiz Royale's Own Code)

If you already know JavaScript and React, you already know almost everything in TypeScript. TypeScript is simply **JavaScript plus safety labels ("types")**: you write down what kind of data a variable, function input, API answer, or React state holds. That way your code editor catches spelling mistakes, wrong field names, and empty (`null`) crashes *before* you even open the browser.

When `npm run build` runs (`"build": "tsc -b && vite build"` in [package.json](../frontend/package.json#L8)), two programs run one after another:

1. **`tsc -b` (TypeScript checker):** Reads all `.ts` / `.tsx` files, verifies every label matches cleanly, creates **zero JS files** (`"noEmit": true`), and stops with an error if anything mismatches.
2. **`vite build` (Packager):** Strips out all TypeScript labels completely and turns everything into fast plain JavaScript + CSS inside `frontend/dist/` for Chrome/Safari/Firefox. *(Browsers only run JavaScript — they never run TypeScript types!)*

### How TypeScript Is Configured ([frontend/tsconfig.json](../frontend/tsconfig.json#L1-L19))

```json
{
  "compilerOptions": {
    "target": "ES2022",
    "lib": ["ES2022", "DOM", "DOM.Iterable"],
    "module": "ESNext",
    "moduleResolution": "bundler",
    "noEmit": true,
    "jsx": "react-jsx",
    "strict": true,
    "noUnusedLocals": true,
    "noUnusedParameters": true
  },
  "include": ["src"]
}
```

What these main switches mean:
- `"strict": true` — Stops empty `null` or `undefined` bugs before they happen. If the server can send `null` (such as `sessionDeadline: string | null`), TypeScript makes you check whether it exists before using it.
- `"jsx": "react-jsx"` — Lets you write React HTML (`<div>...</div>`) inside `.tsx` files without needing `import React from 'react'` at the top.
- `"noUnusedLocals": true` / `"noUnusedParameters": true` — Warns/fails if you leave unused variables or forgotten arguments behind.
- `"noEmit": true` — TypeScript only checks errors; Vite handles creating the output files.

And [frontend/src/vite-env.d.ts](../frontend/src/vite-env.d.ts#L1) has just one line:

```ts
/// <reference types="vite/client" />
```

Without this line, TypeScript wouldn't recognize Vite's environment settings like `import.meta.env.VITE_API_BASE_URL` and `import.meta.env.DEV`.

---

### The 10 TypeScript Syntax Rules You Will See in Quiz Royale

Every single snippet below is taken straight from Quiz Royale's React files.

#### 1. Basic Types & Lists (`string`, `number`, `boolean`, `[]`)

In JS you just write `const x = 5`. In TypeScript you can write `name: Type`:

```ts
const TOKEN_STORAGE_KEY: string = 'qr_jwt_token';
const questionCount: number = 5;
const active: boolean = true;

// Lists (Arrays): put [] after the item type, or write Array<ItemType>
const OPTIONS: OptionChoice[] = ['A', 'B', 'C', 'D'];
const [eventsLog, setEventsLog] = useState<Array<{ id: number; text: string; type: string }>>([]);
```

> Tip: When you give a clear starting value like `useState(5)` or `useState('')`, TypeScript guesses `number` and `string` on its own! You only need `<...>` brackets on `useState` when the starting value is `null` or empty `[]` (otherwise TypeScript thinks `[]` is locked as empty forever).

#### 2. Fixed Word Choices (`|`, Union Types)

In plain JavaScript, accidentally typing `'OPS'` instead of `'OOPS'` causes a silent bug or a server `400` error. TypeScript lets you lock a value to an **exact list of allowed strings** using `|` (read as "OR"):

```ts
// From frontend/src/types/api.ts
export type OptionChoice = 'A' | 'B' | 'C' | 'D';
export type Difficulty = 'EASY' | 'MEDIUM' | 'HARD';
export type PracticeMode = 'UNTIMED' | 'TIMED';
export type Category =
  | 'DSA'
  | 'JAVA'
  | 'PYTHON'
  | 'CPP'
  | 'OOPS'
  | 'DBMS'
  | 'OPERATING_SYSTEMS'
  | 'COMPUTER_NETWORKS'
  | 'SYSTEM_DESIGN';
```

Look at `DashboardPage.tsx`:

```ts
const [battleCategory, setBattleCategory] = useState<Category | ''>('DSA');
```

Why `Category | ''`? Because the `<select>` dropdown uses `""` for `"Mixed (All Subjects)"`, plus the 9 subjects. When sending to the backend, TypeScript forces us to convert `""` cleanly:

```ts
category: battleCategory === '' ? null : battleCategory
```

#### 3. `interface` vs `type`

Both name data shapes, and work almost the same way:

- **`interface`** describes an object (JSON from Java or React props):

```ts
export interface UserResponse {
  id: number;
  username: string;
  email: string;
  role: UserRole;
  createdAt: string; // Spring Instant turns into an ISO-8601 date string in JSON
}
```

- **`type`** gives a short nickname to a choice list (`'A' | 'B' | 'C' | 'D'`) or status text:

```ts
export type WsStatus = 'connecting' | 'connected' | 'reconnecting' | 'disconnected';
```

#### 4. Nullable (`| null`) vs Optional (`?`) Fields

Compare [types/api.ts](../frontend/src/types/api.ts#L233-L239) and [types/api.ts](../frontend/src/types/api.ts#L173-L190):

```ts
export interface ApiErrorBody {
  timestamp?: string;               // Optional (?): JSON key might not be there at all
  status: number;                   // Always included
  error?: string;
  message: string;
  errors?: Record<string, string>;  // Optional map of input name -> error message
}

export interface BattleRoomStateResponse {
  // ...
  category: Category | null;        // Key is always sent, value can be null (Mixed room)
  winnerUsername: string | null;    // Null until match finishes
}
```

- `timestamp?: string` means the `timestamp` key might be missing completely (`undefined`).
- `category: Category | null` means Spring always sends `"category": null` when a room is mixed.

With `?.` (read safely if it exists) and `??` (fallback value if `null`/`undefined`):

```ts
const normalizedCode = roomCode?.toUpperCase() ?? '';
// If roomCode is undefined -> skips toUpperCase() and falls back to ''
```

#### 5. Key-Value Objects With `Record<KeyType, ValueType>`

Whenever you have a lookup object mapping keys to values:

- **`Record<string, string>`** (`AdminPage.tsx`, `AuthPage.tsx`): *"an object where keys are field names like `'email'` and values are error texts."*
- **Safety check (`AdminPage.tsx#L25-L35`):**

```ts
const CATEGORY_LABELS: Record<Category, string> = {
  DSA: 'DSA',
  JAVA: 'Java',
  PYTHON: 'Python',
  CPP: 'C++',
  OOPS: 'OOPS',
  DBMS: 'DBMS',
  OPERATING_SYSTEMS: 'Operating Systems',
  COMPUTER_NETWORKS: 'Computer Networks',
  SYSTEM_DESIGN: 'System Design',
};
```

Because the key is `Category` (not plain `string`), adding a new subject like `OOPS` immediately flags an error on `CATEGORY_LABELS` until you add its label too. You can never forget one!

#### 6. Reusable Type Placeholders (`<T>`, Generics)

`<T>` is just a blank slot where the caller fills in a data shape name (like `AuthResponse`).

Look at `apiFetch` in [services/api.ts](../frontend/src/services/api.ts#L52):

```ts
async function apiFetch<T>(path: string, options: RequestInit = {}): Promise<T> {
  // ... runs fetch(), checks errors ...
  return (await response.json()) as T;
}
```

Instead of writing 20 duplicate `fetch` helpers, callers just fill `<T>`:

```ts
// Caller passes AuthResponse into <T>, so TypeScript knows the reply has .token and .user!
login: (payload: { usernameOrEmail: string; password: string }) =>
  apiFetch<AuthResponse>('/api/auth/login', { method: 'POST', body: JSON.stringify(payload) })
```

React hooks use `<...>` the same way:

```ts
const [room, setRoom] = useState<BattleRoomStateResponse | null>(null);
const clientRef = useRef<Client | null>(null);
const statsMap = new Map<Category, CategoryStatsResponse>();
```

#### 7. `import type` vs Regular `import`

```ts
import { ApiError, battleApi } from '../services/api';
import type { BattleRoomStateResponse, Category } from '../types/api';
```

- `ApiError` and `battleApi` are real JS values kept when the app runs → regular `import`.
- `BattleRoomStateResponse` and `Category` only exist for TypeScript checking → `import type` tells Vite to erase that import completely when building plain JS.

#### 8. Describing Callback Functions (`() => void`)

In [services/useBattleSocket.ts](../frontend/src/services/useBattleSocket.ts#L7-L14):

```ts
interface UseBattleSocketOptions {
  roomCode: string | undefined;
  token: string | null;
  enabled: boolean;
  onEvent: (event: BattleRoomEvent) => void;
  onAck?: (ack: BattleSubmissionAck) => void;
  onWsError: (message: string) => void;
}
```

`(event: BattleRoomEvent) => void` simply means: *"a function that takes one `BattleRoomEvent` input and returns nothing (`void`)."*

In [services/api.ts](../frontend/src/services/api.ts#L46-L49):

```ts
let unauthorizedListener: (() => void) | null = null;
export function onUnauthorized(listener: () => void) {
  unauthorizedListener = listener;
}
```

`(() => void) | null` means: *"either a no-argument function or `null` initially."*

#### 9. React & Library Event Labels

Quiz Royale uses real React/STOMP labels everywhere:
- `ReactNode` ([App.tsx#L43](../frontend/src/App.tsx#L43), [AuthContext.tsx#L39](../frontend/src/context/AuthContext.tsx#L39), [ThemeContext.tsx#L13](../frontend/src/context/ThemeContext.tsx#L13)) — Anything React can draw inside `{children}` (HTML tags, text, lists, `null`).
- `FormEvent` (`AuthPage.tsx#L46`, `DashboardPage.tsx#L73,L89`, `AdminPage.tsx#L124`) — Event given to `<form onSubmit={...}>` so `e.preventDefault()` is typed safely.
- `KeyboardEvent` ([services/useQuizControls.ts#L22](../frontend/src/services/useQuizControls.ts#L22)) — Browser key press event (`e.key`).
- `IMessage` (`@stomp/stompjs`) — Incoming STOMP message (`frame.body` holds the JSON text).

#### 10. Dynamic Property Lookups (`keyof`), `as`, and `!`

Look at `PracticePage.tsx` line 725:

```ts
{OPTIONS.map((opt) => {
  const text = q[`option${opt}` as keyof typeof q] as string;
```

- Since `opt` is `'A' | 'B' | 'C' | 'D'`, `` `option${opt}` `` becomes `'optionA' | 'optionB' | 'optionC' | 'optionD'`.
- TypeScript stops accidental random string lookups like `q[anything]`. Writing `as keyof typeof q` says *"I know this string is one of `q`'s real property names"*, and `as string` says *"treat the result as text."*

And `!` after a variable tells TypeScript *"I already checked — this is not `null` right here"*:

```ts
// main.tsx line 6: index.html always has <div id="root"></div>
createRoot(document.getElementById('root')!).render(...);

// BattleRoomPage.tsx line 365: inside `if (!room || room.status !== 'IN_PROGRESS' || !room.matchDeadline) return;`
const deadlineMs = new Date(room.matchDeadline).getTime();
```

---

## Part 2 — Project Setup, Build Tools & Theme Colors

### Installed Frontend Libraries ([package.json](../frontend/package.json#L1-L27))

| Package | Version | What It Does |
|---|---|---|
| `react` / `react-dom` | `^19.1.0` | Builds UI screens and updates the browser page |
| `react-router-dom` | `^7.6.0` | Switches between URLs (`/auth`, `/practice`, `/battle/...`) in the browser without full page reloads |
| `@stomp/stompjs` | `^7.1.1` | Connects to Spring Boot `/ws` WebSockets and sends/reads STOMP messages |
| `lucide-react` | `^0.511.0` | Clean icons (`Swords`, `BookOpen`, `Clock`, `Wifi`, `Crown` = `1st`, `Medal` = `2nd`, `Award` = `3rd`, etc.) |
| `tailwindcss` + `@tailwindcss/vite` | `^4.3.5` | CSS utility classes (`flex`, `rounded-xl`, `dark:...`) |
| `typescript` | `^5.8.3` | Checks code types before building |
| `vite` + `@vitejs/plugin-react` | `^6.3.5` / `^4.4.1` | Runs fast local dev server (`5173`) and builds production files |

### Local Vite Proxy ([vite.config.ts](../frontend/vite.config.ts#L1-L21))

```ts
export default defineConfig({
  plugins: [react(), tailwindcss()],
  server: {
    port: 5173,
    proxy: {
      '/api': { target: 'http://localhost:8080', changeOrigin: true },
      '/ws': { target: 'ws://localhost:8080', ws: true, changeOrigin: true },
    },
  },
})
```

When running `npm run dev`, React sends requests to `http://localhost:5173/api/...` and `ws://localhost:5173/ws`. Vite quietly forwards both to Java on port `8080` (`ws: true` forwards live WebSockets too!), avoiding browser cross-domain errors locally.

### HTML Startup & Preventing White Dark-Mode Flash ([index.html](../frontend/index.html#L1-L25))

1. Loads Google Fonts `Plus Jakarta Sans` (regular UI text) and `JetBrains Mono` (room codes, timers, scores).
2. Runs a small `<script>` inside `<head>` **right away while HTML loads (before React draws anything)**:
   ```js
   var saved = localStorage.getItem('qr_theme');
   var preferred = window.matchMedia('(prefers-color-scheme: dark)').matches ? 'dark' : 'light';
   document.documentElement.setAttribute('data-theme', saved === 'dark' || saved === 'light' ? saved : preferred);
   ```
   Because `data-theme="dark"` is set immediately before drawing starts, refreshing Chrome in dark mode never flashes white!
3. Loads `/src/main.tsx` inside `<div id="root"></div>`.

### Tailwind v4 Dark Theme Rule ([styles/index.css](../frontend/src/styles/index.css#L1-L26))

- `@custom-variant dark (&:where([data-theme=dark], [data-theme=dark] *));` — Tells Tailwind's `dark:` styles to watch `html[data-theme="dark"]` instead of only OS dark mode. That lets our Navbar sun/moon toggle override your computer's system setting anytime.
- `@theme` sets `--font-sans` and `--font-mono` (no `tailwind.config.js` needed in Tailwind v4!).
- `@layer base` sets base background/text (`#faf7fb` / `#18131d` light; `#0f0c14` / `#f5f2f8` dark).

### Reusable Style Dictionary ([components/ui.ts](../frontend/src/components/ui.ts#L1-L53))

Instead of pasting the same 15 Tailwind classes into all 6 pages, shared styles live in `export const ui = { ... }`:
- **Layout & Surface Cards:** `ui.page` (`max-w-[1220px]`), `ui.pageNarrow` (`max-w-[820px]`), `ui.card` (light `#ffffff` with `#e5dced` border; dark `#171320` with `#2e253e` border), `ui.rosterRow`, `ui.input` (violet/pink focus ring `#db2777` / `#ec4899`).
- **Buttons:** `ui.btnBase`, `ui.btnSm`, `ui.btnPrimary` (`#7c3aed` → `#db2777` → `#e11d48` purple-pink-rose gradient), `ui.btnSecondary`, `ui.btnDanger`, `ui.btnGhost`, `ui.btnIcon`.
- **Quiz Options, Keycaps & Badges:** `ui.optionIdle`, `ui.optionSelected`, `ui.keycapIdle`, `ui.keycapSelected`, `ui.accentGradient`, `ui.accentIcon`, `ui.accentText`, `ui.badgeNeutral`, `ui.badgeAccent`, `ui.badgeSuccess`, `ui.badgeWarn`, `ui.badgeDanger`, `ui.alertBase`.

---

## Part 3 — Page Routes, Login Memory (`AuthContext`) & Navigation Bar

### App Wrapper & Routes ([App.tsx](../frontend/src/App.tsx#L1-L130))

```text
<ThemeProvider>                     # Holds 'light' | 'dark', toggleTheme, setTheme
  <AuthProvider>                    # Restores logged-in user from /api/users/me; handles login/register/logout
    <BrowserRouter>
      <div className="flex min-h-screen flex-col">
        <Navbar />                  # Hidden on /auth; checks /api/auth/health every 30s
        <Routes>
          /auth              -> AuthPage (redirects to / if already signed in)
          /                  -> RequireAuth -> DashboardPage (Arena Hub)
          /practice          -> RequireAuth -> PracticePage (Hub & Quick Drills)
          /practice/:id      -> RequireAuth -> PracticePage (Active Drill / Review)
          /battle/:roomCode  -> RequireAuth -> BattleRoomPage (Lobby / Match / Podium)
          /socket-test       -> RequireAuth -> SocketTestPage (STOMP Ping Bench)
          /admin             -> RequireAuth(adminOnly) -> AdminPage (Question CRUD + CSV)
          *                  -> Redirects to /
        </Routes>
      </div>
    </BrowserRouter>
  </AuthProvider>
</ThemeProvider>
```

How `RequireAuth` works ([App.tsx#L14-L56](../frontend/src/App.tsx#L14-L56)):
1. While `loading === true` (initial `/api/users/me` token check in progress on F5 refresh), renders `SessionRestoreFallback` (`Lines 14–41`, `"Checking your saved session..."`) instead of flashing `/auth`, and after `2.5s` offers a `"Go to Sign In Instead"` button in case free cloud hosting is waking from sleep.
2. When `loading` finishes: `!user` redirects to `/auth`, and `adminOnly && user.role !== 'ADMIN'` sends players back to `/`.

### Theme Memory ([context/ThemeContext.tsx](../frontend/src/context/ThemeContext.tsx#L1-L39))
- Reads the starting `data-theme` set by `index.html`, and whenever `theme` changes, updates `<html data-theme="...">` and saves to `localStorage.setItem('qr_theme', theme)`.

### Login Memory & Logout Cleanup ([context/AuthContext.tsx](../frontend/src/context/AuthContext.tsx#L1-L120))
What happens when any page opens or signs out:
1. Calls `readValidStoredToken()` (`Lines 30–39`), decoding the JWT `exp` timestamp locally via `isTokenExpired` (`Lines 17–28`) — any malformed or already-expired local token is cleared instantaneously alongside `clearSeenQuestionIds()` without making a `/api/users/me` call.
2. Calls `onUnauthorized(logout)` on [services/api.ts](../frontend/src/services/api.ts#L47). Because `api.ts` is plain JS/TS outside React components, it cannot call `logout()` directly — registering the callback avoids circular imports and automatically signs out expired JWTs if any API returns `401`.
3. `logout()` clears browser-tracked `seenQuestionIds`, calls `authApi.logout()` (cleaning server Practice/finished Battle state when holding a non-expired token), and wipes `qr_jwt_token` + user state cleanly.
4. If an unexpired token was saved earlier, runs `authApi.me()`:
   - `200 OK` -> saves `user` + `token`.
   - Error (expired/invalid JWT) -> calls `logout()` to clear `localStorage`.
   - Uses a `let active = true` flag inside cleanup so unmounted components don't update React state.

### Top Bar & Pop-Up Notifications
- **[components/Navbar.tsx](../frontend/src/components/Navbar.tsx#L1-L130):**
  - Returns `null` when signed out (`!user`) so `/auth` renders its full split-screen layout without a top bar.
  - Polls `authApi.health()` immediately and every `30000ms` (`window.setInterval` with a `mounted` cleanup flag) to draw the `API Ready` / `Offline` status pill (`xl:inline-flex`).
  - Uses horizontal scrolling (`overflow-x-auto`) on nav links (`Arena`, `Practice`, `Socket Bench`, plus `Admin Bank` shown only when `user.role === 'ADMIN'` — backend `/api/admin/**` still enforces `ROLE_ADMIN` independently).
  - Includes the `Sun`/`Moon` theme toggle button, `{user.username}` + `{user.role}` chip, and `Sign out` (`logout(); navigate('/auth')`).
- **[components/ToastBanner.tsx](../frontend/src/components/ToastBanner.tsx#L1-L43):** Fixed bottom-right stack (`role="status"`, `aria-live="polite"`) displaying dismissible `info`, `success`, `warn`, and `error` banners (`BattleRoomPage` keeps the latest `4` and auto-removes each after `4000ms`).

---

## Part 4 — API Types, HTTP Fetch Helper & Live WebSocket Hook

### Shared Data Types ([types/api.ts](../frontend/src/types/api.ts#L1-L246))

| Group | Types & Interfaces | Security & Design Note |
|---|---|---|
| **Fixed Enums** | `UserRole`, `OptionChoice`, `Category` (9 subjects incl. `OOPS`), `Difficulty`, `PracticeMode` | Matches Java enums word-for-word (`Question.Category`, `Question.Difficulty`, etc.) |
| **Auth** | `UserResponse`, `AuthResponse`, `ApiErrorBody` | `errors?: Record<string, string>` carries per-input error messages from `GlobalExceptionHandler` |
| **Question Bank** | `CategorySummaryResponse`, `QuestionResponse`, `QuestionRequest`, `CsvImportResponse`, `RowIssue` | `QuestionResponse` (which includes `correctOption` & `explanation`) is used strictly in `/admin` |
| **Practice** | `PracticeQuestionView`, `PracticeSessionResponse`, `PracticeAnswerFeedbackResponse`, `CategoryStatsResponse` | `questions[]` provides spoiler-free prompts (`questionId` for browser seen-tracking); `score = 0`, `review = []`, and `correctOption`/`explanation`/`correct` stay `null` until `status === 'COMPLETED'` |
| **Battle** | `BattleLeaderboardEntry`, `BattleQuestionView`, `BattleQuestionReviewView`, `BattleRoomStateResponse`, `BattleRoomEvent`, `BattleSubmissionAck`, `BattleEventType` | `BattleQuestionView` items in `currentQuestion` & `questions[]` carry `questionId` and omit answers; `BattleQuestionReviewView` (`room.review[]`) unlocks right answers, explanations, and scores only once `status === 'COMPLETED'` |
| **Diagnostics** | `PingResponse` | `{ username, reply, timestamp }` for `/socket-test` |

### HTTP Fetch Helper ([services/api.ts](../frontend/src/services/api.ts#L1-L172))

What `apiFetch<T>()` handles automatically on every HTTP call:
1. **Server address (`Line 20`):** Reads `VITE_API_BASE_URL ?? ''` and trims trailing `/`. Blank in local Vite dev (`/api/...`, proxied to `8080` by `vite.config.ts`), or your public `https://...` backend URL when hosted on Vercel.
2. **JWT header (`Lines 55-57`):** Adds `Authorization: Bearer <token>` if signed in.
3. **CSV File Upload Safety (`Lines 58-60`):** Adds `Content-Type: application/json` ONLY when body is NOT `FormData`. When uploading a CSV via `questionApi.importCsv(file)`, leaving out `Content-Type` lets the browser set `multipart/form-data` + file boundary properly!
4. **Error handling & auto sign-out (`Lines 64-78`):** Reads JSON `ApiErrorBody`, triggers `unauthorizedListener()` on protected `401` responses (except `/api/auth/` so a typo during login stays on `/auth` showing the red error box), and throws `ApiError(status, message, fieldErrors)`.
5. **`204 No Content` check (`Lines 80-82`):** Skips `.json()` when backend replies `204` (`DELETE` question or `leaveRoom`).

### Live WebSocket Hook ([services/useBattleSocket.ts](../frontend/src/services/useBattleSocket.ts#L1-L190))

1. **`buildWsUrl()` URL picker (`Lines 16-31`):**
   - Uses `VITE_WS_URL` if provided.
   - Otherwise turns `VITE_API_BASE_URL` `https://` -> `wss://` or `http://` -> `ws://` + `/ws`.
   - Otherwise uses current browser origin (`wss://host/ws` or `ws://host/ws`).
2. **Connection, Clean Disconnect Guard & Auto-Retry (`Lines 51-147`):**
   - Only activates when `enabled && roomCode && token` (`WAITING` or `IN_PROGRESS` player).
   - Sends `Authorization: Bearer <token>` inside STOMP `CONNECT` headers (`JwtStompAuthInterceptor`).
   - Retries automatically every `2500ms` (`reconnectDelay`) with `10000ms` heartbeats, recovering cleanly inside the backend's `30s` grace window.
   - Uses an `isDisposed` cleanup guard and `1500ms` reconnect warning timer (with `navigator.onLine` / `'offline'` listener) so normal connection startup, clean teardown when a match finishes, or sub-second transport blips never falsely show `"Connection interrupted..."`.
   - Subscribes to `/topic/room/${roomCode}`, `/user/queue/battle`, and `/user/queue/errors`.
3. **Why `onEventRef`, `onAckRef`, `onWsErrorRef` exist (`Lines 44-49`):**
   - Whenever React updates state (scores, timer, alerts), parent callback functions get recreated. Putting `onEvent` inside `useEffect([..., onEvent])` would close and re-open the WebSocket every second! Keeping the newest callbacks inside `useRef` and leaving `useEffect` dependencies strictly `[roomCode, token, enabled]` keeps one steady WebSocket open the entire match.
4. **Actions returned (`Lines 150-190`):**
   - `sendReady(ready)` -> `/app/room/${roomCode}/ready`
   - `sendStart(excludeQuestionIds?)` -> `/app/room/${roomCode}/start` (`{ excludeQuestionIds }` when present)
   - `sendAnswer(questionNumber, selectedOption)` -> `/app/room/${roomCode}/answer` *(kept for legacy 2-step WebSocket callers; `BattleRoomPage` uses `battleApi.nextQuestion(code, selectedOption)` over `POST /next` so option clicks never auto-lock!)*

### Browser Seen-Question Tracker ([services/seenQuestions.ts](../frontend/src/services/seenQuestions.ts#L1-L111))

Stores per-user played `questionId` numbers cleanly in tab-scoped **`sessionStorage`** (`sessionStorage['qr_seen_questions_<userId>']`) grouped by `${category || 'MIXED'}:${difficulty || 'ALL'}` — adding **0 rows** on PostgreSQL and freeing browser resources automatically whenever the user closes the tab:
- **`getSeenQuestionIds(userId, category, difficulty)` (`Lines 54–62`):** Purges any legacy `localStorage` `qr_seen_questions_*` keys and returns previously played IDs sent as `excludeQuestionIds` when launching Practice or Battle.
- **`recordSeenQuestionIds(..., gameKey)` (`Lines 70–94`):** Records each newly started game once (idempotent via `recordedGames` so page refreshes and STOMP reconnects never trigger false resets). Whenever a bucket runs out of unseen questions and wraps randomly, resets that bucket cleanly to the latest drawn batch so repeats stay minimal afterward.
- **`clearSeenQuestionIds()` (`Lines 99–110`):** Clears keys from both `sessionStorage` and legacy `localStorage` automatically inside `AuthContext.logout()` (and whenever expired `24h` JWTs are cleared) so signing back in begins a fresh cycle.

### Shared `3 -> 2 -> 1` Match Launch Overlay ([components/MatchCountdownOverlay.tsx](../frontend/src/components/MatchCountdownOverlay.tsx#L1-L95))

Both `PracticePage` and `BattleRoomPage` render the same brief launch screen while question selection runs concurrently in the background:
1. **`useLaunchCountdown(stepMs = 550)` (`Lines 11–51`):** Exposes `countdown` (`3`, `2`, `1`, or `null`), `startCountdown(): Promise<boolean>`, and `cancelCountdown()`, clearing timers cleanly on cancel or unmount.
2. **`MatchCountdownOverlay` (`Lines 53–94`):** Displays a centered animated `3 -> 2 -> 1` step badge, subject/room pill (`accentLabel`), title, and subtitle so players see zero selection wait when starting a quiz.

### Shared Quiz Hotkeys & Background Save Queue ([services/useQuizControls.ts](../frontend/src/services/useQuizControls.ts#L1-L100))

Both `PracticePage` and `BattleRoomPage` share two small React hooks from `useQuizControls.ts`:
1. **`useQuizHotkeys` (`Lines 8–43`):** Listens to `window` `keydown` (`A–D` / `1–4` to toggle your local option freely, `Enter` to trigger **`Next Question`** / **`Finish`** when enabled) while skipping inputs/textareas and browser modifier combos (`Ctrl`/`Meta`/`Alt`).
2. **`useSerializedStepQueue` (`Lines 49–100`):** Chains per-question `POST /next` calls in a strict FIFO `Promise` queue (`queueRef`) guarded by a generation counter (`generationRef`) and `pendingCountRef`. Non-final **`Next Question`** clicks advance the UI at `0ms` while answer locking and DB persistence complete sequentially in the background; finishing awaits `awaitQueue()`, and any server error bumps `generationRef` before re-syncing cleanly.

---

## Part 5 — Every React Page Explained Top-to-Bottom

### 1. User Login, Admin Login & User Registration — [AuthPage.tsx](../frontend/src/pages/AuthPage.tsx#L1-L354)
- **Split-Screen Layout (`Lines 83–353`):** Left marketing hero (hidden below `lg` screens) summarizes the `9` CS domains, self-paced `30s–30m` battles, timed/untimed practice, and server-verified scoring; right panel renders the sign-in / registration card with a top-right theme toggle button (`Lines 165–173`).
- **Two Separate Portals (`portal: 'user' | 'admin'`, `Lines 32, 176–209`):** **User Login** sends `expectedRole: 'PLAYER'`; **Admin Login** sends `expectedRole: 'ADMIN'`. `UserService.login()` enforces that choice (`403 Forbidden` on wrong tab).
- **No Public Admin Registration (`Lines 334–349`):** Only `portal === 'user'` shows the `"Register"` switcher (`userAction: 'login' | 'register'`), while Admin login renders sign-in inputs only (`ADMIN` accounts come strictly from backend env config).
- **Live Password Checklist & Client Guard (`getPasswordChecks`, `Lines 9–25, 44, 51–58, 292–320`):** Checks all `5` regex conditions (`8–128` chars, uppercase & lowercase, digit, special symbol, no spaces) plus `avoidsUsername` (`trimmedUser.length < 3 || !password.toLowerCase().includes(trimmedUser)`), stopping weak registration submissions before hitting the network, toggling password masking via `showPassword` (`Eye`/`EyeOff`, `Lines 269–287`), and displaying backend `ApiError.fieldErrors` per field (`username`, `email`, `password`).

### 2. Arena Hub — [DashboardPage.tsx](../frontend/src/pages/DashboardPage.tsx#L1-L363)
- **Parallel Data Loading (`loadArena`, `Lines 56–71`):** Calls `Promise.all([questionApi.getCategories(), battleApi.listRooms()])` cleanly in one pass so subject counts and visible rooms appear together.
- **Join by Room Code (`handleJoinCode`, `Lines 73–87, 159–176`):** Forces uppercase (`toUpperCase()`), enforces `maxLength={6}`, calls `POST /api/battle/rooms/{code}/join`, and navigates straight into `/battle/${joined.roomCode}`.
- **Create Room Builder (`handleCreateBattle`, `Lines 48–54, 89–107, 178–268`):** Defaults `battleCategory = 'DSA'` (sending `null` when `"Mixed (All Subjects)"` `''` is picked), `battleDifficulty = ''` (`null` for Mixed), `QUESTION_COUNT_OPTIONS` (`5, 10, 15, 20, 25, 30, 40, 50`), `BATTLE_DURATION_OPTIONS` (`30s`, `1m`, `3m`, `5m`, `10m`, `30m`, defaulting `180s`), and `maxPlayers` (`2, 4, 6, 8`, defaulting `4`).
- **Open Lobbies & Rules Rail (`Lines 272–359`):** Shows all `WAITING` rooms plus any `IN_PROGRESS` room the caller already belongs to; renders `Rejoin` if `isMine` is true (`participants.some(p => p.username === user?.username)`) or `Join` otherwise, alongside summary cards for `+100` scoring, tie-breakers, and the `30s` reconnect grace window.

### 3. Solo Practice & Subject Stats — [PracticePage.tsx](../frontend/src/pages/PracticePage.tsx#L1-L773)
One page renders `5` states depending on `launchingLabel`, `loading`, URL `:sessionId`, and `session.status`:
1. **`3 -> 2 -> 1` Launch Screen (`Lines 74, 274–314`):** `handleStart` triggers `Promise.all([practiceApi.start(...), startCountdown()])`, showing `<MatchCountdownOverlay />` (`3 -> 2 -> 1`) while backend unseen-first selection executes concurrently (errors call `cancelCountdown()` cleanly).
2. **Practice Launcher & 9-Subject Mastery Hub (`Lines 338–542`, when `!sessionId`):**
   - Loads `questionApi.getCategories()` + `practiceApi.getStats()`, indexing player stats by category in `useMemo` (`statsMap`).
   - Left launcher configures `category` (`''` -> `null`), `difficulty`, `mode` (`TIMED` | `UNTIMED`), `questionCount` (`3` to `50`), and `durationSeconds` (`30s`..`30m`, disabled when `UNTIMED`). Clicking Start sends client `excludeQuestionIds` from `seenQuestions.ts` so already-played questions are skipped until exhausted.
   - Right grid renders all `9` CS subject cards with `E` / `M` / `H` badges, practiced count, gradient accuracy bar, and one-click **`Quick Drill (5Q)`** (`Math.min(5, cat.totalQuestions)`).
3. **Invalid Session Guard (`Lines 324–336`):** If `/practice/999` errors or returns nothing, renders an alert plus `Back to Practice Hub`.
4. **Active Session (`Lines 150–272, 675–772`, `status === 'IN_PROGRESS'`):**
   - **Continuous `250ms` Deadline Clock (`Lines 150–177`):** Computes `Math.max(0, Math.ceil((new Date(sessionDeadline).getTime() - Date.now()) / 1000))` every `250ms`, turns badge/bar red at `<= 10s`, awaits queued background saves, and triggers a `getSession` fetch (`350ms` timeout) at `<= 0` so timed-out sessions auto-finalize cleanly.
   - **Zero-Spoiler Instant `Next` & Background Save Flow (`Lines 179–272, 725–771`):** Selecting an option (`A–D` / `1–4` via `useQuizHotkeys`) toggles local `selected` state only (`0ms`, zero auto-lock, zero early reveal). Clicking **`Next Question`** (or `Enter`) locks that question locally and jumps immediately (`0ms`) onto `questionPool` (`session.questions[]`) while `useSerializedStepQueue` saves `POST /api/practice/{id}/next` (`{ selectedOption }`) sequentially in the background (**`Finish & View Review`** awaits queued saves cleanly before revealing final score and `review[]`; errors re-sync via `getSession`). Each loaded session records its `questionId`s idempotently into `seenQuestions.ts`.
5. **Completed Review (`Line 544`+, `status === 'COMPLETED'`):**
   - `getScoreBadgeClasses()` tones Final Score emerald (`>=75%`), purple (`>=40%`), amber (`>0`), or red (`0`).
   - Renders every question with **`Correct (+1)`**, **`Incorrect (+0)`**, or **`Unanswered (Time Expired)`**, color-coded `Correct` / `Your Pick` option rows, and full **`Explanation:`** callouts.

> Full request-by-request Practice trace in [06 — Real-Time Practice & Multiplayer Battle Deep Dive](06-REALTIME-PRACTICE-AND-BATTLE-DEEP-DIVE.md).

### 4. Live Battle Room — [BattleRoomPage.tsx](../frontend/src/pages/BattleRoomPage.tsx#L1-L1168)
- **Visual Identity & Rank Helpers (`Lines 45–155`):**
  - `getUserTheme(username)` hashes the player's username (`hash = (hash * 31 + charCode) >>> 0`) into `USER_THEMES` (`6` light/dark-safe color palettes) so every player gets a consistent colored dot, chip, and highlight border across podium, table, and roster.
  - `renderRankIcon(rank)` renders `Crown` (`1st`), `Medal` (`2nd`), and `Award` (`3rd`) **strictly on top-3 ranks** (never `host` or `4th+`); `formatOrdinal` handles `11th–13th` plus `1st`/`2nd`/`3rd`/`Nth`.
  - `getPodiumCardClasses(rank)` and `podiumEntries` (`Lines 139, 617, 893`) switch conditionally between a **2-column podium (`1st` & `2nd` only)** for 2-player rooms and a **3-card podium (`1st`–`3rd`)** + full table for `>= 3` players.
- **Synchronized `3 -> 2 -> 1` Match Launch (`Lines 166–187, 315–333, 413–430, 606–615`):** Both Host (`handleStartMatch` -> `beginLaunchSequence()`) and Guests (upon `MATCH_STARTED` -> `beginLaunchSequence()`) run `useLaunchCountdown()` (`3 -> 2 -> 1`) concurrently while `joinRoom` / `startMatch` load spoiler-free questions; `launchPending` disables `useQuizHotkeys` until launch finishes, and `MATCH_COMPLETED` / `ROOM_CANCELLED` / errors call `stopLaunchSequence()`.
- **State Sync, STOMP + REST Architecture & Event Isolation (`Lines 194–585`):**
  - Initial `loadRoom` (`Lines 267–285`) fetches `GET /api/battle/rooms/{code}`. `socketEnabled` stays active only while the viewer is a participant in `WAITING` or `IN_PROGRESS` (`Lines 288–291`).
  - Header STOMP pill (`Lines 650–668`) stays neutral (`Connecting...`) on initial connection, switches green (`STOMP Live`) when connected, and only shows amber (`Reconnecting (30s grace)`) + the yellow interrupted banner (`Lines 713–716`) on an actual sustained disconnect (`wsStatus === 'reconnecting'`).
  - `handleRoomEvent` (`Lines 292–336`) logs events (`eventsLog`, max 20), updates `leaderboard`, and merges `ev.room` **without overwriting** your `questions[]`, active `currentQuestion`, `viewerFinished`, `review`, or locally toggled unsent `selectedOption` (`hasPending()`) during broadcasts (`Lines 300–313` — because broadcasts come from `viewerUserId = null`). On `MATCH_STARTED`, triggers `beginLaunchSequence()` and calls `joinRoom` for Question #1 + spoiler-free `questions[]` (recording `questionId`s into `seenQuestions.ts`); on `MATCH_COMPLETED`, cancels launch countdown and calls `getRoom` for full unlocked scores and `review[]`.
  - Whenever `wsStatus === 'connected'` fires (`Lines 345–361`, incl. auto-reconnect), awaits queued background saves and calls `battleApi.joinRoom` via `syncFromState` (`Lines 202–265`) to catch up cleanly without wiping unsent picks.
  - Continuous `250ms` battle clock (`Lines 362–381`) counts down `room.matchDeadline` and waits `-800ms` before falling back to `getRoom` (after awaiting queued steps) if `MATCH_COMPLETED` broadcast was delayed.
  - `handleToggleReady` (`Lines 400–411`) and `handleStartMatch` (`Lines 413–431`) attempt STOMP first (`sendReady` / `sendStart(excludeQuestionIds)`) and automatically fall back to REST `/ready` / `/start` if WebSocket is offline/reconnecting. Clicking **Back to Hub** after match completion (`Line 706`) invokes `handleLeave` so finished rooms delete immediately once all viewers exit.
  - **Local Toggling + Instant Background `Next` (`handleOptionSelect`, `Lines 464–481`; `handleNextClick`, `Lines 483–559`; `useQuizHotkeys`, `Lines 563–578`):** Selecting `A–D` / `1–4` sets local `selectedOption` immediately (`0ms`, zero auto-lock, zero STOMP emit) so players can toggle options freely. Clicking **`Next Question`** (or `Enter`) locks that question locally and steps immediately (`0ms`) onto `activePool[displayIndex + 1]` while `useSerializedStepQueue` calls `battleApi.nextQuestion(normalizedCode, choiceToSend)` (`POST /next` `{ selectedOption }`) sequentially in the background (**`Finish Battle`** awaits queued saves before loading standings + `review[]`).
  - Also includes `copyCode` (`navigator.clipboard`, `Lines 580–583`).

### 5. Admin Question Bank — [AdminPage.tsx](../frontend/src/pages/AdminPage.tsx#L1-L496)
- **Server + Client Hybrid Filtering (`Lines 69–98, 267–307`):** Changing `filterCategory` or `filterDifficulty` re-queries `/api/admin/questions`; typing in the search bar filters `questions` instantaneously in memory via `useMemo` across `questionText`, `explanation`, and `categoryDisplayName`.
- **Single Modal for Create & Edit (`Lines 59–63, 100–145, 377–493`):** `editingId === null` calls `POST /api/admin/questions` (`Create`), whereas a numeric ID pre-fills `form` and calls `PUT /api/admin/questions/{id}` (`Edit`), displaying per-field server errors (`fieldErrors.questionText`) cleanly.
- **Snapshot-Safe Hard Delete (`Lines 147–157`):** Confirms via `window.confirm(...)` reminding admins that old practice/battle snapshots remain intact, then calls `DELETE` and filters the row out locally.
- **CSV Template Download & Upload (`Lines 159–265`):** `downloadTemplate()` (`Lines 176–195`) builds `quiz-royale-template.csv` client-side with `9` valid rows covering every exact backend `Category` enum (`DSA`, `JAVA`, `PYTHON`, `CPP`, `OOPS`, `DBMS`, `OPERATING_SYSTEMS`, `COMPUTER_NETWORKS`, `SYSTEM_DESIGN`) across `EASY`/`MEDIUM`/`HARD`; the **Bulk CSV Import** card also lists the required header columns, `Category` enum values, `Difficulty` values, and `correctOption` choices directly in the UI before calling `questionApi.importCsv`.

### 6. Socket Diagnostics Bench — [SocketTestPage.tsx](../frontend/src/pages/SocketTestPage.tsx#L1-L146)
- Creates its own lightweight `@stomp/stompjs` `Client` pointed at `buildWsUrl()` with JWT `CONNECT`, subscribes to `/topic/pong` and `/user/queue/reply`, disables buttons until `connected === true`, displays STOMP broker errors if rejected, and logs timestamped frame replies live (`Date.now() + Math.random()` unique keys).

### Helpful Small UI Details Across the Pages
- **Preventing duplicate React keys (`Date.now() + Math.random()`):** In [BattleRoomPage.tsx](../frontend/src/pages/BattleRoomPage.tsx#L195,L294) and [SocketTestPage.tsx](../frontend/src/pages/SocketTestPage.tsx#L35,L42), events can arrive in the same millisecond, so adding `Math.random()` prevents duplicate React `key` warnings.
- **Two-way answer highlight in Battles ([BattleRoomPage.tsx#L817](../frontend/src/pages/BattleRoomPage.tsx#L817)):** Checks `(displayedQuestion.selectedOption ?? selectedOption) === opt` — lets players freely toggle local `selectedOption` without auto-locking until **`Next Question`**, AND still restores already-locked server choices after a page refresh or reconnect.
- **Automatic REST fallback ([BattleRoomPage.tsx#L400-L431](../frontend/src/pages/BattleRoomPage.tsx#L400-L431)):** Clicking Ready or Start tries STOMP first, and automatically falls back to REST `/ready` / `/start` if WebSocket happens to be reconnecting.
- **No jumping countdown numbers (`tabular-nums`):** Countdown clocks (`03:00` / `19s`) and ms timings use CSS `tabular-nums` so every digit keeps equal width and stops timers from shaking sideways.
- **Clean `/practice/:sessionId` routing ([PracticePage.tsx#L324-L336](../frontend/src/pages/PracticePage.tsx#L324-L336)):** `useParams` reads `:sessionId`, turns it into `Number(sessionId)` to load `/api/practice/{id}`, and shows a clean error card if an unknown session ID is typed in the address bar.

---

## Part 6 — Production Hosting Config (`Vercel`)

### Vercel Static Hosting ([vercel.json](../frontend/vercel.json#L1-L8), [.env.example](../frontend/.env.example))
- **No Frontend Docker or Nginx needed:** Vite compiles React into static `HTML`/`CSS`/`JS` files inside `dist/`, which are downloaded and executed directly inside the user's Chrome browser. Vercel serves `dist/` globally with automatic HTTPS.
- `vercel.json` rewrites all non-file URLs (`/(.*)`) to `/index.html` so refreshing nested routes like `/practice/5` or `/battle/ABC123` loads React cleanly instead of `404`.
- Set `VITE_API_BASE_URL=https://<your-backend-domain>` (no trailing `/`) in Vercel's Environment Variables **before** deploying (`npm run build` bakes it into JS at build time; leave `VITE_WS_URL` blank so `buildWsUrl()` turns `https://` into `wss://.../ws`). Chrome calls the backend directly over HTTPS/WSS, and the backend allows it via `CORS_ALLOWED_ORIGINS=https://<your-app>.vercel.app`.

---

## Common Questions & Answers

- **Why is `correctOption` missing from Practice and Battle questions before finishing?**
  Anything sent to Chrome is visible in DevTools Network tab. Keeping the answer and explanations hidden on the server until the session or match finishes (`COMPLETED`) keeps both Practice and Battle modes spoiler-free.
- **Why do countdowns compute `new Date(deadline).getTime() - Date.now()` instead of subtracting `1` every second?**
  Browsers slow down `setInterval` timers when tabs move to the background. Comparing against the server's UTC deadline snaps right back to the true remaining time the instant you return.
- **Why does `useBattleSocket` keep callbacks in `useRef`?**
  So incoming events updating React state don't force `useEffect` to close and recreate the live WebSocket mid-game.
- **Why must `VITE_API_BASE_URL` be set BEFORE `npm run build` / Vercel deploys?**
  Vite writes `import.meta.env.VITE_*` directly into static JS files during build time — changing it on Vercel later requires a Redeploy.
