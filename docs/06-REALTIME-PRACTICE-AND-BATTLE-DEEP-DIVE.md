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
9. [Timers, Locks & Player Cap Q&A](#9-timers-locks--player-cap-qa)

---

## 1. Practice vs Battle Side by Side

| Feature | Solo Practice | Multiplayer Battle |
| --- | --- | --- |
| **Backend file** | [PracticeService.java](../backend/src/main/java/com/quizroyale/quiz_royale/services/practice/PracticeService.java#L1-L282) | [BattleService.java](../backend/src/main/java/com/quizroyale/quiz_royale/services/battle/BattleService.java#L1-L1354) |
| **Frontend file** | [PracticePage.tsx](../frontend/src/pages/PracticePage.tsx#L1-L774) | [BattleRoomPage.tsx](../frontend/src/pages/BattleRoomPage.tsx#L1-L1169) |
| **How they talk** | Normal HTTP requests only | Both HTTP requests and live STOMP WebSockets |
| **Database tables** | `practice_sessions`, `practice_questions`, `user_category_stats` | `battle_rooms`, `battle_participants`, `battle_questions`, `battle_answers` |
| **Safety when busy** | Only one owner per session (`@Transactional`) | `1024` room locks + `TransactionTemplate` + `8` timer threads (`battle-scheduler`) |
| **Timer** | Server shifts `sessionDeadline` by `1.65s` launch buffer; browser checks local `Date.now()` every `250ms` (zero polling) | Server shifts `matchDeadline` by `1.65s` and sets a deadline timer; browser checks local `Date.now()` every `250ms` (zero polling) |
| **Points** | `+1` per right answer (shown as `0` until finish) | `+100` per right answer (shown as `0` until finish) |
| **Next button speed** | Switches right away; saves `POST /next` in background | Switches right away; saves `POST /next` in background |
| **Cleanup** | Old `COMPLETED` cleared on next start, logout, or `15m` sweep (`60m`/`120m` limits) | Finished/cancelled rooms deleted on leave/logout when empty, or `15m` sweep |

### Why Battle Uses Both HTTP and WebSockets

- **Why not ask the server every second (polling)?** Most replies are empty, it wastes server/database work, and it notices disconnects slowly.
- **Why not use only WebSockets?** STOMP messages are one-way and do not return direct HTTP status codes (`400`, `403`, `409`) or your personal `questions[]` list straight to the caller.
- **Why both works best:** HTTP handles `createRoom`, `joinRoom`, `nextQuestion`, and reconnect refreshes. WebSockets push live updates to everyone in the room right away and notice when a tab drops offline.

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

Key parts inside [PracticeService.java](../backend/src/main/java/com/quizroyale/quiz_royale/services/practice/PracticeService.java#L1-L282):
- **Constants & settings (`Lines 30–40`):** Default timed drill is `180` seconds. Launch countdown buffer is `app.match.launch-countdown-ms` (`1650ms` default). Completed drills expire after `60` minutes; abandoned drills after `120` minutes.
- **`startSession(User currentUser, StartPracticeRequest request)` (`Lines 52–109`):** Checks enough matching questions exist, deletes old `COMPLETED` drills for this user, picks unseen questions, shifts `startedAt` and `sessionDeadline` forward by `1.65s` for `TIMED` drills, and copies every question into `practice_questions`.
- **`nextQuestion` (`Lines 117–154`):** Checks you own the drill (`loadOwnedSession`, `Lines 182–194`). If time already ran out, marks unanswered questions `timedOut = true` and finishes (`finalizeExpiredSessionIfNeeded`, `Lines 202–214`). Otherwise saves your selected choice silently (updating permanent `user_category_stats`), moves to the next index, or marks `COMPLETED` on the last question.
- **`getSession` (`Lines 157–163`):** Auto-finishes expired timed drills on read.
- **Cleanup (`Lines 242–273`):** `cleanupSessionsOnLogout` wipes the user's temporary drills on logout (stats stay safe!). `cleanupStalePracticeSessions` runs every `15` minutes for users who closed their tab without logging out.

---

## 4. Example 1-Player Timed Practice Timeline

| Time | What Happens | On the Server | On the Browser |
| --- | --- | --- | --- |
| `00:00.000` | Clicks Start (`5` DSA, `TIMED` `180s`, unseen list `[12, 45, 78]`) | Copies `5` unseen questions into `practice_questions`, sets `sessionDeadline = 00:03:01.650` | Plays `3 -> 2 -> 1` while API runs |
| `00:01.650` | Countdown ends | `status = IN_PROGRESS`, index `0` | Opens `/practice/104`, saves 5 IDs in `sessionStorage`, shows full `03:00` clock (`Date.now()` check every `250ms`) |
| `00:12.400` | Presses `B`, then `Enter` | Background `POST /next` saves `"B"`, adds `+1` in DB, updates DSA stats | Shows Question 2 immediately (`0ms`) |
| `01:40.000` | Finishes Questions `2..5` | Marks `COMPLETED`, clears `sessionDeadline` | Waits for background saves, shows score `4/5`, `80.0%`, and explanations |
| Logout / `+60m` | Logs out or cleanup runs | Deletes session #104 and its `5` copied questions; keeps `user_category_stats` | Clears `sessionStorage` seen IDs |

---

## 5. How Battle Rooms Stay Safe When Players Click Together

In a live room, many things can happen at the exact same second: two players clicking Next, someone disconnecting, and the match timer expiring. [BattleService.java](../backend/src/main/java/com/quizroyale/quiz_royale/services/battle/BattleService.java#L1-L1354) keeps data safe with **5 simple rules**:

### Rule 1: `1024` Room Locks (`lockFor`, [`Lines 1135–1137`](../backend/src/main/java/com/quizroyale/quiz_royale/services/battle/BattleService.java#L1135-L1137))
```java
private final Object[] lockStripes = new Object[LOCK_STRIPES]; // 1024 fixed lock objects

private Object lockFor(String code) {
    return lockStripes[Math.floorMod(code.hashCode(), LOCK_STRIPES)];
}
```
Two actions on the **same** room take turns cleanly. Actions on **different** rooms run side by side without waiting.

### Rule 2 & 3: Save to DB Inside the Lock, Send WebSocket Messages After Unlocking ([`Lines 492–580`](../backend/src/main/java/com/quizroyale/quiz_royale/services/battle/BattleService.java#L492-L580))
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

### Rule 4: `8` Background Timer Threads (`battle-scheduler`, [`Lines 85–89, 1054–1063`](../backend/src/main/java/com/quizroyale/quiz_royale/services/battle/BattleService.java#L85-L89))
When a match starts, `scheduleMatchTimeout` sets a timer for `matchDeadline` (shifted forward by `1.65s`). If everyone finishes early, `cancelRoomTimer` cancels it. When the server shuts down, `@PreDestroy` stops the timer threads cleanly.

### Rule 5: Never Leak Answers or Other Players' Questions (`buildStateResponse`, [`Lines 1146–1232`](../backend/src/main/java/com/quizroyale/quiz_royale/services/battle/BattleService.java#L1146-L1232))
- Public broadcasts pass `viewerUserId = null`, so `questions` is `[]` and `review` is `[]`.
- `BattleRoomEvent` sends player standings once inside `room.participants` (no duplicate `leaderboard` copy).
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

### Multi-Tab-Aware Per-Room Disconnect Safety ([`Lines 96–97, 680–770`](../backend/src/main/java/com/quizroyale/quiz_royale/services/battle/BattleService.java#L680-L770))
`BattleService` tracks active WebSocket sessions **per `(roomCode, username)`** using two `ConcurrentHashMap`s (`Lines 96–97`):
- `roomUserActiveSessions`: maps `ROOMCODE:username` to the set of WebSocket `sessionId`s subscribed to `/topic/room/ROOMCODE`.
- `sessionRoomSubscriptions`: maps each `sessionId` to `{ subscriptionId -> roomCode }` so clean `UNSUBSCRIBE` and abrupt `DISCONNECT` frames both know which room(s) left.

So if Alice has **Room A** in Tab 1 and **Room B** (or `/socket-test`) in Tab 2, closing Tab 1 immediately starts the `30s` grace timer for **Room A** without waiting on Tab 2. Only opening **Room A** in two tabs keeps Room A online when one tab closes:
```java
private void detachSessionFromRoom(String roomCode, String username, String sessionId) {
    String key = disconnectKey(roomCode, username);
    boolean[] becameEmpty = new boolean[1];
    roomUserActiveSessions.computeIfPresent(key, (k, sessions) -> {
        sessions.remove(sessionId);
        if (sessions.isEmpty()) {
            becameEmpty[0] = true;
            return null; // Remove empty set atomically (no memory leak)
        }
        return sessions;
    });

    if (becameEmpty[0]) {
        markParticipantDisconnected(roomCode, username);
    }
}
```

### How Players Are Ordered (`Lines 1234–1251`)
- **During the match (`sortLiveProgress`):** Finished players first -> more questions answered -> faster total answer time -> joined earlier. *(Does not reveal who is right!)*
- **At the end (`sortFinalStandings`):** Higher score (`+100` each) -> faster `totalResponseTimeMs` -> joined earlier.

### Deleting Finished Rooms Cleanly (`deleteRooms`, `Lines 1030–1050`)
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
- **[BattleServiceTest.java](../backend/src/test/java/com/quizroyale/quiz_royale/services/battle/BattleServiceTest.java#L1-L408) (`11` unit tests):** Room creation (up to `16` max players), tie-breakers, ready/start rules, 1-click `advanceQuestion`, leave/cleanup behavior.
- **[BattleIntegrationTest.java](../backend/src/test/java/com/quizroyale/quiz_royale/BattleIntegrationTest.java#L1-L662) (`5` full tests):** Real HTTP + live STOMP clients, 1-click `POST /next`, `1s` disconnect grace, per-room multi-tab safety, reconnect state restore, timeout finish, and unseen draws.
- **[WebSocketFoundationIntegrationTest.java](../backend/src/test/java/com/quizroyale/quiz_royale/WebSocketFoundationIntegrationTest.java#L1-L154) (`2` full tests):** Bad JWT rejection on `CONNECT` and ping/pong echoes.

---

## 9. Timers, Locks & Player Cap Q&A

### Is the `250ms` clock polling the server?
No. Zero network requests happen during those `250ms` checks. The server sends the deadline timestamp (`sessionDeadline` or `matchDeadline`) once when the game starts. Inside the browser, `setInterval(..., 250)` only reads `Date.now()` locally and redraws the `MM:SS` text. Calling `Date.now()` four times a second makes sure the second digit flips right on time even if a browser tab slows down briefly.

### What do the `8` `battle-scheduler` timer threads actually do?
They only handle **two** background events:
1. Ending a match when `matchDeadline` hits `00:00` (`completeMatchByTimeout`).
2. Expiring a player's `30`-second reconnect grace window (`handleDisconnectGraceExpired`).

Answering a question or clicking Next runs on normal Tomcat HTTP request threads, not on `battle-scheduler`.

### Does the `3 -> 2 -> 1` countdown eat into match time?
No. The overlay runs `3 × 550ms = 1.65s`. Both `PracticeService` (`TIMED` mode) and `BattleService` shift `startedAt` and the deadline forward by `app.match.launch-countdown-ms` (`1650ms` default). The displayed clock is clamped to `<= durationSeconds`, so a `03:00` match starts cleanly at `03:00` right after `3 -> 2 -> 1` finishes (and never shows `03:01`).

### Why do locks block only the same room — and why `1024` locks?
Players in different rooms never edit the same database rows, so they can run side by side without waiting. Actions in the *same* room (two players finishing together, a disconnect, or a timeout) do share rows and must run one at a time.

Using `1024` fixed lock objects (`2^10`) in an array prevents leaking one lock object per old room code in memory. Two different room codes have only a `1 / 1024` (`~0.098%`) chance of sharing a lock slot by coincidence, while the entire array still takes only a few kilobytes of RAM.

### Why cap rooms at `2, 4, 8, 16` instead of `64`, and does partial fill work?
Yes, partial fill works. You can create a `16`-player room and start the match with `2`, `3`, or `10` players as long as everyone inside marks Ready.

The maximum cap is `16` instead of `64` because every `Next` click sends one `PROGRESS_UPDATED` event containing the room's full `participants` list to every player in that room. Even without the old duplicate `leaderboard` field:
- One round of clicks in a `16`-player room sends at most `16 × 16 = 256` participant entries.
- One round of clicks in a `64`-player room would send `64 × 64 = 4,096` entries (`16×` more bandwidth and serialization work per round), which grows quickly when multiple full rooms run at the same time.

Raising the cap to `16` gives bigger group battles while keeping network traffic and CPU usage steady on a small single server.
