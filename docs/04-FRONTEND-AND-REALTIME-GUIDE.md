# Frontend, TypeScript & Realtime STOMP Guide (Line-by-Line)

> **Who this guide is for:** Developers reading the React, TypeScript, Vite, Tailwind CSS, and STOMP WebSocket layer of **Quiz Royale** for the first time. Every config file, type contract, context provider, hook, service module, and page component is traced with exact file paths, line numbers, concrete examples, and design rationale — without prior React or WebSocket assumptions.
>
> **Previous:** [API & WebSocket Reference](./03-API-AND-WEBSOCKET-REFERENCE.md) · **Next:** [Testing, Docker & Deployment Guide](./05-DEPLOYMENT-GUIDE.md)

---

## Table of Contents

1. [Frontend Stack From Zero: React 19, TypeScript, Vite 6 & Tailwind v4](#1-frontend-stack-from-zero-react-19-typescript-vite-6--tailwind-v4)
2. [Why This Stack & Why Not Alternatives](#2-why-this-stack--why-not-alternatives)
3. [10 TypeScript Patterns Used in Quiz Royale](#3-10-typescript-patterns-used-in-quiz-royale)
4. [Complete Frontend File Inventory & Build Configs](#4-complete-frontend-file-inventory--build-configs)
5. [Application Boot, Zero-Flash Dark Theme & Route Guards (`main.tsx` + `App.tsx`)](#5-application-boot-zero-flash-dark-theme--route-guards-maintsx--apptsx)
6. [Context Providers & Shared UI Components (`ThemeContext`, `AuthContext`, `Navbar`, `ToastBanner`, `MatchCountdownOverlay`, `ui.ts`)](#6-context-providers--shared-ui-components-themecontext-authcontext-navbar-toastbanner-matchcountdownoverlay-uits)
7. [API Client, `sessionStorage` Seen-Bank Tracker & Custom Hooks (`api.ts`, `seenQuestions.ts`, `useBattleSocket.ts`, `useQuizControls.ts`)](#7-api-client-sessionstorage-seen-bank-tracker--custom-hooks-apits-seenquestionsts-usebattlesocketts-usequizcontrolsts)
8. [Every Page Component Line-by-Line](#8-every-page-component-line-by-line)

---

## 1. Frontend Stack From Zero: React 19, TypeScript, Vite 6 & Tailwind v4

The frontend lives in `frontend/` as a standalone Single Page Application (SPA). Unlike traditional server-rendered sites where every navigation asks the server for a fresh HTML page, an SPA loads one HTML file (`index.html`), executes one JavaScript bundle built by Vite, and thereafter exchanges only compact JSON (over HTTPS REST) and STOMP frames (over a persistent WebSocket TCP connection) with the Spring Boot backend.

| Technology | Exact Version (`package.json`) | Exact Role in Quiz Royale |
| --- | --- | --- |
| **React & React DOM** | `19.1.0` | Declarative component tree where UI renders deterministically from state and props (`useState`, `useEffect`, `useMemo`, `useCallback`, `useRef`). |
| **React Router DOM** | `7.6.0` | Client-side URL routing (`/auth`, `/`, `/practice/:sessionId`, `/battle/:roomCode`, `/admin`, `/socket-test`) via `BrowserRouter` without full page reloads. |
| **TypeScript** | `5.8.3` | Static type checker (`tsc -b`) that verifies payload field names, nullability, and union variants at compile time before Vite creates the JS bundle. |
| **Vite** | `6.3.5` | Dev server on port `5173` with `/api` and `/ws` proxying + ESbuild/Rollup production bundler generating hashed static assets in `dist/`. |
| **Tailwind CSS v4** | `4.3.5` (`@tailwindcss/vite`) | Utility-first CSS compiler integrated directly as a Vite plugin (`@theme` font tokens + `@custom-variant dark` selector matching `<html data-theme="dark">`). |
| **`@stomp/stompjs`** | `7.1.1` | Pure WebSocket STOMP 1.2 client (`Client`) handling `CONNECT`, `SUBSCRIBE`, `SEND`, `10000ms` heartbeats, and automatic `2500ms` reconnects. |
| **`lucide-react`** | `0.511.0` | Tree-shakeable inline SVG icons (`Trophy`, `Zap`, `Wifi`, `LogOut`, `Moon`, `Sun`, etc.) bundled directly into JS with zero external icon font requests. |

---

## 2. Why This Stack & Why Not Alternatives

| Decision in Quiz Royale | Alternative Rejected | Technical Reason for Choice |
| --- | --- | --- |
| **React 19 + Vite SPA** | **Next.js (SSR) or JSP/Thymeleaf** | Quiz screens are authenticated, dynamic, timer-driven applications with live WebSocket frames (`useBattleSocket`). Public SEO indexing of `/battle/K7M2P9` is unnecessary. A static Vite SPA deploys for free on Vercel CDN and connects cleanly to a Dockerized Spring Boot origin without maintaining a Node SSR server. |
| **TypeScript (`tsc -b && vite build`)** | **Plain JavaScript (`.jsx`)** | Battle and practice payloads have strict nested schemas (`BattleStateResponse`, `RoomEventMessage`, `PracticeSessionResponse`). TypeScript catches misspelled field names (for example `totalTimeMs` vs `totalTime`) or missing `null` checks at build time instead of silently rendering `undefined` mid-match. |
| **`AuthContext` + page-local `useState`** | **Redux Toolkit / Zustand** | Only two pieces of state are truly global across unrelated routes: the authenticated `user`/`token` (`AuthContext`) and `theme` (`ThemeContext`). Match state belongs strictly to `/practice/:sessionId` or `/battle/:roomCode` and should unmount completely when leaving that route. |
| **Tailwind CSS v4 (`@tailwindcss/vite`)** | **Material UI / Bootstrap / separate `.css` per page** | Tailwind v4 compiles only the utility classes actually referenced in JSX, keeping CSS bundles minimal while allowing cohesive dark/light tokens via `[data-theme="dark"]` in [`index.css`](../frontend/src/styles/index.css#L1-L26) and shared token presets in [`ui.ts`](../frontend/src/components/ui.ts#L1-L53). |
| **Native `@stomp/stompjs` WebSocket** | **Socket.IO or SockJS fallback** | SockJS and Socket.IO introduce extra HTTP handshake rounds, custom framing rules, and sticky-session proxy complications on cloud platforms. Modern browsers support native RFC 6455 WebSockets (`ws://` / `wss://`), and STOMP 1.2 supplies destinations (`/topic/...`, `/user/queue/...`), `receipt`/`CONNECT` frames, and heartbeats natively. |
| **`Bearer` JWT in `qr_jwt_token` + `sessionStorage` seen IDs** | **Cross-site `httpOnly` cookie + DB history for seen IDs** | In production, the frontend runs on `https://<app>.vercel.app` while the API runs on `https://<api>.onrender.com`. Modern browsers block third-party `SameSite` cookies aggressively across different root domains; explicit `Authorization: Bearer <token>` headers work uniformly in both REST `fetch` and STOMP `connectHeaders`. Keeping compact seen question IDs in browser `sessionStorage` guarantees automatic cleanup on tab close, logout, or expired `>24h` JWT with zero extra database rows. |

---

## 3. 10 TypeScript Patterns Used in Quiz Royale

If you are coming from Java or plain JavaScript, here are the exact TypeScript features present across `frontend/src/`:

1. **String Literal Unions (`'LOBBY' | 'IN_PROGRESS' | 'COMPLETED' | 'CANCELLED'`):** Instead of Java `enum` bytecode objects, [`api.ts`](../frontend/src/types/api.ts#L1-L246) defines closed union strings. Writing `room.status === 'FINISHED'` is a compile error because `'FINISHED'` is not in the union.
2. **Typed API Contracts (`interface` vs `type`):** Every backend JSON DTO in Java has a structural counterpart interface in [`src/types/api.ts`](../frontend/src/types/api.ts#L1-L246) (`UserResponse`, `BattleStateResponse`, `PracticeQuestionView`, etc.).
3. **Generic Fetch Wrapper (`apiFetch<T>`):** In [`api.ts`](../frontend/src/services/api.ts#L52-L85), `<T>` makes HTTP helper functions strongly typed at call sites (`apiFetch<BattleStateResponse>(...)` returns `Promise<BattleStateResponse>`).
4. **Type-Only Imports (`import type { ... } from ...`):** Instructs Vite/TypeScript to erase imported interfaces during JS emission so zero dead imports end up in the runtime bundle.
5. **Nullable Fields vs Optional Fields:** `selectedOption: string | null` means the JSON key is always sent by Spring Boot with a value of either `"A"`–`"D"` or JSON `null`. By contrast, `fieldErrors?: Record<string, string>` means the property may be omitted entirely unless a `400` validation error occurred.
6. **Mapped Dictionary Type (`Record<Category, number>` or `Record<string, number>`):** Strongly types map-like JSON objects such as category-to-accuracy lookups (`statsMap` in [`PracticePage.tsx`](../frontend/src/pages/PracticePage.tsx#L90-L94)).
7. **Mutable Refs (`useRef<T>`):** Stores non-rendering mutable values across re-renders (timer handles `window.setTimeout`, callback refs in [`useBattleSocket.ts`](../frontend/src/services/useBattleSocket.ts#L44-L49), and sequential Promise chains in [`useQuizControls.ts`](../frontend/src/services/useQuizControls.ts#L49-L100)) without triggering extra UI re-renders.
8. **Strict Unmount Cleanup (`() => void` inside `useEffect`):** Prevents memory leaks and stale async updates (`let active = true` in [`AuthContext.tsx`](../frontend/src/context/AuthContext.tsx#L62-L91), `cancelCountdown` in [`MatchCountdownOverlay.tsx`](../frontend/src/components/MatchCountdownOverlay.tsx#L50-L51), `client.deactivate()` in [`useBattleSocket.ts`](../frontend/src/services/useBattleSocket.ts#L123-L148)).
9. **Custom Error Subclassing (`ApiError extends Error`):** Attaches HTTP `status` and `fieldErrors` directly onto thrown `Error` objects in [`api.ts`](../frontend/src/services/api.ts#L23-L33) so components inspect `err instanceof ApiError` cleanly.
10. **Vite Environment Type Augmentation (`vite-env.d.ts`):** References Vite's `vite/client` type definitions at line `1` of [`vite-env.d.ts`](../frontend/src/vite-env.d.ts#L1) so `import.meta.env.VITE_API_BASE_URL` and `import.meta.env.VITE_WS_URL` typecheck cleanly.

---

## 4. Complete Frontend File Inventory & Build Configs

### Every File Inside `frontend/`

| File Path | Lines | Responsibility |
| --- | --- | --- |
| [`package.json`](../frontend/package.json#L1-L27) | `27` | Dependencies, devDependencies, and `dev` / `build` / `preview` scripts. |
| [`index.html`](../frontend/index.html#L1-L25) | `25` | Font loading + pre-paint theme script + `<div id="root">`. |
| [`vite.config.ts`](../frontend/vite.config.ts#L1-L21) | `21` | Local dev server port `5173` and `/api` + `/ws` reverse proxy to `:8080`. |
| [`vercel.json`](../frontend/vercel.json#L1-L8) | `8` | Single Page Application fallback rewrite rule for Vercel hosting. |
| [`tsconfig.json`](../frontend/tsconfig.json#L1-L19) | `19` | Strict TypeScript compiler settings (`strict`, ES2020/ESNext target, bundler resolution). |
| [`.env.example`](../frontend/.env.example#L1-L5) | `5` | Documents optional production environment overrides (`VITE_API_BASE_URL`, `VITE_WS_URL`). |
| [`src/vite-env.d.ts`](../frontend/src/vite-env.d.ts#L1) | `1` | Enables `import.meta.env.*` IntelliSense and type safety. |
| [`src/styles/index.css`](../frontend/src/styles/index.css#L1-L26) | `26` | Tailwind v4 import, `dark` custom variant, font theme variables, base colors/typography. |
| [`src/main.tsx`](../frontend/src/main.tsx#L1-L10) | `10` | React 19 `createRoot` mount point wrapped in `<StrictMode>`. |
| [`src/App.tsx`](../frontend/src/App.tsx#L1-L130) | `130` | Provider stack, cold-start session fallback UI, auth/role guards, and all routes. |
| [`src/types/api.ts`](../frontend/src/types/api.ts#L1-L246) | `246` | Full TypeScript mirrors for all REST and STOMP DTO contracts. |
| [`src/context/ThemeContext.tsx`](../frontend/src/context/ThemeContext.tsx#L1-L39) | `39` | Light/dark theme state synchronized with DOM attribute + `localStorage`. |
| [`src/context/AuthContext.tsx`](../frontend/src/context/AuthContext.tsx#L1-L120) | `120` | JWT lifecycle, 24h expiry check, session restore, login/register/logout, 401 listener. |
| [`src/components/ui.ts`](../frontend/src/components/ui.ts#L1-L53) | `53` | Shared design-token Tailwind class object (`ui.card`, `ui.btnPrimary`, `ui.optionSelected`, etc.). |
| [`src/components/Navbar.tsx`](../frontend/src/components/Navbar.tsx#L1-L130) | `130` | Top navigation bar, `30s` health badge polling, admin link gating, theme toggle, logout. |
| [`src/components/ToastBanner.tsx`](../frontend/src/components/ToastBanner.tsx#L1-L43) | `43` | Dismissible fixed bottom-right alert stack for `info`, `success`, `warn`, `error`. |
| [`src/components/MatchCountdownOverlay.tsx`](../frontend/src/components/MatchCountdownOverlay.tsx#L1-L95) | `95` | `3 -> 2 -> 1` launch countdown hook + modal backdrop during match initialization. |
| [`src/services/api.ts`](../frontend/src/services/api.ts#L1-L172) | `172` | Unified HTTP wrapper (`apiFetch`) and domain API objects (`authApi`, `questionApi`, `practiceApi`, `battleApi`). |
| [`src/services/seenQuestions.ts`](../frontend/src/services/seenQuestions.ts#L1-L111) | `111` | Tab-scoped `sessionStorage` seen question ID ring buffer + legacy `localStorage` cleaner. |
| [`src/services/useBattleSocket.ts`](../frontend/src/services/useBattleSocket.ts#L1-L190) | `190` | STOMP WebSocket client hook for room events, private user acks/errors, and actions. |
| [`src/services/useQuizControls.ts`](../frontend/src/services/useQuizControls.ts#L1-L100) | `100` | Keyboard shortcuts (`A–D`, `1–4`, `Enter`) + serialized background mutation queue. |
| [`src/pages/AuthPage.tsx`](../frontend/src/pages/AuthPage.tsx#L1-L354) | `354` | Login/Register page with Player vs Admin portal tabs and live 4-rule password checklist. |
| [`src/pages/DashboardPage.tsx`](../frontend/src/pages/DashboardPage.tsx#L1-L363) | `363` | Arena Lobby: Join by code, Host Battle builder, live open rooms list, mode guide. |
| [`src/pages/PracticePage.tsx`](../frontend/src/pages/PracticePage.tsx#L1-L773) | `773` | Practice Hub (bank totals + accuracy bars + setup) & timed active quiz / review view. |
| [`src/pages/BattleRoomPage.tsx`](../frontend/src/pages/BattleRoomPage.tsx#L1-L1168) | `1168` | Full multiplayer lifecycle: waiting lobby, countdown, live synchronized gameplay, podium & review. |
| [`src/pages/AdminPage.tsx`](../frontend/src/pages/AdminPage.tsx#L1-L496) | `496` | Admin Question Bank CRUD, search/category/difficulty filters, CSV import & template download. |
| [`src/pages/SocketTestPage.tsx`](../frontend/src/pages/SocketTestPage.tsx#L1-L146) | `146` | Diagnostic page for standalone STOMP public `/app/ping` and private `/app/ping/private` testing. |

### Config Files Line-by-Line

- **[`package.json`](../frontend/package.json#L1-L27):**
  - `build` runs `"tsc -b && vite build"`, forcing strict TypeScript validation to succeed before generating production assets; if any TS type mismatch exists, the CI/Vercel build fails fast.
  - Only 5 runtime dependencies keep bundle size lean (`@stomp/stompjs`, `lucide-react`, `react`, `react-dom`, `react-router-dom`).
- **[`index.html`](../frontend/index.html#L1-L25):**
  - [`L9-L12`](../frontend/index.html#L9-L12): Loads `Plus Jakarta Sans` (body/UI) and `JetBrains Mono` (room codes, timers, scores) from Google Fonts.
  - [`L13-L19`](../frontend/index.html#L13-L19): Synchronous inline `<script>` runs immediately during HTML parsing, reading `localStorage.getItem('qr_theme')` (falling back to `'light'` or system preference) and applying `data-theme` to `<html>`. This guarantees zero white-screen flash before React mounts when dark mode is enabled.
- **[`vite.config.ts`](../frontend/vite.config.ts#L1-L21):**
  - Dev server listens on port `5173`.
  - Proxies `/api` to `http://localhost:8080` and `/ws` to `ws://localhost:8080` with `ws: true`.
  - **Why this matters:** In local dev, the browser makes same-origin requests (`http://localhost:5173/api/...` and `ws://localhost:5173/ws`), avoiding CORS setup headaches while keeping relative defaults cleanly working in both local dev and Docker Compose setups.
- **[`vercel.json`](../frontend/vercel.json#L1-L8):**
  - Rewrites every incoming route `/(.*)` to `/index.html`.
  - **Why needed:** Without this rule, refreshing a deep SPA URL such as `https://quizroyale.vercel.app/battle/K7M2P9` would ask Vercel's static CDN for a literal `/battle/K7M2P9.html` file and trigger a `404`.
- **[`src/styles/index.css`](../frontend/src/styles/index.css#L1-L26):**
  - [`L3`](../frontend/src/styles/index.css#L3): `@custom-variant dark (&:where([data-theme=dark], [data-theme=dark] *));` configures Tailwind's `dark:` utility classes to activate whenever `<html data-theme="dark">` is present (instead of OS media query only).
  - [`L5-L8`](../frontend/src/styles/index.css#L5-L8): `@theme` binds `--font-sans` to `Plus Jakarta Sans` and `--font-mono` to `JetBrains Mono`.
  - [`L10-L25`](../frontend/src/styles/index.css#L10-L25): Base light/dark background/text defaults and clean tabular button defaults.

---

## 5. Application Boot, Zero-Flash Dark Theme & Route Guards (`main.tsx` + `App.tsx`)

### Boot & Provider Sequence

```mermaid
flowchart TD
    Main["src/main.tsx (StrictMode mount on #root)"] --> ThemeP["ThemeProvider (data-theme attribute + localStorage)"]
    ThemeP --> AuthP["AuthProvider (reads JWT + verifies /api/users/me)"]
    AuthP --> Router["BrowserRouter (client URL history)"]
    Router --> Nav["Navbar (hidden on /auth when user is null)"]
    Router --> Routes["AppRoutes (route matcher)"]
    Routes -->|"Unauthenticated"| PublicAuth["/auth -> AuthPage"]
    Routes -->|"Authenticated: /"| Dash["DashboardPage (Battle Hub)"]
    Routes -->|"Authenticated: /practice"| PracHub["PracticePage (Hub / Bank)"]
    Routes -->|"Authenticated: /practice/:sessionId"| PracRun["PracticePage (Timed Quiz / Review)"]
    Routes -->|"Authenticated: /battle/:roomCode"| Battle["BattleRoomPage (STOMP Multiplayer)"]
    Routes -->|"Authenticated: /socket-test"| Sock["SocketTestPage (STOMP Diagnostics)"]
    Routes -->|"Authenticated + ADMIN role"| Admin["AdminPage (Question Bank CRUD & CSV)"]
    Routes -->|"Unknown URL (*)"| Fallback["Redirect to /"]
```

### Line-by-Line Walkthrough of `App.tsx` (`1–130`)

- **Cold-Start Protection — `SessionRestoreFallback` ([`App.tsx`](../frontend/src/App.tsx#L14-L41)):**
  - When a user visits while `AuthProvider` is still waiting on `/api/users/me` (`loading === true`), React renders a clean loading spinner instead of flickering to `/auth`.
  - After **`2500ms`** (`useEffect` timer), `SessionRestoreFallback` reveals a helpful cold-start note explaining that cloud backends (such as Render free tier) can take `30–50` seconds on wake-up, along with a manual `Sign out & go to login` escape hatch button if the user wishes to abandon session restoration.
- **Route Guarding — `RequireAuth` ([`App.tsx`](../frontend/src/App.tsx#L43-L56)):**
  - If `loading === true`, shows `SessionRestoreFallback`.
  - If `!user` or `!token`, redirects immediately to `/auth` preserving current `location` in React Router state.
  - If `adminOnly === true` and `user.role !== 'ADMIN'`, redirects non-admin players safely back to `/`.
- **Route Table — `AppRoutes` ([`App.tsx`](../frontend/src/App.tsx#L58-L118)):**
  - Maps `/auth`, `/`, `/practice`, `/practice/:sessionId`, `/battle/:roomCode`, `/socket-test`, `/admin` (`adminOnly`), and catch-all `* -> Navigate to="/"`.
  - Notice `/practice` and `/practice/:sessionId` both render `<PracticePage />`: the presence or absence of the `:sessionId` route parameter switches seamlessly between the Hub setup screen and active/completed quiz review.
- **Root Wrapper — `App` ([`App.tsx`](../frontend/src/App.tsx#L120-L130)):**
  - Wraps in order: `<ThemeProvider>` -> `<AuthProvider>` -> `<BrowserRouter>`. Putting `AuthProvider` inside `ThemeProvider` ensures even the session restore spinner adheres to the user's dark/light preference.

---

## 6. Context Providers & Shared UI Components (`ThemeContext`, `AuthContext`, `Navbar`, `ToastBanner`, `MatchCountdownOverlay`, `ui.ts`)

### `ThemeContext.tsx` (`1–39`)
- Reads initial theme cleanly from `document.documentElement.getAttribute('data-theme')` (already populated by `index.html` [`L13–19`](../frontend/index.html#L13-L19)) or `localStorage.getItem('qr_theme')`.
- `toggleTheme()` updates state, writes `localStorage['qr_theme']`, and flips `data-theme` on `<html>`.

### `AuthContext.tsx` (`1–120`)
- **`isTokenExpired(token)` ([`L17-L28`](../frontend/src/context/AuthContext.tsx#L17-L28)):** Splits the Base64URL JWT (`header.payload.signature`), decodes JSON payload chunk `[1]`, inspects `exp * 1000`, and returns `true` if missing, malformed, or `Date.now() >= exp * 1000` (backend issues `24h` tokens — `86400000ms`).
- **`readValidStoredToken()` ([`L30-L39`](../frontend/src/context/AuthContext.tsx#L30-L39)):** Reads `localStorage.getItem('qr_jwt_token')`. If present but expired, immediately deletes `qr_jwt_token` AND calls `clearSeenQuestionIds()` so expired `>24h` sessions never retain seen question history.
- **`logout()` ([`L46-L56`](../frontend/src/context/AuthContext.tsx#L46-L56)):** Uses a fire-and-forget `authApi.logout().catch(() => {})` call when an unexpired token exists (triggering backend cleanup of non-active practice/battle records for that user), clears `qr_jwt_token` from `localStorage`, resets `user`/`token` React state to `null`, and invokes `clearSeenQuestionIds()`.
- **`onUnauthorized(logout)` ([`L58-L60`](../frontend/src/context/AuthContext.tsx#L58-L60)):** Registers `logout` as the global listener inside `api.ts`. Any non-`/api/auth/` `401 Unauthorized` response automatically logs the user out cleanly.
- **Session Verify Effect ([`L62-L91`](../frontend/src/context/AuthContext.tsx#L62-L91)):** On mount or token change, verifies the JWT by calling `authApi.me()` (`GET /api/users/me`). Uses an `active` boolean flag inside the effect cleanup function so unmounting prevents calling `setUser` on stale responses. On valid response, updates `user` and stops `loading`; on failure (`401`), invokes `logout()`.
- **`login` & `register` ([`L93-L107`](../frontend/src/context/AuthContext.tsx#L93-L107)):** Persists returned `token`, calls `clearSeenQuestionIds()` on clean account entry, sets `user` and `token` atomically, and resolves `AuthResponse`.

### `ui.ts` (`1–53`)
Centralizes cohesive visual Tailwind utility strings so buttons, inputs, cards, badges, keycaps, and option tiles stay uniform across every page:
- Layouts: `ui.page`, `ui.pageNarrow`, `ui.card`
- Inputs & Actions: `ui.input`, `ui.btnBase`, `ui.btnPrimary`, `ui.btnSecondary`, `ui.btnDanger`, `ui.btnGhost`, `ui.btnIcon`
- Quiz Tiles & Badges: `ui.optionIdle`, `ui.optionSelected`, `ui.keycapIdle`, `ui.keycapSelected`, `ui.rosterRow`, `ui.badgeNeutral`, `ui.badgeSuccess`, `ui.badgeWarn`, `ui.badgeDanger`, `ui.badgeInfo`

### `Navbar.tsx` (`1–130`)
- [`L31`](../frontend/src/components/Navbar.tsx#L31): Returns `null` when `!user` so the `/auth` page keeps its clean split layout without a navigation chrome bar.
- [`L15-L29`](../frontend/src/components/Navbar.tsx#L15-L29): Polls `authApi.health()` (`GET /api/auth/health`) immediately and then every **`30000ms`** (`setInterval`), tracking `'checking' | 'ready' | 'offline'` state with `API Ready` / `Offline` / `Checking` indicator at [`L80-L95`](../frontend/src/components/Navbar.tsx#L80-L95).
- [`L70-L75`](../frontend/src/components/Navbar.tsx#L70-L75): Conditionally displays the `Admin Bank` link strictly when `user.role === 'ADMIN'`.
- [`L97-L105`](../frontend/src/components/Navbar.tsx#L97-L105): Light/Dark theme switch icon button.
- [`L114-L125`](../frontend/src/components/Navbar.tsx#L114-L125): Logout button triggers `logout()` and navigates to `/auth`.

### `ToastBanner.tsx` (`1–43`)
Renders fixed bottom-right `role="status"` toast notifications styled distinctly by variant (`info`, `success`, `warn`, `error`) with dismiss action buttons.

### `MatchCountdownOverlay.tsx` (`1–95`)
- **`useLaunchCountdown(stepMs = 550)` ([`L11-L51`](../frontend/src/components/MatchCountdownOverlay.tsx#L11-L51)):**
  - Tracks active timeout IDs (`timersRef`) and an incrementing `runIdRef` so cancelling or re-triggering never lets old timers fire out of order.
  - Exposes `countdownValue` (`3 | 2 | 1 | null`), `startCountdown(): Promise<void>`, and `cancelCountdown()`.
  - Cleans up pending timers automatically on component unmount via `useEffect(() => cancelCountdown, [cancelCountdown])`.
- **`MatchCountdownOverlay` ([`L53-L94`](../frontend/src/components/MatchCountdownOverlay.tsx#L53-L94)):** Full-screen translucent backdrop displaying the animated `3 -> 2 -> 1` badge and status text (`Initializing Battle` or `Preparing Practice Session`) while the backend/network runs in parallel underneath.

---

## 7. API Client, `sessionStorage` Seen-Bank Tracker & Custom Hooks (`api.ts`, `seenQuestions.ts`, `useBattleSocket.ts`, `useQuizControls.ts`)

### `src/types/api.ts` (`1–246`)
Defines every TypeScript interface matching backend JSON responses:
- Core unions: `Role` (`'USER' | 'ADMIN'`), `Difficulty` (`'EASY' | 'MEDIUM' | 'HARD'`), `Category` (`'SCIENCE' | 'TECH' | 'HISTORY' | 'GEOGRAPHY' | 'SPORTS' | 'GENERAL' | 'ENTERTAINMENT'`), `PracticeStatus`, `BattleStatus`, `RoomEventType`.
- Auth/User DTOs: `AuthResponse`, `UserResponse`, `LoginRequest`, `RegisterRequest`.
- Question DTOs: `QuestionResponse`, `QuestionCreateRequest`, `QuestionUpdateRequest`, `QuestionCsvImportResponse`, `QuestionSummaryResponse`.
- Practice DTOs: `PracticeStartRequest`, `PracticeAnswerRequest`, `PracticeSessionResponse`, `PracticeQuestionView`, `CategoryStatResponse`.
- Battle DTOs: `BattleCreateRequest`, `BattleStateResponse`, `BattleParticipantView`, `BattleQuestionView`, `BattleAnswerReviewView`, `RoomEventMessage`, `AnswerSubmissionAck`, `ErrorMessage`.

### `src/services/api.ts` (`1–172`)
- **Constants & Custom Error ([`L20-L33`](../frontend/src/services/api.ts#L20-L33)):** `TOKEN_STORAGE_KEY = 'qr_jwt_token'`, `API_BASE_URL = import.meta.env.VITE_API_BASE_URL ?? ''`, and `ApiError(status, message, fieldErrors)`.
- **Core Request Executor — `apiFetch<T>` ([`L52-L85`](../frontend/src/services/api.ts#L52-L85)):**
  1. Reads `localStorage.getItem(TOKEN_STORAGE_KEY)` and attaches `Authorization: Bearer <token>` if present.
  2. Checks `!(options.body instanceof FormData)` at [`L59`](../frontend/src/services/api.ts#L59): for normal JSON bodies, sets `Content-Type: application/json`; for CSV file uploads (`FormData`), **omits** `Content-Type` so the browser sets `multipart/form-data; boundary=...` automatically.
  3. Sends `fetch("${API_BASE_URL}${path}", ...)` with **no forced request timeout** — deliberately allowing dormant cloud backends (`30–50s` cold start) to finish waking up cleanly rather than aborting valid login/session-restore calls prematurely.
  4. On `response.status === 401` for non-`/api/auth/` paths ([`L73`](../frontend/src/services/api.ts#L73)), notifies `unauthorizedListener` (`AuthContext.logout()`).
  5. Parses structured Spring error JSON (`{ message, fieldErrors }`) into `throw new ApiError(...)`.
  6. Returns `undefined as T` when `response.status === 204` ([`L81`](../frontend/src/services/api.ts#L81)), otherwise parses JSON.
- **Typed Domain Modules:**
  - `authApi` ([`L87-L95`](../frontend/src/services/api.ts#L87-L95)): `health()`, `login()`, `register()`, `me()`, `logout()`.
  - `questionApi` ([`L97-L116`](../frontend/src/services/api.ts#L97-L116)): `summary()`, `listAll()`, `create()`, `update()`, `delete()`, `importCsv(file)`.
  - `practiceApi` ([`L118-L139`](../frontend/src/services/api.ts#L118-L139)): `start(body)`, `getSession(id)`, `submitAnswer(id, body)`, `nextQuestion(id)`, `stats()`.
  - `battleApi` ([`L141-L172`](../frontend/src/services/api.ts#L141-L172)): `listRooms()`, `create(body)`, `join(code)`, `getState(code)`, `toggleReady(code)`, `start(code)`, `submitAnswer(code, body)`, `nextQuestion(code)`, `leave(code)`, `cancel(code)`.

### `src/services/seenQuestions.ts` (`1–111`) — Why `sessionStorage` + Legacy Purge?
Players do not want repeated questions across consecutive games in the same study/play tab, yet storing seen IDs forever in PostgreSQL wastes database rows and storing them forever in `localStorage` leaves stale leftovers after a user closes their browser tab. Quiz Royale resolves this cleanly on the frontend:
- **Tab-Scoped Bucket (`sessionStorage`):** `KEY_PREFIX = 'qr_seen_questions_'` + user key (`makeSeenBucketKey` [`L24-L29`](../frontend/src/services/seenQuestions.ts#L24-L29)) stores up to **`MAX_RECORDED_GAMES = 25`** recent games' question IDs inside **`window.sessionStorage`** ([`writeState`](../frontend/src/services/seenQuestions.ts#L47-L53)).
- **Browser Auto-Cleanup:** When the user closes the browser tab, the browser itself destroys `sessionStorage` immediately — freeing user storage without needing any unload listener.
- **Why Purge `localStorage` Keys Too (`removeKeysByPrefix` [`L15-L22`](../frontend/src/services/seenQuestions.ts#L15-L22)):** Earlier app builds used `localStorage` for `qr_seen_questions_*`. Reading via `readState` ([`L31-L45`](../frontend/src/services/seenQuestions.ts#L31-L45)) or calling `clearSeenQuestionIds()` ([`L99-L111`](../frontend/src/services/seenQuestions.ts#L99-L111)) wipes BOTH `sessionStorage` AND any legacy `localStorage` keys prefixed with `qr_seen_questions_`.
- **When Sent & Synced:** `DashboardPage` / `PracticePage` pass `excludeQuestionIds: getSeenQuestionIds(userKey, category, difficulty)` ([`L55-L64`](../frontend/src/services/seenQuestions.ts#L55-L64)) when starting a match; once questions load, `recordSeenQuestionIds(...)` ([`L71-L97`](../frontend/src/services/seenQuestions.ts#L71-L97)) records the received IDs into the tab's rolling 25-game list.

### `src/services/useBattleSocket.ts` (`1–190`)

```mermaid
stateDiagram-v2
    [*] --> disconnected
    disconnected --> connecting : "enabled = true + valid JWT"
    connecting --> connected : "STOMP CONNECTED frame + 3 subscriptions active"
    connecting --> reconnecting : "Initial connect failure"
    connected --> reconnecting : "Network drop or navigator offline event"
    reconnecting --> connected : "2500ms retry succeeds + REST catch-up sync"
    connected --> error : "STOMP ERROR frame from broker"
    connected --> disconnected : "Room ends or component unmounts (deactivate)"
```

Line-by-line behavior of [`useBattleSocket.ts`](../frontend/src/services/useBattleSocket.ts#L1-L190):
1. **`buildWsUrl()` ([`L16-L31`](../frontend/src/services/useBattleSocket.ts#L16-L31)):** Checks `import.meta.env.VITE_WS_URL` first; if omitted, derives `wss://` or `ws://` automatically from `API_BASE_URL` or `window.location.host + '/ws'`.
2. **Callback Refs ([`L44-L49`](../frontend/src/services/useBattleSocket.ts#L44-L49)):** Stores `onEventRef`, `onAckRef`, and `onWsErrorRef` in `useRef`. **Why?** React re-creates handler closures on every render; passing inline callbacks directly to the `useEffect` dependency array would tear down and reconnect the WebSocket TCP socket every time a countdown digit changes! Using refs keeps the socket alive while always invoking the latest state closures.
3. **Reconnect Noise Prevention ([`L58-L87`](../frontend/src/services/useBattleSocket.ts#L58-L87)):** Uses `isDisposed`, `hadConnectedOnce`, `reconnectWarnTimer` (**`1500ms`** debounce so micro-blips do not flash a false offline warning), `navigator.onLine`, and a `window.addEventListener('offline', ...)` listener so disabling Chrome DevTools network immediately flips status to `reconnecting`.
4. **STOMP `Client` Configuration ([`L89-L96`](../frontend/src/services/useBattleSocket.ts#L89-L96)):**
   - `brokerURL: buildWsUrl()`
   - `connectHeaders: { Authorization: "Bearer ${token}" }` (verified on server by `JwtStompAuthInterceptor` during `STOMP CONNECT`)
   - `reconnectDelay: 2500`
   - `heartbeatIncoming: 10000`, `heartbeatOutgoing: 10000`
5. **Three Active Subscriptions on `onConnect` ([`L103-L121`](../frontend/src/services/useBattleSocket.ts#L103-L121)):**
   - `/topic/room/${roomCode}` -> parses `RoomEventMessage` -> `onEventRef.current(payload)`
   - `/user/queue/battle` -> parses `AnswerSubmissionAck` -> `onAckRef.current(payload)`
   - `/user/queue/errors` -> parses `ErrorMessage` -> `onWsErrorRef.current(payload)`
6. **Command Publishers ([`L150-L187`](../frontend/src/services/useBattleSocket.ts#L150-L187)):**
   - `sendReady(ready: boolean)` -> publishes JSON `{ ready }` to `/app/battle/${roomCode}/ready`
   - `sendStart()` -> publishes `{}` to `/app/battle/${roomCode}/start`
   - `sendAnswer(questionIndex, selectedOption)` -> publishes JSON to `/app/battle/${roomCode}/answer`

### `src/services/useQuizControls.ts` (`1–100`)
- **`useQuizHotkeys` ([`L8-L43`](../frontend/src/services/useQuizControls.ts#L8-L43)):** Ignores shortcut keys when `ctrlKey`, `metaKey`, `altKey` are held or when focus is inside an `<input>`, `<textarea>`, or `<select>`. Maps `'a'–'d'` / `'1'–'4'` -> `onSelectOption('A'–'D')` and `'Enter'` -> `onNext()`.
- **`useSerializedStepQueue` ([`L49-L100`](../frontend/src/services/useQuizControls.ts#L49-L100)):** Chains asynchronous background step saves sequentially (`queueRef.current = queueRef.current.then(task)`), tracks live count (`pendingCountRef`) and generation (`generationRef`) via `resetQueue()`, `hasPending()`, `getGeneration()`, `awaitQueue()`, and `enqueueStep(task)`.
  - **Why this exists:** Clicking `Next Question` advances the UI **instantly (`0ms`)** to the already-loaded `questions[currentIndex + 1]` card while `enqueueStep` persists the answer + `next` call to Spring Boot in guaranteed strict order in the background. On the final question, `awaitQueue()` waits cleanly until every background mutation completes before displaying authoritative results.

---

## 8. Every Page Component Line-by-Line

### 1. [`AuthPage.tsx`](../frontend/src/pages/AuthPage.tsx#L1-L354) — Authentication & Role Portal
- **Password Policy Parity ([`getPasswordChecks`, `L9-L25`](../frontend/src/pages/AuthPage.tsx#L9-L25)):** Evaluates the exact same 4 rules enforced by Spring Boot's `PasswordPolicy`: `>= 8` characters, uppercase `A–Z`, lowercase `a–z`, and digit `0–9`. Live UI checklist indicators render on [`L292-L320`](../frontend/src/pages/AuthPage.tsx#L292-L320) during Registration mode.
- **Portal Toggle ([`portal`, `L32`](../frontend/src/pages/AuthPage.tsx#L32) & [`L176-L209`](../frontend/src/pages/AuthPage.tsx#L176-L209)):** Switches cleanly between standard `'PLAYER'` login/register and `'ADMIN'` sign-in (with server-role enforcement check when an admin tab sign-in uses non-admin credentials).
- **Submit & Errors ([`handleSubmit`, `L46-L81`](../frontend/src/pages/AuthPage.tsx#L46-L81)):** Invokes `login()` or `register()`, extracts field-level validation messages (`ApiError.fieldErrors`) or top-level error messages, and routes cleanly to `redirectTo` (default `/`).
- **Layout & Accessibility:** Marketing/capability hero (`L85–148`), password visibility eye toggle (`L269–287`), Login/Register mode switcher (`L334–349`).

### 2. [`DashboardPage.tsx`](../frontend/src/pages/DashboardPage.tsx#L1-L363) — Arena Lobby & Host Builder
- **Initial Load ([`loadArena`, `L56-L67`](../frontend/src/pages/DashboardPage.tsx#L56-L67)):** Fetches `battleApi.listRooms()` and `questionApi.summary()` concurrently via `Promise.all`.
- **Join by Room Code ([`handleJoinCode`, `L73-L87`](../frontend/src/pages/DashboardPage.tsx#L73-L87)):** Trims/uppercases the 6-character code, calls `battleApi.join(code)`, and navigates directly to `/battle/${code}`.
- **Host Battle Builder ([`handleCreateBattle`, `L89-L107`](../frontend/src/pages/DashboardPage.tsx#L89-L107)):** Configurable category (`null` for Mixed or specific `Category`), difficulty (`null` or `EASY|MEDIUM|HARD`), question count (`L20–34` presets), duration per player, and attaches `excludeQuestionIds: getSeenQuestionIds(...)` before calling `battleApi.create()` and navigating to `/battle/${room.roomCode}`.
- **Sections:** Join/Host split builder ([`L143-L269`](../frontend/src/pages/DashboardPage.tsx#L143-L269)), Live Open Lobbies feed with Join/Resume actions ([`L273-L332`](../frontend/src/pages/DashboardPage.tsx#L273-L332)), and How Battle Mode Works rules overview ([`L334-L358`](../frontend/src/pages/DashboardPage.tsx#L334-L358)).

### 3. [`PracticePage.tsx`](../frontend/src/pages/PracticePage.tsx#L1-L773) — Solo Timed Practice Hub, Play & Review
- **Helpers ([`L31-L49`](../frontend/src/pages/PracticePage.tsx#L31-L49)):** `formatClock(ms)` (`MM:SS` clock string) and `getScoreBadgeClasses(accuracy)` (`>= 80%` emerald, `>= 50%` amber, `< 50%` slate/rose styling).
- **Launch Countdown ([`L51-L75`](../frontend/src/pages/PracticePage.tsx#L51-L75) & [`handleStart`, `L274-L303`](../frontend/src/pages/PracticePage.tsx#L274-L303)):** Calls `Promise.all([practiceApi.start(payload), startCountdown()])` so `<MatchCountdownOverlay>` (`L305–314`) animates `3 -> 2 -> 1` in parallel while Spring Boot selects unseen questions and snapshots the `PracticeSession`. Records newly returned question IDs in `seenQuestions.ts` ([`L108-L114`](../frontend/src/pages/PracticePage.tsx#L108-L114)).
- **Authoritative Hydration ([`applyAuthoritativeSession`, `L96-L118`](../frontend/src/pages/PracticePage.tsx#L96-L118) & [`loadSession`, `L120-L134`](../frontend/src/pages/PracticePage.tsx#L120-L134)):** Normalizes incoming `PracticeSessionResponse`, computes `statsMap` ([`L90-L94`](../frontend/src/pages/PracticePage.tsx#L90-L94)), and synchronizes client state.
- **250ms Clock & Expiry Auto-Finalize ([`L150-L177`](../frontend/src/pages/PracticePage.tsx#L150-L177)):** Ticks remaining time from `session.expiresAt` every `250ms` in an interval, and `350ms` after crossing zero re-fetches `practiceApi.getSession` so Spring Boot finalizes the expired session into `COMPLETED` review mode cleanly.
- **Zero-Delay Navigation ([`handleSelectOption`, `L187-L193`](../frontend/src/pages/PracticePage.tsx#L187-L193), [`handleNext`, `L195-L265`](../frontend/src/pages/PracticePage.tsx#L195-L265) & [`useQuizHotkeys`, `L267-L272`](../frontend/src/pages/PracticePage.tsx#L267-L272)):** Advances local card index immediately on `Next` while pushing `submitAnswer` + `nextQuestion` to `useSerializedStepQueue`; on the final question, awaits queue drain cleanly before rendering the score breakdown.
- **Three Views:**
  1. Hub & Bank Overview ([`L338-L542`](../frontend/src/pages/PracticePage.tsx#L338-L542)): Category question counts, personal historical `statsMap` accuracy bars, and practice setup controls (`3–50` questions, duration, category, difficulty). Note: invalid `:sessionId` error recovery guard sits cleanly above at [`L324-L336`](../frontend/src/pages/PracticePage.tsx#L324-L336).
  2. Active Quiz View ([`L672-L772`](../frontend/src/pages/PracticePage.tsx#L672-L772)): Question progress, `MM:SS` countdown clock, `OPTIONS.map` (`L725`) keyboard-hinted answer tiles (`A–D` / `1–4`), and Next/Finish action.
  3. `COMPLETED` Review View ([`L544-L670`](../frontend/src/pages/PracticePage.tsx#L544-L670)): Score, accuracy badge, and per-question answer breakdown with correct answers and explanations.

### 4. [`BattleRoomPage.tsx`](../frontend/src/pages/BattleRoomPage.tsx#L1-L1168) — Real-Time Multiplayer Arena
- **Identity & Visual Helpers ([`L44-L147`](../frontend/src/pages/BattleRoomPage.tsx#L44-L147)):** Deterministic avatar/accent palettes (`USER_THEMES`, `getUserTheme`), `formatOrdinal`, `formatClock`, `formatDurationLabel`, rank icons (`renderRankIcon`), `getScoreBadgeClasses`, and top-3 `getPodiumCardClasses`.
- **State Sync & Seen Tracking ([`syncFromState`, `L202-L265`](../frontend/src/pages/BattleRoomPage.tsx#L202-L265) & [`loadRoom`, `L267-L281`](../frontend/src/pages/BattleRoomPage.tsx#L267-L281)):** Reconciles REST `BattleStateResponse` into UI state, resets serialized queue on fresh matches, and calls `recordSeenQuestionIds` ([`L238-L244`](../frontend/src/pages/BattleRoomPage.tsx#L238-L244)) for returned battle question IDs.
- **STOMP Wiring & Event Multiplexer ([`socketEnabled`, `L288-L290`](../frontend/src/services/useBattleSocket.ts#L33-L190) / [`BattleRoomPage.tsx`, `L292-L336`](../frontend/src/pages/BattleRoomPage.tsx#L292-L336)):**
  - Socket activates whenever a room code and JWT exist and room status is `LOBBY` or `IN_PROGRESS` (`socketEnabled`).
  - `handleRoomEvent` processes `PARTICIPANT_JOINED`, `PARTICIPANT_READY_CHANGED`, `PARTICIPANT_LEFT`, `PARTICIPANT_DISCONNECTED`, `PARTICIPANT_RECONNECTED`, `HOST_TRANSFERRED`, `MATCH_STARTED`, `PROGRESS_UPDATED`, `MATCH_COMPLETED`, `ROOM_CANCELLED` — triggering room refreshes, event feed entries, toasts (`pushToast` [`L194-L200`](../frontend/src/pages/BattleRoomPage.tsx#L194-L200)), and the `3 -> 2 -> 1` countdown on match start (`beginLaunchSequence`/`stopLaunchSequence` [`L172-L186`](../frontend/src/pages/BattleRoomPage.tsx#L172-L186)).
  - Reconnect catch-up (`L353–360`): whenever `wsStatus === 'connected'`, triggers an automatic REST `loadRoom()` call so any missed broadcast during a brief disconnect is reconciled immediately.
- **250ms Clock + `-800ms` Timeout Safety Fallback ([`L362-L381`](../frontend/src/pages/BattleRoomPage.tsx#L362-L381)):** Counts down remaining time from `room.endsAt`. If `remainingMs <= -800` and no `MATCH_COMPLETED` broadcast arrived yet, automatically triggers `loadRoom()` over REST so the UI switches smoothly to final standings.
- **Lobby Controls ([`L387-L455`](../frontend/src/pages/BattleRoomPage.tsx#L387-L455)):** `handleJoin`, `handleToggleReady`, `handleStartMatch` (triggers STOMP/REST start + launch countdown), `handleLeave`, `handleCancel`.
- **Active Gameplay & Instant Step Queue ([`handleOptionSelect`, `L464-L481`](../frontend/src/pages/BattleRoomPage.tsx#L464-L481), [`handleNextClick`, `L483-L561`](../frontend/src/pages/BattleRoomPage.tsx#L483-L561), [`useQuizHotkeys`, `L563-L578`](../frontend/src/pages/BattleRoomPage.tsx#L563-L578)):** Highlights user choice via `(displayedQuestion.selectedOption ?? selectedOption) === opt` ([`L817`](../frontend/src/pages/BattleRoomPage.tsx#L817)) and queues `submitAnswer` / `nextQuestion` cleanly in order without blocking keyboard or click progression.
- **UI Regions:** Header + live `wsStatus` indicator & copy-code (`L580–583`, `L650–669`), reconnect banner (`L713–717`), `<MatchCountdownOverlay>` (`L606–615`), Lobby roster (`L722–764`), Active question stage (`L766–880`), Completed Podium + Leaderboard + Question Review (`podiumEntries` `L617–618`, `L882–1063`), and Right Rail live progress + activity log (`L1075–1162`).

### 5. [`AdminPage.tsx`](../frontend/src/pages/AdminPage.tsx#L1-L496) — Question Bank & Bulk CSV Manager
- **Catalog & Filters ([`L14-L35`](../frontend/src/pages/AdminPage.tsx#L14-L35), [`loadQuestions`, `L69-L83`](../frontend/src/pages/AdminPage.tsx#L69-L83), [`filteredQuestions`, `L89-L98`](../frontend/src/pages/AdminPage.tsx#L89-L98)):** `useMemo` filters questions instantaneously in memory across text search, category, and difficulty without hammering the backend per keystroke.
- **CRUD Operations ([`L100-L157`](../frontend/src/pages/AdminPage.tsx#L100-L157), modal [`L377-L493`](../frontend/src/pages/AdminPage.tsx#L377-L493)):** `openCreateModal`, `openEditModal`, `handleSave` (creates or updates via `questionApi`), `handleDelete` with confirmation.
- **CSV Import & Template Download ([`handleCsvUpload`, `L159-L174`](../frontend/src/pages/AdminPage.tsx#L159-L174), [`downloadTemplate`, `L176-L195`](../frontend/src/pages/AdminPage.tsx#L176-L195)):** Uploads CSV inside `FormData` to `POST /api/admin/questions/import` and displays detailed per-row import counts (`inserted`, `skippedDuplicates`, `rejectedRows`, and row error reasons). Generates a downloadable valid starter CSV template right in the browser via Blob URL.

### 6. [`SocketTestPage.tsx`](../frontend/src/pages/SocketTestPage.tsx#L1-L146) — Isolated STOMP Ping Diagnostic
- Connects an independent `@stomp/stompjs` `Client` ([`L23-L66`](../frontend/src/pages/SocketTestPage.tsx#L23-L66)) to verify JWT WebSocket authentication outside active battle state:
  - Subscribes to `/topic/pong` and `/user/queue/reply`.
  - Sends test messages to `/app/ping` (public echo) and `/app/ping/private` (server-echoed authenticated principal name).
  - Generates collision-safe React keys on log rows (`Date.now()` + `Math.random()` at [`L35`](../frontend/src/pages/SocketTestPage.tsx#L35) & [`L42`](../frontend/src/pages/SocketTestPage.tsx#L42)) so rapid repeated pings never collide in React's virtual DOM reconciler.
