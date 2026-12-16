# 04 — Frontend, React 19, TypeScript & Realtime STOMP Guide (Line-by-Line)

> **Who this guide is for:** Developers reading the React 19, TypeScript, Vite 6, Tailwind CSS v4, and STOMP WebSocket client layer of **Quiz Royale** for the first time. Every config file, React hook, type contract, context provider, service module, and page component is explained from zero prior assumptions using real code snippets from `frontend/`, exact line links, Mermaid diagrams, and **Why Used vs. Why Not Alternatives** tables — with zero analogies anywhere.
>
> **Previous:** [API & WebSocket Reference](./03-API-AND-WEBSOCKET-REFERENCE.md) · **Next:** [Testing, Docker & Deployment Guide](./05-DEPLOYMENT-GUIDE.md)

---

## Table of Contents

1. [Frontend Stack From Zero: React 19, TypeScript, Vite 6 & Tailwind v4](#1-frontend-stack-from-zero-react-19-typescript-vite-6--tailwind-v4)
2. [Why This Stack & Why Not Alternatives](#2-why-this-stack--why-not-alternatives)
3. [React Hooks & 10 TypeScript Patterns Used in Quiz Royale](#3-react-hooks--10-typescript-patterns-used-in-quiz-royale)
4. [Complete Frontend File Inventory & Build Configs](#4-complete-frontend-file-inventory--build-configs)
5. [Application Boot, Zero-Flash Dark Theme & Route Guards (`main.tsx` + `App.tsx`)](#5-application-boot-zero-flash-dark-theme--route-guards-maintsx--apptsx)
6. [Context Providers & Shared UI Components (`ThemeContext`, `AuthContext`, `Navbar`, `ToastBanner`, `MatchCountdownOverlay`, `ui.ts`)](#6-context-providers--shared-ui-components-themecontext-authcontext-navbar-toastbanner-matchcountdownoverlay-uits)
7. [API Client, `sessionStorage` Seen-Bank Tracker & Custom Hooks (`api.ts`, `seenQuestions.ts`, `useBattleSocket.ts`, `useQuizControls.ts`)](#7-api-client-sessionstorage-seen-bank-tracker--custom-hooks-apits-seenquestionsts-usebattlesocketts-usequizcontrolsts)
8. [Every Page Component Line-by-Line](#8-every-page-component-line-by-line)

---

## 1. Frontend Stack From Zero: React 19, TypeScript, Vite 6 & Tailwind v4

The frontend in `frontend/` is a Single Page Application (SPA). Instead of requesting a full HTML page from the server on every navigation, the browser downloads `index.html` and one compiled JavaScript bundle built by Vite, renders routes in memory via React Router, and communicates with Spring Boot exclusively via JSON over HTTP (`fetch`) and STOMP frames over WebSocket (`@stomp/stompjs`).

| Technology | Exact Version (`package.json`) | Exact Role in Quiz Royale |
| --- | --- | --- |
| **React & React DOM** | `19.1.0` | Component tree where UI derives deterministically from state and props (`useState`, `useEffect`, `useRef`, `useMemo`, `useCallback`, `Context`). |
| **React Router DOM** | `7.6.0` | Client-side routing (`/auth`, `/`, `/practice`, `/practice/:sessionId`, `/battle/:roomCode`, `/socket-test`, `/admin`) via `BrowserRouter` without full page reloads. |
| **TypeScript** | `5.8.3` | Compile-time static type checker (`tsc -b`) verifying every backend JSON property, null check, and enum literal before Vite builds JavaScript. |
| **Vite** | `6.3.5` | Local dev server (`:5173`) with `/api` and `/ws` proxying + Rollup production bundler outputting hashed static assets into `dist/`. |
| **Tailwind CSS v4** | `4.3.5` (`@tailwindcss/vite`) | Zero-runtime utility CSS compiler configured cleanly inside `index.css` via `@custom-variant dark` and `@theme`. |
| **`@stomp/stompjs`** | `7.1.1` | Native WebSocket STOMP 1.2 client (`Client`) handling `CONNECT`, `SUBSCRIBE`, `SEND`, `10000ms` bidirectional heartbeats, and `2500ms` reconnect retries. |
| **`lucide-react`** | `0.511.0` | Tree-shakeable SVG icons (`Trophy`, `Crown`, `Wifi`, `Clock`, `Moon`, `Sun`, etc.) bundled directly into JS. |

---

## 2. Why This Stack & Why Not Alternatives

| Choice Used | Alternative Rejected | Technical Reason for Choice |
| --- | --- | --- |
| **React 19 + Vite SPA** | **Next.js (SSR) or Thymeleaf** | Quiz screens are authenticated, timer-driven applications backed by persistent STOMP WebSockets (`useBattleSocket`). Public search-engine HTML pre-rendering adds zero value behind login screens, and a static Vite `dist/` folder deploys free on Vercel Edge CDN without managing an extra SSR Node server. |
| **TypeScript (`strict: true`, `noUnusedLocals: true`)** | **Plain JavaScript (`.jsx`)** | Battle and practice DTOs contain ~20 nested fields (`BattleRoomStateResponse`, `PracticeSessionResponse`, `BattleRoomEvent`). TypeScript catches misspelled property names (for instance `totalResponseTimeMs` vs `totalTime`) and nullable fields (`sessionDeadline: string | null`) at build time. |
| **`AuthContext` + page-local state** | **Redux Toolkit / Zustand** | Only authentication (`user`/`token` in `AuthContext`) and color mode (`theme` in `ThemeContext`) span unrelated routes. Match timers, active prompts, and room feeds belong strictly to `/practice/:sessionId` or `/battle/:roomCode` and unmount cleanly on navigation. |
| **Tailwind CSS v4 + `ui.ts` presets** | **Material UI / Bootstrap / CSS modules per page** | Compiles only utility classes actually referenced across TSX files, pairs `[data-theme="dark"]` cleanly with `index.html`'s zero-flash boot script, and centralizes uniform button/badge/tile presets in [`ui.ts`](../frontend/src/components/ui.ts#L1-L53). |
| **Native `@stomp/stompjs` WebSocket** | **Socket.IO or SockJS** | Avoids SockJS HTTP long-polling fallback handshakes and sticky-session proxy headaches across separate origins. Modern browsers natively speak RFC 6455 WebSocket (`ws://` / `wss://`), while STOMP supplies pub/sub destinations (`/topic`, `/user/queue`), `CONNECT` headers, and heartbeats. |
| **`Bearer` JWT in `qr_jwt_token` + `sessionStorage` seen IDs** | **Cross-site `httpOnly` cookies + DB seen tables** | Frontend (`*.vercel.app`) and backend (`*.onrender.com`) run on distinct root domains where cross-site cookies face browser tracking blocks. Explicit `Authorization: Bearer` headers work identically in `fetch` and STOMP `CONNECT`. Keeping recent question IDs in tab-scoped `sessionStorage` frees them automatically when closing a tab with zero DB storage overhead. |

---

## 3. React Hooks & 10 TypeScript Patterns Used in Quiz Royale

### Six React Primitives Used Everywhere in `frontend/src/`

If you are coming from backend Java without React experience:

1. **`useState(initialValue)`:** Stores UI state local to a component (`const [selectedOption, setSelectedOption] = useState<OptionChoice | null>(null)`). Calling `setSelectedOption('B')` triggers React to re-run that component function and patch changed DOM nodes. Note the lazy initializer pattern in [`AuthContext.tsx` Line 43](../frontend/src/context/AuthContext.tsx#L43): `useState(() => readValidStoredToken())` runs only once on initial mount instead of re-reading `localStorage` on every render.
2. **`useEffect(fn, deps)` + Cleanup Return:** Runs side effects after render (API fetches, `setInterval` timers, `window` event listeners, STOMP socket connections). Returning a cleanup function (`() => window.clearInterval(timer)` or `() => client.deactivate()`) runs cleanly before re-running the effect or unmounting the component — preventing zombie timers and duplicate WebSocket sockets.
3. **`useRef(initialValue)`:** Holds a mutable container (`ref.current`) that persists across renders **without** triggering UI re-renders when modified (`queueRef` in `useSerializedStepQueue`, `onEventRef` in `useBattleSocket`, `launchActiveRef` in `BattleRoomPage`).
4. **`useCallback(fn, deps)` & `useMemo(compute, deps)`:** Memoizes callback identities (`useCallback`) and derived computations (`useMemo`) so effects depending on `loadRoom`, `syncFromState`, or `applyAuthoritativeSession` do not re-execute needlessly, and `filteredQuestions` in `AdminPage` filters hundreds of items without recalculating on unrelated state changes.
5. **`Context` (`createContext` + `useContext`):** Passes `AuthContext` and `ThemeContext` down the entire component tree cleanly without threading `user`, `token`, `logout`, or `theme` manually through props on every page.

### 10 Real TypeScript Patterns in Quiz Royale

1. **String Literal Unions ([`types/api.ts` Lines 1–14](../frontend/src/types/api.ts#L1-L14)):**
   `export type UserRole = 'PLAYER' | 'ADMIN'` and `export type Category = 'DSA' | 'JAVA' | ... | 'SYSTEM_DESIGN'`. Any typo (`'USER'` or `'SCIENCE'`) fails `tsc -b` compilation immediately.
2. **Typed Backend Contracts (`interface`):** Every Java `record` DTO has an exact TypeScript interface in [`types/api.ts`](../frontend/src/types/api.ts#L16-L246).
3. **Generic HTTP Wrapper (`apiFetch<T>`):** [`api.ts` Line 52](../frontend/src/services/api.ts#L52) parameterizes return promises cleanly (`apiFetch<BattleRoomStateResponse>(...)` guarantees typed response objects).
4. **Type-Only Imports (`import type { ... }`):** Tells TypeScript to strip interface-only imports completely from emitted browser JavaScript.
5. **Nullable (`T | null`) vs Optional (`prop?: T`):** `sessionDeadline: string | null` always arrives in JSON (string or JSON `null`), while `errors?: Record<string, string>` in `ApiErrorBody` exists only on `@Valid` failure responses.
6. **Dictionary Mapping (`Record<Category, string>`):** Enforces exhaustive key coverage across all `9` CS categories in [`AdminPage.tsx` Lines 25–35](../frontend/src/pages/AdminPage.tsx#L25-L35) — forgetting even one category causes a compiler error!
7. **Keyof Lookup Indexing:** Both [`PracticePage.tsx` Line 623](../frontend/src/pages/PracticePage.tsx#L623) and [`BattleRoomPage.tsx` Line 816](../frontend/src/pages/BattleRoomPage.tsx#L816) iterate `OPTIONS = ['A', 'B', 'C', 'D']` and read `q[\`option\${opt}\` as keyof BattleQuestionView]` safely instead of duplicating 4 button JSX blocks.
8. **Strict `tsconfig.json` Compiler Flags ([`tsconfig.json` Lines 14–16](../frontend/tsconfig.json#L14-L16)):** `"strict": true`, `"noUnusedLocals": true`, `"noUnusedParameters": true`, and `"noEmit": true` (`tsc` checks types while Vite bundles JS).
9. **Custom Subclassed Errors (`ApiError`):** Preserves HTTP `status` and `fieldErrors` inside thrown exceptions ([`api.ts` Lines 23–33](../frontend/src/services/api.ts#L23-L33)) so UI code cleanly uses `err instanceof ApiError`.
10. **Vite Client Env Definitions ([`src/vite-env.d.ts` Line 1](../frontend/src/vite-env.d.ts#L1)):** `/// <reference types="vite/client" />` types `import.meta.env.VITE_API_BASE_URL` and `VITE_WS_URL`.

---

## 4. Complete Frontend File Inventory & Build Configs

### Every File Inside `frontend/`

| File Path | Lines | Exact Responsibility |
| --- | --- | --- |
| [`package.json`](../frontend/package.json#L1-L27) | `27` | Dependencies, devDependencies, and `dev` / `build` (`tsc -b && vite build`) / `preview` scripts. |
| [`index.html`](../frontend/index.html#L1-L25) | `25` | Google Fonts (`Plus Jakarta Sans` + `JetBrains Mono`), zero-flash theme `<script>`, `#root` mount container. |
| [`vite.config.ts`](../frontend/vite.config.ts#L1-L21) | `21` | Local dev server port `5173` proxying `/api` -> `http://localhost:8080` and `/ws` -> `ws://localhost:8080` (`ws: true`). |
| [`vercel.json`](../frontend/vercel.json#L1-L8) | `8` | Rewrites `/(.*)` -> `/index.html` for SPA client routing on Vercel. |
| [`tsconfig.json`](../frontend/tsconfig.json#L1-L19) | `19` | `ES2022` target, `react-jsx`, `strict`, `noUnusedLocals`, `noUnusedParameters`, `include: ["src"]`. |
| [`.env.example`](../frontend/.env.example#L1-L5) | `5` | Documents `VITE_API_BASE_URL` and optional `VITE_WS_URL`. |
| [`src/vite-env.d.ts`](../frontend/src/vite-env.d.ts#L1) | `1` | Enables `import.meta.env` types. |
| [`src/styles/index.css`](../frontend/src/styles/index.css#L1-L26) | `26` | Tailwind v4 import (`L1`), `@custom-variant dark` (`L3`), font vars (`L5–8`), base palette (`L10–25`). |
| [`src/main.tsx`](../frontend/src/main.tsx#L1-L10) | `10` | Mounts `<StrictMode><App /></StrictMode>` onto `document.getElementById('root')!`. |
| [`src/App.tsx`](../frontend/src/App.tsx#L1-L130) | `130` | Provider stack, `2500ms` cold-start fallback UI, `RequireAuth` route/role guards, and routes. |
| [`src/types/api.ts`](../frontend/src/types/api.ts#L1-L246) | `246` | Complete TypeScript mirrors of backend DTOs, enums, STOMP events, and `ApiErrorBody`. |
| [`src/context/ThemeContext.tsx`](../frontend/src/context/ThemeContext.tsx#L1-L39) | `39` | Light/dark preference synced with `<html data-theme>` and `localStorage['qr_theme']`. |
| [`src/context/AuthContext.tsx`](../frontend/src/context/AuthContext.tsx#L1-L120) | `120` | Synchronous JWT expiry check (`>24h`), startup `/api/users/me` verify, login/register/logout, global `401` hook. |
| [`src/components/ui.ts`](../frontend/src/components/ui.ts#L1-L53) | `53` | Shared design-token Tailwind utility object (`page`, `card`, `btnPrimary`, `optionSelected`, `badgeAccent`, etc.). |
| [`src/components/Navbar.tsx`](../frontend/src/components/Navbar.tsx#L1-L130) | `130` | Top bar, `30000ms` `/api/auth/health` indicator, `ADMIN`-only tab, theme switch, Sign out. |
| [`src/components/ToastBanner.tsx`](../frontend/src/components/ToastBanner.tsx#L1-L43) | `43` | Dismissible bottom-right alert stack for `info | success | warn | error`. |
| [`src/components/MatchCountdownOverlay.tsx`](../frontend/src/components/MatchCountdownOverlay.tsx#L1-L95) | `95` | `useLaunchCountdown(stepMs = 550)` hook + `3 -> 2 -> 1` animated launch overlay. |
| [`src/services/api.ts`](../frontend/src/services/api.ts#L1-L172) | `172` | Unified `apiFetch<T>`, `ApiError`, and domain clients (`authApi`, `questionApi`, `practiceApi`, `battleApi`). |
| [`src/services/seenQuestions.ts`](../frontend/src/services/seenQuestions.ts#L1-L111) | `111` | Tab-scoped `sessionStorage` seen question ID ring buffer (`MAX_RECORDED_GAMES = 25`) + legacy `localStorage` cleaner. |
| [`src/services/useBattleSocket.ts`](../frontend/src/services/useBattleSocket.ts#L1-L190) | `190` | STOMP WebSocket hook (`WsStatus`, callback refs, `1500ms` reconnect timer, `sendReady`, `sendStart`, `sendAnswer`). |
| [`src/services/useQuizControls.ts`](../frontend/src/services/useQuizControls.ts#L1-L100) | `100` | Keyboard hotkeys (`useQuizHotkeys`) + FIFO promise chain (`useSerializedStepQueue`). |
| [`src/pages/AuthPage.tsx`](../frontend/src/pages/AuthPage.tsx#L1-L354) | `354` | Split auth screen with User/Admin portal tabs and 5-check + username password validator. |
| [`src/pages/DashboardPage.tsx`](../frontend/src/pages/DashboardPage.tsx#L1-L363) | `363` | Multiplayer Arena Hub: join by code, Host room builder, live open lobbies, rules summary. |
| [`src/pages/PracticePage.tsx`](../frontend/src/pages/PracticePage.tsx#L1-L773) | `773` | Practice Hub (bank totals + mastery bars + launcher), `TIMED`/`UNTIMED` play UI, and `COMPLETED` review. |
| [`src/pages/BattleRoomPage.tsx`](../frontend/src/pages/BattleRoomPage.tsx#L1-L1168) | `1168` | Full battle arena: waiting lobby, countdown overlay, self-paced gameplay, conditional podium, review, right rail. |
| [`src/pages/AdminPage.tsx`](../frontend/src/pages/AdminPage.tsx#L1-L496) | `496` | Admin Question Bank CRUD modal, client search, server category/difficulty filters, CSV import & template generator. |
| [`src/pages/SocketTestPage.tsx`](../frontend/src/pages/SocketTestPage.tsx#L1-L146) | `146` | Standalone STOMP `/topic/pong` and `/user/queue/reply` verification bench. |

### Zero-Flash Theme Boot (`index.html` + `styles/index.css`)

Standard React SPAs wait until JS loads before setting `data-theme="dark"`, causing a bright white flash on refresh in dark mode. [`index.html` Lines 13–19](../frontend/index.html#L13-L19) prevent this cleanly by running synchronous JavaScript directly inside `<head>` before `<body>` renders, reading `localStorage.getItem('qr_theme')` (falling back to OS preference) and setting `document.documentElement.setAttribute('data-theme', theme)`. Meanwhile [`index.css` Line 3](../frontend/src/styles/index.css#L3) activates Tailwind v4 dark utilities via `@custom-variant dark (&:where([data-theme=dark], [data-theme=dark] *));`.

---

## 5. Application Boot, Zero-Flash Dark Theme & Route Guards (`main.tsx` + `App.tsx`)

```mermaid
flowchart TD
    Main["src/main.tsx (StrictMode mount on #root)"] --> ThemeP["ThemeProvider (data-theme + localStorage qr_theme)"]
    ThemeP --> AuthP["AuthProvider (reads JWT + verifies /api/users/me)"]
    AuthP --> Router["BrowserRouter (client URL history)"]
    Router --> Nav["Navbar (renders null when user is null)"]
    Router --> Routes["AppRoutes (route matcher)"]
    Routes -->|"Unauthenticated"| PublicAuth["/auth -> AuthPage"]
    Routes -->|"RequireAuth: /"| Dash["DashboardPage (Arena Hub)"]
    Routes -->|"RequireAuth: /practice"| PracHub["PracticePage (Hub / Bank)"]
    Routes -->|"RequireAuth: /practice/:sessionId"| PracRun["PracticePage (Quiz / Review)"]
    Routes -->|"RequireAuth: /battle/:roomCode"| Battle["BattleRoomPage (STOMP Arena)"]
    Routes -->|"RequireAuth: /socket-test"| Sock["SocketTestPage (STOMP Bench)"]
    Routes -->|"RequireAuth + adminOnly"| Admin["AdminPage (Question Bank + CSV)"]
    Routes -->|"Fallback (*)"| RedirectHome["Navigate to /"]
```

Line-by-line inside [`App.tsx`](../frontend/src/App.tsx#L1-L130):
- **`SessionRestoreFallback` ([`Lines 14–41`](../frontend/src/App.tsx#L14-L41)):** Rendered while `AuthProvider` verifies a saved JWT against `/api/users/me` (`loading === true`). After `2500ms`, reveals `slow === true` copy explaining free cloud cold starts (`~30–50s`) and displays a **`Go to Sign In Instead`** escape button triggering `logout`.
- **`RequireAuth` ([`Lines 43–56`](../frontend/src/App.tsx#L43-L56)):** Shows `SessionRestoreFallback` while `loading`; redirects `!user` to `<Navigate to="/auth" replace />`; and redirects non-admins away from `adminOnly` routes (`/admin`) back to `/`.
- **`AppRoutes` & `App` ([`Lines 58–130`](../frontend/src/App.tsx#L58-L130)):** Stacks `<ThemeProvider>` -> `<AuthProvider>` -> `<BrowserRouter>` so loading fallbacks already match dark/light theme before routing. Notice `/practice` and `/practice/:sessionId` both render `<PracticePage />` — adding or removing `:sessionId` transitions cleanly between the launcher hub and an active/completed run.

---

## 6. Context Providers & Shared UI Components (`ThemeContext`, `AuthContext`, `Navbar`, `ToastBanner`, `MatchCountdownOverlay`, `ui.ts`)

### [`AuthContext.tsx`](../frontend/src/context/AuthContext.tsx#L1-L120) — Client Auth & Expiry Hygiene

- **`isTokenExpired(token)` ([`Lines 17–28`](../frontend/src/context/AuthContext.tsx#L17-L28)):** Splits Base64URL JWT `parts[1]`, converts `-`/`_` to `+`/`/` with `=` padding, parses `{ exp }` JSON, and checks `payload.exp * 1000 <= Date.now()`.
- **`readValidStoredToken()` ([`Lines 30–39`](../frontend/src/context/AuthContext.tsx#L30-L39)):** On initial page load, if `qr_jwt_token` exists in `localStorage` but `isTokenExpired(saved)` is `true` (`>24h` elapsed), removes the stale JWT AND immediately invokes `clearSeenQuestionIds()` before React renders anything.
- **`logout()` ([`Lines 46–56`](../frontend/src/context/AuthContext.tsx#L46-L56)):** If an unexpired JWT exists, sends fire-and-forget `authApi.logout().catch(() => {})` (clearing user Practice sessions and disconnecting finished Battle rooms server-side), wipes `clearSeenQuestionIds()`, deletes `qr_jwt_token`, and sets `token`/`user` to `null`. Registered globally via `onUnauthorized(logout)` ([`Lines 58–60`](../frontend/src/context/AuthContext.tsx#L58-L60)).
- **Startup Session Verification ([`Lines 62–91`](../frontend/src/context/AuthContext.tsx#L62-L91)):** Calls `authApi.me()` (`GET /api/users/me`) guarded by `let active = true` + unmount cleanup (`active = false`) so unmounting prevents calling `setUser` on stale network responses.
- **`login` & `register` ([`Lines 93–107`](../frontend/src/context/AuthContext.tsx#L93-L107)):** Persists returned token in `localStorage`, updates `token` + `user`, and returns `UserResponse`.

### [`Navbar.tsx`](../frontend/src/components/Navbar.tsx#L1-L130)
- Returns `null` when `!user` ([`Line 31`](../frontend/src/components/Navbar.tsx#L31)) so `/auth` remains distraction-free.
- Polls `authApi.health()` immediately and every **`30000ms`** ([`Lines 15–29`](../frontend/src/components/Navbar.tsx#L15-L29)), displaying **`API Ready`**, **`Offline`**, or **`Checking`** (`Lines 80–95`).
- Renders `Arena`, `Practice`, `Socket Bench`, plus **`Admin Bank`** strictly when `user.role === 'ADMIN'` ([`Lines 70–75`](../frontend/src/components/Navbar.tsx#L70-L75)).

### [`MatchCountdownOverlay.tsx`](../frontend/src/components/MatchCountdownOverlay.tsx#L1-L95) & [`ToastBanner.tsx`](../frontend/src/components/ToastBanner.tsx#L1-L43)
- **`useLaunchCountdown(stepMs = 550)` ([`Lines 11–51`](../frontend/src/components/MatchCountdownOverlay.tsx#L11-L51)):** Exposes `{ countdown, startCountdown, cancelCountdown }`. `startCountdown(): Promise<boolean>` increments `runIdRef`, sets `3`, schedules `2` at `550ms`, `1` at `1100ms`, clears to `null` at `1650ms` resolving `true` (`false` if interrupted by `cancelCountdown`), and cleans up pending timeouts automatically on unmount (`Line 48`).
- **`MatchCountdownOverlay` ([`Lines 53–94`](../frontend/src/components/MatchCountdownOverlay.tsx#L53-L94)):** Accepts `{ count, title, subtitle, accentLabel }` and renders a `role="status"` `aria-live="polite"` `3 -> 2 -> 1` progress card while question selection runs concurrently underneath.
- **`ToastBanner` ([`ToastBanner.tsx` Lines 1–43](../frontend/src/components/ToastBanner.tsx#L1-L43)):** Dismissible bottom-right alert stack supporting `'info' | 'success' | 'warn' | 'error'`.

---

## 7. API Client, `sessionStorage` Seen-Bank Tracker & Custom Hooks (`api.ts`, `seenQuestions.ts`, `useBattleSocket.ts`, `useQuizControls.ts`)

### [`src/services/api.ts`](../frontend/src/services/api.ts#L1-L172) — HTTP Transport Code Breakdown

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

**Three critical details in `apiFetch`:**
1. **`!(options.body instanceof FormData)` (`Line 59`):** Leaving `Content-Type` unset on CSV uploads allows the browser to generate `multipart/form-data; boundary=----...` properly (forcing `application/json` would corrupt multipart parsing!).
2. **No forced timeout (`Line 63`):** Deliberately lets cold-starting cloud containers finish booting (`30–50s`) cleanly instead of cancelling login/restore calls prematurely.
3. **`!path.startsWith('/api/auth/')` (`Line 73`):** Wrong passwords on `POST /api/auth/login` return `401` so the user sees `"Invalid username or password"` inline instead of firing global session-logout side effects.

**Exact Domain Methods (`Lines 87–172`):**
- `authApi`: `health`, `register`, `login`, `logout`, `me`.
- `questionApi`: `getCategories`, `listAdmin`, `createAdmin`, `updateAdmin`, `deleteAdmin`, `importCsv`.
- `practiceApi`: `start`, `getSession`, `submitAnswer`, `nextQuestion`, `getStats`.
- `battleApi`: `listRooms`, `createRoom`, `getRoom`, `joinRoom`, `leaveRoom`, `toggleReady`, `startMatch`, `nextQuestion`, `cancelRoom`. *(Note: Battle REST uses `nextQuestion` directly; STOMP single-question answer without advancing uses `useBattleSocket.sendAnswer`!)*

### [`src/services/seenQuestions.ts`](../frontend/src/services/seenQuestions.ts#L1-L111) — Tab-Scoped Anti-Repeat Tracker

Why store seen question IDs in `sessionStorage` instead of `localStorage` or SQL?
- **Auto-freed on tab close:** Closing the browser tab causes the browser itself to destroy `sessionStorage`, preserving user resources cleanly without unload listeners or permanent `localStorage` accumulation.
- **Legacy cleanup (`readState` Line 34 & `clearSeenQuestionIds` Lines 103, 107):** Both reading seen IDs (`removeKeysByPrefix(localStorage, 'qr_seen_questions_')`) and logging out / expiring `>24h` purge any legacy `localStorage` keys from older app builds alongside current `sessionStorage` entries.
- **Exhaustion Reset Logic (`Lines 89–95`):** Stored per `(userId, category, difficulty)` bucket (for instance `DSA:MEDIUM`, bounded across the last `MAX_RECORDED_GAMES = 25` game keys). When `recordSeenQuestionIds` detects `cleanIds.some((id) => prevSet.has(id))` (meaning `QuestionService.selectQuestionsWithExclusions` exhausted unseen questions and wrapped cleanly back to random repeats), it resets that bucket to `cleanIds` so a fresh anti-repeat cycle begins automatically.

### [`src/services/useBattleSocket.ts`](../frontend/src/services/useBattleSocket.ts#L1-L190) — STOMP Hook Deep Dive

```mermaid
stateDiagram-v2
    [*] --> disconnected
    disconnected --> connecting : "enabled = true + roomCode + valid JWT"
    connecting --> connected : "STOMP CONNECTED frame + 3 subscriptions active"
    connected --> reconnecting : "Network offline event OR socket close after 1500ms debounce"
    reconnecting --> connected : "2500ms reconnect succeeds -> REST joinRoom catch-up"
    connected --> disconnected : "Room exits WAITING/IN_PROGRESS or component unmounts"
```

```typescript
// frontend/src/services/useBattleSocket.ts (Lines 44-49 & 69-121)
const onEventRef = useRef(onEvent);
const onAckRef = useRef(onAck);
const onWsErrorRef = useRef(onWsError);
onEventRef.current = onEvent;
onAckRef.current = onAck;
onWsErrorRef.current = onWsError;
```

**Why store callbacks in `useRef` instead of putting them in `useEffect(..., [roomCode, token, enabled])` (`Line 148`)?**
React re-creates handler closures when page state changes. Putting `onEvent` directly in `useEffect` dependencies would run `client.deactivate()` and open a brand-new TCP WebSocket on every toast or countdown change! Keeping mutable refs lets STOMP hold one continuous socket while always calling the latest closures.

**Exact Configuration, Subscriptions & Publishers (`Lines 16–31, 89–189`):**
- `buildWsUrl()`: Uses `VITE_WS_URL` if set; otherwise replaces `http:`/`https:` on `VITE_API_BASE_URL` or `window.location.host` with `ws://.../ws` or `wss://.../ws`.
- STOMP `Client`: `reconnectDelay: 2500`, `heartbeatIncoming: 10000`, `heartbeatOutgoing: 10000`, `connectHeaders: { Authorization: \`Bearer \${token}\` }`.
- Reconnect warning logic (`Lines 69–87`): Sets `reconnecting` immediately on `window` `'offline'` event (`!navigator.onLine`), or waits **`1500ms`** after `onWebSocketClose` (only if `hadConnectedOnce === true`) so brief handshakes do not flash a false warning banner.
- Active subscriptions: `/topic/room/${roomCode}` (`BattleRoomEvent`), `/user/queue/battle` (`BattleSubmissionAck`), `/user/queue/errors` (`{ message }`).
- Published STOMP helpers (`Lines 150–187`):
  - `sendReady(ready)` -> `/app/room/${roomCode}/ready`
  - `sendStart(excludeQuestionIds?)` -> `/app/room/${roomCode}/start`
  - `sendAnswer(questionNumber, selectedOption)` -> `/app/room/${roomCode}/answer` (`questionNumber` is 1-based!)

### [`src/services/useQuizControls.ts`](../frontend/src/services/useQuizControls.ts#L1-L100) — Hotkeys & Serialized FIFO Step Queue

- **`useQuizHotkeys` (`Lines 8–43`):** Ignores `ctrlKey`/`metaKey`/`altKey` shortcuts and typing inside `INPUT`/`TEXTAREA`/`SELECT`. Maps `A`–`D` or `1`–`4` to `onSelect(...)`, and `Enter` to `onNext()` when `canNext` is `true`.
- **`useSerializedStepQueue` (`Lines 49–100`):** Chains clicks sequentially onto `queueRef.current = queueRef.current.then(...)` using `generationRef` cancellation tokens:
  - When a player clicks `Next Question` on Q1, the UI advances **immediately (`0ms`)** to Q2 already sitting in local memory while `enqueueStep` persists Q1 -> Q2 in strict order on the backend.
  - If any queued call fails (e.g., network drop or session timeout), `generationRef` increments to invalidate pending queued work cleanly and calls `onFailure` to reconcile authoritative state from REST `getSession` / `getRoom`.

---

## 8. Every Page Component Line-by-Line

### 1. [`AuthPage.tsx`](../frontend/src/pages/AuthPage.tsx#L1-L354)
- **`getPasswordChecks(password, username)` ([`Lines 9–25`](../frontend/src/pages/AuthPage.tsx#L9-L25)):** Checks **`5` rules** (`8–128` chars, upper & lower `A–Z`/`a–z`, digit `0–9`, special character, no spaces) **plus `avoidsUsername`** (`trimmedUser.length < 3 || !password.toLowerCase().includes(trimmedUser)`), matching Spring Boot's `PasswordPolicy` (`[L292–320](../frontend/src/pages/AuthPage.tsx#L292-L320)`).
- **`portal` (`'user' | 'admin'`, `Line 32`) & `userAction` (`'login' | 'register'`, `Line 33`):** `User Login` sends `expectedRole: 'PLAYER'`; `Admin Login` sends `expectedRole: 'ADMIN'`; Registration navigates cleanly to `'/'` (`Line 70`).
- **UI Regions:** Split hero (`L85–148`), User/Admin switcher (`L176–209`), password show toggle (`L269–287`), Register/Login toggle (`L334–349`).

### 2. [`DashboardPage.tsx`](../frontend/src/pages/DashboardPage.tsx#L1-L363)
- **`loadArena` ([`Lines 56–67`](../frontend/src/pages/DashboardPage.tsx#L56-L67)):** Fetches `questionApi.getCategories()` and `battleApi.listRooms()` in parallel via `Promise.all`.
- **`handleJoinCode` ([`Lines 73–87`](../frontend/src/pages/DashboardPage.tsx#L73-L87)):** Trims/uppercases the room code, executes `battleApi.joinRoom(cleaned)`, and opens `/battle/${joined.roomCode}`.
- **`handleCreateBattle` ([`Lines 89–107`](../frontend/src/pages/DashboardPage.tsx#L89-L107)):** Calls `battleApi.createRoom({ category, difficulty, questionCount, durationSeconds, maxPlayers })` (`questionCount` presets `[5, 10, 15, 20, 25, 30, 40, 50]`, `BATTLE_DURATION_OPTIONS` `30s–30m` [`L20–29`](../frontend/src/pages/DashboardPage.tsx#L20-L29)) and navigates to `/battle/${room.roomCode}`. *(Note: unseen `excludeQuestionIds` are supplied when the Host clicks Start inside `BattleRoomPage.tsx`, allowing lobby settings to be chosen cleanly first.)*
- **UI Regions:** Join/Host Builder ([`L143-L269`](../frontend/src/pages/DashboardPage.tsx#L143-L269)), Live Open Lobbies & Active Matches ([`L273-L332`](../frontend/src/pages/DashboardPage.tsx#L273-L332)), How Battle Mode Works rules card ([`L334-L358`](../frontend/src/pages/DashboardPage.tsx#L334-L358)).

### 3. [`PracticePage.tsx`](../frontend/src/pages/PracticePage.tsx#L1-L773)
- **Helpers ([`Lines 31–49`](../frontend/src/pages/PracticePage.tsx#L31-L49)):** `formatClock` (`MM:SS`) and `getScoreBadgeClasses(score, totalQuestions)` (emerald `>= 75%`, purple `>= 40%`, amber `> 0`, red `0`).
- **Parallel Launch ([`handleStart`, `Lines 274–303`](../frontend/src/pages/PracticePage.tsx#L274-L303) & `MatchCountdownOverlay` [`Lines 305–314`](../frontend/src/pages/PracticePage.tsx#L305-L314)):** Reads `getSeenQuestionIds(user?.id, effectiveCategory, effectiveDifficulty)` and calls `Promise.all([practiceApi.start(...), startCountdown()])` so unseen selection + DB snapshotting complete behind the `3 -> 2 -> 1` overlay (`stepMs = 550`).
- **`applyAuthoritativeSession` ([`Lines 96–118`](../frontend/src/pages/PracticePage.tsx#L96-L118)):** Hydrates state, resets queued steps, syncs `displayIndex`, and records received `questionId`s under key `p:${res.sessionId}` (`L108–114`).
- **`250ms` Deadline Ticker ([`Lines 150–177`](../frontend/src/pages/PracticePage.tsx#L150-L177)):** Reads `session.sessionDeadline` every `250ms`. Once `diffMs <= 0`, waits **`350ms`**, awaits `awaitQueue()`, and calls `practiceApi.getSession(targetSessionId)` so Spring Boot finalizes the session cleanly into `COMPLETED` review mode.
- **`0ms` Step Queue ([`handleNext`, `Lines 195–265`](../frontend/src/pages/PracticePage.tsx#L195-L265)):** When another card exists in local `questionPool`, increments `displayIndex` immediately and pushes a single `practiceApi.nextQuestion(targetSessionId, choiceToSend)` call to `enqueueStep`; on the final card (`L234–253`), calls `awaitQueue()` before submitting the final `nextQuestion`.
- **Views:** Invalid `:sessionId` guard (`L324–336`), Hub & CS Bank (`L338–542`, showing `statsMap` accuracy bars + Quick Drill `5Q`), `COMPLETED` review (`L544–670`), Active Play (`L672–772`).

### 4. [`BattleRoomPage.tsx`](../frontend/src/pages/BattleRoomPage.tsx#L1-L1168)
- **Visual Helpers ([`Lines 44–147`](../frontend/src/pages/BattleRoomPage.tsx#L44-L147)):** Deterministic user color hashing (`USER_THEMES`, `getUserTheme`), `formatOrdinal`, `formatClock`, `formatDurationLabel`, `renderRankIcon` (Crown `1st`, Medal `2nd`, Award `3rd`), `getScoreBadgeClasses(entry, questionCount)`, `getPodiumCardClasses`.
- **State Sync (`syncFromState` [`Lines 202–265`](../frontend/src/pages/BattleRoomPage.tsx#L202-L265)):** Keeps local `questions[]` & `currentQuestion` safe while `hasPending()` background `next` saves are in flight (`L209–215`) and records seen IDs (`b:${state.roomCode}:${state.startedAt ?? ''}` [`L238–244`](../frontend/src/pages/BattleRoomPage.tsx#L238-L244)).
- **STOMP Broadcast Merge (`handleRoomEvent` [`Lines 292–336`](../frontend/src/pages/BattleRoomPage.tsx#L292-L336)):**
  ```typescript
  // Broadcast updates arrive with viewerUserId=null (questions=[] / currentQuestion=null),
  // so BattleRoomPage preserves the viewer's own in-memory prompt pool!
  return {
    ...next,
    currentQuestion: next.status === 'IN_PROGRESS' ? prev.currentQuestion : null,
    questions: next.status === 'IN_PROGRESS' ? prev.questions : [],
    viewerFinished: next.status === 'IN_PROGRESS' ? prev.viewerFinished : next.viewerFinished,
    review: next.status === 'COMPLETED' ? prev.review : [],
  };
  ```
  - On `MATCH_STARTED`: launches `beginLaunchSequence()` (`3 -> 2 -> 1`) AND calls `battleApi.joinRoom(normalizedCode)` to fetch this player's spoiler-free `questions[]` (`L315–317`).
  - On `MATCH_COMPLETED`: cancels countdown (`stopLaunchSequence()`), resets queue, and calls `battleApi.getRoom(normalizedCode)` to load this player's personalized `review[]` (`L318–323`).
  - Also toasts `PLAYER_DISCONNECTED` (`warn`), `PLAYER_RECONNECTED` (`success`), and `ROOM_CANCELLED` (`error`).
- **Reconnect Sync & Timeout Fallback ([`Lines 353–381`](../frontend/src/pages/BattleRoomPage.tsx#L353-L381)):**
  - Whenever `wsStatus === 'connected'` and `isParticipant`, waits for `awaitQueue()` and invokes `battleApi.joinRoom(normalizedCode)` (`L353–360`) to cancel any active `30s` grace timer and recover missed state.
  - `250ms` clock reads `room.matchDeadline`; if **`diff <= -800ms`** without a STOMP `MATCH_COMPLETED` frame arriving, calls `battleApi.getRoom` automatically (`L370–376`).
- **Lobby Actions (`Lines 387–455`):** `handleToggleReady` sends over STOMP `sendReady` with REST `battleApi.toggleReady` fallback (`L400–411`). `handleStartMatch` collects `getSeenQuestionIds(...)`, starts countdown, and sends STOMP `sendStart(excludeQuestionIds)` with REST `battleApi.startMatch` fallback (`L413–431`). `handleLeave` and `handleCancel` finish cleanly.
- **Instant Active Question Flow (`Lines 464–578`):** `handleNextClick` steps `displayIndex` immediately on local `activePool` (`0ms`) and enqueues `battleApi.nextQuestion(normalizedCode, choiceToSend)` via `useSerializedStepQueue` (`L497–525`); on final question awaits queue drain before finishing (`L528–546`).
- **UI Regions:** Header + `'STOMP Live'`/`'Reconnecting (30s grace)'` badge + `copyCode` (`L580–583`, `L623–674`), reconnect banner (`L713–717`), `WAITING` Lobby (`L722–764`), Active Question stage (`L766–880`, option check `(displayedQuestion.selectedOption ?? selectedOption) === opt` at `L817`), `COMPLETED` 2-or-3-slot `podiumEntries` + Leaderboard (`totalResponseTimeMs ms`) + Question Review (`L617–618`, `L882–1063`), and Right Rail live progress + activity log (`L1075–1162`).

### 5. [`AdminPage.tsx`](../frontend/src/pages/AdminPage.tsx#L1-L496)
- Filters on server via `questionApi.listAdmin(category, difficulty)` (`L69–83`) and locally by keyword with `useMemo` (`L89–98`).
- Full CRUD modals (`L100–145`, `L377–493`), hard delete (`L147–157` — warns cleanly that past practice/battle snapshots stay intact), multipart CSV import (`L159–174`) showing `totalRows`, `importedCount`, `duplicateCount`, `invalidCount`, plus `invalidRows[]` errors (`L252–271`), and client-generated `quiz-royale-template.csv` Blob download (`L176–195`).

### 6. [`SocketTestPage.tsx`](../frontend/src/pages/SocketTestPage.tsx#L1-L146)
- Standalone `@stomp/stompjs` `Client` (`L23–58`, `reconnectDelay: 3000`) subscribing to `/topic/pong` and `/user/queue/reply`, sending JSON `{ message }` to `/app/ping` and `/app/ping/private` (`L60–66`), using `Date.now() + Math.random()` (`L35`, `L42`) so rapid diagnostic clicks never collide in React list keys.
