# 06 — Real-Time Practice & Multiplayer Battle Deep Dive

This guide walks through **how both quiz modes update in real time** from button click to database commit and back:

1. **Solo Practice Mode** — why it does NOT need a WebSocket, how its continuous whole-session timer (`sessionDeadline`, `30s–30m`) works, how 1-click `Next` submits answers without mid-quiz spoilers, what happens when time runs out, and what happens if you hit F5 refresh mid-quiz.
2. **Live Multiplayer Battle Mode** — how REST APIs + WebSockets/STOMP (`/ws`) work together, how STOMP checks your login token, why `256` per-room locks + `TransactionTemplate` protect simultaneous clicks, how self-paced **`Next`** (`POST /next`) + continuous whole-battle timing (`30s–30m`) + flat `+100` scoring + hidden-until-end answers work, how tab disconnects survive a `30s` window, and **full step-by-step 2-player and 4-player worked matches**.

---

## Practice vs. Battle at a Glance

| Feature | Solo Practice Mode | Multiplayer Battle Mode |
|---|---|---|
| **Connection Used** | Normal HTTP requests (`/api/practice/**`) | HTTP REST for lobby setup & `Next` (`POST /next`) + Live STOMP WebSocket (`/ws`) during gameplay |
| **Why this setup** | Only 1 user is playing; React already tracks `sessionDeadline` | Multiple players (2–8) all need instant updates (`MATCH_STARTED`, `PROGRESS_UPDATED`, `PLAYER_DISCONNECTED`, `MATCH_COMPLETED`) pushed at the same time |
| **Who controls the clock** | Server saves ONE whole-session `sessionDeadline` (`30s–30m` for `TIMED`); `PracticeService` checks `now.isAfter(deadline)` | Server saves ONE whole-battle `matchDeadline` (`30s` up to `30m`, never pauses) AND runs a background timer (`ScheduledExecutorService`) that locks all players' scores when time hits `0` |
| **Question advancement** | Instant option toggling (`0ms`) + `Next` (`POST /api/practice/{id}/next` locks choice & advances), up to `50` questions | Instant option toggling (`0ms`, zero auto-lock) + `Next` (`POST /api/battle/rooms/{code}/next` `{ selectedOption }` locks choice & advances), up to `50` questions |
| **Browser clock UI** | Runs every `250ms` measuring `new Date(sessionDeadline).getTime() - Date.now()` (`mm:ss`) | Same `250ms` deadline check against `room.matchDeadline` (`mm:ss`) inside `BattleRoomPage` |
| **Simultaneous clicks** | Only 1 user owns the session, so normal `@Transactional` keeps it safe | `LOCK_STRIPES = 256` per-room locks (`synchronized (lock)`) commit SQL via `TransactionTemplate` first, then send STOMP messages outside the lock |
| **Points** | `+1` per right answer (`0` on wrong or unanswered), hidden until `COMPLETED` | Flat `+100` per right answer (`0` on wrong/unanswered), masked as `0` until `MATCH_COMPLETED`; ties break on `totalResponseTimeMs ASC` then `joinedAt ASC` |
| **Keeping answers secret** | `PracticeQuestionView` hides `correctOption`, `explanation`, `correct`, and `score` until `COMPLETED` (even inside `questions[]`) | `BattleQuestionView` omits `correctOption` & `explanation` (even inside `questions[]`); acks/leaderboard hide right/wrong & scores live, unlocking `review[]` only when `COMPLETED` |

---

## Part 1 — How Solo Practice Works in Real Time

### Why Solo Practice Doesn't Need a WebSocket

In solo practice, nobody else is waiting on your screen — only you need to see the continuous session countdown and your next question. So instead of keeping an open WebSocket, the server creates one continuous end timestamp (`sessionDeadline`) and checks it whenever you open or click Next!

### Backend Rules ([PracticeService.java](../backend/src/main/java/com/quizroyale/quiz_royale/services/practice/PracticeService.java))

1. **Starting (`startSession`, `Lines 48–103`):**
   - Deletes any previously `COMPLETED` Practice sessions owned by `currentUser` (`Lines 62–67`) so at most 1 active/review session stays in SQL.
   - Loads matching questions by subject/difficulty, runs `QuestionService.selectQuestionsWithExclusions` (`Lines 69–73`) using client `excludeQuestionIds` so unseen questions appear first before wrapping randomly once exhausted, and takes `questionCount` (`1`–`50`).
   - Copies them into `practice_questions` snapshot rows so admin edits or deletes later never break active sessions.
   - In `TIMED` mode, uses `durationSeconds` (`30s`, `1m`, `3m`, `5m`, `10m`, `30m`; default `180s` = `3` minutes) and saves one continuous `sessionDeadline = Instant.now().plusSeconds(durationSeconds)`. In `UNTIMED` mode, `sessionDeadline` stays `null`.
   - Sends back `PracticeSessionResponse` with `score = 0`, `review = []`, `correctOption = null`, `explanation = null`, and spoiler-free `questions[]` (`questionId` included for `seenQuestions.ts`).

