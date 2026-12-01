# 03 — All 8 Controllers, All 25 Request/Response Shapes & All 6 Services (Complete Reference)

This file lists every URL endpoint, live STOMP message channel, validation rule, JSON example, data `record` shape, and service business rule in Quiz Royale — explained in clear everyday English so you know exactly what goes in, what comes out, and why every rule exists.

---

## Table of Contents
1. [How Error JSON Always Looks](#1-how-error-json-always-looks)
2. [All 8 Controllers & Real Request / Response Examples](#2-all-8-controllers--real-request--response-examples)
3. [All 25 Top-Level `record` Shapes (`dto/`) & Validation Rules](#3-all-25-top-level-record-shapes-dto--validation-rules)
4. [All 6 Services — Locking, Timers, CSV Reading & Scoring Explained](#4-all-6-services--locking-timers-csv-reading--scoring-explained)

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

### 2.1 [AuthController.java](../backend/src/main/java/com/quizroyale/quiz_royale/controllers/user/AuthController.java) — Base path `/api/auth` (Public — no token needed)

| Method | Path | What You Send | What Comes Back |
|---|---|---|---|
| `GET` | `/api/auth/health` | Nothing | `200` `{"status":"UP"}` (used by Navbar API indicator & cloud health checks) |
| `POST` | `/api/auth/register` | `@Valid RegisterRequest` | `201 AuthResponse` (`400` on weak/invalid password, `409` if email or username is already taken) |
| `POST` | `/api/auth/login` | `@Valid LoginRequest` | `200 AuthResponse` (`401` if username/email or password is wrong; `403` if optional `expectedRole` mismatches user's DB role) |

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

- **`GET /api/questions/categories`** → Returns all 9 CS subjects (`DSA`, `JAVA`, `PYTHON`, `CPP`, `OOPS`, `DBMS`, `OPERATING_SYSTEMS`, `COMPUTER_NETWORKS`, `SYSTEM_DESIGN`) with total and difficulty counts (`200` starter questions total: `30` DSA, `30` Java, `20` each for Python, C++, OOPS, DBMS, Operating Systems, Computer Networks, System Design):

```json
[
  {
    "category": "DSA",
    "displayName": "DSA",
    "totalQuestions": 30,
    "easyCount": 10,
    "mediumCount": 13,
    "hardCount": 7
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
// POST /api/practice/start -> Request
{
  "category": "DSA",
  "difficulty": "EASY",
  "questionCount": 5,
  "mode": "TIMED",
  "durationSeconds": 180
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
| `POST` | `/api/battle/rooms/{roomCode}/start` | None | `200 BattleRoomStateResponse` (host only; needs `>= 2` players all ready; backup route if WebSocket is reconnecting) |
| `POST` | `/api/battle/rooms/{roomCode}/next` | None | `200 BattleRoomStateResponse` (self-paced: advances **only the caller** to their next question once they answered the current one, or marks `viewerFinished = true` and completes the match if all connected players finished) |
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
| `/app/room/{roomCode}/start` | `Principal` (must be host) | Saves question snapshots, sets whole-battle `matchDeadline`, broadcasts `MATCH_STARTED` → each client calls `getRoom` / `joinRoom` to load their own Question #1 |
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

## 3. All 25 Top-Level `record` Shapes (`dto/`) & Validation Rules

All **25 top-level DTO records** inside `dto/` are read-only Java `record` containers (values cannot change after creation):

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
9. **`StartPracticeRequest`**: `Category category` (nullable = Mixed), `Difficulty difficulty` (nullable = All), `@Min(1) @Max(50) Integer questionCount` (defaults to `10`), `@NotNull PracticeMode mode`, `@Min(5) @Max(1800) Integer durationSeconds` (nullable for `UNTIMED`; defaults to `180` in `PracticeService`, UI presets `30s`, `1m`, `3m`, `5m`, `10m`, `30m`).
10. **`PracticeAnswerRequest`**: `@NotNull OptionChoice selectedOption`.
11. **`PracticeQuestionView`**: `(int questionNumber, String questionText, optionA..D, category, categoryDisplayName, difficulty, boolean answered, String selectedOption, String correctOption, String explanation, Boolean correct, Boolean timedOut)` — keeps `correctOption`, `explanation`, `correct`, and `timedOut` as `null` until the session reaches `COMPLETED`.
12. **`PracticeSessionResponse`**: `(Long sessionId, String mode, String status, String category, String difficulty, int totalQuestions, int currentQuestionIndex, int answeredCount, int score, double accuracyPercentage, Integer durationSeconds, Instant sessionDeadline, Long remainingSeconds, PracticeQuestionView currentQuestion, List<PracticeQuestionView> review)` (keeps `score = 0`, `accuracyPercentage = 0.0`, and `review = []` while `IN_PROGRESS`; unlocks everything on `COMPLETED`).
13. **`PracticeAnswerFeedbackResponse`**: `(Long sessionId, int questionNumber, boolean accepted, String selectedOption, int totalQuestions, boolean hasNextQuestion)` (spoiler-free confirmation without leaking correctness/explanation).
14. **`CategoryStatsResponse`**: `(String category, String displayName, long answeredCount, long correctCount, double accuracyPercentage)` (computes `0.1%` rounded accuracy automatically).

### Live Battle (`dto/battle/` — 9 records)
15. **`CreateRoomRequest`**: `Category category` (nullable = Mixed), `Difficulty difficulty` (nullable = Mixed), `@Min(1) @Max(50) Integer questionCount` (default `10`), `@Min(5) @Max(1800) Integer durationSeconds` (default `180`, UI presets `30s`, `1m`, `3m`, `5m`, `10m`, `30m`), `@Min(2) @Max(8) Integer maxPlayers` (default `8`).
16. **`ReadyToggleRequest`**: `(boolean ready)`.
17. **`BattleAnswerRequest`**: `(@Min(1) int questionNumber, @NotNull OptionChoice selectedOption)`.
18. **`BattleLeaderboardEntry`**: `(int rank, String username, int score, int correctAnswers, int answeredCount, int currentQuestionNumber, boolean finished, long totalResponseTimeMs, boolean host, boolean ready, boolean connected)` (`score` and `correctAnswers` stay `0` while `IN_PROGRESS` and unlock on `COMPLETED`).
19. **`BattleQuestionView`**: `(int questionNumber, int totalQuestions, String questionText, optionA..D, category, categoryDisplayName, difficulty, boolean alreadyAnswered, String selectedOption)`.
20. **`BattleQuestionReviewView`**: `(int questionNumber, String questionText, optionA..D, category, categoryDisplayName, difficulty, String correctOption, String explanation, String selectedOption, boolean answered, boolean correct)` (populated into `review[]` ONLY once `status === COMPLETED`).
21. **`BattleRoomStateResponse`**: `(String roomCode, String status, String hostUsername, String category, String difficulty, int questionCount, int durationSeconds, int maxPlayers, Instant matchDeadline, long remainingSeconds, List<BattleLeaderboardEntry> participants, BattleQuestionView currentQuestion, boolean viewerFinished, List<BattleQuestionReviewView> review, String winnerUsername, Instant createdAt, Instant startedAt, Instant completedAt)`.
22. **`BattleRoomEvent`**: `(EventType type, String roomCode, String message, BattleRoomStateResponse room, List<BattleLeaderboardEntry> leaderboard, String winnerUsername, Instant timestamp)` (`EventType`: `PLAYER_JOINED`, `PLAYER_LEFT`, `PLAYER_DISCONNECTED`, `PLAYER_RECONNECTED`, `READY_CHANGED`, `MATCH_STARTED`, `PROGRESS_UPDATED`, `MATCH_COMPLETED`, `ROOM_CANCELLED`).
23. **`BattleSubmissionAck`**: `(boolean accepted, int questionNumber, String selectedOption, String reason, Instant timestamp)` (no `correct` or points fields — keeps right/wrong hidden until match ends).

### WebSocket Diagnostics (`dto/websocket/` — 2 records)
24. **`PingMessage`**: `(String message)`.
25. **`PingResponse`**: `(String username, String reply, Instant timestamp)`.

---

## 4. All 6 Services — Locking, Timers, CSV Reading & Scoring Explained

### 4.1 [UserService.java](../backend/src/main/java/com/quizroyale/quiz_royale/services/user/UserService.java) (`Lines 1–98`) & [PasswordPolicy.java](../backend/src/main/java/com/quizroyale/quiz_royale/services/user/PasswordPolicy.java)
- **`register` (`Lines 30–58`):** Trims extra spaces on `username` (keeping case as entered), lowercases `email`, enforces `PasswordPolicy.validateForRegistration` (complexity + blocking passwords containing the user's own username), returns `409 Conflict` if email or username exists, scrambles password via `BCrypt`, saves `Role.PLAYER`, and returns a 24h JWT inside `AuthResponse`. Note that `RegisterRequest` takes no `role` field and public registration never grants `ADMIN` — `ADMIN` users are created at startup from env vars by `DataInitializer` (see [Architecture § 9.1](01-ARCHITECTURE-AND-FLOW.md#91-startup-database-seeding-datainitializerjava-lines-159)).
- **`login` (`Lines 58–80`):** Calls `findByUsernameOrEmail(identifier, identifier.toLowerCase())` (so users can log in with exact username OR email in any case), verifies password via `passwordEncoder.matches` (`401` on mismatch), and checks optional `expectedRole` (`403 Forbidden` if a `PLAYER` uses the **Admin Login** tab or an `ADMIN` uses the **User Login** tab).
- **`getAllUsers` / `getUserById` (`Lines 82–95`):** Admin-only reads converted to `UserResponse`.

### 4.2 [JwtService.java](../backend/src/main/java/com/quizroyale/quiz_royale/services/user/JwtService.java) (`Lines 1–89`)
Covered line-by-line in [01-ARCHITECTURE-AND-FLOW.md § 6](01-ARCHITECTURE-AND-FLOW.md#6-how-login-tokens-work-jwtservicejava).

### 4.3 [QuestionService.java](../backend/src/main/java/com/quizroyale/quiz_royale/services/question/QuestionService.java) (`Lines 1–148`)
- **`createQuestion` / `updateQuestion` (`Lines 29–103`):** Turns extra spaces/tabs into single spaces (`normalizeText`: `trim().replaceAll("\\s+", " ")`), rejects duplicates ignoring case (`409` on create; on edit uses `existsByQuestionTextIgnoreCaseAndIdNot` so updating an option doesn't clash with the question's own text!), and trims option/explanation strings cleanly inside `@Transactional`.
- **`findMatchingEntities` (`Lines 61–72`):** Picks the matching repository filter (`category` + `difficulty`, `category` only, `difficulty` only, or all) sorted newest first.
- **`getCategorySummaries` (`Lines 113–143`):** Runs **one** SQL `GROUP BY` query (`countGroupedByCategoryAndDifficulty()`), groups counts in an `EnumMap`, and returns all `9` subjects with `easyCount`, `mediumCount`, `hardCount`, and `totalQuestions`.

### 4.4 [QuestionImportService.java](../backend/src/main/java/com/quizroyale/quiz_royale/services/question/QuestionImportService.java) (`Lines 1–284`)

Used by **both** startup seeding ([DataInitializer.java](../backend/src/main/java/com/quizroyale/quiz_royale/config/DataInitializer.java)) and `POST /api/admin/questions/import` (`AdminQuestionController`):

1. **Uploaded File Wrapper (`importCsvFile`, `Lines 41–52`):** Rejects null or empty files (`400 BAD_REQUEST`) and opens the byte stream for `importFromStream`.
2. **One-Query Duplicate Table (`Lines 54–60`):** Calls `questionRepository.findAllLowercaseQuestionTexts()` once into a Java `HashSet<String> seenKeys`. Checking duplicates against both saved DB questions AND earlier lines in the uploaded CSV happens in memory without firing slow queries per row.
3. **Header & Invisible Excel Marker Check (`Lines 64–75, 165–180`):** Strips the invisible `\uFEFF` marker (UTF-8 BOM) that Excel sometimes puts at byte 1, reads line 1 via `parseCsvLine`, and enforces exact 9 columns (`questionText,optionA,optionB,optionC,optionD,correctOption,explanation,category,difficulty`). Bad headers abort right away with `400`.
4. **Row-by-Row Validation That Keeps Good Rows (`Lines 79–162`):**
   - Skips blank lines cleanly (`Lines 81–83`).
   - Splits fields via `parseCsvLine` (`null` -> adds `"Malformed CSV quotes"` to `invalidRows`) and ensures `columns.size() == 9`.
   - Cleans spacing on `questionText` (`normalizeText`), checks no blank fields, enforces `<= 500` chars per option (`optionA`..`optionD`), and validates `correctOption`, `category`, and `difficulty`.
   - **`parseCategory` (`Lines 213–232`):** Trims, uppercases, replaces spaces/hyphens with `_`, and accepts `"C++"` / `"C_PLUS_PLUS"` → `CPP`, `"OS"` → `OPERATING_SYSTEMS`, and `"OOP"` / `"OBJECT_ORIENTED_PROGRAMMING"` → `OOPS`.
   - **`seenKeys.add(normalizedKey)` (`Lines 136–140`):** If already in `seenKeys`, records inside `skippedDuplicates`; otherwise adds the new `Question` to `validQuestions`.
   - **Save good rows together (`Lines 158–160`):** Saves all good rows at once via `questionRepository.saveAll(validQuestions)` and returns `CsvImportResponse`.
5. **Comma-and-Quote Line Reader (`parseCsvLine`, `Lines 246–283`):** Walks through one line character by character tracking `inQuotes` (`true`/`false`), so `"Atomicity, Consistency"` stays one column and `""ACID""` turns into `"ACID"`. Returns `null` if quotes aren't closed cleanly at the end of the line.

> Full end-to-end upload flow (React `FormData` -> Spring `5 MB` limits -> SQL inserts) is in [01-ARCHITECTURE-AND-FLOW.md § 9](01-ARCHITECTURE-AND-FLOW.md#9-startup-database-seeding--admin-csv-upload-pipeline) and [02-DATABASE-ERD.md § 8](02-DATABASE-ERD.md#8-step-by-step-sql-trace-startup-seeding--bulk-csv-import).

### 4.5 [PracticeService.java](../backend/src/main/java/com/quizroyale/quiz_royale/services/practice/PracticeService.java) (`Lines 1–277`)
- **`startSession` (`Lines 44–90`):** Filters questions (`findMatchingEntities`), checks enough exist (`400` if too few), shuffles via `Collections.shuffle`, copies into `PracticeQuestion` snapshots, and sets one whole-session `sessionDeadline = now.plusSeconds(durationSeconds)` (default `180s` / `3m`) in `TIMED` mode.
- **`submitAnswer` (`Lines 93–138`):** Checks owner (`403`), active status (`400`), auto-completes if expired without throwing so SQL commits cleanly, blocks duplicate picks (`409`), records pick & updates `UserCategoryStats`, and returns a spoiler-free `PracticeAnswerFeedbackResponse`.
- **`nextQuestion` (`Lines 146–183`):** Optional `@RequestBody PracticeAnswerRequest` lets UI submit + advance in 1 click! Checks `finalizeExpiredSessionIfNeeded` first; otherwise requires an answer (`400` if none selected), records the answer & stats, advances `currentQuestionIndex` (keeping `sessionDeadline` continuous) or marks `PracticeStatus.COMPLETED`.
- **`getSession` (`Lines 186–192`):** `@Transactional` — runs `finalizeExpiredSessionIfNeeded(session, Instant.now())` so opening/refreshing after `sessionDeadline` persists unanswered questions as `timedOut = true`, flips to `COMPLETED`, and unlocks full review!
- **`PracticeSessionResponse.from(...)` (`Lines 29–68`):** Masks `score = 0`, `accuracyPercentage = 0.0`, and `review = []` while `IN_PROGRESS`; when `COMPLETED`, unlocks real `score`, `0.1%` accuracy, and all `review[]` entries with `correctOption` & `explanation`.

### 4.6 [BattleService.java](../backend/src/main/java/com/quizroyale/quiz_royale/services/battle/BattleService.java) (`Lines 1–1253`)

Every safety mechanism protecting concurrent players, the whole-battle deadline, and drops:

1. **256 Per-Room Locks (`LOCK_STRIPES = 256`, `Lines 64, 83, 108–110, 1029–1031`):** `lockStripes[Math.floorMod(code.hashCode(), 256)]` makes actions inside the *same* room wait strictly one at a time, while unrelated rooms run freely at the same time instead of sharing one global bottleneck. (`Math.floorMod` prevents negative indices if Java `hashCode()` is negative.)
2. **`TransactionTemplate` Inside `synchronized (lock)` + `publishEvents` Outside (`Lines 155–207`, `383–459`, `482–583`):**
   - **Why not put `@Transactional` on the method?** `@Transactional` saves changes to SQL *after* the Java method exits — which would release `synchronized` *before* PostgreSQL/H2 saved the new answers or state! Another thread entering the lock could read stale rows. Running `transactionTemplate.execute(...)` *inside* `synchronized` commits SQL first while the lock is held, and `publishEvents(outboundEvents)` sends WebSocket messages only after commit finishes.
3. **Flat Scoring & Anti-Spoiler Privacy (`Lines 63, 533–570, 1135–1159`):**
   - Every correct answer awards flat **`POINTS_PER_CORRECT = 100`** internally (`0` on wrong), while tracking cumulative `totalResponseTimeMs`.
   - During `IN_PROGRESS`, `BattleSubmissionAck` confirms only `{ accepted, questionNumber, selectedOption }`, `BattleLeaderboardEntry` masks `score = 0` and `correctAnswers = 0`, and `review[]` stays empty (`[]`) until the match ends!
4. **Self-Paced `Next` + Whole-Battle Timer (`Lines 458, 587–727, 948–964, 1033–1038`):**
   - `startMatch` saves `matchDeadline = now.plusSeconds(durationSeconds)` and calls `scheduleMatchTimeout(code, deadline)` so a single continuous clock runs for the entire battle (`30s` up to `30m`).
   - `advanceQuestion` (`POST /api/battle/rooms/{code}/next`) requires the player to have answered their current question (`400` otherwise) and advances **only that participant** (`participant.currentQuestionIndex + 1`) — never moving other players automatically!
   - When a participant clicks `Next` past the final question, `participant.setFinished(true)` runs; once `hasEveryConnectedPlayerFinished(room)` (`connected == true && finished == true`) becomes true — OR when `completeMatchByTimeout` fires at `matchDeadline` — `finalizeMatch` assigns `finalRank = 1..N` (`score DESC`, `totalResponseTimeMs ASC`, `joinedAt ASC`), sets `status = COMPLETED`, clears live timers, and broadcasts `MATCH_COMPLETED` (even for players who only answered 1 question!).
5. **Safe Background Timers (`Lines 78–82, 113–116, 673–696, 869–964`):**
   - `safeCompleteMatchByTimeout`, `safeHandleDisconnectGraceExpired`, and `scheduleMatchTimeout` catch any unexpected runtime exception so a single failure never kills a background timer thread for other rooms.
   - `@PreDestroy shutdownScheduler()` shuts down timer threads cleanly when Tomcat exits.
6. **Multiple Tabs, Explicit Leave & `30s` Reconnect Window (`Lines 86, 270–339, 729–945`):**
   - `userActiveSessions` tracks every open WebSocket tab ID per username. Closing a second tab removes only that tab's ID — only closing a user's **last** open tab marks `connected = false` and starts the `30s` reconnect timer (`disconnectTimers`).
   - **`leaveRoom` (`Lines 270–339`)** handles clicking Leave: in `WAITING`, deletes the player row (`orphanRemoval = true`) and promotes the next player (`host=true, ready=true`) or cancels an empty lobby; in `IN_PROGRESS`, sets `connected=false`, promotes another connected host (`promoteConnectedHostInProgress`), cancels if `0` connected remain, or completes the match if all remaining connected players already finished.
   - On reconnect within `30s`, `SessionConnectedEvent` (or REST `joinRoom`) cancels the grace timer, restores `connected = true`, and broadcasts `PLAYER_RECONNECTED`.
7. **Full State & End-of-Match Review (`buildStateResponse`, `Lines 1040–1110`):** During `IN_PROGRESS`, sends live participant progress + each viewer's own `currentQuestion` (with `alreadyAnswered` & `selectedOption`) + `viewerFinished`. Once `COMPLETED`, unlocks real `score`, `correctAnswers`, rankings, and personalized `review[]` (`BattleQuestionReviewView`) containing every question's right answer and explanation. *(Note: `startMatch` also resets `currentQuestionIndex=0, answeredCount=0, finished=false, ready=true, score=0, correctAnswers=0, totalResponseTimeMs=0, finalRank=null` cleanly on match start.)*
