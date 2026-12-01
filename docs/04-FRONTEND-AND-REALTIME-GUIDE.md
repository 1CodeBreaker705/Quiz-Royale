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

Look at `apiFetch` in [services/api.ts](../frontend/src/services/api.ts#L51):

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
  onAck: (ack: BattleSubmissionAck) => void;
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
- `ReactNode` (`App.tsx#L14`, `AuthContext.tsx#L16`, `ThemeContext.tsx#L13`) — Anything React can draw inside `{children}` (HTML tags, text, lists, `null`).
- `FormEvent` (`AuthPage.tsx#L26`, `DashboardPage.tsx#L59`, `AdminPage.tsx#L124`) — Event given to `<form onSubmit={...}>` so `e.preventDefault()` is typed safely.
- `KeyboardEvent` (`PracticePage.tsx#L161`) — Browser key press event (`e.key`).
- `IMessage` (`@stomp/stompjs`) — Incoming STOMP message (`frame.body` holds the JSON text).

#### 10. Dynamic Property Lookups (`keyof`), `as`, and `!`

Look at `PracticePage.tsx` line 607:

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

// BattleRoomPage.tsx line 289: inside `if (!room || room.status !== 'IN_PROGRESS' || !room.matchDeadline) return;`
const diff = new Date(room.matchDeadline!).getTime() - Date.now();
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
- **Layout:** `ui.page` (`max-w-[1220px]`), `ui.pageNarrow` (`max-w-[820px]`), `ui.card`, `ui.rosterRow`.
- **Buttons:** `ui.btnBase`, `ui.btnSm`, `ui.btnPrimary` (purple-to-pink-to-red gradient), `ui.btnSecondary`, `ui.btnDanger`, `ui.btnGhost`, `ui.btnIcon`.
- **Quiz Buttons & Badges:** `ui.optionIdle`, `ui.optionSelected`, `ui.keycapIdle`, `ui.keycapSelected`, `ui.badgeNeutral`, `ui.badgeAccent`, `ui.badgeSuccess`, `ui.badgeWarn`, `ui.badgeDanger`, `ui.alertBase`.

---

## Part 3 — Page Routes, Login Memory (`AuthContext`) & Navigation Bar

### App Wrapper & Routes ([App.tsx](../frontend/src/App.tsx#L1-L105))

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

How `RequireAuth` works ([App.tsx#L14-L31](../frontend/src/App.tsx#L14-L31)):
1. While `loading === true` (initial `/api/users/me` token check in progress on F5 refresh), shows `"Restoring session..."` instead of briefly flashing `/auth`.
2. When `loading` finishes: `!user` redirects to `/auth`, and `adminOnly && user.role !== 'ADMIN'` sends players back to `/`.

### Theme Memory ([context/ThemeContext.tsx](../frontend/src/context/ThemeContext.tsx#L1-L39))
- Reads the starting `data-theme` set by `index.html`, and whenever `theme` changes, updates `<html data-theme="...">` and saves to `localStorage.setItem('qr_theme', theme)`.

### Login Memory ([context/AuthContext.tsx](../frontend/src/context/AuthContext.tsx#L1-L88))
What happens when any page opens:
1. Checks `getStoredToken()` (`localStorage['qr_jwt_token']`). Sets `loading` to `true` only if a token exists.
2. Calls `onUnauthorized(logout)` on [services/api.ts](../frontend/src/services/api.ts#L47). Because `api.ts` is plain JS/TS outside React components, it cannot call `logout()` directly — registering the callback avoids circular imports and automatically signs out expired JWTs if any API returns `401`.
3. If a token was saved earlier, runs `authApi.me()`:
   - `200 OK` -> saves `user` + `token`.
   - Error (expired/invalid JWT) -> calls `logout()` to clear `localStorage`.
   - Uses a `let active = true` flag inside cleanup so unmounted components don't update React state.

### Top Bar & Pop-Up Notifications
- **[components/Navbar.tsx](../frontend/src/components/Navbar.tsx#L1-L130):** Returns `null` when signed out, checks `authApi.health()` every `30000ms` to draw the green `API Ready` / red `Offline` pill, shows `Admin Bank` only if `user.role === 'ADMIN'` *(the backend still checks `ROLE_ADMIN` on `/api/admin/**` separately!)*, and provides theme toggle + sign out.
- **[components/ToastBanner.tsx](../frontend/src/components/ToastBanner.tsx#L1-L43):** Draws auto-closing (`4000ms`) bottom-right pop-up banners for Battle pick confirmations (`Locked in B for Question 1`), disconnect alerts, reconnect notices, and warnings.

---

## Part 4 — API Types, HTTP Fetch Helper & Live WebSocket Hook

### Shared Data Types ([types/api.ts](../frontend/src/types/api.ts#L1-L242))

| Group | Types & Interfaces | Security & Design Note |
|---|---|---|
| **Fixed Enums** | `UserRole`, `OptionChoice`, `Category` (9 subjects incl. `OOPS`), `Difficulty`, `PracticeMode` | Matches Java enums word-for-word (`Question.Category`, `Question.Difficulty`, etc.) |
| **Auth** | `UserResponse`, `AuthResponse`, `ApiErrorBody` | `errors?: Record<string, string>` carries per-input error messages from `GlobalExceptionHandler` |
| **Question Bank** | `CategorySummaryResponse`, `QuestionResponse`, `QuestionRequest`, `CsvImportResponse`, `RowIssue` | `QuestionResponse` (which includes `correctOption` & `explanation`) is used strictly in `/admin` |
| **Practice** | `PracticeQuestionView`, `PracticeSessionResponse`, `PracticeAnswerFeedbackResponse`, `CategoryStatsResponse` | `score = 0`, `review = []`, and `correctOption`/`explanation`/`correct` stay hidden (`null`) until `status === 'COMPLETED'` |
| **Battle** | `BattleLeaderboardEntry`, `BattleQuestionView`, `BattleQuestionReviewView`, `BattleRoomStateResponse`, `BattleRoomEvent`, `BattleSubmissionAck`, `BattleEventType` | `BattleQuestionView` omits answers; `BattleQuestionReviewView` (`room.review[]`) unlocks right answers, explanations, and scores only once `status === 'COMPLETED'` |
| **Diagnostics** | `PingResponse` | `{ username, reply, timestamp }` for `/socket-test` |

### HTTP Fetch Helper ([services/api.ts](../frontend/src/services/api.ts#L1-L164))

What `apiFetch<T>()` handles automatically on every HTTP call:
1. **Server address (`Line 20`):** Reads `VITE_API_BASE_URL ?? ''` and trims trailing `/`. Blank in local Vite dev (`/api/...`, proxied to `8080` by `vite.config.ts`), or your public `https://...` backend URL when hosted on Vercel.
2. **JWT header (`Lines 55-57`):** Adds `Authorization: Bearer <token>` if signed in.
3. **CSV File Upload Safety (`Lines 58-60`):** Adds `Content-Type: application/json` ONLY when body is NOT `FormData`. When uploading a CSV via `questionApi.importCsv(file)`, leaving out `Content-Type` lets the browser set `multipart/form-data` + file boundary properly!
4. **Error handling & auto sign-out (`Lines 64-78`):** Reads JSON `ApiErrorBody`, triggers `unauthorizedListener()` on protected `401` responses (except `/api/auth/` so a typo during login stays on `/auth` showing the red error box), and throws `ApiError(status, message, fieldErrors)`.
5. **`204 No Content` check (`Lines 80-82`):** Skips `.json()` when backend replies `204` (`DELETE` question or `leaveRoom`).

### Live WebSocket Hook ([services/useBattleSocket.ts](../frontend/src/services/useBattleSocket.ts#L1-L151))

1. **`buildWsUrl()` URL picker (`Lines 16-31`):**
   - Uses `VITE_WS_URL` if provided.
   - Otherwise turns `VITE_API_BASE_URL` `https://` -> `wss://` or `http://` -> `ws://` + `/ws`.
   - Otherwise uses current browser origin (`wss://host/ws` or `ws://host/ws`).
2. **Connection & Auto-Retry (`Lines 51-105`):**
   - Only activates when `enabled && roomCode && token` (`WAITING` or `IN_PROGRESS` player).
   - Sends `Authorization: Bearer <token>` inside STOMP `CONNECT` headers (`JwtStompAuthInterceptor`).
   - Retries automatically every `2500ms` (`reconnectDelay`) with `10000ms` heartbeats, recovering cleanly inside the backend's `30s` grace window.
   - Subscribes to `/topic/room/${roomCode}`, `/user/queue/battle`, and `/user/queue/errors`.
3. **Why `onEventRef`, `onAckRef`, `onWsErrorRef` exist (`Lines 44-49`):**
   - Whenever React updates state (scores, timer, alerts), parent callback functions get recreated. Putting `onEvent` inside `useEffect([..., onEvent])` would close and re-open the WebSocket every second! Keeping the newest callbacks inside `useRef` and leaving `useEffect` dependencies strictly `[roomCode, token, enabled]` keeps one steady WebSocket open the entire match.
4. **Actions returned (`Lines 107-149`):**
   - `sendReady(ready)` -> `/app/room/${roomCode}/ready`
   - `sendStart()` -> `/app/room/${roomCode}/start`
   - `sendAnswer(questionNumber, selectedOption)` -> `/app/room/${roomCode}/answer`
   - `simulateDrop()` -> runs `client.forceDisconnect()` so you can test the yellow reconnect banner and automatic 30s recovery right in the UI!

---

## Part 5 — Every React Page Explained Top-to-Bottom

### 1. User Login, Admin Login & User Registration — [AuthPage.tsx](../frontend/src/pages/AuthPage.tsx#L1-L354)
- Shows Quiz Royale overview (`Practice and battle across DSA, Java, Python, C++, OOPS, DBMS, Operating Systems, Computer Networks, and System Design`, continuous battle timers `30s–30m`, right/wrong & explanations unlocked at session end).
- Displays **2 primary tabs (`Lines 178-210`):** **User Login** (`expectedRole: 'PLAYER'`) and **Admin Login** (`expectedRole: 'ADMIN'`). Spring Boot enforces `expectedRole` in `UserService.login()`, returning `403 Forbidden` if a `PLAYER` uses the Admin tab or an `ADMIN` uses the User tab.
- **No Admin registration & no hardcoded shortcut:** **Admin Login** shows login fields only (`ADMIN` accounts come strictly from backend `ADMIN_*` env vars), while only the **User Login** tab provides the `"Register"` toggle (`Lines 333-348`) for creating `PLAYER` accounts.
- **Live password strength rules & visibility toggle (`Lines 9-25, 268-319`):** During registration, displays a live checklist (`8–128` chars, upper + lower, digit, special char, no spaces, and cannot contain your username), plus an `Eye`/`EyeOff` show-password toggle and per-field backend error rendering (`fieldErrors.username`, `fieldErrors.email`, `fieldErrors.password`).

### 2. Arena Hub — [DashboardPage.tsx](../frontend/src/pages/DashboardPage.tsx#L1-L363)
- Loads `questionApi.getCategories()` and `battleApi.listRooms()` together using `Promise.all`.
- Lets users **Join by 6-char code** (`POST /api/battle/rooms/{code}/join`) or **Create a Room** (`category` defaulting to `'DSA'` or empty string sent as `null` for Mixed, `difficulty`, `questionCount` up to `50` [`5..50`], `durationSeconds` presets **`30s`, `1m`, `3m`, `5m`, `10m`, `30m`**, and `maxPlayers` `2..8`).
- Lists open/active lobbies with `Rejoin` if you are already inside that room (`isMine`), or `Join` otherwise.

### 3. Solo Practice & Subject Stats — [PracticePage.tsx](../frontend/src/pages/PracticePage.tsx#L1-L652)
Shows one of 4 views depending on `loading`, URL `:sessionId`, and `session.status`:
1. **Practice Hub & 9-Subject Bank:** Custom launcher (`3` to `50` questions; whole-session `Time Limit` presets `30s`, `1m`, `3m`, `5m`, `10m`, `30m` for `TIMED` or no limit for `UNTIMED`) + 9 subject cards showing Easy/Medium/Hard pill counts, accuracy bars (`statsMap.get(cat.category)`), and one-click **`Quick Drill (5Q)`** buttons.
2. **Invalid URL Guard:** If `/practice/999` fails to load, shows the error box + `Back to Practice Hub` link rather than hiding the mistake.
3. **Active Question (Battle-Matched Flow):**
   - Polls `new Date(session.sessionDeadline).getTime() - Date.now()` every `250ms` (`mm:ss`) so one continuous timer runs across the whole `TIMED` session; hitting `00:00` calls `practiceApi.getSession` automatically to finalize and open the review!
   - Binds `A–D` / `1–4` keys to select/highlight an option (with zero mid-quiz score or right/wrong feedback) and `Enter` / **`Next Question`** (or **`Finish & View Review`**) to submit `{ selectedOption }` and move forward in **1 click** via `POST /api/practice/{id}/next`.
4. **Completed Review:** Displays accuracy-colored Final Score (`getScoreBadgeClasses`), Accuracy %, and Battle-style review cards highlighting all `A–D` options (`Correct` green, `Your Pick` red), status (`Correct (+1)`, `Incorrect (+0)`, `Unanswered (Time Expired)`), plus full **`Explanation:`** callouts.

> Full request-by-request Practice trace in [06 — Real-Time Practice & Multiplayer Battle Deep Dive](06-REALTIME-PRACTICE-AND-BATTLE-DEEP-DIVE.md).

### 4. Live Battle Room — [BattleRoomPage.tsx](../frontend/src/pages/BattleRoomPage.tsx#L1-L961)
- **Initial Load (`Lines 174-196`):** Loads full room state from `battleApi.getRoom(normalizedCode)`. Enables the STOMP socket (`socketEnabled`, `Line 204`) only while you are a participant in a `WAITING` or `IN_PROGRESS` room.
- **Auto-Sync & Continuous Whole-Battle Timer (`Lines 282-303`):** Every time `wsStatus === 'connected'` triggers, calls `battleApi.joinRoom(normalizedCode).then(syncFromState)` so missed events or locked picks restore cleanly. While `IN_PROGRESS`, `remainingSec` counts down continuously against `room.matchDeadline` every `250ms` (`mm:ss`) and triggers `battleApi.getRoom` once `0` is reached so every unfinished player's screen finalizes cleanly.
- **Handling Live Messages & Self-Paced `Next` (`Lines 208-242`, `372-395`):**
  - `MATCH_STARTED` / `PROGRESS_UPDATED` sync room participants without leaking hidden scores (`score: 0` live) and let each player read their current question independently.
  - `ack` (`/user/queue/battle`) locks your option pick (`Locked in B for Question 1`) with zero correctness spoilers; you move to the next question ONLY when you click **`Next Question`** / **`Finish Battle`** (`handleNextClick` -> `POST /api/battle/rooms/{code}/next`), or you wait cleanly on a `"Finished — Waiting for Opponents"` card while the battle clock continues.
  - `MATCH_COMPLETED` loads unlocked final points (`+100`/correct), standings, and `room.review[]` (`questionNumber`, `correct`, `selectedOption`, `correctOption`, `explanation`).
- **Per-User Colors, Conditional Podium & Top-3 Icons (`Lines 43-125`, `686-935`):**
  - Each player gets a unique deterministic color palette (`USER_THEMES`) plus distinct visual styling for `"You"` and accuracy color tiers on completed cards/scores.
  - If there are **`2` users**, the podium shows **`1st` and `2nd` only** (2 columns); if **`> 2` users**, it shows **`1st`, `2nd`, `3rd`** podium cards + full **`1st`, `2nd`, `3rd`, `4th`, ...** table rows.
  - Rank icons (`Crown` = `1st`, `Medal` = `2nd`, `Award` = `3rd`) render **only on ranks `1`, `2`, and `3`** (never on `host` and never on `4th+`).

### 5. Admin Question Bank — [AdminPage.tsx](../frontend/src/pages/AdminPage.tsx#L1-L480)
- Supports all `9` categories (`DSA`, `JAVA`, `PYTHON`, `CPP`, `OOPS`, `DBMS`, `OPERATING_SYSTEMS`, `COMPUTER_NETWORKS`, `SYSTEM_DESIGN`).
- Combines server-side filters (`category`, `difficulty` sent to `/api/admin/questions`) with instant client-side text search (`Lines 89-98`).
- Create/Edit modal (`Lines 361-477`) saves `QuestionRequest` payloads (`POST` / `PUT`) and renders backend `fieldErrors`; Delete removes DB rows cleanly without breaking old quiz snapshots.
- Bulk CSV panel (`Lines 208-256`) downloads a Sample CSV template (`Blob`) and uploads `.csv` files using `FormData`, showing exact counts (`totalRows`, `importedCount`, `duplicateCount`, `invalidCount`) and per-row errors.

### 6. Socket Diagnostics Bench — [SocketTestPage.tsx](../frontend/src/pages/SocketTestPage.tsx#L1-L146)
- Simple live test tool confirming `/ws` connection, JWT `CONNECT`, public `/app/ping -> /topic/pong`, and private `/app/ping/private -> /user/queue/reply`.

### Helpful Small UI Details Across the Pages
- **Preventing duplicate React keys (`Date.now() + Math.random()`):** In [BattleRoomPage.tsx](../frontend/src/pages/BattleRoomPage.tsx#L209) and [SocketTestPage.tsx](../frontend/src/pages/SocketTestPage.tsx#L35), events can arrive in the same millisecond, so adding `Math.random()` prevents duplicate React `key` warnings.
- **Two-way answer highlight in Battles ([BattleRoomPage.tsx#L619](../frontend/src/pages/BattleRoomPage.tsx#L619)):** Checks `(currentQuestion.selectedOption ?? selectedOption) === opt` — shows your locked choice immediately on click while waiting for server confirmation (`ack`), AND still restores your saved pick from the database after a refresh/reconnect.
- **Automatic REST fallback ([BattleRoomPage.tsx#L325-L345](../frontend/src/pages/BattleRoomPage.tsx#L325-L345)):** Clicking Ready or Start tries STOMP first, and automatically falls back to REST `/ready` / `/start` if WebSocket happens to be reconnecting.
- **No jumping countdown numbers (`tabular-nums`):** Countdown clocks (`03:00` / `19s`) and ms timings use CSS `tabular-nums` so every digit keeps equal width and stops timers from shaking sideways.
- **Clean `/practice/:sessionId` routing ([PracticePage.tsx#L207-L219](../frontend/src/pages/PracticePage.tsx#L207-L219)):** `useParams` reads `:sessionId`, turns it into `Number(sessionId)` to load `/api/practice/{id}`, and shows a clean error card if an unknown session ID is typed in the address bar.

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