2. **1-Click Submitting & Advancing (`nextQuestion`, `Lines 153–196`):**
   - Verifies you own the session (`403` if another user tries opening it).
   - Calls `finalizeExpiredSessionIfNeeded(session, now)` (`Lines 244–256`):
     - Checks `mode == TIMED && sessionDeadline != null && now.isAfter(sessionDeadline)`.
     - **If the whole-session timer already ran out:** marks all remaining unanswered questions `timedOut = true, correct = false`, closes the session (`COMPLETED`), and returns the full unlocked `review[]` immediately without scoring late clicks!
   - **If time is still left (or `UNTIMED`):** Records `selectedOption`, updates `UserCategoryStats`, increments `session.score` silently in SQL (still masked as `0` in `IN_PROGRESS` JSON!), and moves straight to `currentQuestionIndex + 1` while `sessionDeadline` keeps ticking continuously! On the last question, closes as `COMPLETED` and unlocks scores + full explanations.
   - *(Direct `POST /api/practice/{id}/answer` at `Lines 106–151` also records a pick silently with duplicate `409` protection without spoiling right/wrong or explanations.)*

3. **Auto-Finalizing Fetches & Cleanup (`getSession`, `Lines 199–205`; `Lines 284–318`):**
   - `getSession` is marked `@Transactional` so calling `GET /api/practice/{id}` after `sessionDeadline` expired saves `status = COMPLETED` to SQL and immediately unlocks scores & `review[]`.
   - Signing out (`POST /api/auth/logout` -> `cleanupSessionsOnLogout`) or leaving stale sessions behind triggers background `@Scheduled cleanupStalePracticeSessions` (`60m` completed / `120m` abandoned TTL) while preserving cumulative stats in `user_category_stats`.

### Frontend `3 -> 2 -> 1` Launch, `250ms` Timer & 1-Click Next ([PracticePage.tsx](../frontend/src/pages/PracticePage.tsx) + [MatchCountdownOverlay.tsx](../frontend/src/components/MatchCountdownOverlay.tsx))

1. **Concurrent `3 -> 2 -> 1` Launch Screen (`Lines 74, 274–313`):**
   Clicking Begin or Quick Drill starts `useLaunchCountdown()` (`550ms` per step) in `Promise.all([practiceApi.start(...), startCountdown()])`. Showing `<MatchCountdownOverlay />` lets backend unseen-first selection complete smoothly behind `3 -> 2 -> 1` (and errors cancel the countdown immediately).
2. **Continuous `250ms` `mm:ss` countdown (`Lines 150–177`):**
   ```ts
   const diffMs = deadlineMs - Date.now();
   const nextSec = Math.max(0, Math.ceil(diffMs / 1000));
   ```
   Measuring against real clock time (`Date.now()`) every `250ms` ensures switching tabs never throws off the remaining time. When `diffMs <= 0`, `PracticePage` awaits any pending background save (`awaitQueue()`), waits `350ms`, and automatically calls `practiceApi.getSession(session.sessionId)` to display the finalized review even if you stayed stuck on Question 1!
3. **During an Active Question ([PracticePage.tsx](../frontend/src/pages/PracticePage.tsx) + [useQuizControls.ts](../frontend/src/services/useQuizControls.ts) + [seenQuestions.ts](../frontend/src/services/seenQuestions.ts)):**
   - Loading an active session idempotently records its `questionId`s into `seenQuestions.ts` (`Lines 108–116`) per `(category, difficulty)` bucket inside `sessionStorage` so repeated draws skip seen questions until exhausted — and closing the tab frees stored IDs automatically.
   - Clicking `A/B/C/D` (or pressing `A–D` / `1–4` keys via `useQuizHotkeys`) highlights your choice purely locally (`0ms`, zero network wait) — you can toggle options freely without auto-locking or spoilers.
   - Clicking **`Next Question`** (or pressing `Enter`) switches immediately (`0ms`) to the next prompt in `session.questions[]` while `useSerializedStepQueue` records & locks `{ selectedOption }` sequentially in the background (`POST /api/practice/{id}/next`), so you cannot go back. On the last question (**`Finish & View Review`**), UI awaits queued saves before unlocking final scores + explanations.
4. **Refreshing the browser mid-quiz (`loadSession`, `Lines 121–135`):**
   - Hitting F5 on `/practice/42` calls `GET /api/practice/42`, reloading your active `currentQuestion` AND server `sessionDeadline` (or opening `COMPLETED` review directly if time ran out while away!).

### Worked Timed Practice Example (1 Player: `alice`)

