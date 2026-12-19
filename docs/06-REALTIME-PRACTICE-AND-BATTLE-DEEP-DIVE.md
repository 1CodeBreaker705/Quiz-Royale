# 06 — How Solo Practice & Multiplayer Battle Work

> **What this guide covers:** Step-by-step walkthroughs of **Practice** (`PracticeService` + `PracticePage`) and **Battle** (`BattleService` + STOMP + `BattleRoomPage`), including unseen-question picking, the `3 -> 2 -> 1` launch screen, safe room locking, `30`-second reconnect recovery, tie-breakers, and full match timelines.
>
> Written in short, plain sentences with **no analogies**. Previous: [05 — Testing, Docker & Deployment](./05-DEPLOYMENT-GUIDE.md) · Start Over: [00 — Beginner Guide](./00-BEGINNER-SPRINGBOOT-AND-WEBSOCKETS.md)

---

## Table of Contents

1. [Practice vs Battle Side by Side](#1-practice-vs-battle-side-by-side)
2. [Avoiding Repeat Questions & the `3 -> 2 -> 1` Screen](#2-avoiding-repeat-questions--the-3---2---1-screen)
3. [How Solo Practice Runs Step by Step](#3-how-solo-practice-runs-step-by-step)
4. [Example 1-Player Timed Practice Timeline](#4-example-1-player-timed-practice-timeline)
5. [How Battle Rooms Stay Safe When Players Click Together](#5-how-battle-rooms-stay-safe-when-players-click-together)
6. [Disconnects, Multiple Tabs, Host Changes & Rankings](#6-disconnects-multiple-tabs-host-changes--rankings)
7. [Example 2-Player & 4-Player Battle Timelines](#7-example-2-player--4-player-battle-timelines)
8. [Testing Disconnects Yourself & Automated Battle Tests](#8-testing-disconnects-yourself--automated-battle-tests)

---

## 1. Practice vs Battle Side by Side

| Feature | Solo Practice | Multiplayer Battle |
| --- | --- | --- |
| **Backend file** | [PracticeService.java](../backend/src/main/java/com/quizroyale/quiz_royale/services/practice/PracticeService.java#L1-L324) | [BattleService.java](../backend/src/main/java/com/quizroyale/quiz_royale/services/battle/BattleService.java#L1-L1410) |
| **Frontend file** | [PracticePage.tsx](../frontend/src/pages/PracticePage.tsx#L1-L773) | [BattleRoomPage.tsx](../frontend/src/pages/BattleRoomPage.tsx#L1-L1168) |
| **How they talk** | Normal HTTP requests only | Both HTTP requests and live STOMP WebSockets |
| **Database tables** | `practice_sessions`, `practice_questions`, `user_category_stats` | `battle_rooms`, `battle_participants`, `battle_questions`, `battle_answers` |
| **Safety when busy** | Only one owner per session (`@Transactional`) | `256` room locks + `TransactionTemplate` + `4` timer threads (`battle-scheduler`) |
| **Timer** | Server checks `sessionDeadline` (`180s` default); browser checks every `250ms` and refreshes `350ms` after `00:00` | Server sets a timer at `matchDeadline`; browser checks every `250ms` and refreshes `800ms` after `00:00` if needed |
| **Points** | `+1` per right answer (shown as `0` until finish) | `+100` per right answer (shown as `0` until finish) |
| **Next button speed** | Switches right away; saves `POST /next` in background | Switches right away; saves `POST /next` in background |
| **Cleanup** | Old `COMPLETED` cleared on next start, logout, or `15m` sweep (`60m`/`120m` limits) | Finished/cancelled rooms deleted on leave/logout when empty, or `15m` sweep |

### Why Battle Uses Both HTTP and WebSockets

- **Why not ask the server every second (polling)?** Most replies are empty, it wastes server/database work, and it notices disconnects slowly.
- **Why not use only WebSockets?** STOMP messages are one-way and do not return direct HTTP status codes (`400`, `403`, `409`) or your personal `questions[]` list straight to the caller.
- **Why both works best:** HTTP handles `createRoom`, `joinRoom`, `nextQuestion`, and reconnect refreshes. WebSockets push live updates to everyone in the room right away and notice when a tab drops offline.

*(Note: Both quiz pages advance with the single `POST .../next` call carrying `{ selectedOption }`. The separate `POST /api/practice/{id}/answer` and STOMP `/app/room/{code}/answer` -> `/user/queue/battle` endpoints also exist for saving an answer without moving forward, and are tested in the backend test suite.)*

---

## 2. Avoiding Repeat Questions & the `3 -> 2 -> 1` Screen

1. **Browser sends recent question IDs:** [seenQuestions.ts](../frontend/src/services/seenQuestions.ts#L31-L97) reads up to `25` recent games per `(userId, category, difficulty)` from `window.sessionStorage`. Closing the browser tab deletes `sessionStorage` automatically, and logout / expired tokens clear it too.
2. **Backend picks unseen questions first:** [QuestionService.java Lines 154–192](../backend/src/main/java/com/quizroyale/quiz_royale/services/question/QuestionService.java#L154-L192):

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
Line-by-line:
- Splits all matching questions into two lists: `unseen` (not in your recent list) and `seen` (already played).
- Shuffles `unseen`. If there are enough unseen questions, it returns only unseen ones.
- If you ran out of unseen questions, it fills the rest randomly from `seen` so the game still starts.
- On the browser side, `seenQuestions.ts` (`Line 92`) notices that overlap and resets that topic's list so a fresh cycle begins.
3. **`3 -> 2 -> 1` hides any start delay:**
   - In **Practice** ([PracticePage.tsx Lines 284–294](../frontend/src/pages/PracticePage.tsx#L284-L294)), `Promise.all` runs `practiceApi.start(...)` and the `3 -> 2 -> 1` countdown (`550ms` each) at the same time.
   - In **Battle** ([BattleRoomPage.tsx Lines 315–317, 413–424](../frontend/src/pages/BattleRoomPage.tsx#L315-L317)), everyone shows `3 -> 2 -> 1` when `MATCH_STARTED` arrives while calling `battleApi.joinRoom` underneath to fetch their questions.

---

## 3. How Solo Practice Runs Step by Step

```mermaid
sequenceDiagram
    actor Player
    participant Page as "PracticePage.tsx"
    participant API as "PracticeService"
    participant DB as "Database"

    Player->>Page: "Clicks Begin Practice Session"
    par "Happens at the same time"
        Page->>Player: "Shows 3 -> 2 -> 1 countdown"
    and "Starts drill on server"
        Page->>API: "POST /api/practice/start (with excludeQuestionIds)"
        API->>DB: "Deletes old COMPLETED drills, copies N questions"
        API-->>Page: "201 session (score=0, answers hidden)"
    end

    Player->>Page: "Picks option A-D and clicks Next"
    Page->>Player: "Moves right away (0ms) to next card"
    Page->>API: "Background queue: POST /api/practice/{id}/next"
    API->>DB: "Saves choice, updates score silently, updates stats"

    Player->>Page: "Finishes last question or time ends"
    Page->>API: "Waits for queue, then loads final result"
    API->>DB: "Marks COMPLETED"
    API-->>Page: "Returns score, accuracy, answers, and explanations"
```

Key parts inside [PracticeService.java](../backend/src/main/java/com/quizroyale/quiz_royale/services/practice/PracticeService.java#L1-L324):
- **Constants (`Lines 29–31`):** Default timed drill is `180` seconds. Completed drills expire after `60` minutes; abandoned drills after `120` minutes.
- **`startSession(User currentUser, StartPracticeRequest request)` (`Lines 48–103`):** Checks enough matching questions exist, deletes old `COMPLETED` drills for this user, picks unseen questions, sets `sessionDeadline` for `TIMED` drills, and copies every question into `practice_questions`.
- **`submitAnswer` (`Lines 106–151`):** Checks you own the drill (`loadOwnedSession`, `Lines 224–236`). If time already ran out, marks unanswered questions `timedOut = true` and finishes (`finalizeExpiredSessionIfNeeded`, `Lines 244–256`). Otherwise blocks duplicate answers (`409`), records the answer, adds `1` to score silently, and updates permanent `user_category_stats`.
- **`nextQuestion` (`Lines 159–196`):** Saves the choice if not answered yet, moves to the next index, or marks `COMPLETED` on the last question.
- **`getSession` (`Lines 199–205`):** Auto-finishes expired timed drills on read.
- **Cleanup (`Lines 284–315`):** `cleanupSessionsOnLogout` wipes the user's temporary drills on logout (stats stay safe!). `cleanupStalePracticeSessions` runs every `15` minutes for users who closed their tab without logging out.

---

## 4. Example 1-Player Timed Practice Timeline

| Time | What Happens | On the Server | On the Browser |
| --- | --- | --- | --- |
| `00:00.000` | Clicks Start (`5` DSA, `TIMED` `180s`, unseen list `[12, 45, 78]`) | Copies `5` unseen questions into `practice_questions`, sets `sessionDeadline = 00:03:00` | Plays `3 -> 2 -> 1` while API runs |
| `00:01.650` | Countdown ends | `status = IN_PROGRESS`, index `0` | Opens `/practice/104`, saves 5 IDs in `sessionStorage`, starts `250ms` clock |
| `00:12.400` | Presses `B`, then `Enter` | Background `POST /next` saves `"B"`, adds `+1` in DB, updates DSA stats | Shows Question 2 immediately (`0ms`) |
| `01:40.000` | Finishes Questions `2..5` | Marks `COMPLETED`, clears `sessionDeadline` | Waits for background saves, shows score `4/5`, `80.0%`, and explanations |
| Logout / `+60m` | Logs out or cleanup runs | Deletes session #104 and its `5` copied questions; keeps `user_category_stats` | Clears `sessionStorage` seen IDs |

---

## 5. How Battle Rooms Stay Safe When Players Click Together

In a live room, many things can happen at the exact same second: two players clicking Next, someone disconnecting, and the match timer expiring. [BattleService.java](../backend/src/main/java/com/quizroyale/quiz_royale/services/battle/BattleService.java#L1-L1410) keeps data safe with **5 simple rules**:

### Rule 1: `256` Room Locks (`lockFor`, [`Lines 1176–1178`](../backend/src/main/java/com/quizroyale/quiz_royale/services/battle/BattleService.java#L1176-L1178))
```java
private final Object[] lockStripes = new Object[LOCK_STRIPES]; // 256 fixed lock objects

private Object lockFor(String code) {
    return lockStripes[Math.floorMod(code.hashCode(), LOCK_STRIPES)];
}
```
Two actions on the **same** room take turns cleanly. Actions on **different** rooms run side by side without waiting.

### Rule 2 & 3: Save to DB Inside the Lock, Send WebSocket Messages After Unlocking ([`Lines 589–677`](../backend/src/main/java/com/quizroyale/quiz_royale/services/battle/BattleService.java#L589-L677))
```java
synchronized (lock) {
    AdvanceOutcome outcome = transactionTemplate.execute(status -> {
        BattleRoom room = findRoomOrThrow(code);
        BattleParticipant participant = findParticipantOrThrow(room, user.getId());
        // Check status/time, save answer, move player ahead, or finish match
        return new AdvanceOutcome(buildStateResponse(saved, user.getId()), shouldCancel);
    }); // <- Database commit finishes HERE, BEFORE the lock opens!

    response = outcome.response();
    shouldCancelTimer = outcome.cancelTimer();
}

if (shouldCancelTimer) {
    cancelRoomTimer(code);
}
publishEvents(outboundEvents); // <- Send STOMP messages AFTER unlocking
return response;
```
Why? If we used `@Transactional` on the method instead of `TransactionTemplate`, the lock could open *before* the database finished saving, letting the next player read old scores. Sending STOMP updates **after** unlocking also keeps slow internet connections from blocking other requests.

### Rule 4: `4` Background Timer Threads (`battle-scheduler`, [`Lines 84–88, 1095–1104`](../backend/src/main/java/com/quizroyale/quiz_royale/services/battle/BattleService.java#L84-L88))
When a match starts, `scheduleMatchTimeout` sets a timer for `matchDeadline`. If everyone finishes early, `cancelRoomTimer` cancels it. When the server shuts down, `@PreDestroy` stops the timer threads cleanly.

### Rule 5: Never Leak Answers or Other Players' Questions (`buildStateResponse`, [`Lines 1187–1271`](../backend/src/main/java/com/quizroyale/quiz_royale/services/battle/BattleService.java#L1187-L1271))
- Public broadcasts pass `viewerUserId = null`, so `questions` is `[]` and `review` is `[]`.
- While `IN_PROGRESS`, `revealScores = false`, so every player's `score` and `correctAnswers` show as `0`.
- Only private REST replies to a logged-in participant include their own `questions[]` (`BattleQuestionView` does not even have `correctOption` or `explanation` fields).

### Two Players Answering at the Same Time

```mermaid
sequenceDiagram
    participant P1 as "Player 1"
    participant P2 as "Player 2"
    participant Lock as "Room lock (K7M2P9)"
    participant DB as "TransactionTemplate + DB"
    participant BRK as "SimpleBroker"

    P1->>Lock: "Thread A takes lock"
    P2->>Lock: "Thread B waits briefly"
    Lock->>DB: "Save P1 answer and progress"
    DB-->>Lock: "Commit finished"
    Lock-->>P1: "Unlock"
    P1->>BRK: "Send PROGRESS_UPDATED to /topic/room/K7M2P9"

    Lock->>DB: "Thread B takes lock, sees P1's saved progress, saves P2"
    DB-->>Lock: "All online players finished -> mark COMPLETED + rank"
    Lock-->>P2: "Unlock and cancel deadline timer"
    P2->>BRK: "Send MATCH_COMPLETED to /topic/room/K7M2P9"
```

---

## 6. Disconnects, Multiple Tabs, Host Changes & Rankings

```mermaid
sequenceDiagram
    actor PlayerA
    participant WS as "BattleService (active tabs map)"
    participant Timer as "battle-scheduler (30s timer)"
    participant Room as "Other Players"

    Note over PlayerA,WS: "Case 1: PlayerA has 2 tabs open and closes 1"
    PlayerA->>WS: "Tab 1 closes"
    WS->>WS: "1 tab still open -> do nothing"

    Note over PlayerA,WS: "Case 2: Last tab closes -> 30s grace starts"
    PlayerA->>WS: "Last tab disconnects"
    WS->>Room: "Send PLAYER_DISCONNECTED"
    WS->>Timer: "Start 30s timer"

    alt "Reconnects within 30 seconds"
        PlayerA->>WS: "Socket reconnects OR calls POST /join"
        WS->>Timer: "Cancel 30s timer"
        WS->>Room: "Send PLAYER_RECONNECTED"
    else "30 seconds run out"
        Timer->>WS: "Run handleDisconnectGraceExpired()"
        alt "Room is WAITING"
            WS->>Room: "Remove player (pick new host if needed, send PLAYER_LEFT or ROOM_CANCELLED)"
        else "Room is IN_PROGRESS"
            WS->>Room: "Transfer host if needed; cancel if 0 online; finish if remaining online players done"
        end
    end
```

### Multi-Tab Safety Code ([`Lines 806–814`](../backend/src/main/java/com/quizroyale/quiz_royale/services/battle/BattleService.java#L806-L814))
```java
String username = userPrincipal.getName();
Set<String> sessions = userActiveSessions.get(username);
if (sessions != null) {
    sessions.remove(sessionId);
    if (!sessions.isEmpty()) {
        return; // Another browser tab is still open for this same user
    }
    userActiveSessions.remove(username);
}
```

### How Players Are Ordered (`Lines 1273–1290`)
- **During the match (`sortLiveProgress`):** Finished players first -> more questions answered -> faster total answer time -> joined earlier. *(Does not reveal who is right!)*
- **At the end (`sortFinalStandings`):** Higher score (`+100` each) -> faster `totalResponseTimeMs` -> joined earlier.

### Deleting Finished Rooms Cleanly (`deleteRooms`, `Lines 1071–1091`)
`battle_answers` links to both `battle_questions` and `battle_participants`. Before deleting a room, `deleteRooms` cancels its timers, runs one bulk delete on `battle_answers` (`answerRepository.deleteByRoomIds`), and then deletes the room (which cascades to participants and questions).

---

## 7. Example 2-Player & 4-Player Battle Timelines

### Case A: 2-Player Battle (`K7M2P9`, Alice vs Bob, 3 Questions, 60s)

| Time | Who | What Happens | Server Result | What Players See |
| --- | --- | --- | --- | --- |
| `00:00` | Alice | `POST /api/battle/rooms` | Creates `WAITING` room `K7M2P9` (`host = Alice`, `ready = true`) | Alice sees `WAITING` + `STOMP Live` |
| `00:08` | Bob | `POST /join` | Adds Bob (`ready = false`), sends `PLAYER_JOINED` | Alice sees Bob (`Not Ready`) |
| `00:12` | Bob | `STOMP /app/room/K7M2P9/ready` | Marks Bob ready, sends `READY_CHANGED` | Alice's `Start Match Now` button enables |
| `00:15` | Alice | `STOMP /app/room/K7M2P9/start` | Picks 3 unseen questions, sets `matchDeadline = 01:15`, sends `MATCH_STARTED` | Both see `3 -> 2 -> 1` and fetch questions via `joinRoom` |
| `00:22` | Alice | Picks `A`, clicks Next | Saves answer, keeps DTO `score = 0`, sends `PROGRESS_UPDATED` | Alice jumps to Q2 (`0ms`); Bob sees `1/3` |
| `00:41` | Alice | Finishes Q3 | Sets `Alice.finished = true`, sends `PROGRESS_UPDATED` | Alice sees waiting screen while Bob finishes |
| `00:49` | Bob | Finishes Q3 | Cancels timer, ranks players, sets `COMPLETED`, sends `MATCH_COMPLETED` | Both load `getRoom`, see Podium, table, and Review |

### Case B: 4-Player Edge Cases

| Time | What Happens | Server Action | Browser Result |
| --- | --- | --- | --- |
| `00:18` | Host `P1` clicks **Leave** mid-match | Marks `P1` disconnected, moves `host` to `P2`, sends `PLAYER_LEFT` (with new `hostUsername = P2`) | `P2`–`P4` see the `Host` badge move to `P2` |
| `00:26` | `P4` closes their tab | Sends `PLAYER_DISCONNECTED`, starts `30s` timer | `P2` and `P3` see a warning toast and amber status |
| `00:34` | `P2` finishes all `5` questions early | Marks `P2` finished; waits for `P3` | `P2` sees the waiting screen and live clock |
| `00:56` | `30s` expires (`P4` still gone) | Saves room cleanly (`P3` is not blocked; if `P3` had already finished, ends match right away) | Match finishes cleanly without waiting on `P4` |
| `01:00` | `P3` still on Q4 when time hits `00:00` | `battle-scheduler` marks `COMPLETED` and sends `MATCH_COMPLETED` | Even if `P3` missed the WS message, `800ms` later the browser calls `getRoom` and shows final results |

---

## 8. Testing Disconnects Yourself & Automated Battle Tests

### Try a Real Disconnect With Chrome DevTools

Quiz Royale listens to real browser online/offline events in [useBattleSocket.ts](../frontend/src/services/useBattleSocket.ts#L58-L87) (there is no fake disconnect button):

1. Start both servers, log in as **Player A** (normal Chrome) and **Player B** (Incognito).
2. Create a room (`2+` questions, `90s`), toggle Ready, and start the match.
3. On **Player A**, press `F12` -> **Network** -> change `No throttling` to **`Offline`**.
   - Player A shows the `Reconnecting (30s grace)` banner right away.
   - Player B sees `PLAYER_DISCONNECTED` and the server starts the `30s` timer.
4. **Reconnect test:** Switch back to `No throttling` within `5–10s`. STOMP reconnects, calls `joinRoom`, and sends `PLAYER_RECONNECTED`.
5. **Timeout test:** Stay **`Offline`** for over `30s` while Player B finishes. Player B will not be stuck waiting.
6. **Quick ping test:** Open `/socket-test` ([SocketTestPage.tsx](../frontend/src/pages/SocketTestPage.tsx#L1-L146)) anytime to test `/topic/pong` and `/user/queue/reply`.

### Automated Tests for Battles
- **[BattleServiceTest.java](../backend/src/test/java/com/quizroyale/quiz_royale/services/battle/BattleServiceTest.java#L1-L471) (`13` unit tests):** Tie-breakers, ready/start rules, multi-tab sessions, grace timeout, host promotion, logout and stale cleanup.
- **[BattleIntegrationTest.java](../backend/src/test/java/com/quizroyale/quiz_royale/BattleIntegrationTest.java#L1-L686) (`5` full tests):** Real HTTP + live STOMP clients, `/app/room/{code}/answer` acks, `1s` disconnect grace forfeit, host transfer, and timeout finish.
- **[WebSocketFoundationIntegrationTest.java](../backend/src/test/java/com/quizroyale/quiz_royale/WebSocketFoundationIntegrationTest.java#L1-L154) (`2` full tests):** Bad JWT rejection on `CONNECT` and ping/pong echoes.
