# 03 — All 8 Controllers, All 26 Request/Response Shapes & All 7 Service Files (Complete Reference)

This file lists every URL endpoint, live STOMP message channel, validation rule, JSON example, data `record` shape, and service business rule in Quiz Royale — explained in clear everyday English so you know exactly what goes in, what comes out, and why every rule exists.

---

## Table of Contents
1. [How Error JSON Always Looks](#1-how-error-json-always-looks)
2. [All 8 Controllers & Real Request / Response Examples](#2-all-8-controllers--real-request--response-examples)
3. [All 26 Top-Level `record` Shapes (`dto/`) & Validation Rules](#3-all-26-top-level-record-shapes-dto--validation-rules)
4. [All 7 Service Files (`6` Spring `@Service` Beans + `PasswordPolicy`) — Method-by-Method Guide](#4-all-7-service-files-6-spring-service-beans--passwordpolicy--method-by-method-guide)

---

## 1. How Error JSON Always Looks

Whenever anything fails in a REST endpoint, [GlobalExceptionHandler.java](../backend/src/main/java/com/quizroyale/quiz_royale/config/GlobalExceptionHandler.java) (or `SecurityConfig.writeJsonError` for `401`/`403` errors before reaching controllers) sends the exact same JSON shape back to React:

```json
{
  "timestamp": "2026-11-30T04:15:00.123456",
  "status": 400,
  "error": "Bad Request",
  "message": "Validation failed",
  "errors": {
    "username": "Username must be between 3 and 50 characters",
    "email": "Must be a valid email address"
  }
}
```
*(The `errors` map only appears when `@Valid` form/JSON field rules fail — Auth and Admin forms read `errors` to print red messages right below each input box.)*

---

## 2. All 8 Controllers & Real Request / Response Examples

### 2.1 [AuthController.java](../backend/src/main/java/com/quizroyale/quiz_royale/controllers/user/AuthController.java) — Base path `/api/auth`

| Method | Path | What You Send | What Comes Back |
|---|---|---|---|
| `GET` | `/api/auth/health` | Nothing (Public) | `200` `{"status":"UP"}` (used by Navbar API indicator & cloud health checks) |
| `POST` | `/api/auth/register` | `@Valid RegisterRequest` (Public) | `201 AuthResponse` (`400` on weak/invalid password, `409` if email or username is already taken) |
| `POST` | `/api/auth/login` | `@Valid LoginRequest` (Public) | `200 AuthResponse` (`401` if username/email or password is wrong; `403` if optional `expectedRole` mismatches user's DB role) |
| `POST` | `/api/auth/logout` | JWT Token (`Authenticated`) | `204 No Content` (cleans up that user's Practice sessions and disconnects them from finished Battle rooms, deleting viewerless finished rooms immediately) |

```json
// POST /api/auth/login -> Request body (expectedRole is optional; frontend sends 'PLAYER' or 'ADMIN')
{ "usernameOrEmail": "ranjan", "password": "Password123!", "expectedRole": "PLAYER" }

// 200 OK -> AuthResponse (UserResponse never includes the password hash!)
{
  "token": "eyJhbGciOiJIUzM4NCJ9...",
  "tokenType": "Bearer",
  "user": {
    "id": 2,
    "username": "ranjan",
    "email": "ranjan@example.com",
    "role": "PLAYER",
    "createdAt": "2026-11-30T04:00:00"
  }
}
```

### 2.2 [UserController.java](../backend/src/main/java/com/quizroyale/quiz_royale/controllers/user/UserController.java) — Base path `/api/users`

| Method | Path | Who Can Call | What Comes Back |
|---|---|---|---|
| `GET` | `/api/users/me` | Any logged-in user | `200 UserResponse` for the caller (`UserResponse.from(currentUser)`) |
| `GET` | `/api/users` | Admins only (`ADMIN`) | `200 List<UserResponse>` |
| `GET` | `/api/users/{id}` | Admins only (`ADMIN`) | `200 UserResponse` (`404` if ID doesn't exist) |

### 2.3 [QuestionController.java](../backend/src/main/java/com/quizroyale/quiz_royale/controllers/question/QuestionController.java) — Base path `/api/questions` (Logged-in users)

- **`GET /api/questions/categories`** → Returns all 9 CS subjects (`DSA`, `JAVA`, `PYTHON`, `CPP`, `OOPS`, `DBMS`, `OPERATING_SYSTEMS`, `COMPUTER_NETWORKS`, `SYSTEM_DESIGN`) with total and difficulty counts (`1,000` starter questions total: `112` in `DSA` split `38 EASY, 37 MEDIUM, 37 HARD`, and `111` in every other category split `37 EASY, 37 MEDIUM, 37 HARD`):

```json
[
  {
    "category": "DSA",
    "displayName": "DSA",
    "totalQuestions": 112,
    "easyCount": 38,
    "mediumCount": 37,
    "hardCount": 37
  }
]
```

### 2.4 [AdminQuestionController.java](../backend/src/main/java/com/quizroyale/quiz_royale/controllers/question/AdminQuestionController.java) — Base path `/api/admin/questions` (Admins only)

| Method | Path | Input / Parameters | Status & Return |
|---|---|---|---|
| `POST` | `/api/admin/questions` | `@Valid QuestionRequest` | `201 QuestionResponse` (`409` if duplicate question text) |
| `GET` | `/api/admin/questions` | `?category=&difficulty=` (optional filters) | `200 List<QuestionResponse>` (newest ID first) |
| `GET` | `/api/admin/questions/{id}` | URL `{id}` | `200 QuestionResponse` (`404` if missing) |
| `PUT` | `/api/admin/questions/{id}` | URL `{id}` + `@Valid QuestionRequest` | `200 QuestionResponse` (`404` / `409`) |
| `DELETE` | `/api/admin/questions/{id}` | URL `{id}` | `204 No Content` (hard deletes row; old quiz snapshots stay safe!) |
| `POST` | `/api/admin/questions/import` | Uploaded file in part named `"file"` (max `5 MB`) | `200 CsvImportResponse` (`400` if empty/bad header/missing file, `413` if > `5 MB`) |

```json
// POST /api/admin/questions -> Request (QuestionRequest)
{
  "questionText": "What does the Dependency Inversion Principle (DIP) require?",
  "optionA": "Low-level SQL code controls UI components",
  "optionB": "Both high-level policy and low-level details depend on abstractions",
  "optionC": "All dependencies must be static globals",
  "optionD": "Subclasses override every parent field",
  "correctOption": "B",
  "explanation": "Depending on shared interfaces instead of concrete classes decouples business rules from storage or HTTP frameworks.",
  "category": "OOPS",
  "difficulty": "HARD"
}
```

Example CSV file (`questions.csv`) showing valid rows, comma inside quotes, escaped quotes `""`, duplicate detection, bad rows, and category alias `"OOP"`:

```csv
questionText,optionA,optionB,optionC,optionD,correctOption,explanation,category,difficulty
"What does ""ACID"" mean in DBMS?","Atomicity, Consistency, Isolation, Durability","All, Columns","Cache, Index","None",A,"ACID protects transactions.",DBMS,EASY
"What does ""ACID"" mean in DBMS?","A","B","C","D",A,"Duplicate inside same upload",DBMS,EASY
"Bad option row","A","B","C","D",Z,"Invalid option Z",JAVA,MEDIUM
"Missing column row","A","B"
"Unclosed quote row,"A","B","C","D",A,"Missing closing quote",CPP,EASY
"What does Encapsulation bundle?","Data and methods","Ports only","SQL tables","Threads only",A,"Groups state and methods.",OOP,EASY
```

```bash
# Uploading the CSV using curl (the React Admin page sends this using FormData)
curl -X POST http://localhost:8080/api/admin/questions/import \
  -H "Authorization: Bearer <ADMIN_JWT>" \
  -F "file=@questions.csv"
```

```json
// 200 OK -> CsvImportResponse (good rows save, bad/duplicate rows report their exact line numbers!)
{
  "totalRows": 6,
  "importedCount": 2,
  "duplicateCount": 1,
  "invalidCount": 3,
  "skippedDuplicates": [
    { "rowNumber": 3, "detail": "Duplicate question: What does \"ACID\" mean in DBMS?" }
  ],
  "invalidRows": [
    { "rowNumber": 4, "detail": "Invalid correctOption 'Z' (expected A, B, C, or D)" },
    { "rowNumber": 5, "detail": "Expected 9 columns but found 3" },
    { "rowNumber": 6, "detail": "Malformed CSV quotes" }
  ]
}

// 413 Payload Too Large -> when uploaded file exceeds 5 MB (GlobalExceptionHandler.handleMaxUploadSize)
{
  "timestamp": "2026-12-01T03:15:00.100",
  "status": 413,
  "error": "Payload Too Large",
  "message": "Uploaded CSV file exceeds maximum allowed size (5 MB)"
}
```

### 2.5 [PracticeController.java](../backend/src/main/java/com/quizroyale/quiz_royale/controllers/practice/PracticeController.java) — Base path `/api/practice` (Logged-in users)

| Method | Path | Body | Return |
|---|---|---|---|
| `POST` | `/api/practice/start` | `@Valid StartPracticeRequest` | `201 PracticeSessionResponse` |
| `GET` | `/api/practice/stats` | None | `200 List<CategoryStatsResponse>` (all 9 subjects) |
| `POST` | `/api/practice/{sessionId}/answer` | `@Valid PracticeAnswerRequest` | `200 PracticeAnswerFeedbackResponse` (records pick silently; hides right/wrong & explanation until `COMPLETED`) |
| `POST` | `/api/practice/{sessionId}/next` | Optional `@Valid PracticeAnswerRequest` | `200 PracticeSessionResponse` (1-click submits optional `selectedOption` and moves to next question — or unlocks score + `review[]` on completion / timeout) |
| `GET` | `/api/practice/{sessionId}` | None | `200 PracticeSessionResponse` (finalizes `COMPLETED` automatically if continuous `sessionDeadline` expired) |

```json
// POST /api/practice/start -> Request (excludeQuestionIds optional)
{
  "category": "DSA",
  "difficulty": "EASY",
  "questionCount": 5,
  "mode": "TIMED",
  "durationSeconds": 180,
  "excludeQuestionIds": [12, 18]
}

// 201 Created -> PracticeSessionResponse (score=0, review=[], and correctOption/explanation are null until COMPLETED!)
{
  "sessionId": 5,
  "mode": "TIMED",
  "status": "IN_PROGRESS",
  "category": "DSA",
  "difficulty": "EASY",
  "totalQuestions": 5,
  "currentQuestionIndex": 0,
  "answeredCount": 0,
  "score": 0,
  "accuracyPercentage": 0.0,
  "durationSeconds": 180,
  "sessionDeadline": "2026-11-30T05:13:00Z",
  "remainingSeconds": 180,
  "currentQuestion": {
    "questionNumber": 1,
    "questionId": 1,
    "questionText": "What is the worst-case time complexity of binary search on a sorted array of n elements?",
    "optionA": "O(1)",
    "optionB": "O(log n)",
    "optionC": "O(n)",
    "optionD": "O(n log n)",
    "category": "DSA",
    "categoryDisplayName": "DSA",
    "difficulty": "EASY",
    "answered": false,
    "selectedOption": null,
    "correctOption": null,
    "explanation": null,
    "correct": null,
    "timedOut": null
  },
  "review": []
}

// POST /api/practice/5/next -> Request (1-click submit & advance!)
{ "selectedOption": "B" }

// Optional POST /api/practice/5/answer -> 200 OK PracticeAnswerFeedbackResponse (spoiler-free!)
{
  "sessionId": 5,
  "questionNumber": 1,
  "accepted": true,
  "selectedOption": "B",
  "totalQuestions": 5,
  "hasNextQuestion": true
}
```

### 2.6 [BattleController.java](../backend/src/main/java/com/quizroyale/quiz_royale/controllers/battle/BattleController.java) — Base path `/api/battle/rooms` (Logged-in users)

| Method | Path | Body | Return |
|---|---|---|---|
| `GET` | `/api/battle/rooms` | None | `200 List<BattleRoomStateResponse>` (open `WAITING` rooms + your own `IN_PROGRESS` matches) |
| `POST` | `/api/battle/rooms` | `@Valid CreateRoomRequest` | `201 BattleRoomStateResponse` |
| `GET` | `/api/battle/rooms/{roomCode}` | None | `200 BattleRoomStateResponse` (non-participants can inspect `WAITING` rooms before joining; `403` if an outsider tries viewing `IN_PROGRESS` / `COMPLETED`) |
| `POST` | `/api/battle/rooms/{roomCode}/join` | None | `200 BattleRoomStateResponse` (adds new player if waiting, OR restores state & cancels 30s drop timer on reconnect!) |
| `POST` | `/api/battle/rooms/{roomCode}/leave` | None | `204 No Content` |
| `POST` | `/api/battle/rooms/{roomCode}/ready` | `ReadyToggleRequest` | `200 BattleRoomStateResponse` (backup route used by `BattleRoomPage` if WebSocket is reconnecting) |
| `POST` | `/api/battle/rooms/{roomCode}/start` | Optional `@Valid StartBattleRequest` | `200 BattleRoomStateResponse` (host only; needs `>= 2` players all ready; backup route if WebSocket is reconnecting) |
| `POST` | `/api/battle/rooms/{roomCode}/next` | Optional `@Valid BattleNextRequest` (`{ selectedOption }`) | `200 BattleRoomStateResponse` (1-click submit+lock+advance: records optional `selectedOption` and moves **only the caller** to their next question — or marks `viewerFinished = true` and completes the match if all connected players finished) |
| `POST` | `/api/battle/rooms/{roomCode}/cancel` | None | `200 BattleRoomStateResponse` (host only) |

```json
// POST /api/battle/rooms -> Request
{
  "category": "JAVA",
  "difficulty": "MEDIUM",
  "questionCount": 25,
  "durationSeconds": 180,
  "maxPlayers": 4
}

// 201 Created -> BattleRoomStateResponse
{
  "roomCode": "K7M2P9",
  "status": "WAITING",
  "hostUsername": "ranjan",
  "category": "JAVA",
  "difficulty": "MEDIUM",
  "questionCount": 25,
  "durationSeconds": 180,
  "maxPlayers": 4,
  "matchDeadline": null,
  "remainingSeconds": 180,
  "participants": [
    {
      "rank": 1,
      "username": "ranjan",
      "score": 0,
      "correctAnswers": 0,
      "answeredCount": 0,
      "currentQuestionNumber": 1,
      "finished": false,
      "totalResponseTimeMs": 0,
      "host": true,
      "ready": true,
      "connected": true
    }
  ],
  "currentQuestion": null,
  "viewerFinished": false,
  "review": [],
  "winnerUsername": null,
  "createdAt": "2026-11-30T05:15:00Z",
  "startedAt": null,
  "completedAt": null
}
```

### 2.7 [BattleWebSocketController.java](../backend/src/main/java/com/quizroyale/quiz_royale/controllers/battle/BattleWebSocketController.java) — Live STOMP Messages

| Client Sends To (`SEND`) | Input Check | What Server Does & Sends Back |
|---|---|---|
| `/app/room/{roomCode}/ready` | `@Valid ReadyToggleRequest` | Toggles ready status → broadcasts `READY_CHANGED` to `/topic/room/{roomCode}` |
| `/app/room/{roomCode}/start` | `Principal` (host) + optional `StartBattleRequest` | Picks unseen/random question snapshots (`excludeQuestionIds`), sets whole-battle `matchDeadline`, broadcasts `MATCH_STARTED` → each client calls `getRoom` / `joinRoom` to load Question #1 + spoiler-free `questions[]` |
| `/app/room/{roomCode}/answer` | **Intentionally skips `@Valid`** | Records pick (`100` internal pts if right, `0` if wrong) → sends spoiler-free `BattleSubmissionAck` to `/user/queue/battle` and broadcasts `PROGRESS_UPDATED` (scores still masked `0`) to `/topic/room/{roomCode}` |

> **Why skip `@Valid` on `submitAnswer`?** With `@Valid`, a malformed message throws an error before reaching `BattleService`. Accepting raw `BattleAnswerRequest` and checking `request == null || request.selectedOption() == null || request.questionNumber() < 1` manually inside `BattleService.submitAnswer` sends the player a helpful private `BattleSubmissionAck(accepted=false, ...)` message cleanly! Errors thrown in `/ready` or `/start` (`ResponseStatusException`) are caught by `@MessageExceptionHandler` (`Lines 53–62`) and sent privately to `/user/queue/errors` (`{ status, message, timestamp }`).

**Example STOMP Messages Sent by Server:**
```json
// Private reply (/user/queue/battle) -> BattleSubmissionAck (no correctness/score spoiler until match ends!)
{
  "accepted": true,
  "questionNumber": 1,
  "selectedOption": "B",
  "reason": null,
  "timestamp": "2026-11-30T05:20:03.200Z"
}

// Public broadcast (/topic/room/K7M2P9) -> BattleRoomEvent (EventType.PROGRESS_UPDATED)
{
  "type": "PROGRESS_UPDATED",
  "roomCode": "K7M2P9",
  "message": "ranjan answered question 1 of 25",
  "room": { "roomCode": "K7M2P9", "status": "IN_PROGRESS", "participants": [ ... ] },
  "leaderboard": [
    { "rank": 1, "username": "ranjan", "score": 0, "correctAnswers": 0, "answeredCount": 1, "currentQuestionNumber": 1, "finished": false, "totalResponseTimeMs": 3200, "host": true, "ready": true, "connected": true },
    { "rank": 2, "username": "bob", "score": 0, "correctAnswers": 0, "answeredCount": 0, "currentQuestionNumber": 1, "finished": false, "totalResponseTimeMs": 0, "host": false, "ready": true, "connected": true }
  ],
  "winnerUsername": null,
  "timestamp": "2026-11-30T05:20:03.210Z"
}
```

### Battle Room Life Cycle

```mermaid
stateDiagram-v2
    [*] --> WAITING: POST /api/battle/rooms
    WAITING --> IN_PROGRESS: Host starts (>= 2 players & all ready)
    WAITING --> CANCELLED: Host cancels / all players leave or time out
    IN_PROGRESS --> COMPLETED: All connected players click Next past final question OR matchDeadline expires
    IN_PROGRESS --> CANCELLED: Host cancels / all connected players leave or 30s drop timer expires
```

### 2.8 [WebSocketPingController.java](../backend/src/main/java/com/quizroyale/quiz_royale/controllers/websocket/WebSocketPingController.java) — Socket Diagnostics

- **`/app/ping`** (`@SendTo("/topic/pong")`) → Sends `PingResponse(principal.getName(), "Broadcast pong: " + request.message(), Instant.now())` to everyone on `/socket-test`.
- **`/app/ping/private`** → Sends `PingResponse` only back to the sender's `/user/queue/reply`.

---

## 3. All 26 Top-Level `record` Shapes (`dto/`) & Validation Rules

All **26 top-level DTO records** inside `dto/` are read-only Java `record` containers (values cannot change after creation):

### Auth & User (`dto/user/` — 4 records)
1. **`RegisterRequest`**: `@NotBlank @Size(min=3, max=50) String username`, `@NotBlank @Email String email`, `@NotBlank @Pattern(PasswordPolicy.STRONG_PASSWORD_REGEX) String password` (`8–128` chars, upper + lower + number + special char, no spaces).
2. **`LoginRequest`**: `@NotBlank String usernameOrEmail`, `@NotBlank String password`, `User.Role expectedRole` (optional — `2`-arg constructor defaults to `null`; frontend tabs pass `PLAYER` or `ADMIN`).
3. **`UserResponse`**: `(Long id, String username, String email, String role, LocalDateTime createdAt)`.
4. **`AuthResponse`**: `(String token, String tokenType, UserResponse user)` (2-arg constructor sets `tokenType = "Bearer"`).

### Question Bank & Admin (`dto/question/` — 4 records)
5. **`QuestionRequest`**: `@NotBlank String questionText`, `@NotBlank @Size(max=500) String optionA..D`, `@NotNull OptionChoice correctOption`, `@NotBlank String explanation`, `@NotNull Category category`, `@NotNull Difficulty difficulty`.
6. **`QuestionResponse`**: `(Long id, String questionText, optionA..D, correctOption, explanation, category, categoryDisplayName, difficulty, LocalDateTime createdAt, updatedAt)`.
7. **`CategorySummaryResponse`**: `(String category, String displayName, long totalQuestions, long easyCount, long mediumCount, long hardCount)`.
8. **`CsvImportResponse`**: `(int totalRows, int importedCount, int duplicateCount, int invalidCount, List<RowIssue> skippedDuplicates, List<RowIssue> invalidRows)` (includes nested `RowIssue(int rowNumber, String detail)`).

### Solo Practice (`dto/practice/` — 6 records)
9. **`StartPracticeRequest`**: `Category category` (nullable = Mixed), `Difficulty difficulty` (nullable = All), `@Min(1) @Max(50) Integer questionCount` (defaults to `10`), `@NotNull PracticeMode mode`, `@Min(5) @Max(1800) Integer durationSeconds` (nullable for `UNTIMED`; defaults to `180` in `PracticeService`, UI presets `30s`, `1m`, `3m`, `5m`, `10m`, `30m`), optional `@Size(max=5000) Set<Long> excludeQuestionIds` (plus convenience 5-arg constructor).
10. **`PracticeAnswerRequest`**: `@NotNull OptionChoice selectedOption`.
11. **`PracticeQuestionView`**: `(int questionNumber, Long questionId, String questionText, optionA..D, category, categoryDisplayName, difficulty, boolean answered, String selectedOption, String correctOption, String explanation, Boolean correct, Boolean timedOut)` — keeps `correctOption`, `explanation`, `correct`, and `timedOut` as `null` until the session reaches `COMPLETED` (`questionId` carries `sourceQuestionId` for browser seen-tracking).
12. **`PracticeSessionResponse`**: `(Long sessionId, String mode, String status, String category, String difficulty, int totalQuestions, int currentQuestionIndex, int answeredCount, int score, double accuracyPercentage, Integer durationSeconds, Instant sessionDeadline, Long remainingSeconds, PracticeQuestionView currentQuestion, List<PracticeQuestionView> questions, List<PracticeQuestionView> review)` (keeps `score = 0`, `accuracyPercentage = 0.0`, and `review = []` while `IN_PROGRESS` while sending spoiler-free `questions[]` for `0ms` Next transitions; unlocks everything on `COMPLETED` with `questions = []`).
13. **`PracticeAnswerFeedbackResponse`**: `(Long sessionId, int questionNumber, boolean accepted, String selectedOption, int totalQuestions, boolean hasNextQuestion)` (spoiler-free confirmation without leaking correctness/explanation — used by `POST /api/practice/{id}/answer`, while React's UI uses `POST /api/practice/{id}/next` with `{ selectedOption }` to record and advance in 1 click).
14. **`CategoryStatsResponse`**: `(String category, String displayName, long answeredCount, long correctCount, double accuracyPercentage)` (computes `0.1%` rounded accuracy automatically).

### Live Battle (`dto/battle/` — 11 records)
15. **`CreateRoomRequest`**: `Category category` (nullable = Mixed), `Difficulty difficulty` (nullable = Mixed), `@Min(1) @Max(50) Integer questionCount` (default `10`), `@Min(5) @Max(1800) Integer durationSeconds` (default `180`, UI presets `30s`, `1m`, `3m`, `5m`, `10m`, `30m`), `@Min(2) @Max(8) Integer maxPlayers` (default `8`).
16. **`ReadyToggleRequest`**: `(boolean ready)`.
17. **`StartBattleRequest`**: optional `@Size(max=5000) Set<Long> excludeQuestionIds` accepted on both REST `/start` and STOMP `/app/room/{code}/start`.
18. **`BattleAnswerRequest`**: `(@Min(1) int questionNumber, @NotNull OptionChoice selectedOption)`.
19. **`BattleNextRequest`**: `(@NotNull OptionChoice selectedOption)` (optional request body accepted on `POST /api/battle/rooms/{roomCode}/next` to submit, lock, and advance in 1 request).
20. **`BattleLeaderboardEntry`**: `(int rank, String username, int score, int correctAnswers, int answeredCount, int currentQuestionNumber, boolean finished, long totalResponseTimeMs, boolean host, boolean ready, boolean connected)` (`score` and `correctAnswers` stay `0` while `IN_PROGRESS` and unlock on `COMPLETED`).
21. **`BattleQuestionView`**: `(int questionNumber, Long questionId, int totalQuestions, String questionText, optionA..D, category, categoryDisplayName, difficulty, boolean alreadyAnswered, String selectedOption)`.
22. **`BattleQuestionReviewView`**: `(int questionNumber, String questionText, optionA..D, category, categoryDisplayName, difficulty, String correctOption, String explanation, String selectedOption, boolean answered, boolean correct)` (populated into `review[]` ONLY once `status === COMPLETED`).
23. **`BattleRoomStateResponse`**: `(String roomCode, String status, String hostUsername, String category, String difficulty, int questionCount, int durationSeconds, int maxPlayers, Instant matchDeadline, long remainingSeconds, List<BattleLeaderboardEntry> participants, BattleQuestionView currentQuestion, List<BattleQuestionView> questions, boolean viewerFinished, List<BattleQuestionReviewView> review, String winnerUsername, Instant createdAt, Instant startedAt, Instant completedAt)` (`currentQuestion` and spoiler-free `questions[]` are populated per viewer during `IN_PROGRESS` with no `correctOption` or `explanation`, and stay `null`/`[]` on `viewerUserId = null` broadcasts).
24. **`BattleRoomEvent`**: `(EventType type, String roomCode, String message, BattleRoomStateResponse room, List<BattleLeaderboardEntry> leaderboard, String winnerUsername, Instant timestamp)` (`EventType`: `PLAYER_JOINED`, `PLAYER_LEFT`, `PLAYER_DISCONNECTED`, `PLAYER_RECONNECTED`, `READY_CHANGED`, `MATCH_STARTED`, `PROGRESS_UPDATED`, `MATCH_COMPLETED`, `ROOM_CANCELLED`).
25. **`BattleSubmissionAck`**: `(boolean accepted, int questionNumber, String selectedOption, String reason, Instant timestamp)` (no `correct` or points fields — keeps right/wrong hidden until match ends).

### WebSocket Diagnostics (`dto/websocket/` — 2 records)
26. **`PingMessage`**: `(String message)`.
27. **`PingResponse`**: `(String username, String reply, Instant timestamp)`.

---

## 4. All 7 Service Files (`6` Spring `@Service` Beans + `PasswordPolicy`) — Method-by-Method Guide

`backend/.../services/` holds **`7` Java files**: **`6` Spring `@Service` beans** plus the static **`PasswordPolicy`** helper shared across DTO validation, registration, and `DataInitializer`.

### 4.1 [PasswordPolicy.java](../backend/src/main/java/com/quizroyale/quiz_royale/services/user/PasswordPolicy.java) (`Lines 1–40`)
- **`STRONG_PASSWORD_REGEX` (`Lines 14–15`):** `^(?=.*[a-z])(?=.*[A-Z])(?=.*\d)(?=.*[^A-Za-z0-9\s])\S{8,128}$` — enforces `8–128` non-whitespace characters containing at least one lowercase letter, uppercase letter, digit, and special character.
- **`isStrong(password)` (`Lines 24–26`):** Null-safe regex check reused by `DataInitializer` at production boot (`ADMIN_PASSWORD`).
- **`validateForRegistration(password, normalizedUsername)` (`Lines 28–39`):** Calls `isStrong`, then checks (for usernames `>= 3` chars) that `password.toLowerCase(Locale.ROOT)` does not contain `normalizedUsername.toLowerCase(Locale.ROOT)` (`400 Bad Request` otherwise).

### 4.2 [UserService.java](../backend/src/main/java/com/quizroyale/quiz_royale/services/user/UserService.java) (`Lines 1–98`)
- **`register` (`Lines 30–58`):** Trims extra spaces on `username` (keeping case as entered), lowercases `email`, enforces `PasswordPolicy.validateForRegistration`, returns `409 Conflict` if email or username exists, scrambles password via `BCrypt`, saves `User.Role.PLAYER`, and returns a `24h` JWT inside `AuthResponse`. Public registration never accepts or assigns `ADMIN` — Admins come strictly from env vars via `DataInitializer` ([Architecture § 9.1](01-ARCHITECTURE-AND-FLOW.md#91-startup-database-seeding-datainitializerjava-lines-159)).
- **`login` (`Lines 60–82`):** Calls `findByUsernameOrEmail(identifier, identifier.toLowerCase())` (log in with exact username OR case-insensitive email), verifies password via `passwordEncoder.matches` (`401` on mismatch), and checks optional `expectedRole` (`403 Forbidden` if a `PLAYER` uses the **Admin Login** tab or an `ADMIN` uses the **User Login** tab).
- **`getAllUsers` / `getUserById` (`Lines 84–97`):** `@Transactional(readOnly = true)` Admin queries mapped to `UserResponse` (`404` on unknown ID).

### 4.3 [JwtService.java](../backend/src/main/java/com/quizroyale/quiz_royale/services/user/JwtService.java) (`Lines 1–89`)
- **`getSigningKey` (`Lines 28–37`):** Lazily Base64-decodes `jwt.secret` once into an HMAC `SecretKey` cached in `volatile` fields so concurrent worker threads share it safely and test secret overrides refresh automatically.
- **`generateToken` (`Lines 39–51`):** Signs JWT with `subject = username`, custom claims `userId` & `role`, `issuedAt`, and `expiration` (`+86400000ms`).
- **`extractUsernameIfValid` / `isTokenValid` (`Lines 61–88`):** Parses signed claims once, verifies signature and `!expiration.before(new Date())`, and catches `JwtException | IllegalArgumentException` to return `null`/`false` instead of crashing. *(Full walkthrough: [01-ARCHITECTURE-AND-FLOW.md § 6](01-ARCHITECTURE-AND-FLOW.md#6-how-login-tokens-work-jwtservicejava).)*

### 4.4 [QuestionService.java](../backend/src/main/java/com/quizroyale/quiz_royale/services/question/QuestionService.java) (`Lines 1–197`)
- **`createQuestion` (`Lines 29–51`):** Collapses extra whitespace via `normalizeText` (`trim().replaceAll("\\s+", " ")`), rejects duplicates ignoring case (`409 Conflict`), trims options/explanation, and saves inside `@Transactional`.
- **`getQuestions` / `findMatchingEntities` (`Lines 53–72`):** `@Transactional(readOnly = true)` — picks the exact JPA query for `(category, difficulty)`, `(category)`, `(difficulty)`, or `all`, ordered newest `id DESC`. Also reused directly by `PracticeService` and `BattleService` when drawing questions.
- **`getQuestionById` / `updateQuestion` / `deleteQuestion` (`Lines 74–111`):** Loads or deletes by ID (`404` if missing); on update uses `existsByQuestionTextIgnoreCaseAndIdNot` (`Line 87`) so editing options on an existing question never conflicts with itself!
- **`getCategorySummaries` (`Lines 113–143`):** Executes **one** SQL `GROUP BY` query (`countGroupedByCategoryAndDifficulty()`), populates an `EnumMap`, and returns all `9` subjects (`totalQuestions`, `easyCount`, `mediumCount`, `hardCount`).
- **`selectQuestionsWithExclusions` (`Lines 154–191`):** Shared static selector used by both `PracticeService.startSession` and `BattleService.startMatch` to partition `pool` into `unseen` (not in `excludeQuestionIds`) and `alreadySeen`, shuffle `unseen` randomly first, and fill randomly from `alreadySeen` only after the unseen bucket runs out.

### 4.5 [QuestionImportService.java](../backend/src/main/java/com/quizroyale/quiz_royale/services/question/QuestionImportService.java) (`Lines 1–293`)

Shared by startup seeding ([DataInitializer.java](../backend/src/main/java/com/quizroyale/quiz_royale/config/DataInitializer.java)), [quiz-royale-template.csv](../backend/src/main/resources/data/quiz-royale-template.csv), and `POST /api/admin/questions/import`:

1. **`importCsvFile` (`Lines 41–52`):** Rejects null or empty uploads (`400 BAD_REQUEST`) and delegates byte stream to `importFromStream`.
2. **One-Query Duplicate Table (`Lines 54–60`):** Calls `questionRepository.findAllLowercaseQuestionTexts()` once into a `HashSet<String> seenKeys`, catching both DB duplicates and duplicate lines inside the same CSV in memory without N+1 SQL queries.
3. **BOM Removal & Header Check (`Lines 64–75, 165–180`):** Strips UTF-8 BOM `\uFEFF` (added by Excel exports), parses line 1 via `parseCsvLine`, and validates all `9` headers (`questionText,optionA,optionB,optionC,optionD,correctOption,explanation,category,difficulty`), throwing `400` immediately if invalid.
4. **Row-by-Row Validation (`Lines 79–163, 182–253`):**
   - Skips blank lines (`Lines 81–83`), reports unclosed quotes (`"Malformed CSV quotes"`) or column count mismatch without aborting valid rows.
   - Trims fields, collapses spaces in `questionText`, enforces non-blank required fields and `<= 500` chars per option.
   - `parseCategory` (`Lines 213–241`) converts spaces/hyphens to `_` and maps aliases `"C++"`/`"C_PLUS_PLUS"` → `CPP`, `"OS"` → `OPERATING_SYSTEMS`, `"OOP"`/`"OBJECT_ORIENTED_PROGRAMMING"` → `OOPS`, `"CN"`/`"NETWORKS"`/`"NETWORKING"` → `COMPUTER_NETWORKS`, `"SYS_DESIGN"`/`"SYSTEMS_DESIGN"` → `SYSTEM_DESIGN`, and `"DB"`/`"DATABASE"`/`"DATABASES"` → `DBMS`.
   - `seenKeys.add(normalizedKey)` filters duplicates (`skippedDuplicates`); valid rows batch-save cleanly via `questionRepository.saveAll(validQuestions)` (`Lines 158–160`).
5. **`parseCsvLine` (`Lines 255–292`):** Character-by-character quote state machine (`inQuotes`) keeping commas inside `"..."` intact and unescaping `""` into `"`; returns `null` if quotes stay unclosed at line end.

> Full end-to-end upload flow: [01-ARCHITECTURE-AND-FLOW.md § 9](01-ARCHITECTURE-AND-FLOW.md#9-startup-database-seeding--admin-csv-upload-pipeline) and [02-DATABASE-ERD.md § 8](02-DATABASE-ERD.md#8-step-by-step-sql-trace-startup-seeding--bulk-csv-import).

### 4.6 [PracticeService.java](../backend/src/main/java/com/quizroyale/quiz_royale/services/practice/PracticeService.java) (`Lines 1–324`)
- **`startSession` (`Lines 48–103`):** Fetches matching questions via `questionService.findMatchingEntities`, rejects if fewer exist than `questionCount` (`400`), deletes prior `COMPLETED` Practice sessions owned by `currentUser` (`Lines 62–67`), draws unseen questions randomly first via `QuestionService.selectQuestionsWithExclusions` (`Lines 69–73`), snapshots rows into `PracticeQuestion` (no FK to `questions`), sets one whole-session `sessionDeadline = now.plusSeconds(durationSeconds)` (`DEFAULT_DURATION_SECONDS = 180`) in `TIMED` mode, and returns masked `PracticeSessionResponse`.
- **`submitAnswer` (`Lines 106–151`):** Loads owned session (`403` for other users), throws `400` if already `COMPLETED`, runs `finalizeExpiredSessionIfNeeded` (saving expiration cleanly without rolling back if `sessionDeadline` elapsed!), rejects duplicate answer on the same question (`409`), records answer + updates `UserCategoryStats`, and returns spoiler-free `PracticeAnswerFeedbackResponse`.
- **`nextQuestion` (`Lines 153–196`):** Provided as two overloads (optional `PracticeAnswerRequest` so React's `PracticePage` submits + advances seamlessly, while callers using `/answer` + `/next` separately also keep full compatibility!). Idempotent if already `COMPLETED`, finalizes expired timed sessions cleanly, rejects unanswered advances (`400`), increments `currentQuestionIndex` or marks `COMPLETED` (clearing `sessionDeadline = null` via `markSessionCompleted`), and unlocks scores + `review[]`.
- **`getSession` (`Lines 199–205`):** `@Transactional` (intentionally not `readOnly`!) so opening/refreshing after `sessionDeadline` commits `finalizeExpiredSessionIfNeeded` (`timedOut = true, correct = false` on unreached rows) and returns unlocked review!
- **`getCategoryStats` (`Lines 208–222`):** `@Transactional(readOnly = true)` — fetches `user_category_stats` rows once into an `EnumMap` and returns all `9` CS subjects (`0` counts where unpracticed).
- **`cleanupSessionsOnLogout` & `@Scheduled cleanupStalePracticeSessions` (`Lines 284–318`):** `POST /api/auth/logout` removes a signing-out user's Practice sessions immediately, while the scheduled background job (`app.cleanup.interval-ms`, TTL `60m` completed / `120m` abandoned) purges stale sessions automatically if tabs closed without logging out.

### 4.7 [BattleService.java](../backend/src/main/java/com/quizroyale/quiz_royale/services/battle/BattleService.java) (`Lines 1–1410`)

Every safety mechanism coordinating `2–8` players, continuous deadlines, self-paced `Next`, reconnect recovery, and DB room cleanup:

1. **`256` Per-Room Locks (`LOCK_STRIPES = 256`):** `lockStripes[Math.floorMod(code.hashCode(), 256)]` serializes concurrent operations inside the *same* room while letting independent rooms execute in parallel without contention.
2. **`TransactionTemplate` Inside `synchronized (lock)` + `publishEvents` Outside:** SQL transactions commit **before** leaving `synchronized (lock)`, and `messagingTemplate.convertAndSend(...)` (`publishEvents`) fires afterward so clients never react to uncommitted rows and locks never hold during network I/O.
3. **Lobby Creation, Join, Ready & Leave (`Lines 135–390`):**
   - `generateUniqueRoomCode()`: generates `6`-char codes using `SecureRandom` from `ABCDEFGHJKLMNPQRSTUVWXYZ23456789` (up to `15` collision retries).
   - `joinRoom`: adds players while `WAITING` (enforcing `maxPlayers`), OR cancels pending `disconnectTimers` and restores `connected = true` + current question/review state and spoiler-free `questions[]` on reconnect! Also lets `WAITING` non-participants inspect room metadata via `GET /api/battle/rooms/{code}` (`403` for non-participants once `IN_PROGRESS` / `COMPLETED`).
   - `leaveRoom`: removes `WAITING` row (`orphanRemoval`), promotes next host (`host=true, ready=true`) or cancels empty lobby; during `IN_PROGRESS`, sets `connected = false`, promotes connected host (`promoteConnectedHostInProgress`), cancels if `0` connected remain, or finishes if remaining connected players all finished; when `COMPLETED`/`CANCELLED`, marks caller disconnected and calls `deleteRooms` once `0` connected viewers remain.
4. **Match Start & Flat Anti-Spoiler Scoring (`Lines 395–475, 486–558, 670–745`):**
   - `startMatch` resets participant match counters cleanly (`currentQuestionIndex=0, answeredCount=0, finished=false, ready=true, score=0, correctAnswers=0, totalResponseTimeMs=0, finalRank=null`), passes optional `excludeQuestionIds` to `QuestionService.selectQuestionsWithExclusions` so unseen questions appear first before random fallback, snapshots `BattleQuestion` rows, sets `matchDeadline`, and schedules `activeRoomTimers`.
   - `recordParticipantAnswer` (`Lines 670–745`) saves `BattleAnswer` (`POINTS_PER_CORRECT = 100`, `0` on wrong), increments `answeredCount` and `totalResponseTimeMs`, keeps live `score`/`correctAnswers` masked as `0`, and is shared cleanly by both `submitAnswer` (`/answer`, checking `7` ordered guards including `questionNumber - 1 == currentQuestionIndex` and duplicate rejection) and `advanceQuestion` (`POST /next` with `BattleNextRequest`). Inner records `SubmissionOutcome` and `AdvanceOutcome` carry timer decisions safely outside `synchronized`.
5. **1-Step Self-Paced `Next`, Finalization & `3`-Tier Ranking (`Lines 580–668, 1180–1270`):**
   - `advanceQuestion(user, roomCode, request)` (`POST /next`): when `request` supplies `selectedOption` and the current question is unanswered, calls `recordParticipantAnswer` atomically inside the same room lock + transaction, rejects unanswered advances without an option (`400`), and increments **only the caller's** `currentQuestionIndex` or marks `finished = true` (cannot go back).
   - `finalizeMatch` triggers once `hasEveryConnectedPlayerFinished` becomes `true` OR when `completeMatchByTimeout` fires at `matchDeadline`, assigns `finalRank = 1..N` via `sortFinalStandings` (`score DESC -> totalResponseTimeMs ASC -> joinedAt ASC`), cancels live timers, unlocks scores & `review[]`, and broadcasts `MATCH_COMPLETED`.
   - `buildStateResponse(room, viewerUserId)` (`Line 1180`) loads the viewer's answers in 1 `findByBattleQuestionRoomIdAndUserId` query to populate `currentQuestion`, spoiler-free `questions[]` (`IN_PROGRESS`), `viewerFinished`, and `review[]` (`COMPLETED`) cleanly per viewer (`viewerUserId == null` on room-wide broadcasts so rival broadcasts keep `questions = []` and `currentQuestion = null` without leaking private views!).
6. **Finished Room Cleanup (`Lines 991–1089`):**
   - `handleUserLogout` marks disconnected in finished rooms (`COMPLETED`/`CANCELLED`) on `POST /api/auth/logout` and removes viewerless rooms without disrupting active rivals; `@Scheduled cleanupStaleBattleRooms` (`app.cleanup.interval-ms`, TTL `30m` finished / `120m` waiting) acquires `lockFor(code)` per room and invokes `deleteRooms` (`answerRepository.deleteByRoomIds` before `roomRepository.deleteAll`).
7. **`4`-Thread Daemon Scheduler & Multi-Tab Presence:**
   - `Executors.newScheduledThreadPool(4, ...)` named `"battle-scheduler"` runs exception-wrapped callbacks (`safeCompleteMatchByTimeout`, `safeHandleDisconnectGraceExpired`) across `activeRoomTimers` and `disconnectTimers` while pending timers sit in the delay queue using `0` threads (`@PreDestroy shutdownScheduler()` cleans up on shutdown).
   - `userActiveSessions` tracks open STOMP `sessionId`s per username via `SessionConnectedEvent` / `SessionDisconnectEvent` — only closing a player's **last** open tab starts the `30s` reconnect grace timer.