| World Clock | What `alice` Does | Request & Reply Highlights | Screen State After |
|---|---|---|---|
| `10:00:00Z` | Clicks **Begin Practice Session** (`OOPS`, `TIMED`, `2Q`, `3m`) | `POST /api/practice/start` -> `201`: `{ sessionId: 42, currentQuestionIndex: 0, sessionDeadline: "10:03:00Z", score: 0, review: [], currentQuestion: { questionNumber: 1, correctOption: null } }` | Starts `250ms` clock showing `03:00`; score & explanations hidden |
| `10:00:08Z` | Presses `B` then `Enter` (**Next Question**) | `POST /api/practice/42/next` `{ selectedOption: "B" }` -> `200`: `{ status: "IN_PROGRESS", currentQuestionIndex: 1, answeredCount: 1, score: 0, sessionDeadline: "10:03:00Z", review: [], currentQuestion: { questionNumber: 2, correctOption: null } }` | Saves Q1 right pick silently; moves cleanly to Q2 on same `02:52` clock |
| `10:03:01Z` | Clock hits `00:00` while reading Q2! | Auto-fetch `GET /api/practice/42` -> `200`: `isSessionExpired` = `true`; Q2 stays `answered: false, timedOut: true`; `{ status: "COMPLETED", score: 1, accuracyPercentage: 50, review: [...] }` | Practice Complete review unlocks Score `1/2` (`50%`), Q1 `Correct (+1)`, Q2 `Unanswered (Time Expired)`, plus options & explanations for both! |

---

## Part 2 — How WebSockets & STOMP Connect Browser and Server

In a multiplayer battle, the server has to push updates simultaneously to 2–8 screens whenever *anyone* joins, gets ready, answers, drops Wi-Fi, or when time hits zero.

### STOMP Channels Setup ([WebSocketConfig.java](../backend/src/main/java/com/quizroyale/quiz_royale/config/WebSocketConfig.java#L47-L67))

| Setting | Value | Plain Purpose |
|---|---|---|
| **Connection endpoint** | `/ws` (`Line 50`) | WebSocket door (`ws://localhost:8080/ws` or `wss://.../ws`), allowed only for origins in `allowedOriginPatterns` |
| **Server-to-Client prefixes** | `/topic`, `/queue` (`Line 57`) | `/topic/...` broadcasts to everyone subscribed (e.g. a room); `/queue/...` delivers to one specific player |
| **Client-to-Server prefix** | `/app` (`Line 59`) | Any frame Chrome sends to `/app/...` calls a Java `@MessageMapping` controller function |
| **Per-user prefix** | `/user` (`Line 61`) | Lets `SimpMessagingTemplate.convertAndSendToUser(username, "/queue/battle", ack)` deliver private points only to that user |

### Complete List of Channels in Quiz Royale

| Destination | Who Sends / Receives | Payload | When It Fires |
|---|---|---|---|
| `/app/room/{roomCode}/ready` | Player → Server | `{ "ready": true \| false }` | Guest toggles Ready in the lobby |
| `/app/room/{roomCode}/start` | Host → Server | `{}` | Host clicks Start Match |
| `/app/room/{roomCode}/answer` | Player → Server | `{ "questionNumber": 1, "selectedOption": "B" }` | Player clicks an option during gameplay |
| `/topic/room/{roomCode}` | Server → All Players in Room | `BattleRoomEvent` | Broadcasts `PLAYER_JOINED`, `PLAYER_LEFT`, `PLAYER_DISCONNECTED`, `PLAYER_RECONNECTED`, `READY_CHANGED`, `MATCH_STARTED`, `PROGRESS_UPDATED`, `MATCH_COMPLETED`, `ROOM_CANCELLED` |
| `/user/queue/battle` | Server → Submitter Only | `BattleSubmissionAck` | Private confirmation (`accepted`, `questionNumber`, `selectedOption`, `reason`) confirming the pick is saved without spoiling right/wrong before match end |
| `/user/queue/errors` | Server → Sender Only | `{ status, message, timestamp }` | `BattleWebSocketController.@MessageExceptionHandler` sends clean error messages privately |
| `/app/ping` -> `/topic/pong` & `/app/ping/private` -> `/user/queue/reply` | Two-way (Client <-> Server) | `PingMessage` / `PingResponse` | Used by `/socket-test` (`SocketTestPage.tsx` + `WebSocketPingController.java`) for testing connections |

### How STOMP Login Checks Work ([WebSocketConfig.java#L73-L115](../backend/src/main/java/com/quizroyale/quiz_royale/config/WebSocketConfig.java#L73-L115))

Browsers cannot easily add HTTP `Authorization` headers on standard `new WebSocket()` requests. So:

