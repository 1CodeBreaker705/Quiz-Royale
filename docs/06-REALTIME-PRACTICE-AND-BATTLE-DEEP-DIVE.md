# Real-Time Practice & Multiplayer Battle Deep Dive

> **Who this guide is for:** Engineers studying the exact runtime mechanics of **Quiz Royale**'s two game modes — timed solo **Practice** (`PracticeService` + `PracticePage`) and synchronized multiplayer **Battle** (`BattleService` + STOMP + `BattleRoomPage`). Every concurrency lock, transaction boundary, WebSocket frame, timer, cleanup sweep, and edge case is documented line by line with worked traces.
>
> **Previous:** [Testing, Docker & Deployment Guide](./05-DEPLOYMENT-GUIDE.md) · **Start Over:** [Beginner Spring Boot & WebSockets Guide](./00-BEGINNER-SPRINGBOOT-AND-WEBSOCKETS.md)

---

## Table of Contents

1. [Architecture Comparison: Practice (Solo REST) vs Battle (Hybrid REST + STOMP)](#1-architecture-comparison-practice-solo-rest-vs-battle-hybrid-rest--stomp)
2. [Seen-Question Exclusion & Parallel `3 -> 2 -> 1` Launch Countdown](#2-seen-question-exclusion--parallel-3---2---1-launch-countdown)
3. [Practice Engine Deep Dive (`PracticeService` + `PracticePage`)](#3-practice-engine-deep-dive-practiceservice--practicepage)
4. [Worked Trace: 1-Player Timed Practice Session](#4-worked-trace-1-player-timed-practice-session)
5. [Battle Concurrency Engine (`BattleService` `1–1,410`)](#5-battle-concurrency-engine-battleservice-11410)
6. [Disconnect Grace, Multi-Tab Safety, Host Promotion & Cleanup Sweeps](#6-disconnect-grace-multi-tab-safety-host-promotion--cleanup-sweeps)
7. [Worked Traces: 2-Player Match & 4-Player Edge-Case Timeline](#7-worked-traces-2-player-match--4-player-edge-case-timeline)
8. [Live Testing Disconnects & Automated Battle Verification](#8-live-testing-disconnects--automated-battle-verification)

---

## 1. Architecture Comparison: Practice (Solo REST) vs Battle (Hybrid REST + STOMP)

| Dimension | Solo Practice Mode | Multiplayer Battle Mode |
| --- | --- | --- |
| **Server Service** | [`PracticeService.java`](../backend/src/main/java/com/quizroyale/quiz_royale/services/practice/PracticeService.java#L1-L324) | [`BattleService.java`](../backend/src/main/java/com/quizroyale/quiz_royale/services/battle/BattleService.java#L1-L1410) |
| **Frontend Page** | [`PracticePage.tsx`](../frontend/src/pages/PracticePage.tsx#L1-L773) | [`BattleRoomPage.tsx`](../frontend/src/pages/BattleRoomPage.tsx#L1-L1168) |
| **Protocol** | Pure HTTP/HTTPS REST | Hybrid: HTTP REST (`POST /rooms`, `/join`, `/start`, `/next`, `GET`) + STOMP WebSocket (`/app/...`, `/topic/room/{code}`, `/user/queue/...`) |
| **Entities** | `PracticeSession` + `PracticeQuestion` + `UserCategoryStats` | `BattleRoom` + `BattleParticipant` + `BattleQuestion` + `BattleAnswer` |
| **Concurrency Model** | Single owner per session (`loadOwnedSession`) | `256` striped locks (`lockFor`) + `TransactionTemplate` inside `synchronized` + `4`-thread `battle-scheduler` |
| **Match Timer** | Server validates `expiresAt` (`DEFAULT_DURATION_SECONDS = 180` if unset); client ticks every `250ms` + `350ms` finalize probe | Server schedules deadline future on `battle-scheduler`; client ticks every `250ms` + `-800ms` REST fallback probe |
| **UI Step Speed** | Instant `0ms` card transition via `useSerializedStepQueue` | Instant `0ms` card transition via `useSerializedStepQueue` |
| **DB Cleanup Policy** | Deleted on user logout (`cleanupSessionsOnLogout`) + `15m` sweep (`COMPLETED > 60m`, `IN_PROGRESS > 120m`) | Deleted on user logout when inactive (`handleUserLogout`) + `15m` sweep on finished/stale rooms |

### Why Battle Uses Hybrid REST + STOMP (and Why Not All-WebSocket or HTTP Polling)

| Rejected Pure Option | Why Rejected in Quiz Royale | Hybrid REST + STOMP Advantage |
| --- | --- | --- |
| **All HTTP Polling (every `1s`)** | Wastes server CPU and database reads for rooms where nobody is clicking, delays live scoreboard updates by up to `1–2s`, and makes disconnect detection imprecise. | Server pushes `RoomEventMessage` frames over persistent WebSocket only when actual state changes occur. |
| **All WebSocket (zero REST)** | STOMP `SEND` frames do not return synchronous HTTP `400`/`403`/`404`/`409` JSON errors directly to a `fetch()` await caller, making room creation, error forms, and full-state reconnect hydration harder. | REST cleanly handles `create`, `join`, `getState` reconnect sync, and ordered `next` navigation; STOMP handles real-time broadcasts, private user acks, and TCP disconnect detection. |

---

## 2. Seen-Question Exclusion & Parallel `3 -> 2 -> 1` Launch Countdown

Both Practice and Battle prevent players from encountering repeated questions across recent games in a browser session without adding extra per-user database join tables:

1. **Client Reads Tab-Scoped Exclusions:** [`seenQuestions.ts`](../frontend/src/services/seenQuestions.ts#L55-L64) reads recent question IDs (up to `MAX_RECORDED_GAMES = 25` games per bucket) stored in `window.sessionStorage` (which browsers automatically erase when the tab closes, while `readState` and `clearSeenQuestionIds` also sweep any leftover legacy `localStorage` keys prefixed with `qr_seen_questions_`).
2. **Parallel Launch Animation (`Promise.all`):** In [`PracticePage.tsx`](../frontend/src/pages/PracticePage.tsx#L274-L303) (`handleStart`), React calls `Promise.all([practiceApi.start(payload), startCountdown()])`; in [`BattleRoomPage.tsx`](../frontend/src/pages/BattleRoomPage.tsx#L413-L431), [`MatchCountdownOverlay`](../frontend/src/components/MatchCountdownOverlay.tsx#L11-L94) animates **`3 -> 2 -> 1`** (`stepMs = 550` per step) while Spring Boot selects unseen questions and snapshots them to PostgreSQL/H2. By the time `1` finishes, question payloads are already hydrated in browser memory.
3. **Unseen-First Selection (`QuestionService`):** Spring Boot filters matching questions excluding `excludeQuestionIds`. Whenever enough unseen questions exist, it draws randomly from unseen questions; only once the unseen pool for that category/difficulty is exhausted does it fall back cleanly to random selection across the full bank so matches never fail due to insufficient unseen questions.
4. **Recording & Automatic Disposal:** Once active questions load ([`PracticePage.tsx` `L108–114`](../frontend/src/pages/PracticePage.tsx#L108-L114), [`BattleRoomPage.tsx` `L238–244`](../frontend/src/pages/BattleRoomPage.tsx#L238-L244)), received IDs are recorded into `sessionStorage`. When the user logs out, exceeds their `24h` JWT lifetime, or closes the tab, `sessionStorage` is wiped automatically.

---

## 3. Practice Engine Deep Dive (`PracticeService` + `PracticePage`)

### Complete Practice Lifecycle Diagram

```mermaid
sequenceDiagram
    actor Player
    participant Page as "PracticePage.tsx + useSerializedStepQueue"
    participant API as "PracticeController + PracticeService"
    participant DB as "PostgreSQL / H2"

    Player->>Page: "Select category, difficulty, count + click Start"
    par "Parallel Start & Visual Countdown"
        Page->>Player: "Show MatchCountdownOverlay (3 -> 2 -> 1)"
    and "Authoritative Snapshot Creation"
        Page->>API: "POST /api/practice/start (with excludeQuestionIds)"
        API->>DB: "Insert PracticeSession + N PracticeQuestion snapshots"
        API-->>Page: "201 PracticeSessionResponse (all N snapshots without correctOption)"
    end

    Player->>Page: "Press key A-D or click option on Question 0"
    Player->>Page: "Press Enter or click Next Question"
    Page->>Player: "Instant 0ms transition to Question 1 (in-memory array)"
    Page->>API: "Background queue: POST /answer -> POST /next"
    API->>DB: "Persist selectedOption, isCorrect, increment UserCategoryStats"
    API-->>Page: "200 updated PracticeSessionResponse"

    Note over Page,API: "Clock ticks every 250ms; 350ms after expiresAt client runs GET /api/practice/{id}"
    Player->>Page: "Finish last question or timer expires"
    Page->>API: "awaitQueue() + GET or POST completion"
    API->>DB: "Mark status = COMPLETED + calculate accuracy"
    API-->>Page: "200 PracticeSessionResponse (with correctOption + explanation)"
```

### Line-by-Line Inspection of [`PracticeService.java`](../backend/src/main/java/com/quizroyale/quiz_royale/services/practice/PracticeService.java#L1-L324)

- **Defaults & Retention Constants ([`L29-L31`](../backend/src/main/java/com/quizroyale/quiz_royale/services/practice/PracticeService.java#L29-L31)):**
  - `DEFAULT_DURATION_SECONDS = 180` (`3` minutes if request omits explicit duration).
  - `COMPLETED_SESSION_TTL = 60` minutes; `ABANDONED_SESSION_TTL = 120` minutes.
- **`startSession(userId, request)` ([`L48-L103`](../backend/src/main/java/com/quizroyale/quiz_royale/services/practice/PracticeService.java#L48-L103)):**
  1. Validates active category/difficulty selection via `QuestionService`, forwarding `request.excludeQuestionIds()`.
  2. Creates `PracticeSession` with `status = IN_PROGRESS`, `startedAt = Instant.now()`, `expiresAt = startedAt + durationSeconds`.
  3. Iterates selected `Question` rows, creating immutable `PracticeQuestion` snapshot entities copying prompt, A–D choices, `correctOption`, category, difficulty, and explanation with zero FK reference back to `questions`.
- **`submitAnswer(userId, sessionId, request)` ([`L106-L151`](../backend/src/main/java/com/quizroyale/quiz_royale/services/practice/PracticeService.java#L106-L151)):**
  1. Calls `loadOwnedSession(userId, sessionId)` ([`L224-L236`](../backend/src/main/java/com/quizroyale/quiz_royale/services/practice/PracticeService.java#L224-L236)) verifying ownership (`403` / `404` otherwise).
  2. Calls `finalizeExpiredSessionIfNeeded(session)` ([`L244-L256`](../backend/src/main/java/com/quizroyale/quiz_royale/services/practice/PracticeService.java#L244-L256)): if `Instant.now()` passed `expiresAt`, marks `COMPLETED` cleanly instead of scoring post-deadline answers.
  3. Delegates answer persistence to `recordAnswer` ([`L258-L275`](../backend/src/main/java/com/quizroyale/quiz_royale/services/practice/PracticeService.java#L258-L275)): checks idempotency / immutability per question index and calls `recordCategoryAttempt` ([`L317-L323`](../backend/src/main/java/com/quizroyale/quiz_royale/services/practice/PracticeService.java#L317-L323)) to update aggregate counts in `UserCategoryStats` (persisted permanently as historical user analytics).
- **`nextQuestion(userId, sessionId)` ([`L154-L196`](../backend/src/main/java/com/quizroyale/quiz_royale/services/practice/PracticeService.java#L154-L196)):** Advances `currentQuestionIndex`; when advancing past the final question, invokes `markSessionCompleted` ([`L277-L281`](../backend/src/main/java/com/quizroyale/quiz_royale/services/practice/PracticeService.java#L277-L281)) so `correctOption` and explanations unlock cleanly.
- **Session Queries & Cleanup:**
  - `getSession` ([`L199-L205`](../backend/src/main/java/com/quizroyale/quiz_royale/services/practice/PracticeService.java#L199-L205)): auto-finalizes if expired via `isSessionExpired` ([`L238-L242`](../backend/src/main/java/com/quizroyale/quiz_royale/services/practice/PracticeService.java#L238-L242)) before returning response.
  - `getCategoryStats` ([`L208-L222`](../backend/src/main/java/com/quizroyale/quiz_royale/services/practice/PracticeService.java#L208-L222)): returns per-category attempt & accuracy rows.
  - `cleanupSessionsOnLogout(userId)` ([`L284-L292`](../backend/src/main/java/com/quizroyale/quiz_royale/services/practice/PracticeService.java#L284-L292)): called during `POST /api/auth/logout` to drop temporary `PracticeSession` + `PracticeQuestion` snapshots immediately (`UserCategoryStats` stays intact!).
  - `cleanupStalePracticeSessions()` ([`L294-L315`](../backend/src/main/java/com/quizroyale/quiz_royale/services/practice/PracticeService.java#L294-L315)): `@Scheduled` cleanup task (`app.cleanup.interval-ms`, default `15` min) purging old completed/abandoned practice snapshots so database size remains bounded even when users close tabs without logging out.

---

## 4. Worked Trace: 1-Player Timed Practice Session

| Wall Time | Event / Call | Server State (`PracticeSession` #104) | Browser State (`PracticePage.tsx`) |
| --- | --- | --- | --- |
| `00:00.000` | Player clicks Start (`5` TECH questions, `180s`, unseen `excludeQuestionIds: [12, 45, 78]`) | `POST /api/practice/start` selects 5 unseen questions, snapshots rows `#1..#5`, sets `expiresAt = 00:03:00` | `MatchCountdownOverlay` shows `3`, `2`, `1` while API resolves in parallel |
| `00:01.650` | Countdown ends | `status = IN_PROGRESS`, `currentQuestionIndex = 0` | Renders Question `1 of 5`; records 5 IDs in `sessionStorage`; `250ms` clock starts |
| `00:12.400` | Player presses `B` then `Enter` | `submitAnswer(0, "B")` marks `isCorrect=true`, updates `TECH` stats; `nextQuestion` sets index `1` | React switches card `0 -> 1` in **`0ms`**, executing REST mutations sequentially via `useSerializedStepQueue` |
| `01:40.000` | Player completes Questions `2..5` rapidly | Index reaches end -> `markSessionCompleted()` sets `status = COMPLETED`, `completedAt = 01:40` | `handleNext` executes `await enqueue + awaitQueue()`, then reveals score card + A–D answers + explanations |
| Later (`Logout` or `60m` TTL) | User signs out OR `@Scheduled` runs | `PracticeSession` #104 & its `5` `PracticeQuestion` rows deleted; `UserCategoryStats` (`TECH`) retains +5 attempts | `sessionStorage` seen IDs cleared cleanly |

---

## 5. Battle Concurrency Engine (`BattleService` `1–1,410`)

Multiplayer matches allow multiple players (`joinRoom`, `toggleReady`, `submitAnswer`, `advanceQuestion`, STOMP `SessionDisconnectEvent`) AND background timer threads (`battle-scheduler`) to hit the same `roomCode` concurrently. Without strict serialization, two threads answering simultaneously could overwrite each other's score, emit out-of-order broadcasts, or leak partial database writes.

### Five Core Concurrency Mechanisms in [`BattleService.java`](../backend/src/main/java/com/quizroyale/quiz_royale/services/battle/BattleService.java#L1-L1410)

1. **`256` Striped Room Locks (`lockFor(roomCode)` [`L1176-L1178`](../backend/src/main/java/com/quizroyale/quiz_royale/services/battle/BattleService.java#L1176-L1178)):**
   - **Why not `synchronized` on the whole method?** Locking all of `BattleService` would force Room `AAA111` players to wait behind Room `ZZZ999` database writes.
   - **Why not `synchronized(battleRoom)`?** Each JPA query creates a distinct `BattleRoom` object instance in memory; locking on transient JPA entities provides zero mutual exclusion.
   - **Solution:** A fixed array of `256` lock objects indexed by `(roomCode.hashCode() & 0xFF)` (deterministic non-negative bitmask). All operations touching `K7M2P9` acquire the exact same monitor, guaranteeing zero deadlocks and non-blocking execution across distinct rooms.
2. **`TransactionTemplate` Inside `synchronized(lock)`:**
   - **Why Spring `@Transactional` on the method fails:** Spring's `@Transactional` proxy commits AFTER the method returns (outside `synchronized`). If a method uses `synchronized` inside an `@Transactional` wrapper, Thread A releases the JVM monitor *before* Postgres commits! Thread B acquires the monitor immediately and reads stale pre-commit database state.
   - **Solution:** `BattleService` runs `transactionTemplate.execute(...)` *strictly inside* `synchronized(lockFor(roomCode))`, committing SQL updates to Postgres BEFORE releasing the JVM lock.
3. **Publishing STOMP Events Outside the Lock (`publishEvents`, [`L1345-L1349`](../backend/src/main/java/com/quizroyale/quiz_royale/services/battle/BattleService.java#L1345-L1349)):**
   - After `transactionTemplate.execute(...)` commits AND after releasing `synchronized(lock)`, `publishEvents(events)` sends frames via `SimpMessagingTemplate` to `/topic/room/{code}`. When subscribers immediately hit `GET /api/battle/rooms/{code}` upon receiving an event, the committed rows are already readable.
4. **Dedicated `4`-Thread `battle-scheduler` Daemon Executor ([`L84-L88`](../backend/src/main/java/com/quizroyale/quiz_royale/services/battle/BattleService.java#L84-L88), [`L119-L122`](../backend/src/main/java/com/quizroyale/quiz_royale/services/battle/BattleService.java#L119-L122), [`L1095-L1122`](../backend/src/main/java/com/quizroyale/quiz_royale/services/battle/BattleService.java#L1095-L1122)):**
   - `startMatch` schedules `completeMatchByTimeout` (`L718–742`) at `endsAt`. If all participants finish early (`finalizeMatch` `L744–769`), the scheduled future is cancelled cleanly; on Spring shutdown (`@PreDestroy`), the executor shuts down cleanly so no dangling timers remain.
5. **Viewer Isolation (`buildStateResponse`, [`L1187-L1271`](../backend/src/main/java/com/quizroyale/quiz_royale/services/battle/BattleService.java#L1187-L1271)):**
   - During `IN_PROGRESS`, `buildStateResponse(room, viewerUserId)` omits `correctOption` and `explanation` completely and populates `selectedOption` ONLY when `viewerUserId` equals the caller's own user ID. Broadcasts on `/topic/room/{code}` carry `RoomEventMessage` progress summaries — never per-user answers or answer keys.

### Concurrency Sequence Diagram: Simultaneous Answers & Match Completion

```mermaid
sequenceDiagram
    participant P1 as "Player 1 STOMP (/app/battle/K7M2P9/answer)"
    participant P2 as "Player 2 STOMP (/app/battle/K7M2P9/answer)"
    participant Lock as "lockFor('K7M2P9') [1 of 256]"
    participant Tx as "TransactionTemplate + PostgreSQL"
    participant Broker as "SimpleBroker (/topic + /user/queue)"

    P1->>Lock: "Thread A acquires lock for K7M2P9"
    P2->>Lock: "Thread B blocks waiting on lock"
    Lock->>Tx: "Thread A begins DB transaction"
    Tx->>Tx: "Record P1 answer, score++, check allFinished=false"
    Tx-->>Lock: "COMMIT Thread A transaction"
    Lock-->>P1: "Thread A releases lock BEFORE publishEvents()"
    P1->>Broker: "Send AnswerSubmissionAck -> /user/queue/battle (P1)"
    P1->>Broker: "Send PROGRESS_UPDATED -> /topic/room/K7M2P9"

    Lock->>Tx: "Thread B immediately acquires lock & reads committed P1 state"
    Tx->>Tx: "Record P2 final answer, cancel deadline timer, set status = COMPLETED"
    Tx-->>Lock: "COMMIT Thread B transaction"
    Lock-->>P2: "Thread B releases lock"
    P2->>Broker: "Send AnswerSubmissionAck -> /user/queue/battle (P2)"
    P2->>Broker: "Send MATCH_COMPLETED -> /topic/room/K7M2P9"
```

---

## 6. Disconnect Grace, Multi-Tab Safety, Host Promotion & Cleanup Sweeps

```mermaid
sequenceDiagram
    actor PlayerA
    participant WS as "WebSocketConfig + BattleService (activeSessions)"
    participant Sched as "battle-scheduler (30s Grace)"
    participant Room as "Other Players (/topic/room/K7M2P9)"

    Note over PlayerA,WS: "Scenario 1: Multi-tab open — Tab 1 closes while Tab 2 stays connected"
    PlayerA->>WS: "Tab 1 TCP drop -> handleWebSocketDisconnected"
    WS->>WS: "Remove Tab 1 sessionId; PlayerA still has 1 active STOMP session -> DO NOTHING"

    Note over PlayerA,WS: "Scenario 2: Last tab drops -> 30s grace timer begins"
    PlayerA->>WS: "Last STOMP session drops -> markParticipantDisconnected()"
    WS->>Room: "Broadcast PARTICIPANT_DISCONNECTED (connectionStatus = DISCONNECTED)"
    WS->>Sched: "Schedule handleDisconnectGraceExpired(+30s)"

    alt "PlayerA reconnects inside 30 seconds (SessionConnectEvent + SUBSCRIBE)"
        PlayerA->>WS: "Re-establish STOMP -> markParticipantReconnected()"
        WS->>Sched: "Cancel 30s forfeit timer"
        WS->>Room: "Broadcast PARTICIPANT_RECONNECTED"
    else "30 seconds pass without reconnect"
        Sched->>WS: "handleDisconnectGraceExpired(K7M2P9, PlayerA)"
        WS->>WS: "Mark disconnected forfeit; if PlayerA was host, promote earliest active participant"
        WS->>Room: "Broadcast PARTICIPANT_LEFT (+ HOST_TRANSFERRED if host changed)"
        WS->>WS: "Check if remaining active participants finished -> finalizeMatch if applicable"
    end
```

### Detailed Rules (`BattleService.java` Line References)
- **WebSocket Presence Tracking (`L773–912`):** `BattleService` maintains an in-memory map tracking active STOMP `sessionId`s per `(roomCode, userId)` so opening two tabs for the same account never drops a player simply because they closed one redundant tab.
- **Disconnect Grace & Host Transfer (`L914–989`, `L1124–1185`):** Once zero live STOMP sessions remain for a player, `battle-scheduler` waits `battle.disconnect-grace-seconds` (`30s`). If the player stays offline across the window:
  - In `LOBBY`: player is removed; if `host`, host transfers to the earliest remaining participant (or cancels the room if empty).
  - In `IN_PROGRESS`: player transitions cleanly so remaining connected players are never deadlocked waiting on an offline opponent, and `HOST_TRANSFERRED` is broadcast whenever the host departed.
- **Leaderboard Ranking & Tie-Break Order (`L1273–1343`):**
  1. Highest **score** (total correct answers) first.
  2. Lowest **`totalTimeMs`** / earliest **`finishedAt`** (faster player wins ties!).
  3. Completed status ahead of forfeited/uncompleted participants.
  4. Deterministic participant ID / join tiebreaker.
- **Automatic Storage Hygiene (`L991–1091`):**
  - `handleUserLogout(userId)` (`L991–1029`): immediately cleans up non-active/completed room history for logging-out users while safeguarding any ongoing multiplayer room still occupied by other players.
  - `cleanupStaleBattleRooms()` (`L1031–1091`): runs every `app.cleanup.interval-ms` (`900000ms` = `15` min) via `@Scheduled`, calling `deleteRooms` using bulk JPQL `deleteByRoomIds` cascades across `BattleAnswer` -> `BattleQuestion` -> `BattleParticipant` -> `BattleRoom`.

---

## 7. Worked Traces: 2-Player Match & 4-Player Edge-Case Timeline

### Case A: Clean 2-Player Battle (`K7M2P9` — `Alice` Host vs `Bob`, `3` Questions, `60s`)

| Time | Actor | Channel / Endpoint | Server Mutation (`BattleService`) | Observed on `Alice` & `Bob` UIs |
| --- | --- | --- | --- | --- |
| `00:00` | `Alice` | `POST /api/battle/rooms` | `createRoom` (`L137–157`): assigns code `K7M2P9`, inserts `LOBBY` room (`host = Alice`), selects `3` questions via `excludeQuestionIds` | `Alice` lands on `/battle/K7M2P9` lobby; WS `connected` pill green |
| `00:08` | `Bob` | `POST /api/battle/rooms/K7M2P9/join` | `joinRoom` (`L159–218`): adds `Bob` participant; broadcasts `PARTICIPANT_JOINED` | `Alice` right rail & toast immediately display `Bob joined` |
| `00:12` | `Bob` | `STOMP SEND /app/battle/K7M2P9/ready` (`{ready: true}`) | `toggleReady` (`L243–274`): updates `Bob.ready = true`, broadcasts `PARTICIPANT_READY_CHANGED` | `Alice`'s `Start Match` button enables |
| `00:15` | `Alice` | `POST /api/battle/rooms/K7M2P9/start` | `startMatch` (`L395–484`): sets `IN_PROGRESS`, `endsAt = 01:15`, schedules deadline future, broadcasts `MATCH_STARTED` | Both screens launch `MatchCountdownOverlay` (`3 -> 2 -> 1`) and `250ms` timer |
| `00:22` | `Alice` | `STOMP /answer` (`index: 0, "A"`) + `POST /next` | `submitAnswer` + `advanceQuestion`: `Alice` score `1`, `answeredCount = 1`, broadcast `PROGRESS_UPDATED` | `Alice` steps to Q2 in `0ms`; `Bob`'s right-rail progress bar moves for `Alice` |
| `00:41` | `Alice` | Finishes Q3 (`POST /next`) | `Alice.finished = true`, `finishedAt = 00:41` (`totalTimeMs = 26,000ms`), `Bob` still answering | `Alice` enters waiting summary card while `Bob`'s progress bar updates live |
| `00:49` | `Bob` | Finishes Q3 (`POST /next`) | Both finished -> cancels `01:15` timer -> `finalizeMatch` sorts standings -> broadcasts `MATCH_COMPLETED` | Both tabs immediately render Podium, Leaderboard, and Question-by-Question Review |

### Case B: 4-Player Match Edge Cases (`Host Disconnect + Early Finisher + Timeout Fallback + Grace Expiry`)

| Event Timestamp | Scenario | Backend Resolution (`BattleService`) | Frontend Reconciliation (`BattleRoomPage.tsx`) |
| --- | --- | --- | --- |
| **`00:18`** | `Host` (`P1`) closes laptop without clicking Leave | `handleWebSocketDisconnected` removes `P1` active session -> broadcasts `PARTICIPANT_DISCONNECTED` -> starts `30s` grace future on `battle-scheduler` | `P2`, `P3`, `P4` see disconnected amber pill + toast beside `P1` |
| **`00:32`** | `P2` finishes all 5 questions early (`totalTimeMs = 17s`) | `P2` marked `finished`; room remains `IN_PROGRESS` awaiting `P3`, `P4`, and `P1`'s grace window | `P2` displays live standings rail watching `P3` and `P4` progress bars |
| **`00:48`** | `30s` expires with `P1` still offline | `handleDisconnectGraceExpired` forfeits `P1`, transfers host badge to `P2` (`HOST_TRANSFERRED`), emits `PARTICIPANT_LEFT` | Host crown moves immediately to `P2` |
| **`01:00` (`endsAt`)** | `P3` stalls on Q4 when match clock expires | `battle-scheduler` triggers `completeMatchByTimeout` (`L718–742`), finalizes standings (`P2` rank 1, remaining ordered by score/time), broadcasts `MATCH_COMPLETED` | Even if `P3` missed the WS push due to brief Wi-Fi jitter, at **`-800ms`** (`L362–381`) `P3`'s client executes `loadRoom()` over REST and snaps cleanly into `COMPLETED` review |

---

## 8. Live Testing Disconnects & Automated Battle Verification

### How to Test Real Reconnect & `30s` Grace Using Chrome DevTools

Quiz Royale intentionally avoids any artificial disconnect-simulation UI button in `BattleRoomPage.tsx` — instead [`useBattleSocket.ts`](../frontend/src/services/useBattleSocket.ts#L58-L87) listens directly to real browser `navigator.onLine` / `'offline'` events and `1500ms` socket reconnect delays.

1. Start the backend (`./gradlew bootRun`) and frontend (`npm run dev`), then log in as **Player A** (Normal Chrome Window) and **Player B** (Incognito Window).
2. Create a room (`2+` questions, `90s`), have both players join and toggle Ready, and start the match.
3. On **Player A's** Chrome window, press `F12` -> **Network** tab -> change throttling dropdown from `No throttling` to **`Offline`**.
   - **Immediate effect:** `useBattleSocket` detects `window` `'offline'`, switches `wsStatus` -> `reconnecting`, and displays the reconnect banner in `BattleRoomPage`.
   - **Observe on Player B's window:** Player A transitions cleanly to disconnected status (`PARTICIPANT_DISCONNECTED`), and the `30s` grace clock starts server-side.
4. **Test A — Reconnect Inside `30s`:** Switch Player A's DevTools Network dropdown back to `No throttling` after `5–10` seconds. STOMP automatically reconnects every `2500ms`, triggers `wsStatus === 'connected'` -> automatic REST `loadRoom()` catch-up (`L353–360`), and broadcasts `PARTICIPANT_RECONNECTED`.
5. **Test B — Grace Expiry Past `30s`:** Keep Player A **`Offline`** for `> 30` seconds. Observe `battle-scheduler` executing `handleDisconnectGraceExpired`, promoting Player B to host if Player A was host, and letting Player B complete the match cleanly.
6. **STOMP Foundation Diagnostic (`/socket-test`):** Navigate to `/socket-test` ([`SocketTestPage.tsx`](../frontend/src/pages/SocketTestPage.tsx#L1-L146)) whenever you want to verify public `/topic/pong` and private `/user/queue/reply` authentication frames in isolation.

### Automated Integration & Concurrency Test Suites
- **[`BattleServiceTest.java`](../backend/src/test/java/com/quizroyale/quiz_royale/services/battle/BattleServiceTest.java#L1-L471) (`13` unit tests):** Verifies tie-breaking leaderboard comparator, join/ready constraints, disconnect grace expiry, multi-tab active session preservation, host promotion, logout cleanup, and stale room deletion.
- **[`BattleIntegrationTest.java`](../backend/src/test/java/com/quizroyale/quiz_royale/BattleIntegrationTest.java#L1-L686) (`5` full Spring Boot + Tomcat STOMP integration tests):** Boots real HTTP + WebSocket STOMP clients against a live server port and asserts end-to-end room events, private user acks, concurrent submissions, and timeout completion.
- **[`WebSocketFoundationIntegrationTest.java`](../backend/src/test/java/com/quizroyale/quiz_royale/WebSocketFoundationIntegrationTest.java#L1-L154) (`2` integration tests):** Confirms JWT rejection on unauthenticated STOMP `CONNECT` and live `/app/ping` + `/app/ping/private` echoes.
