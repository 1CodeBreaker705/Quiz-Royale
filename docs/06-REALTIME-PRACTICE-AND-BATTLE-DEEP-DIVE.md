# 06 — Real-Time Practice & Multiplayer Battle Engine Deep Dive

> **Who this guide is for:** Engineers studying the exact runtime internals of **Quiz Royale**'s two game modes — timed solo **Practice** (`PracticeService` + `PracticePage`) and synchronized multiplayer **Battle** (`BattleService` + STOMP + `BattleRoomPage`). Every lock stripe, `TransactionTemplate` commit boundary, WebSocket presence tracker, timer, auto-cleanup sweep, leaderboard comparator, and edge case is documented line by line with actual annotated Java/TypeScript code and concrete worked traces. Zero analogies anywhere.
>
> **Previous:** [Testing, Docker & Deployment Guide](./05-DEPLOYMENT-GUIDE.md) · **Start Over:** [Beginner Spring Boot & WebSockets Guide](./00-BEGINNER-SPRINGBOOT-AND-WEBSOCKETS.md)

---

## Table of Contents

1. [Architecture Comparison: Practice (Solo REST) vs Battle (Hybrid REST + STOMP)](#1-architecture-comparison-practice-solo-rest-vs-battle-hybrid-rest--stomp)
2. [Non-Repeating Question Draw & Parallel `3 -> 2 -> 1` Launch Countdown](#2-non-repeating-question-draw--parallel-3---2---1-launch-countdown)
3. [Practice Engine Deep Dive (`PracticeService` `1–324` + `PracticePage` `1–773`)](#3-practice-engine-deep-dive-practiceservice-1324--practicepage-1773)
4. [Worked Trace: 1-Player Timed Practice Session](#4-worked-trace-1-player-timed-practice-session)
5. [Battle Concurrency Engine (`BattleService` `1–1,410`) With Annotated Code](#5-battle-concurrency-engine-battleservice-11410-with-annotated-code)
6. [Disconnect Grace, Multi-Tab Safety, Host Promotion & Leaderboard Ranking](#6-disconnect-grace-multi-tab-safety-host-promotion--leaderboard-ranking)
7. [Worked Traces: 2-Player Match & 4-Player Edge-Case Timeline](#7-worked-traces-2-player-match--4-player-edge-case-timeline)
8. [Live Testing Disconnects & Automated Battle Verification](#8-live-testing-disconnects--automated-battle-verification)

---

## 1. Architecture Comparison: Practice (Solo REST) vs Battle (Hybrid REST + STOMP)

| Dimension | Solo Practice Mode | Multiplayer Battle Mode |
| --- | --- | --- |
| **Server Service** | [`PracticeService.java`](../backend/src/main/java/com/quizroyale/quiz_royale/services/practice/PracticeService.java#L1-L324) | [`BattleService.java`](../backend/src/main/java/com/quizroyale/quiz_royale/services/battle/BattleService.java#L1-L1410) |
| **Frontend Page** | [`PracticePage.tsx`](../frontend/src/pages/PracticePage.tsx#L1-L773) | [`BattleRoomPage.tsx`](../frontend/src/pages/BattleRoomPage.tsx#L1-L1168) |
| **Protocol** | Pure HTTP/HTTPS REST | Hybrid: HTTP REST (`GET`, `/rooms`, `/join`, `/start`, `/next`, `/leave`, `/cancel`) + STOMP (`/app/room/{code}/ready|start|answer`, `/topic/room/{code}`, `/user/queue/battle|errors`) |
| **Entities** | `PracticeSession` + `PracticeQuestion` + `UserCategoryStats` | `BattleRoom` + `BattleParticipant` + `BattleQuestion` + `BattleAnswer` |
| **Concurrency Model** | Single owner per session (`loadOwnedSession`) + `@Transactional` | `256` striped locks (`lockFor`) + `TransactionTemplate` inside `synchronized` + `4`-thread daemon `battle-scheduler` |
| **Match Clock** | Server checks `sessionDeadline` (`DEFAULT_DURATION_SECONDS = 180`); client ticks every `250ms` + `350ms` post-expiry `getSession` probe | Server schedules deadline future on `battle-scheduler` at `matchDeadline`; client ticks every `250ms` + `-800ms` REST `getRoom` fallback probe |
| **Scoring** | `+1` per right answer (`score = 0` masked in `IN_PROGRESS` DTO JSON) | `+100` pts (`POINTS_PER_CORRECT = 100`) per right answer (`score = 0` & `correctAnswers = 0` masked while `IN_PROGRESS`) |
| **UI Step Speed** | Instant `0ms` card jump via `useSerializedStepQueue` (`POST /api/practice/{id}/next`) | Instant `0ms` card jump via `useSerializedStepQueue` (`POST /api/battle/rooms/{code}/next`) |
| **DB Cleanup Policy** | Cleared on next `startSession` (prior `COMPLETED`), `POST /api/auth/logout`, & `15m` `@Scheduled` (`COMPLETED > 60m`, `IN_PROGRESS > 120m`) | Cleared on `leaveRoom`/`logout` once `0` connected viewers remain on finished/cancelled rooms, & `15m` `@Scheduled` (`COMPLETED`/`CANCELLED > 30m`, `WAITING > 120m`, expired deadline `+30m`) |

### Why Battle Uses Hybrid REST + STOMP (and Why Not Pure HTTP Polling or Pure WebSocket)

| Rejected Alternative | Technical Limitation | How Quiz Royale's Hybrid REST + STOMP Avoids It |
| --- | --- | --- |
| **All HTTP Polling (`setInterval GET` every `1s`)** | Hammers the server and SQL database with idle reads every second, adds `0–1s` scoreboard lag, and cannot detect tab drops until long server idle timeouts fire. | `SimpleBroker` pushes `BattleRoomEvent` updates over existing WebSocket connections immediately on state mutations, and Tomcat's NIO `SessionDisconnectEvent` starts the `30s` grace timer right when the TCP socket closes. |
| **All WebSocket (zero REST)** | STOMP `SEND` frames are one-way fire-and-forget messages without direct HTTP response codes or private `Promise<BattleRoomStateResponse>` hydration tied directly to caller actions. | REST executes stateful `createRoom`, `joinRoom`, synchronous `nextQuestion` persistence (returning personalized `questions[]`), and reconnect hydration (`joinRoom` / `getRoom`), while STOMP delivers live fan-out events, optional single-question `/answer` + private `/user/queue/battle` acks, and connection presence monitoring. |

*(Implementation detail: both `PracticePage` and `BattleRoomPage` actively advance through questions via the 1-click `POST .../next` REST endpoint with `{ selectedOption }` inside `useSerializedStepQueue`, while `POST /api/practice/{id}/answer` and STOMP `/app/room/{code}/answer` -> `/user/queue/battle` serve the standalone answer-without-advancing contract tested in integration tests.)*

---

## 2. Non-Repeating Question Draw & Parallel `3 -> 2 -> 1` Launch Countdown

1. **Client Reads Tab-Scoped Exclusions ([`seenQuestions.ts`](../frontend/src/services/seenQuestions.ts#L31-L97)):** Reads up to `MAX_RECORDED_GAMES = 25` recent games per `(userId, category, difficulty)` bucket from `window.sessionStorage` (automatically wiped by the browser on tab close, plus explicitly swept alongside any legacy `localStorage` keys on logout or `>24h` token expiry).
2. **Concurrent Match Start + Launch Overlay:**
   - **Practice ([`PracticePage.tsx` Lines 284–294](../frontend/src/pages/PracticePage.tsx#L284-L294)):** Executes `Promise.all([practiceApi.start(...), startCountdown()])` — showing `MatchCountdownOverlay` (`3 -> 2 -> 1` at `550ms`/step = `1.65s` total) in parallel while Spring Boot runs unseen selection and writes `practice_questions` snapshots.
   - **Battle ([`BattleRoomPage.tsx` Lines 315–317, 413–424](../frontend/src/pages/BattleRoomPage.tsx#L315-L317)):** Host triggers `beginLaunchSequence()` alongside `sendStart(excludeQuestionIds)` (or REST `battleApi.startMatch`). All participants receive `MATCH_STARTED`, launch their `MatchCountdownOverlay`, and call `battleApi.joinRoom(normalizedCode)` underneath to fetch their private spoiler-free `questions[]`.
3. **Unseen-First Algorithm ([`QuestionService.java` Lines 154–192](../backend/src/main/java/com/quizroyale/quiz_royale/services/question/QuestionService.java#L154-L192)):**

```java
// QuestionService.java (Lines 170-191)
Set<Long> excluded = (excludeQuestionIds instanceof Set<Long> s) ? s : new HashSet<>(excludeQuestionIds);
List<Question> unseen = new ArrayList<>();
List<Question> seen = new ArrayList<>();
for (Question q : pool) {
    if (q.getId() != null && excluded.contains(q.getId())) {
        seen.add(q);
    } else {
        unseen.add(q);
    }
}

Collections.shuffle(unseen);
if (unseen.size() >= targetCount) {
    return new ArrayList<>(unseen.subList(0, targetCount));
}

Collections.shuffle(seen);
List<Question> result = new ArrayList<>(targetCount);
result.addAll(unseen);
int remaining = targetCount - result.size();
result.addAll(seen.subList(0, Math.min(remaining, seen.size())));
return result;
```
- **Why this works cleanly:** When enough unseen questions remain in that subject/difficulty, `0` repeats occur. Once a player cycles through the full bank, `seen` supplies remaining slots randomly instead of failing, and `seenQuestions.ts` (`Line 92`: `wrappedToRandom`) detects the overlap and resets that tab bucket cleanly for the next cycle!

---

## 3. Practice Engine Deep Dive (`PracticeService` `1–324` + `PracticePage` `1–773`)

### Complete Practice Lifecycle Diagram

```mermaid
sequenceDiagram
    actor Player
    participant Page as "PracticePage.tsx + useSerializedStepQueue"
    participant API as "PracticeController + PracticeService"
    participant DB as "PostgreSQL / H2"

    Player->>Page: "Select category, difficulty, count + click Begin Practice Session"
    par "Concurrent Countdown & DB Snapshot"
        Page->>Player: "Show MatchCountdownOverlay (3 -> 2 -> 1 at 550ms/step)"
    and "Authoritative Snapshot Creation"
        Page->>API: "POST /api/practice/start (with excludeQuestionIds)"
        API->>DB: "Delete user's prior COMPLETED sessions -> insert PracticeSession + N PracticeQuestion rows"
        API-->>Page: "201 PracticeSessionResponse (all N snapshots, score=0, review=[])"
    end

    Player->>Page: "Select option A-D / 1-4 (0ms local state)"
    Player->>Page: "Click Next Question or press Enter"
    Page->>Player: "Instant 0ms transition to questionPool[displayIndex + 1]"
    Page->>API: "Background queue: POST /api/practice/{id}/next {selectedOption}"
    API->>DB: "Record answer, score silently in DB, increment UserCategoryStats"
    API-->>Page: "200 updated PracticeSessionResponse"

    Note over Page,API: "250ms client ticker reads sessionDeadline; 350ms after 00:00 triggers awaitQueue() + GET /api/practice/{id}"
    Player->>Page: "Finish final question or timer expires"
    Page->>API: "awaitQueue() -> final POST /next or GET /api/practice/{id}"
    API->>DB: "finalizeExpiredSessionIfNeeded / markSessionCompleted -> status = COMPLETED"
    API-->>Page: "200 PracticeSessionResponse (score, accuracyPercentage, review[] with explanations unlocked)"
```

### Annotated Walkthrough of [`PracticeService.java`](../backend/src/main/java/com/quizroyale/quiz_royale/services/practice/PracticeService.java#L1-L324)

- **Defaults & Retention Constants ([`Lines 29–31`](../backend/src/main/java/com/quizroyale/quiz_royale/services/practice/PracticeService.java#L29-L31)):**
  - `DEFAULT_DURATION_SECONDS = 180` (`3` minutes if `TIMED` request omits explicit duration).
  - `COMPLETED_SESSION_TTL = Duration.ofMinutes(60)`; `ABANDONED_SESSION_TTL = Duration.ofMinutes(120)`.
- **`startSession(User currentUser, StartPracticeRequest request)` ([`Lines 48–103`](../backend/src/main/java/com/quizroyale/quiz_royale/services/practice/PracticeService.java#L48-L103)):**
  1. Queries matching questions; throws `400 BAD_REQUEST` if fewer than `questionCount` exist.
  2. Deletes any previous `COMPLETED` sessions owned by `currentUser.getId()` (`Lines 62–67`) so finished drills never linger per user.
  3. Calls `QuestionService.selectQuestionsWithExclusions(...)` (`Lines 69–73`), sets `sessionDeadline = now.plusSeconds(durationSeconds)` for `TIMED` runs (`Lines 79–84`), and copies every selected question into an immutable `PracticeQuestion` snapshot (`Lines 97–99`).
- **`submitAnswer(User currentUser, Long sessionId, PracticeAnswerRequest request)` ([`Lines 106–151`](../backend/src/main/java/com/quizroyale/quiz_royale/services/practice/PracticeService.java#L106-L151)):**
  1. Verifies ownership via `loadOwnedSession(currentUser, sessionId)` (`Lines 224–236` — `404` if missing, `403` if another user owns it).
  2. Runs `finalizeExpiredSessionIfNeeded(session, now)` (`Lines 244–256`): marks unanswered rows `timedOut = true`, `correct = false`, flips `status = COMPLETED`, and clears `sessionDeadline = null`.
  3. Rejects duplicate answers on already-answered questions (`409 CONFLICT`), updates `PracticeQuestion` & `PracticeSession.score` via `recordAnswer` (`Lines 258–275`), and increments lifetime mastery in `UserCategoryStats` (`recordCategoryAttempt` `Lines 317–323`).
- **`nextQuestion(User currentUser, Long sessionId, PracticeAnswerRequest request)` ([`Lines 159–196`](../backend/src/main/java/com/quizroyale/quiz_royale/services/practice/PracticeService.java#L159-L196)):**
  - If `session.getStatus() == COMPLETED`, returns immediately (`Line 167`); if expired, finalizes and returns (`Lines 171–174`).
  - If the active prompt is not yet answered, records `request.selectedOption()` cleanly (`Lines 177–185`), then advances `currentQuestionIndex` or invokes `markSessionCompleted(session, now)` (`Lines 277–281`) on the final question.
- **Queries & Auto-Cleanup (`Lines 199–315`):**
  - `getSession(User currentUser, Long sessionId)` (`Lines 199–205`): auto-finalizes expired timed sessions on load.
  - `getCategoryStats(User currentUser)` (`Lines 208–222`): builds stats across all 9 categories (`@Transactional(readOnly = true)`).
  - `cleanupSessionsOnLogout(Long userId)` (`Lines 284–292`): called by `AuthController.logout` to wipe the user's temporary sessions (`UserCategoryStats` stays intact!).
  - `cleanupStalePracticeSessions()` (`Lines 294–315`): `@Scheduled(fixedDelayString = "${app.cleanup.interval-ms:900000}")` deletes completed runs past `60m` and abandoned runs past `120m` (even when tabs closed without logging out).

---

## 4. Worked Trace: 1-Player Timed Practice Session

| Wall Time | User Action / Event | Server Action (`PracticeSession` #104) | Browser State (`PracticePage.tsx`) |
| --- | --- | --- | --- |
| `00:00.000` | Clicks `Begin Practice Session` (`5` DSA, `TIMED` `180s`, `excludeQuestionIds: [12, 45, 78]`) | `POST /api/practice/start` selects `5` unseen questions, writes `5` `PracticeQuestion` snapshots, sets `sessionDeadline = 00:03:00` | Renders `<MatchCountdownOverlay>` (`3 -> 2 -> 1`, `550ms`/step) while API resolves via `Promise.all` |
| `00:01.650` | Countdown resolves & route navigates `/practice/104` | `status = IN_PROGRESS`, `currentQuestionIndex = 0` | `applyAuthoritativeSession` stores 5 IDs in `sessionStorage` (`p:104`); `250ms` interval reads `sessionDeadline` |
| `00:12.400` | Presses `B` then `Enter` | Background `POST /api/practice/104/next {"selectedOption":"B"}` records right answer silently in DB & increments `DSA` stats | Jumps **instantly (`0ms`)** from Q1 to Q2 via `useSerializedStepQueue` |
| `01:40.000` | Finishes Questions `2..5` rapidly | Index passes `4` -> `markSessionCompleted()` sets `COMPLETED`, `sessionDeadline = null` | Final click runs `await awaitQueue()` then final `nextQuestion`, unlocking score `4/5`, `80.0%`, and `review[]` |
| Logout or `+60m` | Signs out OR `@Scheduled` runs | `PracticeSession` #104 & `5` `PracticeQuestion` rows deleted; `UserCategoryStats` keeps all `+5` attempts | `sessionStorage` seen IDs cleared cleanly |

---

## 5. Battle Concurrency Engine (`BattleService` `1–1,410`) With Annotated Code

In multiplayer rooms, HTTP requests (`joinRoom`, `advanceQuestion`, `leaveRoom`), STOMP inbound threads (`toggleReady`, `startMatch`, `submitAnswer`, `SessionConnectedEvent`, `SessionDisconnectEvent`), and daemon timer threads (`battle-scheduler`) can touch the same `roomCode` simultaneously.

### Five Core Concurrency Mechanisms Explained With Exact Code

#### Mechanism 1: `256` Striped Locks (`lockFor(roomCode)`, [`Lines 89, 114–116, 1176–1178`](../backend/src/main/java/com/quizroyale/quiz_royale/services/battle/BattleService.java#L1176-L1178))

```java
private final Object[] lockStripes = new Object[LOCK_STRIPES]; // 256 permanent locks

private Object lockFor(String code) {
    return lockStripes[Math.floorMod(code.hashCode(), LOCK_STRIPES)];
}
```
- **Why not `synchronized` on `BattleService` methods?** Room `AAA111` would block waiting on Room `ZZZ999`'s SQL transactions.
- **Why not `synchronized(battleRoom)`?** Every database query materializes a fresh JPA entity instance in RAM, providing zero cross-thread locking!
- **Why `Math.floorMod` instead of `%`?** `String.hashCode()` can be negative, and negative `% 256` crashes array indexing (`ArrayIndexOutOfBoundsException`); `Math.floorMod` strictly guarantees `0..255`.

#### Mechanism 2 & 3: `TransactionTemplate` Inside `synchronized(lock)` + `publishEvents()` Outside ([`Lines 589–677`](../backend/src/main/java/com/quizroyale/quiz_royale/services/battle/BattleService.java#L589-L677))

```java
// BattleService.java (Lines 596-676 — actual advanceQuestion structure)
BattleRoomStateResponse response;
synchronized (lock) {
    AdvanceOutcome outcome = transactionTemplate.execute(status -> {
        BattleRoom room = findRoomOrThrow(code);
        BattleParticipant participant = findParticipantOrThrow(room, user.getId());
        // Validate IN_PROGRESS, matchDeadline, alreadyAnswered, record answer, advance caller or finalizeMatch(...)
        // Returns outcome containing built DTO + boolean cancelTimer
        return new AdvanceOutcome(buildStateResponse(saved, user.getId()), shouldCancel);
    }); // <- PostgreSQL/H2 SQL COMMIT happens BEFORE releasing synchronized(lock)!

    response = outcome.response();
    shouldCancelTimer = outcome.cancelTimer();
}

if (shouldCancelTimer) {
    cancelRoomTimer(code);
}
publishEvents(outboundEvents); // <- SimpMessagingTemplate runs OUTSIDE lock & TX!
return response;
```

- **Why NOT method-level `@Transactional` here?** Spring's `@Transactional` AOP proxy commits *after* returning from the method — AFTER `synchronized(lock)` unlocks! That would allow a waiting Thread B to enter the lock and read uncommitted old scores. Executing `transactionTemplate.execute(...)` inside `synchronized(lock)` guarantees commit visibility before unlock, while calling `publishEvents(outboundEvents)` outside both ensures slow network subscribers never hold SQL or lock resources, and any REST catch-up request arriving immediately upon broadcast always reads committed rows!

#### Mechanism 4: Dedicated `4`-Thread `battle-scheduler` Daemon Executor ([`Lines 84–88, 119–122, 1095–1122`](../backend/src/main/java/com/quizroyale/quiz_royale/services/battle/BattleService.java#L84-L88))
`startMatch` calls `scheduleMatchTimeout(code, deadline)` (`Lines 1095–1104`). Waiting futures sit inside the scheduler heap using `0` CPU threads until the deadline fires `completeMatchByTimeout` (`Lines 726–742`); if all online players finish beforehand, `cancelRoomTimer(code)` cancels the future cleanly. `@PreDestroy shutdownScheduler()` (`Lines 119–122`) shuts down the daemon pool cleanly when Spring stops.

#### Mechanism 5: `viewerUserId` Broadcast Isolation ([`Lines 1187–1271`](../backend/src/main/java/com/quizroyale/quiz_royale/services/battle/BattleService.java#L1187-L1271))
Every room broadcast (`PLAYER_JOINED`, `READY_CHANGED`, `MATCH_STARTED`, `PROGRESS_UPDATED`, `MATCH_COMPLETED`, `ROOM_CANCELLED`) passes **`viewerUserId = null`**:
- While `inProgress` is `true`: `revealScores = !inProgress` (`false`) sets `score = 0` and `correctAnswers = 0` for everyone, and because `viewerUserId == null`, `questions` is `[]`, `currentQuestion` is `null`, and `review` is `[]`.
- Only when an authenticated player hits REST (`createRoom`, `joinRoom`, `getRoom`, `nextQuestion`) does `buildStateResponse(room, user.getId())` populate that specific player's `questions[]` (`BattleQuestionView` — physically containing zero `correctOption` or `explanation` fields!) or unlocked `review[]` after `COMPLETED`.

### Concurrency Sequence Diagram: Simultaneous Answers & Match Completion

```mermaid
sequenceDiagram
    participant P1 as "Player 1 (/app/room/K7M2P9/answer or POST /next)"
    participant P2 as "Player 2 (/app/room/K7M2P9/answer or POST /next)"
    participant Lock as "lockFor('K7M2P9') [1 of 256]"
    participant Tx as "TransactionTemplate + PostgreSQL"
    participant Broker as "SimpleBroker (/topic + /user/queue)"

    P1->>Lock: "Thread A acquires lock for K7M2P9"
    P2->>Lock: "Thread B blocks waiting on lock"
    Lock->>Tx: "Thread A begins DB transaction"
    Tx->>Tx: "INSERT BattleAnswer + UPDATE P1 score (masked in DTO) & answeredCount"
    Tx-->>Lock: "COMMIT Thread A transaction"
    Lock-->>P1: "Thread A releases lock BEFORE publishEvents()"
    P1->>Broker: "Broadcast PROGRESS_UPDATED -> /topic/room/K7M2P9 (plus /user/queue/battle ack on STOMP /answer)"

    Lock->>Tx: "Thread B acquires lock & reads committed P1 progress"
    Tx->>Tx: "Record P2 final answer -> hasEveryConnectedPlayerFinished=true -> finalizeMatch"
    Tx-->>Lock: "COMMIT Thread B transaction (status=COMPLETED, finalRank set)"
    Lock-->>P2: "Thread B releases lock -> cancelRoomTimer()"
    P2->>Broker: "Broadcast MATCH_COMPLETED -> /topic/room/K7M2P9 (scores & winner unlocked)"
```

---

## 6. Disconnect Grace, Multi-Tab Safety, Host Promotion & Leaderboard Ranking

```mermaid
sequenceDiagram
    actor PlayerA
    participant WS as "BattleService (userActiveSessions + EventListeners)"
    participant Sched as "battle-scheduler (30s Grace)"
    participant Room as "Other Players (/topic/room/K7M2P9)"

    Note over PlayerA,WS: "Scenario 1: Same user has 2 open tabs — closing Tab 1 leaves Tab 2 connected"
    PlayerA->>WS: "Tab 1 closes -> SessionDisconnectEvent -> handleWebSocketDisconnected"
    WS->>WS: "sessions.remove(sessionId) -> !sessions.isEmpty() -> RETURN EARLY (no disconnect!)"

    Note over PlayerA,WS: "Scenario 2: Last active STOMP session closes -> 30s grace period starts"
    PlayerA->>WS: "Last session closes -> markParticipantDisconnected()"
    WS->>Room: "Broadcast PLAYER_DISCONNECTED (connected = false)"
    WS->>Sched: "Schedule handleDisconnectGraceExpired(+30s)"

    alt "PlayerA reconnects inside 30 seconds (SessionConnectedEvent or REST joinRoom)"
        PlayerA->>WS: "Re-establish STOMP or POST /join -> cancelDisconnectTimer + markParticipantReconnected()"
        WS->>Room: "Broadcast PLAYER_RECONNECTED"
    else "30 seconds pass while still disconnected"
        Sched->>WS: "handleDisconnectGraceExpired(K7M2P9, PlayerA)"
        alt "Room still WAITING"
            WS->>Room: "removeParticipantInWaitingRoom (promotes next host if needed; PLAYER_LEFT or ROOM_CANCELLED)"
        else "Room IN_PROGRESS"
            WS->>WS: "promoteConnectedHostInProgress if host; cancel room (ROOM_CANCELLED) if 0 connected; or finalizeMatch (MATCH_COMPLETED) if all remaining online players finished; otherwise save host change quietly"
        end
    end
```

### Multi-Tab Session Code (`BattleService.java` Lines `773–822`)

```java
// BattleService.java (Lines 806-814)
String username = userPrincipal.getName();
Set<String> sessions = userActiveSessions.get(username);
if (sessions != null) {
    sessions.remove(sessionId);
    if (!sessions.isEmpty()) {
        return; // Player still has another open browser tab with a live STOMP session!
    }
    userActiveSessions.remove(username);
}
```
Even if a user loses Wi-Fi momentarily across all tabs and restores connection via either WebSocket STOMP `SessionConnectedEvent` or REST `POST /api/battle/rooms/{code}/join` (`Lines 176–193`), the `30s` disconnect timer cancels cleanly and `PLAYER_RECONNECTED` notifies opponents.

### Exact Leaderboard Comparators (`Lines 1273–1290`)
Notice Quiz Royale intentionally uses **two** distinct comparators depending on match state:
- **While `IN_PROGRESS` (`sortLiveProgress`, `Lines 1282–1290`):** **1. `finished` desc -> 2. `answeredCount` desc -> 3. `totalResponseTimeMs` asc -> 4. `joinedAt` asc** (shows who is furthest ahead without revealing correctness!).
- **Once `COMPLETED` (`sortFinalStandings`, `Lines 1273–1280`):** **1. `score` (`+100`/correct) desc -> 2. `totalResponseTimeMs` asc -> 3. `joinedAt` asc** (faster cumulative answering time wins score ties!).

### Exact Room Deletion Cascade (`deleteRooms`, `Lines 1071–1091`)
Because `BattleAnswer` carries foreign keys to both `battle_questions` and `battle_participants` while Hibernate's `@OneToMany` cascades from `BattleRoom` delete `participants` and `questions`, `deleteRooms` (`Lines 1087–1090`) cancels room/disconnect timers, executes bulk JPQL **`answerRepository.deleteByRoomIds(roomIds)`** first, and then calls `roomRepository.deleteAll(rooms)` cleanly without foreign-key constraint failures (`handleUserLogout` & `@Scheduled cleanupStaleBattleRooms`).

---

## 7. Worked Traces: 2-Player Match & 4-Player Edge-Case Timeline

### Case A: Clean 2-Player Battle (`K7M2P9` — `Alice` Host vs `Bob`, `3` Questions, `60s`)

| Time | Actor | Channel / Endpoint | Server Action (`BattleService`) | Observed on `Alice` & `Bob` UIs |
| --- | --- | --- | --- | --- |
| `00:00` | `Alice` | `POST /api/battle/rooms` | `createRoom` (`L137–157`): assigns code `K7M2P9`, inserts `WAITING` room (`host = Alice`, `ready = true`) | `Alice` opens `/battle/K7M2P9`; `'WAITING'` + `'STOMP Live'` pills green |
| `00:08` | `Bob` | `POST /api/battle/rooms/K7M2P9/join` | `joinRoom` (`L159–218`): adds `Bob` (`ready = false`), broadcasts `PLAYER_JOINED` to `/topic/room/K7M2P9` | `Alice` right rail renders `Bob (Not Ready)` |
| `00:12` | `Bob` | `STOMP SEND /app/room/K7M2P9/ready` (`{ready: true}`) | `toggleReady` (`L243–274`): updates `Bob.ready = true`, broadcasts `READY_CHANGED` | `Alice`'s `Start Match Now` button enables (`allReady = true`) |
| `00:15` | `Alice` | `STOMP SEND /app/room/K7M2P9/start` (`{excludeQuestionIds}`) | `startMatch` (`L399–484`): sets `IN_PROGRESS`, `matchDeadline = 01:15`, snapshots 3 unseen questions, schedules deadline future, emits `MATCH_STARTED` | Both screens animate `3 -> 2 -> 1` overlay & call `joinRoom()` to hydrate private `questions[]` |
| `00:22` | `Alice` | Picks `A`, presses `Enter` -> `POST /api/battle/rooms/K7M2P9/next` | `advanceQuestion` (`L589–677`): inserts `BattleAnswer`, increments `answeredCount = 1`, keeps `score = 0` in DTO, broadcasts `PROGRESS_UPDATED` | `Alice` moves Q1 -> Q2 in **`0ms`**; `Bob` sees `Alice` advance (`1/3`) |
| `00:41` | `Alice` | Finishes Q3 (`POST /next`) | Sets `Alice.finished = true`; `Bob` not finished yet -> broadcasts `PROGRESS_UPDATED` | `Alice` sees waiting card (`All 3 questions submitted!`); right rail tracks `Bob` |
| `00:49` | `Bob` | Finishes Q3 (`POST /next`) | `hasEveryConnectedPlayerFinished = true` -> cancels deadline timer -> `finalizeMatch` ranks (`score desc -> totalResponseTimeMs asc -> joinedAt asc`) -> broadcasts `MATCH_COMPLETED` | Both tabs fetch `getRoom` and render Podium (`1st`, `2nd`), table (`totalResponseTimeMs ms`), & full Review |

### Case B: 4-Player Match Edge Cases (`Host Explicit Leave + Early Finisher + Timeout Fallback + Grace Expiry`)

| Event Time | Scenario | Server Resolution (`BattleService`) | Browser Behavior (`BattleRoomPage.tsx`) |
| --- | --- | --- | --- |
| **`00:18`** | `Host` (`P1`) clicks **`Leave`** mid-match | `leaveRoom` (`L313–346`) marks `P1.connected = false`, calls `promoteConnectedHostInProgress` (`L1165–1174`) giving `Host` to earliest connected participant (`P2`), and emits `PLAYER_LEFT` carrying updated `room.hostUsername = P2` | `P2`, `P3`, `P4` immediately see `Host` badge move cleanly to `P2` |
| **`00:26`** | `P4` closes browser tab without clicking Leave | `handleWebSocketDisconnected` sees `userActiveSessions` empty -> sets `P4.connected = false`, broadcasts `PLAYER_DISCONNECTED`, schedules `handleDisconnectGraceExpired(+30s)` | `P2` and `P3` toast `P4 disconnected` & right rail dot flips amber (`· Reconnecting`) |
| **`00:34`** | `P2` finishes all `5` questions early | `P2.finished = true`; `P3` is still connected & unfinished -> stays `IN_PROGRESS` | `P2` sees waiting card showing live countdown |
| **`00:56`** | `30s` expires (`P4` stays offline, `P3` still answering) | `handleDisconnectGraceExpired` (`L954–978`) leaves `P3` unblocked; if `P3` had already finished, `hasEveryConnectedPlayerFinished(room)` would immediately trigger `finalizeMatch` (`MATCH_COMPLETED`) | Match continues seamlessly for `P3` without waiting on `P4` |
| **`01:00` (`matchDeadline`)** | `P3` stalls on Q4 when match clock expires | `battle-scheduler` invokes `completeMatchByTimeout` (`L726–742`), finalizes standings, emits `MATCH_COMPLETED` | Even if `P3` missed the WS event during brief lag, at **`diff <= -800ms`** (`BattleRoomPage.tsx L370–376`) `P3` runs `awaitQueue()` + REST `getRoom()` and renders final standings |

---

## 8. Live Testing Disconnects & Automated Battle Verification

### Real Disconnect & `30s` Grace Test Using Chrome DevTools

Quiz Royale uses real browser `navigator.onLine` / `'offline'` events inside [`useBattleSocket.ts`](../frontend/src/services/useBattleSocket.ts#L58-L87) rather than synthetic disconnect buttons:

1. Start backend (`.\gradlew.bat bootRun` / `./gradlew bootRun`) and frontend (`npm.cmd run dev`), and open **Player A** (Normal Chrome) + **Player B** (Incognito).
2. Create a room (`2+` questions, `90s`), toggle Ready, and start the match.
3. On **Player A**, open DevTools (`F12`) -> **Network** tab -> switch throttling from `No throttling` to **`Offline`**.
   - `useBattleSocket` detects `'offline'`, switches `wsStatus` -> `'reconnecting'`, and renders the reconnect warning banner (`L713–717`).
   - On **Player B**, `PLAYER_DISCONNECTED` (`disconnected (grace period: 30s)`) appears cleanly and `battle-scheduler` starts the `30s` grace countdown.
4. **Reconnect Inside `30s`:** Switch Player A back to `No throttling` after `5–10s`. `@stomp/stompjs` reconnects every `2500ms`, emits `wsStatus === 'connected'` -> triggers `awaitQueue()` + REST `battleApi.joinRoom()` (`L353–360`) -> broadcasts `PLAYER_RECONNECTED` canceling forfeit!
5. **Grace Expiry Past `30s`:** Leave Player A **`Offline`** `> 30s` while Player B finishes (`P2` becomes only finished connected player -> `hasEveryConnectedPlayerFinished` finishes match immediately on `P2`'s submit OR upon `30s` expiry!).
6. **STOMP Diagnostic (`/socket-test`):** Test JWT WebSocket handshakes and `/topic/pong` vs `/user/queue/reply` routing anytime in [`SocketTestPage.tsx`](../frontend/src/pages/SocketTestPage.tsx#L1-L146).

### Automated Integration & Concurrency Test Suites
- **[`BattleServiceTest.java`](../backend/src/test/java/com/quizroyale/quiz_royale/services/battle/BattleServiceTest.java#L1-L471) (`13` unit tests):** Covers tie-breakers, ready/start rules, multi-tab session preservation, grace expiry, host promotion, logout cleanup, and stale deletion.
- **[`BattleIntegrationTest.java`](../backend/src/test/java/com/quizroyale/quiz_royale/BattleIntegrationTest.java#L1-L686) (`5` full Spring Boot + Tomcat STOMP integration tests):** Exercises live REST + STOMP pub/sub, `/app/room/{code}/answer` -> `/user/queue/battle` acks, `1s` disconnect forfeit, host transfer, and timeout finalization.
- **[`WebSocketFoundationIntegrationTest.java`](../backend/src/test/java/com/quizroyale/quiz_royale/WebSocketFoundationIntegrationTest.java#L1-L154) (`2` integration tests):** Verifies unauthenticated `CONNECT` rejection and `/app/ping` + `/app/ping/private` echoes.