1. `SecurityConfig` lets the initial `/ws/**` tunnel open (`permitAll()`), restricted by allowed domain origins.
2. `@stomp/stompjs` in [useBattleSocket.ts](../frontend/src/services/useBattleSocket.ts#L91-L93) sends your JWT inside the **STOMP `CONNECT` message**:
   ```ts
   connectHeaders: { Authorization: `Bearer ${token}` }
   ```
3. Spring's `JwtStompAuthInterceptor.preSend()` (`ChannelInterceptor` = pre-routing gatekeeper running before any frame enters a controller or room) checks every incoming STOMP message:
   - Grabs the message headers cleanly using `MessageHeaderAccessor.getAccessor(message, StompHeaderAccessor.class)` (important so the user stays saved on all future messages in that socket!).
   - On `CONNECT`: checks `"Bearer "`, validates JWT via `jwtService.extractUsernameIfValid(token)`, loads `User` from SQL, builds `UsernamePasswordAuthenticationToken(user, null, [ROLE_...])`, and saves `accessor.setUser(authToken)`. Because our `User` implements Java's standard `Principal` interface, `Principal.getName()` inside `@MessageMapping` gives the verified player's username!
   - On `SEND` or `SUBSCRIBE`: blocks right away with `"Unauthenticated STOMP session"` if `accessor.getUser() == null`.

### How `useBattleSocket.ts` Connects & Auto-Recovers ([services/useBattleSocket.ts](../frontend/src/services/useBattleSocket.ts#L33-L190))

1. Chooses WebSocket URL via `buildWsUrl()`: `VITE_WS_URL` -> `VITE_API_BASE_URL` converted to `wss://`/`ws://` -> current page origin + `/ws`.
2. Enables automatic reconnect (`reconnectDelay: 2500` ms) and `10000ms` heartbeats (small automatic keep-alive ping signals sent every `10s` both ways so routers, Wi-Fi gateways, and cloud proxies don't cut off idle lobby/match sockets, and silent disconnects start the `30s` grace timer promptly).
3. Stores `onEvent`, `onAck`, and `onWsError` inside React `useRef` boxes (`Lines 44–49`) so UI re-renders never tear down the active TCP WebSocket connection.
4. Subscribes to all three topics/queues inside `onConnect` (`Lines 100–125`) and uses an `isDisposed` cleanup guard + `1500ms` reconnect warning timer (or immediate `navigator.onLine === false` / `'offline'` event) so normal connection setup, match-end teardown, or brief blips never show false disconnect warnings.
5. **Important reconnect catch-up ([BattleRoomPage.tsx#L345-L361](../frontend/src/pages/BattleRoomPage.tsx#L345-L361)):**
   ```ts
   useEffect(() => {
     if (wsStatus === 'connected' && isParticipant) {
       awaitQueue()
         .then(() => battleApi.joinRoom(normalizedCode))
         .then((s) => syncFromState(s))
         .catch(() => {});
     }
   }, [wsStatus, isParticipant, normalizedCode, awaitQueue, syncFromState]);
   ```
   Every time the socket reaches `'connected'` (including on `MATCH_STARTED` refresh or right after a dropped Wi-Fi auto-reconnect), `BattleRoomPage` awaits any pending local answer save and calls `POST /api/battle/rooms/{code}/join` over REST to fetch the server's up-to-date room state (`matchDeadline`, your own `currentQuestion`, spoiler-free `questions[]`, your locked `selectedOption`, `viewerFinished`, or final `review[]`). Meanwhile, both Host (`handleStartMatch` -> `beginLaunchSequence()`) and Guests (`MATCH_STARTED` event -> `beginLaunchSequence()`) see the `3 -> 2 -> 1` launch countdown (`launchPending` keeps quiz hotkeys locked until launch finishes!).

---

## Part 3 — Inside the Live Battle Engine ([BattleService.java](../backend/src/main/java/com/quizroyale/quiz_royale/services/battle/BattleService.java))

### Why Both `Practice` and `Battle` Timers Are Always Checked by the Server

When docs say `"server-authoritative timers"`, it simply means: the **server clock decides**, never the user's browser clock. Someone could open Chrome DevTools and pause JavaScript or fake a slower clock locally, so `PracticeService` saves a whole-session `sessionDeadline` and `BattleService` saves a whole-battle UTC `matchDeadline` on the backend and compares `Instant.now().isAfter(deadline)` before accepting picks or `Next` clicks. The browser's `250ms` timer is only a visual countdown for the player.

### 1. Creating Safe Room Codes (`Lines 63–64, 1379–1391`)

Picks 6 random characters from `ABCDEFGHJKLMNPQRSTUVWXYZ23456789` (leaves out lookalike characters `0`, `O`, `1`, `I`) using `SecureRandom` and checks the DB (`existsByRoomCode`) so codes never collide.

### 2. Per-Room Locks (`LOCK_STRIPES = 256`, `Lines 66, 87, 112–114, 1176–1178`)

```java
private Object lockFor(String code) {
    return lockStripes[Math.floorMod(code.hashCode(), LOCK_STRIPES)];
}
```

- All actions for room `K7M2P9` grab the same lock object, so two simultaneous `submitAnswer` / `advanceQuestion` clicks (or the battle deadline timer firing at the exact same millisecond) wait in line and run strictly one after another — never double-completing the room or overwriting scores.
- Meanwhile, players in room `A4B7C2` map to a different lock object and run freely without waiting behind room `K7M2P9`.

### 3. Lock -> Save SQL -> Unlock -> Send Messages (`TransactionTemplate`)

Every room update follows one strict order:
1. Acquire `synchronized (lock)`
2. Run `transactionTemplate.execute(...)` -> DB edits **finish committing** to H2/PostgreSQL BEFORE leaving the lock!
3. Release `synchronized (lock)`
4. Call `publishEvents(outboundEvents)` and schedule/cancel timers

Why not simply put `@Transactional` on the method? Because `@Transactional` commits **after** returning from the method — which would open `synchronized (lock)` *before* the DB saved changes! Using `TransactionTemplate` inside `synchronized` guarantees SQL commits before another thread or WebSocket listener reads the DB.

### 4. Why WebSockets Need Background Daemon Timer Threads (`Lines 82–86, 117–120, 718–742, 901–987`)

- **Why background timer threads are used here (and why `4` threads supports many rooms):** Normally Spring WebMVC runs Java code on Tomcat's reusable HTTP worker pool *only while processing a request* — and open idle WebSocket connections themselves hold **`0` worker threads** because Tomcat's NIO `Poller` watches silent sockets passively until a STOMP frame actually arrives or leaves. In a real-time WebSocket battle, however, a `30s–30m` continuous room deadline or a `30`-second disconnect grace window must fire **even if every player sits completely silent on Question 1**. `Executors.newScheduledThreadPool(4, ...)` (`Lines 82–86`) creates `4` reusable background timer threads named `"battle-scheduler"`. Pending `ScheduledFuture` deadlines sit inside the scheduler's delay queue holding **`0` threads** while counting down — so `4` threads does **not** cap active battle rooms at `4`! A scheduler thread wakes briefly **only when a deadline actually reaches zero** to run `completeMatchByTimeout` or disconnect cleanup, then returns to wait for the next due event.
- **What `thread.setDaemon(true)` ("daemon thread") means:** Java treats threads as either **normal (user) threads** (which stop Java from shutting down until they finish) or **daemon threads** (background helper threads that Java automatically shuts down when the main program exits). Marking those `4` `"battle-scheduler"` threads with `thread.setDaemon(true)` (alongside `@PreDestroy shutdownScheduler()` at `Lines 117–120`) guarantees that stopping the server or restarting Docker never hangs waiting for idle battle timer threads.

The scheduler manages two thread-safe `ConcurrentHashMap` registries:
- `activeRoomTimers` (key = `roomCode`): holds the whole-battle countdown (`matchDeadline -> completeMatchByTimeout`). Cancelled immediately by `cancelRoomTimer(code)` if every connected player finishes all questions via `Next` early, host cancels, or all players leave.
- `disconnectTimers` (key = `roomCode + ":" + username`): holds the `30s` reconnect countdown (`disconnectGraceSeconds`) when a player loses all open WebSocket connections. Cancelled if they return within `30s`.

### 5. Flat Scoring & 3-Step Ranking Tie-Breaker (`Lines 65, 679–716, 1273–1318`)

For every accepted answer submitted before `matchDeadline`:

```java
long elapsedMs = (qStart != null) ? Math.max(0L, Duration.between(qStart, now).toMillis()) : 0L;
boolean isCorrect = (selectedOption == question.getCorrectOption());
int points = isCorrect ? POINTS_PER_CORRECT : 0; // POINTS_PER_CORRECT = 100
```

- Right answer -> **`100` pts** (recorded internally in SQL, hidden from live broadcasts until `MATCH_COMPLETED`).
- Wrong answer or skipped/unreached question when the battle timer runs out -> **`0` pts** (`totalResponseTimeMs` accumulates `elapsedMs` for every submitted answer).
- **Leaderboard ranking order (`sortFinalStandings`, `Lines 1273–1280`):**
  1. Highest `score` (`DESC`)
  2. Lowest cumulative answer time `totalResponseTimeMs` (`ASC`)
  3. Earliest room join time `joinedAt` (`ASC`)

### 6. Multiple Tabs, Self-Paced `Next` & `30s` Grace Window (`Lines 589–677, 774–989, 1180–1185`)

- **Multiple browser tabs (`userActiveSessions`):** Stores every open STOMP `sessionId` per username. Closing a spare tab removes one ID; as long as another tab is still open (`!sessions.isEmpty()`), you stay `connected = true`.
- **Self-Paced `Next` & early completion (`advanceQuestion`, `Lines 589–677`):** Clicking **`Next`** moves **only you** (`participant.currentQuestionIndex + 1`) — never touching rivals. When you click `Next` after your last question (`currentOrder + 1 == questionCount`), your `finished` becomes `true`. `hasEveryConnectedPlayerFinished` (`Lines 1180–1185`) checks `connected == true` users ONLY (`connected.stream().allMatch(BattleParticipant::isFinished)`), so 1 dropped offline player never blocks finished online players!
- **Last tab closes (`Lines 860–909`):** Sets `connected = false`, broadcasts `PLAYER_DISCONNECTED`, and schedules `handleDisconnectGraceExpired` after `30s`.
- **When `30s` expires (`Lines 922–989`):**
  - If still in `WAITING` lobby: removes the missing player (hands host to another player if needed, or cancels an empty room).
  - If `IN_PROGRESS`: promotes another connected host (`promoteConnectedHostInProgress`), cancels match (`ROOM_CANCELLED`) if 0 connected players remain, otherwise checks `hasEveryConnectedPlayerFinished` in case remaining online players already finished.

### 7. The 7-Step Guard Checklist Inside `submitAnswer()` (`Lines 486–574`)

Every STOMP `/app/room/{code}/answer` frame passes through these ordered checks before saving an answer (sending a private `BattleSubmissionAck(accepted: false, reason: ...)` to `/user/queue/battle` if anything fails):

1. **Valid input (`Lines 488–497`):** Checked before locking — rejects missing `selectedOption` or `questionNumber < 1`.
2. **Room & user exist (`Lines 508–513`):** Inside `synchronized (lockFor(code))` + `TransactionTemplate`, verifies both caller and room exist (`"Room or user not found"`).
3. **Match active (`Lines 514–516`):** Rejects if `room.status != IN_PROGRESS` (`"Match is not in progress"`).
4. **Before whole-battle deadline (`Lines 517–520`):** Checks `now.isAfter(room.getMatchDeadline())` — if time expired, finalizes scores for everyone immediately!
5. **In this room & still playing (`Lines 522–530`):** Verifies `battle_participants` row and `!participant.isFinished()`.
6. **Active question for that player (`Lines 532–542`):** Checks `request.questionNumber() - 1 == participant.getCurrentQuestionIndex()` (`"Question is not your active question"`).
7. **First answer only (`Lines 544–550`):** Checks `existsByBattleQuestionIdAndUserId` (backed by DB `@UniqueConstraint`) and blocks duplicates (`"Duplicate submission: you already answered this question"`).

### 8. Cancelling, Safe Leaving & Automatic DB Cleanup (`Lines 276–390, 991–1089`)

- **Host cancels (`cancelRoom`, `Lines 357–390`):** Host only (`403` otherwise); stops room timer (`cancelRoomTimer`), sets `CANCELLED`, clears `matchDeadline`, and broadcasts `ROOM_CANCELLED`.
- **Leaving & viewerless cleanup (`leaveRoom`, `Lines 276–355`):** If `WAITING` reaches `0` players (or `IN_PROGRESS` reaches `0` connected players), cancels timers and closes as `CANCELLED` — otherwise passes host smoothly to another connected player (or completes early if remaining connected players all finished). Once `COMPLETED`/`CANCELLED`, each leaving viewer (`Back to Hub`) marks `connected = false` and triggers `deleteRooms` the moment zero connected viewers remain.
- **Logout & `@Scheduled` fallback (`Lines 991–1089`):** `handleUserLogout` disconnects logged-out viewers from finished rooms without disturbing other active viewers, while `@Scheduled cleanupStaleBattleRooms` (`app.cleanup.interval-ms=900000`) deletes stale finished/cancelled (`30m`) and waiting (`120m`) rooms plus `battle_answers` under per-room locks.
- **Exception-safe background timers:** `safeCompleteMatchByTimeout`, `safeHandleDisconnectGraceExpired`, and `scheduleMatchTimeout` catch `Exception` inside their lambdas so an unexpected glitch never terminates a background timer thread.

### 9. Broadcast Isolation (`buildStateResponse`, `SubmissionOutcome` & Frontend State Merging)
- **Why room broadcasts pass `viewerUserId = null` (`BattleService` `Lines 1187–1271`):** Because players move through questions independently via `Next`, Alice could be reading Question #3 while Bob is on Question #1. Shared broadcasts sent to `/topic/room/{code}` pass `viewerUserId = null` so `currentQuestion` stays `null` and `review` stays `[]`. Each player's private question and post-match `review[]` come strictly from direct REST responses (`getRoom`, `joinRoom`, `advanceQuestion`) where `viewerUserId = currentUser.getId()`.
- **How `BattleRoomPage` protects local question state (`Lines 292–336`):** When a broadcast `BattleRoomEvent` arrives updating `leaderboard`, React merges `ev.room` into local state while preserving `questions[]`, your active `currentQuestion`, `viewerFinished`, and `review` so rival progress ticks never overwrite your screen (and `syncFromState` at `Lines 202–265` skips overwriting active picks while `hasPending()` and idempotently records `questionId`s into `seenQuestions.ts`). Meanwhile, `MATCH_COMPLETED`, `ROOM_CANCELLED`, and errors call `stopLaunchSequence()` to cancel any in-flight `3 -> 2 -> 1` countdown cleanly.
- **Returning timer actions safely (`SubmissionOutcome` & `AdvanceOutcome`, `Lines 1393–1409`):** Tiny private Java `record` containers let `TransactionTemplate` return whether a timer expired or should be cancelled so `BattleService` schedules/cancels background tasks *after* leaving `synchronized (lock)`.

---

## Part 4 — Worked Example #1: 2-Player Battle (Self-Paced `Next`, Drop Recovery & Exact Tie-Breaker)

Setup: **Host `alice`** creates room **`A4B7C2`** (`CPP`, `2 questions`, **`30s` battle timer**, `maxPlayers = 2`). **`bob`** joins. *(In a 2-player battle, the final podium shows **`1st`** with a Crown icon and **`2nd`** with a Medal icon — no 3rd card.)*

### Step-by-Step Timeline & Real Payloads

#### 1. Lobby & WebSocket Connect
1. `alice` creates room -> `POST /api/battle/rooms` (`{ category: "CPP", difficulty: "MEDIUM", questionCount: 2, durationSeconds: 30, maxPlayers: 2 }`) -> `201`: `A4B7C2`.
2. `alice`'s `useBattleSocket` connects (`STOMP CONNECT` + `Authorization: Bearer <alice_jwt>`), subscribes to `/topic/room/A4B7C2`, `/user/queue/battle`, `/user/queue/errors`.
3. `bob` joins `A4B7C2` -> `POST /api/battle/rooms/A4B7C2/join` -> server adds `bob` (`host: false, ready: false`), broadcasts `PLAYER_JOINED` to `/topic/room/A4B7C2` -> `alice` sees `2/2 players`.
4. `bob` clicks **Mark Ready** -> `STOMP SEND /app/room/A4B7C2/ready` `{ "ready": true }` -> server broadcasts `READY_CHANGED`. `alice`'s **Start Match Now** button lights up (`allReady = true`).

#### 2. Match Start & Question 1 (`t = 0.0s`, Battle Deadline = `t = 30.0s`)
5. `alice` clicks **Start Match Now** -> `STOMP SEND /app/room/A4B7C2/start` `{}`.
6. Server shuffles 2 `CPP` questions, sets `IN_PROGRESS`, sets `matchDeadline = t0 + 30s`, starts `activeRoomTimers["A4B7C2"]` for `30,000 ms`, broadcasts `MATCH_STARTED` on `/topic/room/A4B7C2`, and both browsers fetch their personalized Q1 via `joinRoom`:
   ```json
   {
     "roomCode": "A4B7C2",
     "status": "IN_PROGRESS",
     "durationSeconds": 30,
     "matchDeadline": "2026-12-01T10:00:30Z",
     "remainingSeconds": 30,
     "viewerFinished": false,
     "currentQuestion": {
       "questionNumber": 1,
       "totalQuestions": 2,
       "questionText": "Which C++ cast removes constness safely only when the underlying object was not originally const?",
       "optionA": "static_cast",
       "optionB": "dynamic_cast",
       "optionC": "const_cast",
       "optionD": "reinterpret_cast",
       "alreadyAnswered": false,
       "selectedOption": null
     }
   }
   ```
7. **`t = 2.0s` — `alice` toggles options freely, then clicks `Next` with `C` (Right):**
   - Option toggling stays purely local in `BattleRoomPage` (`0ms`, zero WebSocket emit, zero auto-lock).
   - **`t = 2.5s`:** `alice` clicks **`Next Question`** (or presses `Enter`) -> `BattleRoomPage` jumps immediately (`0ms`) to Q2 while `useSerializedStepQueue` calls `POST /api/battle/rooms/A4B7C2/next` `{ "selectedOption": "C" }` sequentially in the background!
   - Server records `+100` internal pts (`elapsedMs = 2500`), advances **ONLY `alice`** to Q2 (`bob` stays untouched on Q1), and broadcasts `PROGRESS_UPDATED` (`alice: 1/2 answered`, `score: 0` masked!). *(Legacy STOMP `/app/room/{code}/answer` also stays supported for backwards API compatibility.)*

#### 3. Mid-Round Network Drop & Grace Recovery (`t = 2.5s -> 5.0s`)
8. **`t = 2.5s` — `bob` loses Wi-Fi:**
   - `SessionDisconnectEvent` sets `bob.connected = false`, starts 30s grace timer `disconnectTimers["A4B7C2:bob"]`, and broadcasts `PLAYER_DISCONNECTED` (`"bob disconnected (grace period: 30s)"`).
9. **`t = 5.0s` — `bob`'s socket auto-reconnects (`reconnectDelay: 2500` ms):**
   - `SessionConnectedEvent` cancels `disconnectTimers["A4B7C2:bob"]`, broadcasts `PLAYER_RECONNECTED`.
   - `BattleRoomPage` calls `POST /api/battle/rooms/A4B7C2/join` -> restores `bob` cleanly on **Q1** with **`25s`** remaining on the continuous battle clock (`t0 + 30s`)!
10. **`t = 12.8s` — `bob` picks `C` (Right), clicks `Next`, then finishes Q2 (`A`, Right) at `t = 14.8s`:**
    - Meanwhile `alice` already answered Q2 (`A`, Right, `12,800 ms` spent on Q2 -> `14,800 ms` total) and clicked `Finish Battle` (`viewerFinished = true`, `score = 200` still hidden!).
    - When `bob` clicks **`Finish Battle`** (`POST /next` on Q2), both connected players now have `finished = true` (`2 == 2`)!
    - Server cancels `activeRoomTimers["A4B7C2"]`, unlocks true scores (`200` vs `200`, both `totalResponseTimeMs = 14,800 ms`!), breaks the tie via Tier 3 (`joinedAt ASC` -> `alice` joined first!), and broadcasts `MATCH_COMPLETED`!
    - Both browsers immediately display the **2-column `1st` (Crown) & `2nd` (Medal) podium**, color-themed cards, accuracy-toned scores (`200`), and full `review[]` breakdown with answers and explanations!

---

## Part 5 — Worked Example #2: 4-Player Battle (Conditional 1st/2nd/3rd/4th + Stuck Player Finalized by Continuous Clock)

Setup: **Host `alice`** creates room **`K7M2P9`** (`OOPS`, `2 questions`, **`30s` whole-battle timer**, `maxPlayers = 4`). **`bob`**, **`charlie`**, and **`dave`** join.

### Phase 1 — Getting Ready in Lobby
1. Each `join` saves a `BattleParticipant` row and broadcasts `PLAYER_JOINED`.
2. In `BattleRoomPage`, `allReady = leaderboard.length >= 2 && leaderboard.every((p) => p.host || p.ready)` (`Start` activates only once `bob`, `charlie`, and `dave` are all Ready).
3. `alice` sends `/app/room/K7M2P9/start` -> server locks `lockFor("K7M2P9")`, saves 2 `OOPS` `BattleQuestion`s, sets `matchDeadline = t0 + 30s`, broadcasts `MATCH_STARTED`, and starts the single non-stop 30s clock.

### Phase 2 — Players Progress at Their Own Pace (`t = 0.0s` to `30.0s`)

| Clock | Who | Action | Server Action & Effect |
|---|---|---|---|
| `t = 2.4s` | `bob` | Picks Q1 `B` (Right) -> clicks **`Next`** -> picks Q2 `D` (Right) at `t = 10.4s` -> clicks **`Finish Battle`** | Internal `score = 200` (`totalResponseTimeMs = 10,400 ms`), `finished = true`. Sees waiting screen; `PROGRESS_UPDATED` shows `bob` `2/2` (`score: 0` masked!). |
| `t = 3.6s` | `charlie` | Picks Q1 `A` (Wrong), tries duplicate script `B` for Q1 | `+0` internal pts, `3,600 ms` elapsed. Duplicate rejected privately (`"Duplicate submission..."`). **Never clicks `Next`** — stays stuck reading Q1! |
| `t = 5.2s` | `alice` | Picks Q1 `B` (Right) -> clicks **`Next`** -> picks Q2 `D` (Right) at `t = 11.2s` -> clicks **`Finish Battle`** | Internal `score = 200` (`totalResponseTimeMs = 11,200 ms`), `finished = true`. |
| `t = 7.2s` | `dave` | Picks Q1 `B` (Right) -> clicks **`Next`** to Q2 -> closes Chrome tab at `t = 14.2s` | Internal `score = 100` (`7,200 ms`), `connected = false` (`30s` grace timer). |
| **`t = 30.0s`** | **Server** | **`matchDeadline` expires (`completeMatchByTimeout`)!** | **Even though `charlie` stayed stuck on Q1**, continuous clock hits `0`, locks all scores, ranks `1..4`, sets `COMPLETED`, and sends `MATCH_COMPLETED`! |

### Phase 3 — Final Podium (`> 2` Players: Top-3 Cards + `4th` Row, Rank Icons ONLY on `1st–3rd`)

Because this room had **`4` players (`> 2`)**, `BattleRoomPage` renders the **3-card podium (`1st`, `2nd`, `3rd`)** plus the full **`1st`, `2nd`, `3rd`, `4th`** standings table — and places rank icons **only on ranks `1`, `2`, and `3`**:

| Rank | Icon | Player | Score | Correct | Answered | Total Time | Why |
|---|---|---|---|---|---|---|---|
| **`#1`** | **Crown** | **`bob`** | `200` | `2/2` | `2/2` | `10,400 ms` | Tied `200` with `alice`, wins Tier 2 tie-breaker (`10.4s < 11.2s`) |
| **`#2`** | **Medal** | **`alice`** | `200` | `2/2` | `2/2` | `11,200 ms` | Runner-up |
| **`#3`** | **Award** | **`dave`** | `100` | `1/2` | `1/2` | `7,200 ms` | Answered Q1 right before dropping |
| **`#4`** | *(no icon)* | **`charlie`** | `0` | `0/2` | `1/2` | `3,600 ms` | Stuck on Q1 when 30s battle timer ended — score finalized cleanly |

Later at `t = 44.2s`, `dave`'s `30s` grace timer wakes up, sees the room is already `COMPLETED`, and exits without touching the finished scores. Every player also receives full `review[]` cards showing all 2 questions, correct answers, and explanations!

---

## Testing Real-Time Features on Your Own Laptop

1. **Test basic `/ws` connection:** Sign in, visit `/socket-test` (`SocketTestPage`), confirm green `STOMP Connected`, and test Broadcast (`/app/ping`) + Private (`/app/ping/private`).
2. **Test 2-player & 4-player battles alone:** Open regular Chrome (`alice`) alongside Chrome Incognito / Edge / Firefox windows (`bob`, `charlie`, `dave`) — each browser window keeps its own `localStorage['qr_jwt_token']` so you can play against yourself in real time!
3. **Test mid-match disconnect & recovery:** Start a 2-player game, click **Test Drop & Reconnect** (`simulateDrop()`), watch the amber 30s warning appear in the other player's browser, and watch `@stomp/stompjs` reconnect and restore your question within ~2.5s.
