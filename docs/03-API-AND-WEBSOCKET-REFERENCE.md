# 03 — API Endpoints, WebSocket Channels, DTOs & Services

> **What this guide covers:** Every HTTP URL (**6 REST controllers**), every live STOMP channel (**2 WebSocket controllers**), sample JSON messages, both game state diagrams, all **27 DTO records**, and all **7 service files**.
>
> Written in short, plain sentences with **no analogies**. Previous: [02 — Database Tables & Queries](./02-DATABASE-ERD.md) · Next: [04 — Frontend & TypeScript Guide](./04-FRONTEND-AND-REALTIME-GUIDE.md)

---

## Table of Contents

1. [Error Format & HTTP Status Codes](#1-error-format--http-status-codes)
2. [All 8 Controllers & Sample Payloads](#2-all-8-controllers--sample-payloads)
3. [How Practice & Battle Change States](#3-how-practice--battle-change-states)
4. [All 27 DTO Records (Request & Response Shapes)](#4-all-27-dto-records-request--response-shapes)
5. [All 7 Service Files](#5-all-7-service-files)

---

## 1. Error Format & HTTP Status Codes

Every error from [SecurityConfig](../backend/src/main/java/com/quizroyale/quiz_royale/config/SecurityConfig.java#L94-L103) or [GlobalExceptionHandler](../backend/src/main/java/com/quizroyale/quiz_royale/config/GlobalExceptionHandler.java#L74-L88) returns the same JSON shape (`errors` is added only when form fields fail validation):

```json
{
  "timestamp": "2026-12-07T16:45:00.123456",
  "status": 400,
  "error": "Bad Request",
  "message": "Validation failed",
  "errors": {
    "username": "Username must be between 3 and 50 characters",
    "password": "Password must be 8-128 characters with uppercase, lowercase, a number, a special character, and no spaces"
  }
}
```

| Code | When You See It |
|---|---|
| `200 OK` | Request succeeded (login, get data, edit, import CSV, next question, cancel room). |
| `201 Created` | Something new was created (new user, new question, new practice drill, new battle room). |
| `204 No Content` | Done, nothing to send back (logout, delete question, leave room). |
| `400 Bad Request` | Bad input (weak password, bad JSON, missing CSV header, not enough questions, `<2` or unready players). |
| `401 Unauthorized` | Missing, expired, or fake JWT token, or wrong password. |
| `403 Forbidden` | Logged in, but not allowed (player calling `/api/admin/**`, wrong login tab, non-host starting/cancelling). |
| `404 Not Found` | That user, question, practice session, or room code does not exist. |
| `409 Conflict` | Duplicate email/username/question, answering the same question twice, joining a full or started room. |
| `413 Payload Too Large` | Uploaded CSV file is bigger than `5 MB`. |

---

## 2. All 8 Controllers & Sample Payloads

### 2.1 [AuthController.java](../backend/src/main/java/com/quizroyale/quiz_royale/controllers/user/AuthController.java#L1-L61) (`/api/auth`)

| Method | URL | Login Needed? | What It Does |
|---|---|---|---|
| `GET` | `/api/auth/health` | No | Returns `{"status":"UP"}` so the navbar knows the server is alive (`Lines 36–39`). |
| `POST` | `/api/auth/register` | No | Creates a `PLAYER` account and returns a JWT (`201`, `Lines 41–45`). |
| `POST` | `/api/auth/login` | No | Checks username/email + password (+ optional tab role) and returns a JWT (`200`, `Lines 47–51`). |
| `POST` | `/api/auth/logout` | Yes | Deletes the user's practice sessions, disconnects finished rooms, returns `204` (`Lines 53–60`). |

```json
// POST /api/auth/register
{ "username": "ranjan", "email": "Ranjan@Example.com", "password": "Password123!" }

// POST /api/auth/login (expectedRole is optional: "PLAYER" or "ADMIN")
{ "usernameOrEmail": "ranjan", "password": "Password123!", "expectedRole": "PLAYER" }

// Reply (201 on register, 200 on login)
{
  "token": "eyJhbGciOiJIUzM4NCJ9...",
  "tokenType": "Bearer",
  "user": { "id": 2, "username": "ranjan", "email": "ranjan@example.com", "role": "PLAYER", "createdAt": "2026-12-07T10:00:00" }
}
```

### 2.2 [UserController.java](../backend/src/main/java/com/quizroyale/quiz_royale/controllers/user/UserController.java#L1-L39) (`/api/users`)

| Method | URL | Who Can Call | What It Returns |
|---|---|---|---|
| `GET` | `/api/users/me` | Any logged-in user | Your own profile (`Lines 23–26`). |
| `GET` | `/api/users` | `ADMIN` only | List of all users (`Lines 29–32`). |
| `GET` | `/api/users/{id}` | `ADMIN` only | One user by ID, or `404` (`Lines 35–38`). |

### 2.3 [QuestionController.java](../backend/src/main/java/com/quizroyale/quiz_royale/controllers/question/QuestionController.java#L1-L26) (`/api/questions`)

- **`GET /api/questions/categories`** (`Lines 22–25`, logged-in users): Returns question counts for all 9 CS subjects (`1,000` total starter rows: `DSA` has `112` split `38 / 37 / 37`; the other 8 have `111` split `37 / 37 / 37`):

```json
[
  { "category": "DSA", "displayName": "DSA", "totalQuestions": 112, "easyCount": 38, "mediumCount": 37, "hardCount": 37 },
  { "category": "JAVA", "displayName": "Java", "totalQuestions": 111, "easyCount": 37, "mediumCount": 37, "hardCount": 37 }
]
```

### 2.4 [AdminQuestionController.java](../backend/src/main/java/com/quizroyale/quiz_royale/controllers/question/AdminQuestionController.java#L1-L67) (`/api/admin/questions` — `ADMIN` only)

| Method | URL | What It Does |
|---|---|---|
| `POST` | `/api/admin/questions` | Adds one new question (`201`, or `409` if duplicate text). |
| `GET` | `/api/admin/questions` | Lists questions, optional `?category=&difficulty=` filters. |
| `GET` | `/api/admin/questions/{id}` | Fetches one question (`404` if missing). |
| `PUT` | `/api/admin/questions/{id}` | Updates a question (`404` or `409`). |
| `DELETE` | `/api/admin/questions/{id}` | Hard-deletes a question (`204`). Old match copies stay safe. |
| `POST` | `/api/admin/questions/import` | Uploads a CSV file (`"file"` field, max `5 MB`) and returns an import summary. |

```json
// Example reply from POST /api/admin/questions/import
{
  "totalRows": 12,
  "importedCount": 9,
  "duplicateCount": 2,
  "invalidCount": 1,
  "skippedDuplicates": [
    { "rowNumber": 4, "detail": "Duplicate question: Which Java keyword prevents subclassing?" },
    { "rowNumber": 9, "detail": "Duplicate question: What is ACID durability?" }
  ],
  "invalidRows": [
    { "rowNumber": 7, "detail": "Invalid difficulty 'EXPERT' (expected EASY, MEDIUM, or HARD)" }
  ]
}
```

### 2.5 [PracticeController.java](../backend/src/main/java/com/quizroyale/quiz_royale/controllers/practice/PracticeController.java#L1-L65) (`/api/practice` — logged-in users)

| Method | URL | What It Does |
|---|---|---|
| `POST` | `/api/practice/start` | Starts a drill (`201`). Answers, score (`0`), and `review` (`[]`) stay hidden. |
| `GET` | `/api/practice/stats` | Returns your lifetime accuracy for all 9 subjects. |
| `POST` | `/api/practice/{sessionId}/answer` | Older 2-step way to save an answer without moving forward (`409` if already answered). |
| `POST` | `/api/practice/{sessionId}/next` | Saves your choice (optional body) and moves ahead. Unlocks `review` when finished. |
| `GET` | `/api/practice/{sessionId}` | Loads a session. Auto-finishes `TIMED` sessions if time already ran out. |

```json
// POST /api/practice/start
{
  "category": "DSA",
  "difficulty": "MEDIUM",
  "questionCount": 5,
  "mode": "TIMED",
  "durationSeconds": 180,
  "excludeQuestionIds": [12, 45, 78]
}

// Reply while running (IN_PROGRESS): right answer and explanation are null
{
  "sessionId": 104,
  "mode": "TIMED",
  "status": "IN_PROGRESS",
  "category": "DSA",
  "difficulty": "MEDIUM",
  "totalQuestions": 5,
  "currentQuestionIndex": 0,
  "answeredCount": 0,
  "score": 0,
  "accuracyPercentage": 0.0,
  "durationSeconds": 180,
  "sessionDeadline": "2026-12-07T10:03:00Z",
  "remainingSeconds": 180,
  "currentQuestion": {
    "questionNumber": 1,
    "questionId": 211,
    "questionText": "What is the time complexity of heapify build on n elements?",
    "optionA": "O(log n)",
    "optionB": "O(n)",
    "optionC": "O(n log n)",
    "optionD": "O(n^2)",
    "category": "DSA",
    "categoryDisplayName": "DSA",
    "difficulty": "MEDIUM",
    "answered": false,
    "selectedOption": null,
    "correctOption": null,
    "explanation": null,
    "correct": null,
    "timedOut": null
  },
  "questions": [ "...all 5 hidden-answer questions..." ],
  "review": []
}

// Reply after finishing (COMPLETED): answers and explanations unlock
{
  "sessionId": 104,
  "status": "COMPLETED",
  "score": 4,
  "accuracyPercentage": 80.0,
  "review": [
    {
      "questionNumber": 1,
      "selectedOption": "B",
      "correctOption": "B",
      "explanation": "Bottom-up Floyd build does most work near the leaves, so total time is O(n).",
      "correct": true,
      "timedOut": false
    }
  ]
}
```

### 2.6 [BattleController.java](../backend/src/main/java/com/quizroyale/quiz_royale/controllers/battle/BattleController.java#L1-L104) (`/api/battle/rooms` — logged-in users)

| Method | URL | What It Does |
|---|---|---|
| `GET` | `/api/battle/rooms` | Lists open `WAITING` rooms plus active matches you already joined. |
| `POST` | `/api/battle/rooms` | Creates a new room (`201`). Host starts as `ready = true`. |
| `GET` | `/api/battle/rooms/{roomCode}` | Loads room state (`403` if you did not join an active/finished match). |
| `POST` | `/api/battle/rooms/{roomCode}/join` | Joins a `WAITING` room, or reconnects you and cancels your `30s` disconnect timer. |
| `POST` | `/api/battle/rooms/{roomCode}/leave` | Leaves a room (`204`). Deletes finished/cancelled rooms once the last viewer leaves. |
| `POST` | `/api/battle/rooms/{roomCode}/ready` | REST backup to toggle Ready if WebSocket is reconnecting. |
| `POST` | `/api/battle/rooms/{roomCode}/start` | REST backup for the host to start (accepts optional `excludeQuestionIds`). |
| `POST` | `/api/battle/rooms/{roomCode}/next` | Saves your choice and moves **only you** to the next question. Ends match when all online players finish. |
| `POST` | `/api/battle/rooms/{roomCode}/cancel` | Host cancels the room and notifies everyone (`ROOM_CANCELLED`). |

```json
// POST /api/battle/rooms
{ "category": "JAVA", "difficulty": null, "questionCount": 5, "durationSeconds": 180, "maxPlayers": 4 }

// POST /api/battle/rooms/K7M2P9/next -> { "selectedOption": "C" }
// Reply while running (IN_PROGRESS): scores stay 0; you get only your own questions[]
{
  "roomCode": "K7M2P9",
  "status": "IN_PROGRESS",
  "hostUsername": "alice",
  "questionCount": 5,
  "durationSeconds": 180,
  "matchDeadline": "2026-12-07T10:03:00Z",
  "remainingSeconds": 162,
  "participants": [
    { "rank": 1, "username": "alice", "score": 0, "correctAnswers": 0, "answeredCount": 2, "currentQuestionNumber": 3, "finished": false, "totalResponseTimeMs": 9410, "host": true, "ready": true, "connected": true },
    { "rank": 2, "username": "bob", "score": 0, "correctAnswers": 0, "answeredCount": 1, "currentQuestionNumber": 2, "finished": false, "totalResponseTimeMs": 5120, "host": false, "ready": true, "connected": true }
  ],
  "currentQuestion": {
    "questionNumber": 3,
    "questionId": 305,
    "totalQuestions": 5,
    "questionText": "Which functional interface represents a single-argument predicate?",
    "optionA": "Function<T, R>",
    "optionB": "Consumer<T>",
    "optionC": "Predicate<T>",
    "optionD": "Supplier<T>",
    "category": "JAVA",
    "categoryDisplayName": "Java",
    "difficulty": "EASY",
    "alreadyAnswered": false,
    "selectedOption": null
  },
  "questions": [ "...all 5 BattleQuestionView objects (no answer or explanation fields)..." ],
  "viewerFinished": false,
  "review": [],
  "winnerUsername": null
}
```

### 2.7 WebSocket Controllers: [BattleWebSocketController.java](../backend/src/main/java/com/quizroyale/quiz_royale/controllers/battle/BattleWebSocketController.java#L1-L70) & [WebSocketPingController.java](../backend/src/main/java/com/quizroyale/quiz_royale/controllers/websocket/WebSocketPingController.java#L1-L43)

| Client Sends To | Method | Server Replies To |
|---|---|---|
| `/app/room/{roomCode}/ready` | `toggleReady` (`@Valid`) | Broadcasts `READY_CHANGED` to `/topic/room/{roomCode}`. |
| `/app/room/{roomCode}/start` | `startMatch` | Picks questions, starts timer, broadcasts `MATCH_STARTED` to `/topic/room/{roomCode}`. |
| `/app/room/{roomCode}/answer` | `submitAnswer` (no `@Valid`) | Sends private `BattleSubmissionAck` to `/user/queue/battle` + `PROGRESS_UPDATED` to `/topic/room/{roomCode}`. |
| *(Any error in those methods)* | `handleStatusError` (`Lines 60–69`) | Sends `{ status, message, timestamp }` privately to `/user/queue/errors`. |
| `/app/ping` / `/app/ping/private` | `WebSocketPingController` | Sends echo to `/topic/pong` (everyone) or `/user/queue/reply` (only sender). |

```text
// Example raw STOMP message sent by a client
SEND
destination:/app/room/K7M2P9/answer
content-type:application/json

{"questionNumber":1,"selectedOption":"B"}\0
```

```json
// Private reply on /user/queue/battle (does NOT say right or wrong)
{ "accepted": true, "questionNumber": 1, "selectedOption": "B", "reason": null, "timestamp": "2026-12-07T10:00:12.400Z" }

// Private error on /user/queue/errors (e.g. guest tries to start)
{ "status": 403, "message": "Only the host can start the match", "timestamp": "2026-12-07T10:00:08.110Z" }

// Public room update on /topic/room/K7M2P9 (questions[] and review[] are empty so nothing leaks!)
{
  "type": "MATCH_COMPLETED",
  "roomCode": "K7M2P9",
  "message": "All players finished! Final scores locked.",
  "room": { "roomCode": "K7M2P9", "status": "COMPLETED", "questions": [], "review": [], "winnerUsername": "alice" },
  "leaderboard": [
    { "rank": 1, "username": "alice", "score": 500, "correctAnswers": 5, "answeredCount": 5, "finished": true, "totalResponseTimeMs": 19400 },
    { "rank": 2, "username": "bob", "score": 400, "correctAnswers": 4, "answeredCount": 5, "finished": true, "totalResponseTimeMs": 22100 }
  ],
  "winnerUsername": "alice",
  "timestamp": "2026-12-07T10:00:49.012Z"
}
```

- **Why does `submitAnswer` skip `@Valid` (`Line 54`)?** If we used `@Valid`, invalid data would throw an error before reaching `BattleService`, skipping `/user/queue/battle`. Skipping it lets `BattleService` send a clean `{ accepted: false, reason: ... }` reply directly to `/user/queue/battle`.
- **Why mix REST and STOMP in Battle Mode?** Broadcasts to `/topic/room/{code}` go to **every** player, so they never carry private question lists or error codes for one click. REST (`create`, `join`, `next`) returns your own `questions[]` and clear HTTP status codes straight to the caller. STOMP pushes live updates to everyone else right away.

---

## 3. How Practice & Battle Change States

```mermaid
stateDiagram-v2
    [*] --> IN_PROGRESS: "POST /api/practice/start"
    IN_PROGRESS --> IN_PROGRESS: "POST /next (not last question, time left)"
    IN_PROGRESS --> COMPLETED: "Last question done OR timer ended"
    COMPLETED --> [*]: "Deleted on next start, logout, or cleanup sweep"
```

```mermaid
stateDiagram-v2
    [*] --> WAITING: "POST /api/battle/rooms"
    WAITING --> IN_PROGRESS: "Host starts (2+ players, all ready)"
    WAITING --> CANCELLED: "Host cancels or everyone leaves"
    IN_PROGRESS --> COMPLETED: "All online players finish OR matchDeadline ends"
    IN_PROGRESS --> CANCELLED: "Host cancels or everyone leaves/drops"
    COMPLETED --> [*]: "Deleted on leave/logout (0 viewers left) or 30m cleanup"
    CANCELLED --> [*]: "Deleted on leave/logout (0 viewers left) or 30m cleanup"
```

---

## 4. All 27 DTO Records (Request & Response Shapes)

All 27 files live in `backend/src/main/java/com/quizroyale/quiz_royale/dto/` as immutable Java `record`s.

### User & Auth (`dto/user/` — 4 records)
1. **`RegisterRequest`** (`21` lines): `username` (`3–50`), `email`, `password` (matches `PasswordPolicy`).
2. **`LoginRequest`** (`18` lines): `usernameOrEmail`, `password`, optional `expectedRole`.
3. **`UserResponse`** (`23` lines): `id`, `username`, `email`, `role`, `createdAt` (no password).
4. **`AuthResponse`** (`11` lines): `token`, `tokenType` (`"Bearer"`), `user`.

### Questions & Admin (`dto/question/` — 4 records)
5. **`QuestionRequest`** (`41` lines): `questionText`, `optionA`..`optionD` (max `500`), `correctOption`, `explanation`, `category`, `difficulty`.
6. **`QuestionResponse`** (`39` lines): Same fields plus `id`, `categoryDisplayName`, `createdAt`, `updatedAt`.
7. **`CategorySummaryResponse`** (`10` lines): `category`, `displayName`, `totalQuestions`, `easyCount`, `mediumCount`, `hardCount`.
8. **`CsvImportResponse`** (`23` lines): `totalRows`, `importedCount`, `duplicateCount`, `invalidCount`, `skippedDuplicates`, `invalidRows` (with nested `RowIssue(rowNumber, detail)`).

### Solo Practice (`dto/practice/` — 6 records)
9. **`StartPracticeRequest`** (`46` lines): `category` (nullable), `difficulty` (nullable), `questionCount` (`1–50`, default `10`), `mode`, `durationSeconds` (`5–1800`), `excludeQuestionIds` (max `5000`).
10. **`PracticeAnswerRequest`** (`9` lines): `selectedOption`.
11. **`PracticeQuestionView`** (`43` lines): Question fields plus `answered`, `selectedOption`, and hidden `correctOption`/`explanation`/`correct`/`timedOut` (`null` until finished).
12. **`PracticeSessionResponse`** (`82` lines): Full drill status, masked `score` (`0`), `remainingSeconds`, `questions`, and `review` (`[]` until finished).
13. **`PracticeAnswerFeedbackResponse`** (`10` lines): Spoiler-free reply from `POST /answer`.
14. **`CategoryStatsResponse`** (`19` lines): `category`, `displayName`, `answeredCount`, `correctCount`, `accuracyPercentage`.

### Live Battle (`dto/battle/` — 11 records)
15. **`CreateRoomRequest`** (`35` lines): `category`, `difficulty`, `questionCount` (`1–50`, default `10`), `durationSeconds` (`5–1800`, default `180`), `maxPlayers` (`2–8`, default `8`).
16. **`ReadyToggleRequest`** (`3` lines): `ready`.
17. **`StartBattleRequest`** (`10` lines): Optional `excludeQuestionIds` (max `5000`).
18. **`BattleAnswerRequest`** (`13` lines): `questionNumber` (`>= 1`), `selectedOption`.
19. **`BattleNextRequest`** (`9` lines): `selectedOption`.
20. **`BattleLeaderboardEntry`** (`15` lines): `rank`, `username`, `score`, `correctAnswers`, `answeredCount`, `currentQuestionNumber`, `finished`, `totalResponseTimeMs`, `host`, `ready`, `connected`. (`score` and `correctAnswers` stay `0` while running.)
21. **`BattleQuestionView`** (`42` lines): Question text/options + `alreadyAnswered` + `selectedOption`. Has **no** `correctOption` or `explanation` field at all.
22. **`BattleQuestionReviewView`** (`40` lines): Full review item unlocked only on `COMPLETED`.
23. **`BattleRoomStateResponse`** (`26` lines): Room settings, deadline, participants, and caller's personal `questions`/`review` (empty on public broadcasts).
24. **`BattleRoomEvent`** (`26` lines): `type` (`PLAYER_JOINED`, `PLAYER_LEFT`, `PLAYER_DISCONNECTED`, `PLAYER_RECONNECTED`, `READY_CHANGED`, `MATCH_STARTED`, `PROGRESS_UPDATED`, `MATCH_COMPLETED`, `ROOM_CANCELLED`), `roomCode`, `message`, `room`, `leaderboard`, `winnerUsername`, `timestamp`.
25. **`BattleSubmissionAck`** (`11` lines): `accepted`, `questionNumber`, `selectedOption`, `reason`, `timestamp`.

### Socket Diagnostics (`dto/websocket/` — 2 records)
26. **`PingMessage`** (`3` lines): `message`.
27. **`PingResponse`** (`9` lines): `username`, `reply`, `timestamp`.

---

## 5. All 7 Service Files

1. **[PasswordPolicy.java](../backend/src/main/java/com/quizroyale/quiz_royale/services/user/PasswordPolicy.java#L1-L40):** Checks password strength (`8–128` chars, upper, lower, number, symbol, no spaces, and must not contain username).
2. **[UserService.java](../backend/src/main/java/com/quizroyale/quiz_royale/services/user/UserService.java#L1-L98):** Handles `register` (always `PLAYER`, BCrypt hash), `login` (password + tab role check), and admin user lookups.
3. **[JwtService.java](../backend/src/main/java/com/quizroyale/quiz_royale/services/user/JwtService.java#L1-L89):** Creates and checks `24h` JWT tokens (covered in [01 § 6](01-ARCHITECTURE-AND-FLOW.md#6-creating--checking-login-tokens-jwtservicejava)).
4. **[QuestionService.java](../backend/src/main/java/com/quizroyale/quiz_royale/services/question/QuestionService.java#L1-L197):** Admin CRUD, 1-query category counts, and `selectQuestionsWithExclusions` (`Lines 154–192`), which picks unseen questions randomly first and only reuses seen ones after you run out of unseen ones. *(Why do this instead of saving a seen-history table in SQL? Zero extra database rows per user!)*
5. **[QuestionImportService.java](../backend/src/main/java/com/quizroyale/quiz_royale/services/question/QuestionImportService.java#L1-L293):** Reads startup seed CSV and admin uploads with quote support and 1-query duplicate checks (covered in [01 § 9](01-ARCHITECTURE-AND-FLOW.md#9-startup-seeding--csv-upload-datainitializer--questionimportservice)).
6. **[PracticeService.java](../backend/src/main/java/com/quizroyale/quiz_royale/services/practice/PracticeService.java#L1-L324):** Solo practice rules, deadlines, stats, logout cleanup, and `15m` cleanup job (covered in [06 § 3](06-REALTIME-PRACTICE-AND-BATTLE-DEEP-DIVE.md#3-how-solo-practice-runs-step-by-step)).
7. **[BattleService.java](../backend/src/main/java/com/quizroyale/quiz_royale/services/battle/BattleService.java#L1-L1410):** Rooms, `256` room locks, `TransactionTemplate` saves, `battle-scheduler` timers, `30s` disconnect grace, scoring, tie-breakers, and cleanup (covered in [06](06-REALTIME-PRACTICE-AND-BATTLE-DEEP-DIVE.md)).
