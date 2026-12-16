# 03 — Complete REST Endpoints, STOMP Channels, All 27 DTOs & All 7 Services

> **What this guide covers:** Every HTTP REST route across all **6 REST controllers**, every STOMP message destination across both **2 WebSocket controllers**, real JSON request/response payloads and STOMP wire frames for every workflow, error JSON contracts, Mermaid state machines for `PracticeSession` and `BattleRoom`, every single one of all **27 immutable Java `record` DTOs**, and a method-by-method breakdown of all **7 service files** (`6` Spring `@Service` beans + `PasswordPolicy`) with **Why Used & Why Not Alternatives** notes. Zero analogies anywhere.
>
> **Previous:** [Database Schema & Entities](./02-DATABASE-ERD.md) · **Next:** [Frontend, TypeScript & Realtime STOMP Guide](./04-FRONTEND-AND-REALTIME-GUIDE.md)

---

## Table of Contents

1. [Unified Error JSON Contract & HTTP Status Table](#1-unified-error-json-contract--http-status-table)
2. [All 8 Controllers & Complete Request/Response Payloads](#2-all-8-controllers--complete-requestresponse-payloads)
3. [Lifecycle State Diagrams (`PracticeSession` & `BattleRoom`)](#3-lifecycle-state-diagrams-practicesession--battleroom)
4. [All 27 Immutable Java `record` DTOs (`dto/`) & Validation Rules](#4-all-27-immutable-java-record-dtos-dto--validation-rules)
5. [All 7 Service Files (`6` `@Service` Beans + `PasswordPolicy`)](#5-all-7-service-files-6-service-beans--passwordpolicy)

---

## 1. Unified Error JSON Contract & HTTP Status Table

All REST errors — whether triggered at [SecurityConfig](../backend/src/main/java/com/quizroyale/quiz_royale/config/SecurityConfig.java#L94-L103) (`401`/`403`) or inside controllers/services caught by [GlobalExceptionHandler](../backend/src/main/java/com/quizroyale/quiz_royale/config/GlobalExceptionHandler.java#L74-L88) — emit a consistent JSON payload (`errors` is included only on `@Valid` field errors):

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

| HTTP Code | Exact Endpoints / Conditions Returning It |
|---|---|
| `200 OK` | `health`, `login`, `/api/users/me`, `getCategories`, admin list/edit/import, practice `answer`/`next`/`get`/`stats`, battle `list`/`get`/`join`/`ready`/`start`/`next`/`cancel` |
| `201 Created` | `register`, admin `createQuestion`, `startSession` (`/api/practice/start`), `createRoom` (`/api/battle/rooms`) |
| `204 No Content` | `logout` (`POST /api/auth/logout`), admin `deleteQuestion`, `leaveRoom` (`POST /api/battle/rooms/{code}/leave`) |
| `400 Bad Request` | `@Valid` validation failures, username contained in password, invalid JSON/enum, insufficient matching questions, empty/malformed CSV header, `<2` or unready players on start, `nextQuestion` missing `selectedOption` on unanswered prompt |
| `401 Unauthorized` | Missing/expired/tampered JWT (`JwtAuthenticationFilter`), wrong login password (`UserService.login`) |
| `403 Forbidden` | `PLAYER` calling `/api/admin/**` or `/api/users`, wrong portal login tab (`expectedRole`), reading another player's practice session, peeking into `IN_PROGRESS`/`COMPLETED` battle without joining, non-host calling `/start` or `/cancel` |
| `404 Not Found` | Unknown `userId`, `questionId`, `sessionId`, or `roomCode` |
| `409 Conflict` | Duplicate email/username/question text, already-answered question on `/answer`, joining full or already-started room, toggling ready outside `WAITING` |
| `413 Payload Too Large` | Uploaded CSV file exceeding Spring Boot `5 MB` multipart limit (`GlobalExceptionHandler.handleMaxUploadSize`) |

---

## 2. All 8 Controllers & Complete Request/Response Payloads

### 2.1 [AuthController.java](../backend/src/main/java/com/quizroyale/quiz_royale/controllers/user/AuthController.java#L1-L61) (`/api/auth`)

| Method | Path | Auth Required | Handler & Return |
|---|---|---|---|
| `GET` | `/api/auth/health` | Public (`permitAll`) | `health()` (`Lines 36–39`): `200` `{"status":"UP"}` |
| `POST` | `/api/auth/register` | Public | `register(@Valid RegisterRequest)` (`Lines 41–45`): `201 AuthResponse` |
| `POST` | `/api/auth/login` | Public | `login(@Valid LoginRequest)` (`Lines 47–51`): `200 AuthResponse` |
| `POST` | `/api/auth/logout` | JWT Required (`Line 80` in `SecurityConfig`) | `logout(@AuthenticationPrincipal User)` (`Lines 53–60`): deletes user Practice sessions, disconnects finished Battle rooms, returns `204 No Content` |

```json
// POST /api/auth/register -> Request (always creates Role.PLAYER; no role field accepted)
{ "username": "ranjan", "email": "Ranjan@Example.com", "password": "Password123!" }

// POST /api/auth/login -> Request (expectedRole optional: 'PLAYER' | 'ADMIN')
{ "usernameOrEmail": "ranjan", "password": "Password123!", "expectedRole": "PLAYER" }

// 201 Created (register) or 200 OK (login) -> AuthResponse
{
  "token": "eyJhbGciOiJIUzM4NCJ9...",
  "tokenType": "Bearer",
  "user": { "id": 2, "username": "ranjan", "email": "ranjan@example.com", "role": "PLAYER", "createdAt": "2026-12-07T10:00:00" }
}
```

### 2.2 [UserController.java](../backend/src/main/java/com/quizroyale/quiz_royale/controllers/user/UserController.java#L1-L39) (`/api/users`)

| Method | Path | Role Required | Handler & Return |
|---|---|---|---|
| `GET` | `/api/users/me` | Any authenticated user | `getCurrentUser` (`Lines 23–26`): `200 UserResponse` |
| `GET` | `/api/users` | `ADMIN` only | `getAllUsers` (`Lines 29–32`): `200 List<UserResponse>` |
| `GET` | `/api/users/{id}` | `ADMIN` only | `getUserById(@PathVariable Long id)` (`Lines 35–38`): `200 UserResponse` or `404` |

### 2.3 [QuestionController.java](../backend/src/main/java/com/quizroyale/quiz_royale/controllers/question/QuestionController.java#L1-L26) (`/api/questions`)

- **`GET /api/questions/categories`** (`Lines 22–25`, Authenticated): Returns all 9 CS subjects (`1,000` seeded questions total: `DSA` has `112` split `38 EASY, 37 MEDIUM, 37 HARD`; all other 8 categories have `111` split `37 EASY, 37 MEDIUM, 37 HARD`):

```json
[
  { "category": "DSA", "displayName": "DSA", "totalQuestions": 112, "easyCount": 38, "mediumCount": 37, "hardCount": 37 },
  { "category": "JAVA", "displayName": "Java", "totalQuestions": 111, "easyCount": 37, "mediumCount": 37, "hardCount": 37 }
]
```

### 2.4 [AdminQuestionController.java](../backend/src/main/java/com/quizroyale/quiz_royale/controllers/question/AdminQuestionController.java#L1-L67) (`/api/admin/questions` — `ROLE_ADMIN`)

| Method | Path | Inputs (`Lines`) | Return & Rules |
|---|---|---|---|
| `POST` | `/api/admin/questions` | `@Valid QuestionRequest` (`Lines 30–34`) | `201 QuestionResponse` (`409` duplicate `questionText`) |
| `GET` | `/api/admin/questions` | Optional `?category=&difficulty=` (`Lines 36–42`) | `200 List<QuestionResponse>` sorted newest `id DESC` |
| `GET` | `/api/admin/questions/{id}` | `@PathVariable Long id` (`Lines 44–47`) | `200 QuestionResponse` or `404` |
| `PUT` | `/api/admin/questions/{id}` | `{id}` + `@Valid QuestionRequest` (`Lines 49–55`) | `200 QuestionResponse` (`404` / `409`) |
| `DELETE` | `/api/admin/questions/{id}` | `{id}` (`Lines 57–61`) | `204 No Content` (old snapshots remain untouched!) |
| `POST` | `/api/admin/questions/import` | Multipart `"file"` `<= 5 MB` (`Lines 63–66`) | `200 CsvImportResponse` (`400` bad file/header, `413` > `5 MB`) |

```json
// 200 OK -> CsvImportResponse returned by POST /api/admin/questions/import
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

### 2.5 [PracticeController.java](../backend/src/main/java/com/quizroyale/quiz_royale/controllers/practice/PracticeController.java#L1-L65) (`/api/practice` — Authenticated)

| Method | Path | Inputs (`Lines`) | Return |
|---|---|---|---|
| `POST` | `/api/practice/start` | `@Valid StartPracticeRequest` (`Lines 24–31`) | `201 PracticeSessionResponse` (`score=0`, `review=[]`, `questions[]` spoiler-free) |
| `GET` | `/api/practice/stats` | Caller JWT (`Lines 33–38`) | `200 List<CategoryStatsResponse>` (`9` subjects) |
| `POST` | `/api/practice/{sessionId}/answer` | `{sessionId}` + `@Valid PracticeAnswerRequest` (`Lines 40–47`) | `200 PracticeAnswerFeedbackResponse` (2-step silent record; `409` duplicate) |
| `POST` | `/api/practice/{sessionId}/next` | `{sessionId}` + optional `@Valid PracticeAnswerRequest` (`Lines 49–56`) | `200 PracticeSessionResponse` (1-click record + advance; unlocks `review[]` on finish or timeout) |
| `GET` | `/api/practice/{sessionId}` | `{sessionId}` (`Lines 58–64`) | `200 PracticeSessionResponse` (auto-finalizes expired `TIMED` sessions) |

```json
// POST /api/practice/start -> Request
{
  "category": "DSA",
  "difficulty": "MEDIUM",
  "questionCount": 5,
  "mode": "TIMED",
  "durationSeconds": 180,
  "excludeQuestionIds": [12, 45, 78]
}

// 201 Created -> IN_PROGRESS PracticeSessionResponse (answers & explanations masked as null!)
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
  "questions": [ "...all 5 spoiler-free PracticeQuestionView cards..." ],
  "review": []
}

// POST /api/practice/104/next -> Request on each step: { "selectedOption": "B" }
// Once final question completes (or timer expires), status flips to COMPLETED and review[] unlocks:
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
      "explanation": "Bottom-up Floyd build visits most nodes near leaves, bounding total swaps cleanly to O(n).",
      "correct": true,
      "timedOut": false
    }
  ]
}
```

### 2.6 [BattleController.java](../backend/src/main/java/com/quizroyale/quiz_royale/controllers/battle/BattleController.java#L1-L104) (`/api/battle/rooms` — Authenticated)

| Method | Path | Inputs (`Lines`) | Return & Purpose |
|---|---|---|---|
| `GET` | `/api/battle/rooms` | Caller JWT (`Lines 28–31`) | `200 List<BattleRoomStateResponse>` (open `WAITING` + user's `IN_PROGRESS` rooms) |
| `POST` | `/api/battle/rooms` | `@Valid CreateRoomRequest` (`Lines 33–39`) | `201 BattleRoomStateResponse` (host created as `ready=true`) |
| `GET` | `/api/battle/rooms/{roomCode}` | `{roomCode}` (`Lines 41–47`) | `200 BattleRoomStateResponse` (`403` for non-participants once `IN_PROGRESS`/`COMPLETED`) |
| `POST` | `/api/battle/rooms/{roomCode}/join` | `{roomCode}` (`Lines 49–55`) | `200 BattleRoomStateResponse` (adds guest while `WAITING`, OR cancels `30s` disconnect timer & syncs active questions/review) |
| `POST` | `/api/battle/rooms/{roomCode}/leave` | `{roomCode}` (`Lines 57–64`) | `204 No Content` (cleans waiting/active state; deletes `COMPLETED`/`CANCELLED` room once last connected viewer exits) |
| `POST` | `/api/battle/rooms/{roomCode}/ready` | `ReadyToggleRequest` (`Lines 66–73`) | `200 BattleRoomStateResponse` (REST fallback when WebSocket is offline/reconnecting) |
| `POST` | `/api/battle/rooms/{roomCode}/start` | Optional `@Valid StartBattleRequest` (`Lines 75–86`) | `200 BattleRoomStateResponse` (REST fallback for host start; supports `excludeQuestionIds`) |
| `POST` | `/api/battle/rooms/{roomCode}/next` | Optional `@Valid BattleNextRequest` (`Lines 88–95`) | `200 BattleRoomStateResponse` (records option, locks question, moves only caller ahead, or finalizes match if all online players finished) |
| `POST` | `/api/battle/rooms/{roomCode}/cancel` | `{roomCode}` (`Lines 97–103`) | `200 BattleRoomStateResponse` (host only; broadcasts `ROOM_CANCELLED`) |

```json
// POST /api/battle/rooms -> Request
{ "category": "JAVA", "difficulty": null, "questionCount": 5, "durationSeconds": 180, "maxPlayers": 4 }

// POST /api/battle/rooms/K7M2P9/next -> Request: { "selectedOption": "C" }
// 200 OK -> IN_PROGRESS BattleRoomStateResponse (scores masked as 0 until completion; caller gets own questions[])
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
  "questions": [ "...all 5 BattleQuestionView objects (no correctOption or explanation fields!)..." ],
  "viewerFinished": false,
  "review": [],
  "winnerUsername": null
}
```

### 2.7 [BattleWebSocketController.java](../backend/src/main/java/com/quizroyale/quiz_royale/controllers/battle/BattleWebSocketController.java#L1-L70) & [WebSocketPingController.java](../backend/src/main/java/com/quizroyale/quiz_royale/controllers/websocket/WebSocketPingController.java#L1-L43)

| Inbound STOMP Destination | Method & Validation | Outbound Broadcast / Reply |
|---|---|---|
| `/app/room/{roomCode}/ready` | `toggleReady` (`@Valid ReadyToggleRequest`) | Sends `BattleRoomEvent` (`READY_CHANGED`) to `/topic/room/{roomCode}` |
| `/app/room/{roomCode}/start` | `startMatch` (`@Payload(required=false) StartBattleRequest`) | Snapshots questions, starts `matchDeadline` timer, sends `MATCH_STARTED` to `/topic/room/{roomCode}` |
| `/app/room/{roomCode}/answer` | `submitAnswer` (**deliberately no `@Valid`**) | Sends spoiler-free `BattleSubmissionAck` to `/user/queue/battle` + `PROGRESS_UPDATED` to `/topic/room/{roomCode}` |
| *(Errors inside `@MessageMapping`)* | `@MessageExceptionHandler(ResponseStatusException.class)` (`Lines 60–69`) | `@SendToUser("/queue/errors")` -> `{ status, message, timestamp }` |
| `/app/ping` / `/app/ping/private` | `WebSocketPingController` (`Lines 23–42`) | Broadcasts `PingResponse` to `/topic/pong` OR replies privately via `/user/queue/reply` |

```text
// Example STOMP wire frame sent by client -> /app/room/K7M2P9/answer
SEND
destination:/app/room/K7M2P9/answer
content-type:application/json

{"questionNumber":1,"selectedOption":"B"}\0
```

```json
// 1. Private reply delivered ONLY to sender on /user/queue/battle (BattleSubmissionAck)
{ "accepted": true, "questionNumber": 1, "selectedOption": "B", "reason": null, "timestamp": "2026-12-07T10:00:12.400Z" }

// 2. Private error delivered on /user/queue/errors if controller throws ResponseStatusException (e.g. non-host calls /start)
{ "status": 403, "message": "Only the host can start the match", "timestamp": "2026-12-07T10:00:08.110Z" }

// 3. Room broadcast pushed to ALL subscribers on /topic/room/K7M2P9 (viewerUserId=null so room.questions=[] & review=[])
{
  "type": "MATCH_COMPLETED",
  "roomCode": "K7M2P9",
  "message": "All players finished! Final scores locked.",
  "room": { "roomCode": "K7M2P9", "status": "COMPLETED", "questions": [], "review": [], "winnerUsername": "alice", "..." : "..." },
  "leaderboard": [
    { "rank": 1, "username": "alice", "score": 500, "correctAnswers": 5, "answeredCount": 5, "finished": true, "totalResponseTimeMs": 19400 },
    { "rank": 2, "username": "bob", "score": 400, "correctAnswers": 4, "answeredCount": 5, "finished": true, "totalResponseTimeMs": 22100 }
  ],
  "winnerUsername": "alice",
  "timestamp": "2026-12-07T10:00:49.012Z"
}
```

**Why does `submitAnswer` deliberately omit `@Valid` (`Line 54`)?**
With `@Valid`, Spring throws `MethodArgumentNotValidException` before reaching `BattleService`, bypassing `/user/queue/battle`. Accepting raw `BattleAnswerRequest` lets `BattleService.submitAnswer` check `request == null || request.selectedOption() == null || request.questionNumber() < 1` and push a structured `BattleSubmissionAck(accepted=false, reason=...)` privately to `/user/queue/battle`.

**Why does `BattleRoomPage` use Hybrid REST + STOMP instead of sending `create`/`join`/`next` over STOMP?**
REST calls return direct HTTP `200`/`201` responses carrying **only the caller's private `questions[]`** plus standard status codes (`400`, `403`, `409`) tied directly to UI `await` promises (`useSerializedStepQueue`). STOMP broadcasts to `/topic/room/{code}` go to *all* players (`viewerUserId = null`), making STOMP ideal for instant multi-screen fan-out (`PLAYER_JOINED`, `READY_CHANGED`, `MATCH_STARTED`, `PROGRESS_UPDATED`, `MATCH_COMPLETED`, `ROOM_CANCELLED`) while keeping private per-player question/review payloads strictly on REST.

---

## 3. Lifecycle State Diagrams (`PracticeSession` & `BattleRoom`)

```mermaid
stateDiagram-v2
    [*] --> IN_PROGRESS: "POST /api/practice/start (snapshot PracticeQuestion rows)"
    IN_PROGRESS --> IN_PROGRESS: "POST /next on non-final question while before sessionDeadline"
    IN_PROGRESS --> COMPLETED: "Final question answered OR sessionDeadline expired on TIMED next/getSession"
    COMPLETED --> [*]: "Deleted on next startSession, POST /auth/logout, or 60m/120m @Scheduled cleanup"
```

```mermaid
stateDiagram-v2
    [*] --> WAITING: "POST /api/battle/rooms (host ready=true)"
    WAITING --> IN_PROGRESS: "Host starts (>= 2 players & all ready)"
    WAITING --> CANCELLED: "Host cancels, all leave, or grace timers remove last player"
    IN_PROGRESS --> COMPLETED: "All connected players finish OR continuous matchDeadline expires"
    IN_PROGRESS --> CANCELLED: "Host cancels OR all connected players leave / 30s drop grace expires"
    COMPLETED --> [*]: "Deleted via leaveRoom/logout once 0 connected viewers remain, or 30m @Scheduled TTL"
    CANCELLED --> [*]: "Deleted via leaveRoom/logout once 0 connected viewers remain, or 30m @Scheduled TTL"
```

---

## 4. All 27 Immutable Java `record` DTOs (`dto/`) & Validation Rules

All **27 top-level `record` files** under `backend/src/main/java/com/quizroyale/quiz_royale/dto/` decouple API JSON shapes from mutable SQL entities:

### 4.1 User & Auth DTOs (`dto/user/` — 4 records)
1. **`RegisterRequest`** (`21` lines): `@NotBlank @Size(min=3, max=50) username`, `@NotBlank @Email email`, `@NotBlank @Pattern(PasswordPolicy.STRONG_PASSWORD_REGEX) password`.
2. **`LoginRequest`** (`18` lines): `@NotBlank usernameOrEmail`, `@NotBlank password`, optional `User.Role expectedRole` (2-arg convenience constructor passes `null`).
3. **`UserResponse`** (`23` lines): `(Long id, String username, String email, String role, LocalDateTime createdAt)` — never exposes `password`.
4. **`AuthResponse`** (`11` lines): `(String token, String tokenType, UserResponse user)` — secondary constructor hardcodes `"Bearer"`.

### 4.2 Question & Admin DTOs (`dto/question/` — 4 records)
5. **`QuestionRequest`** (`41` lines): `@NotBlank questionText`, `@NotBlank @Size(max=500) optionA..optionD`, `@NotNull OptionChoice correctOption`, `@NotBlank explanation`, `@NotNull Category category`, `@NotNull Difficulty difficulty`.
6. **`QuestionResponse`** (`39` lines): `(Long id, questionText, optionA..D, correctOption, explanation, category, categoryDisplayName, difficulty, createdAt, updatedAt)` — used in `/admin`.
7. **`CategorySummaryResponse`** (`10` lines): `(category, displayName, long totalQuestions, easyCount, mediumCount, hardCount)`.
8. **`CsvImportResponse`** (`23` lines): `(int totalRows, importedCount, duplicateCount, invalidCount, List<RowIssue> skippedDuplicates, List<RowIssue> invalidRows)` + nested `record RowIssue(int rowNumber, String detail)`.

### 4.3 Solo Practice DTOs (`dto/practice/` — 6 records)
9. **`StartPracticeRequest`** (`46` lines): nullable `Category category` (`Mixed`), nullable `Difficulty difficulty`, `@Min(1) @Max(50) Integer questionCount` (defaults to `10`), `@NotNull PracticeMode mode`, `@Min(5) @Max(1800) Integer durationSeconds`, `@Size(max=5000) Set<Long> excludeQuestionIds` (plus 5-arg constructor).
10. **`PracticeAnswerRequest`** (`9` lines): `@NotNull OptionChoice selectedOption`.
11. **`PracticeQuestionView`** (`43` lines): `(int questionNumber, Long questionId, questionText, optionA..D, category, categoryDisplayName, difficulty, boolean answered, String selectedOption, String correctOption, String explanation, Boolean correct, Boolean timedOut)` — keeps `correctOption`, `explanation`, `correct`, and `timedOut` strictly **`null`** while `revealAnswers == false`.
12. **`PracticeSessionResponse`** (`82` lines): `(sessionId, mode, status, category, difficulty, totalQuestions, currentQuestionIndex, answeredCount, score, accuracyPercentage, durationSeconds, sessionDeadline, remainingSeconds, currentQuestion, questions, review)` — keeps `score = 0` & `review = []` while `IN_PROGRESS`, computes `remainingSeconds` ceiling math at `Line 47`, and rounds `accuracyPercentage` to `0.1%`.
13. **`PracticeAnswerFeedbackResponse`** (`10` lines): `(sessionId, questionNumber, accepted, selectedOption, totalQuestions, hasNextQuestion)` — spoiler-free confirmation.
14. **`CategoryStatsResponse`** (`19` lines): `(category, displayName, answeredCount, correctCount, accuracyPercentage)` — computes `0.1%` rounded percentage automatically.

### 4.4 Live Battle DTOs (`dto/battle/` — 11 records)
15. **`CreateRoomRequest`** (`35` lines): nullable `category` / `difficulty`, `@Min(1) @Max(50) Integer questionCount` (default `10`), `@Min(5) @Max(1800) Integer durationSeconds` (default `180`), `@Min(2) @Max(8) Integer maxPlayers` (default `8`).
16. **`ReadyToggleRequest`** (`3` lines): `(boolean ready)`.
17. **`StartBattleRequest`** (`10` lines): optional `@Size(max=5000) Set<Long> excludeQuestionIds`.
18. **`BattleAnswerRequest`** (`13` lines): `(@Min(1) int questionNumber, @NotNull OptionChoice selectedOption)`.
19. **`BattleNextRequest`** (`9` lines): `(@NotNull OptionChoice selectedOption)`.
20. **`BattleLeaderboardEntry`** (`15` lines): `(rank, username, score, correctAnswers, answeredCount, currentQuestionNumber, finished, totalResponseTimeMs, host, ready, connected)` — keeps `score = 0` & `correctAnswers = 0` until room leaves `IN_PROGRESS`.
21. **`BattleQuestionView`** (`42` lines): `(questionNumber, questionId, totalQuestions, questionText, optionA..D, category, categoryDisplayName, difficulty, alreadyAnswered, selectedOption)` — physically has **no `correctOption` or `explanation` fields**.
22. **`BattleQuestionReviewView`** (`40` lines): `(questionNumber, questionText, optionA..D, category, categoryDisplayName, difficulty, correctOption, explanation, selectedOption, answered, correct)` — populated only on `COMPLETED`.
23. **`BattleRoomStateResponse`** (`26` lines): Full room snapshot carrying personalized `currentQuestion` / `questions` / `viewerFinished` / `review` when `viewerUserId != null`, or masked `null` / `[]` on broadcasts (`viewerUserId == null`).
24. **`BattleRoomEvent`** (`26` lines): `(EventType type, roomCode, message, BattleRoomStateResponse room, List<BattleLeaderboardEntry> leaderboard, winnerUsername, timestamp)` — `EventType`: `PLAYER_JOINED`, `PLAYER_LEFT`, `PLAYER_DISCONNECTED`, `PLAYER_RECONNECTED`, `READY_CHANGED`, `MATCH_STARTED`, `PROGRESS_UPDATED`, `MATCH_COMPLETED`, `ROOM_CANCELLED`.
25. **`BattleSubmissionAck`** (`11` lines): `(accepted, questionNumber, selectedOption, reason, timestamp)` — zero correctness spoilers.

### 4.5 WebSocket Diagnostics DTOs (`dto/websocket/` — 2 records)
26. **`PingMessage`** (`3` lines): `(String message)`.
27. **`PingResponse`** (`9` lines): `(String username, String reply, Instant timestamp)`.

---

## 5. All 7 Service Files (`6` `@Service` Beans + `PasswordPolicy`)

### 5.1 [PasswordPolicy.java](../backend/src/main/java/com/quizroyale/quiz_royale/services/user/PasswordPolicy.java#L1-L40)
Pure `final` utility class (zero bean overhead) shared by `@Pattern` validation, `UserService`, and startup `DataInitializer`. Enforces `8–128` non-whitespace chars (`upper`, `lower`, `digit`, special char) plus rejecting passwords containing the username (`>= 3` chars).

### 5.2 [UserService.java](../backend/src/main/java/com/quizroyale/quiz_royale/services/user/UserService.java#L1-L98)
- `register` (`Lines 30–58`): Trims `username` (preserves case), lowercases `email`, validates `PasswordPolicy`, rejects existing email/username (`409`), encodes via `BCrypt`, saves `Role.PLAYER`, returns `AuthResponse`.
- `login` (`Lines 60–82`): Queries `findByUsernameOrEmail`, checks `passwordEncoder.matches` (`401`), enforces portal `expectedRole` (`403`), returns JWT.
- `getAllUsers` & `getUserById` (`Lines 84–97`): Admin queries (`@Transactional(readOnly = true)`).

### 5.3 [JwtService.java](../backend/src/main/java/com/quizroyale/quiz_royale/services/user/JwtService.java#L1-L89)
Lazy `volatile`-cached HMAC `SecretKey` parsing, `generateToken`, and `extractUsernameIfValid` (detailed line-by-line in [01 § 6](01-ARCHITECTURE-AND-FLOW.md#6-jwt-signing--verification-line-by-line-jwtservicejava)).

### 5.4 [QuestionService.java](../backend/src/main/java/com/quizroyale/quiz_royale/services/question/QuestionService.java#L1-L197)
- CRUD (`createQuestion` `Lines 34–56`, `getQuestions` `58–64`, `findMatchingEntities` `66–77`, `getQuestionById` `79–84`, `updateQuestion` `86–108` using `existsByQuestionTextIgnoreCaseAndIdNot`, `deleteQuestion` `110–116`).
- `getCategorySummaries` (`Lines 118–148`): Single `GROUP BY` aggregate query mapped into `EnumMap<Category, Map<Difficulty, Long>>`.
- `selectQuestionsWithExclusions` (`Lines 154–192`): Shared static draw algorithm used by both `PracticeService.startSession` and `BattleService.startMatch` — splits candidate pool into `unseen` (`!excluded.contains(id)`) and `seen`, shuffles `unseen` randomly first, and falls back randomly to `seen` only after unseen questions are exhausted. *(Why this client `excludeQuestionIds` + server shuffle approach vs. storing per-user `user_seen_questions` history rows in PostgreSQL? Zero extra database rows per play per user while preventing consecutive-match repeats until all questions in that subject are visited.)*

### 5.5 [QuestionImportService.java](../backend/src/main/java/com/quizroyale/quiz_royale/services/question/QuestionImportService.java#L1-L293)
Handles both `DataInitializer` boot seeding and admin `.csv` uploads using BOM removal, `findAllLowercaseQuestionTexts()` `HashSet` dedupe, alias normalization (`parseCategory`), batch `saveAll`, and RFC-4180 quote handling (`parseCsvLine` — detailed line-by-line in [01 § 9.2](01-ARCHITECTURE-AND-FLOW.md#92-questionimportservicejava)).

### 5.6 [PracticeService.java](../backend/src/main/java/com/quizroyale/quiz_royale/services/practice/PracticeService.java#L1-L324)
Handles `startSession` (`48–103`), `submitAnswer` (`106–151`), overloaded `nextQuestion` (`154–196`), `getSession` (`199–205`), `getCategoryStats` (`208–222`), `finalizeExpiredSessionIfNeeded` (`244–256`), `cleanupSessionsOnLogout` (`284–292`), and `@Scheduled cleanupStalePracticeSessions` (`294–315` — detailed line-by-line in [06 § 3](06-REALTIME-PRACTICE-AND-BATTLE-DEEP-DIVE.md#3-practice-engine-deep-dive-practiceservice-1324--practicepage-1773)).

### 5.7 [BattleService.java](../backend/src/main/java/com/quizroyale/quiz_royale/services/battle/BattleService.java#L1-L1410)
Full real-time room state machine, `256` striped locks, `TransactionTemplate`, `battle-scheduler` daemon timers, `submitAnswer`, `advanceQuestion`, flat `+100` scoring + 3-tier tie-breaker, multi-tab WebSocket presence + `30s` grace timer, `handleUserLogout`, and `@Scheduled` room sweeping (covered in full line-by-line detail inside [06-REALTIME-PRACTICE-AND-BATTLE-DEEP-DIVE.md](06-REALTIME-PRACTICE-AND-BATTLE-DEEP-DIVE.md)).
