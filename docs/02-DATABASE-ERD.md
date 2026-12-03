# 02 — Database Schema, All 9 Tables & All 8 Repository Files (Complete Guide)

Quiz Royale stores everything across **9 SQL database tables** (Java classes inside `entities/`) and reads/writes them through **8 Spring Data JPA interfaces** (inside `repositories/`).

If you are newer to SQL databases, here are the 4 building-block terms used below:
- **`PK` (Primary Key):** Every row's unique ID number (`id = 1, 2, 3...`), generated automatically by the database.
- **`UK` (Unique Key / `@UniqueConstraint`):** Database rule refusing duplicate values (for example, two users cannot share one `email`, and one player cannot submit two `battle_answers` for the same question).
- **`FK` (Foreign Key):** A number column pointing to the `PK` ID of a parent row in another table (for example, `practice_sessions.user_id` points to `users.id`).
- **Snapshot Columns:** Text copied directly into a table at game start so edits or deletes in the master `questions` table later never change ongoing or finished quizzes.

---

## Table of Contents
1. [Visual Database Map (Entity-Relationship Diagram)](#1-visual-database-map-entity-relationship-diagram)
2. [What Every Database `@...` Annotation Means](#2-what-every-database--annotation-means)
3. [The Snapshot Pattern — Protecting Old Quizzes When Admins Edit or Delete](#3-the-snapshot-pattern--protecting-old-quizzes-when-admins-edit-or-delete)
4. [All 9 Entities — Table & Column Guide](#4-all-9-entities--table--column-guide)
5. [All 8 Repositories & Custom Database Queries](#5-all-8-repositories--custom-database-queries)
6. [Step-by-Step SQL Trace: Submitting a Battle Answer & Advancing Self-Paced](#6-step-by-step-sql-trace-submitting-a-battle-answer--advancing-self-paced)
7. [Step-by-Step SQL Trace: Advancing a Practice Session](#7-step-by-step-sql-trace-advancing-a-practice-session)
8. [Step-by-Step SQL Trace: Startup Seeding & Bulk CSV Import](#8-step-by-step-sql-trace-startup-seeding--bulk-csv-import)

---

## 1. Visual Database Map (Entity-Relationship Diagram)

```mermaid
erDiagram
    users {
        bigint id PK
        varchar username UK
        varchar email UK
        varchar password
        varchar role
        timestamp created_at
    }

    questions {
        bigint id PK
        text question_text
        varchar option_a
        varchar option_b
        varchar option_c
        varchar option_d
        varchar correct_option
        text explanation
        varchar category
        varchar difficulty
        timestamp created_at
        timestamp updated_at
    }

    practice_sessions {
        bigint id PK
        bigint user_id FK
        varchar category
        varchar difficulty
        varchar mode
        varchar status
        int duration_seconds
        int total_questions
        int current_question_index
        int score
        timestamp started_at
        timestamp session_deadline
        timestamp created_at
        timestamp completed_at
    }

    practice_questions {
        bigint id PK
        bigint session_id FK
        int question_order
        bigint source_question_id
        text question_text
        varchar option_a
        varchar option_b
        varchar option_c
        varchar option_d
        varchar correct_option
        text explanation
        varchar category
        varchar difficulty
        varchar selected_option
        boolean answered
        boolean correct
        boolean timed_out
        timestamp answered_at
    }

    user_category_stats {
        bigint id PK
        bigint user_id FK
        varchar category
        bigint answered_count
        bigint correct_count
    }

    battle_rooms {
        bigint id PK
        varchar room_code UK
        bigint host_user_id FK
        varchar category
        varchar difficulty
        int question_count
        int duration_seconds
        int max_players
        varchar status
        timestamp match_deadline
        timestamp created_at
        timestamp started_at
        timestamp completed_at
    }

    battle_participants {
        bigint id PK
        bigint room_id FK
        bigint user_id FK
        boolean is_host
        boolean is_ready
        boolean is_connected
        timestamp disconnected_at
        int current_question_index
        timestamp question_started_at
        int answered_count
        boolean is_finished
        int score
        int correct_answers
        bigint total_response_time_ms
        int final_rank
        timestamp joined_at
    }

    battle_questions {
        bigint id PK
        bigint room_id FK
        int question_order
        bigint source_question_id
        text question_text
        varchar option_a
        varchar option_b
        varchar option_c
        varchar option_d
        varchar correct_option
        text explanation
        varchar category
        varchar difficulty
    }

    battle_answers {
        bigint id PK
        bigint battle_question_id FK
        bigint participant_id FK
        bigint user_id
        varchar selected_option
        boolean is_correct
        int points_awarded
        bigint response_time_ms
        timestamp submitted_at
    }

    users ||--o{ practice_sessions : "plays"
    users ||--o{ user_category_stats : "tracks"
    practice_sessions ||--o{ practice_questions : "snapshots"

    users ||--o{ battle_rooms : "hosts"
    battle_rooms ||--o{ battle_participants : "contains"
    users ||--o{ battle_participants : "joins"
    battle_rooms ||--o{ battle_questions : "snapshots"
    battle_questions ||--o{ battle_answers : "receives"
    battle_participants ||--o{ battle_answers : "submits"
```

---

## 2. What Every Database `@...` Annotation Means

| Annotation | Plain Meaning |
|---|---|
| `@Entity` & `@Table(name = "...")` | Connects a Java class to an exact SQL table name |
| `@Id` + `@GeneratedValue(strategy = GenerationType.IDENTITY)` | Auto-increment database primary key (`BIGINT`: `1, 2, 3...`) |
| `@Column(nullable = false, unique = true, updatable = false, length = ..., columnDefinition = "TEXT")` | Controls `NOT NULL` (required), `UNIQUE` (no duplicates), `updatable = false` (locked on `UPDATE`), max character length, or unlimited `TEXT` |
| `@Enumerated(EnumType.STRING)` | Saves enum choices as readable words (`"DSA"`, `"HARD"`) instead of position numbers (`0`, `1`, `2`), so reordering enum items in Java later never scrambles existing database rows |
| `@ManyToOne(fetch = FetchType.LAZY)` + `@JoinColumn` | Creates an SQL Foreign Key pointing to a parent table, without loading the parent row until Java actually reads it inside a `@Transactional` method |
| `@OneToMany(mappedBy = "...", cascade = CascadeType.ALL, orphanRemoval = true)` | Saving/deleting the parent saves/deletes child rows (`cascade = ALL`), and removing a child from the parent's Java list deletes its SQL row too (`orphanRemoval = true`) |
| `@OrderBy("...")` | Automatically adds SQL `ORDER BY` when loading lists (`joinedAt ASC, id ASC`, `questionOrder ASC`) |
| `@UniqueConstraint(columnNames = {...})` | Enforces multi-column uniqueness right inside PostgreSQL/H2 so simultaneous requests cannot insert duplicates |
| `@CreationTimestamp` / `@UpdateTimestamp` | Hibernate fills `created_at` / `updated_at` timestamps automatically |

> **Why Two-Way Link Helpers Exist (`BattleRoom.addParticipant` / `removeParticipant` & `PracticeSession.addQuestion`):** Because parent lists write `mappedBy = "room"` (or `"session"`), the SQL Foreign Key actually lives on the child class (`BattleParticipant.room`, `PracticeQuestion.session`). Calling `room.addParticipant(p)` ([BattleRoom.java#L98-L111](../backend/src/main/java/com/quizroyale/quiz_royale/entities/battle/BattleRoom.java#L98-L111)) sets **both** `participants.add(p)` AND `p.setRoom(this)` (and `removeParticipant` sets `p.setRoom(null)` so `orphanRemoval = true` runs SQL `DELETE`). Without setting both sides, `room_id` would save as `null` or deletes wouldn't fire cleanly.

---

## 3. The Snapshot Pattern — Protecting Old Quizzes When Admins Edit or Delete

**The Problem:** Suppose Question #42 asks `"What is a stack?"`, and 50 players answer it in solo practice or live battles. Later, an admin **edits** Question #42 or **hard-deletes** it (`DELETE /api/admin/questions/42`). If `practice_questions` or `battle_questions` only stored a Foreign Key pointing to `questions.id`:
1. Editing Question #42 would silently rewrite past players' historical answers and explanations!
2. Deleting Question #42 would either fail with a SQL Foreign Key error (`500`) or wipe out players' old game history!

**How Quiz Royale Solves It:** Both [PracticeQuestion.java](../backend/src/main/java/com/quizroyale/quiz_royale/entities/practice/PracticeQuestion.java) and [BattleQuestion.java](../backend/src/main/java/com/quizroyale/quiz_royale/entities/battle/BattleQuestion.java) copy `questionText`, `optionA`–`D`, `correctOption`, `explanation`, `category`, and `difficulty` directly into snapshot columns at session/match start, saving `source_question_id` only as a plain number (`BIGINT NOT NULL`, **no Foreign Key constraint**).

> **Interview Summary:** "We isolate live/past games from the editable question catalog using the Snapshot Pattern. `source_question_id` keeps traceability without a Foreign Key constraint, so admins can freely edit or hard-delete questions anytime without breaking active matches or corrupting past reviews (tested directly in `PracticeIntegrationTest`)."

### 3.1 H2 Dev vs. PostgreSQL Prod Behavior (Extra Info)

| Setting or Feature | Local Dev (`application.properties` / Tests) | Production (`application-prod.properties`) | Why It Matters |
|---|---|---|---|
| **Database Engine** | H2 (`jdbc:h2:mem:quiz_royale;DB_CLOSE_DELAY=-1`) | PostgreSQL (`Neon` / `Render` / `Supabase` + `PostgresUrlNormalizer`) | Zero setup locally; persistent cloud storage across container redeploys in prod |
| **Schema Mode (`ddl-auto`)** | `create-drop` (fresh empty tables on boot, dropped on exit) | `update` (Hibernate creates missing tables/columns without wiping rows) | `update` safely adds **new** tables/columns, but never automatically drops/renames old non-empty columns — breaking schema refactors later should add a migration tool like Flyway |
| **`open-in-view=false`** | Enabled (`false`) | Enabled (`false`) | Releases HikariCP SQL connections back to the pool right when `@Service` returns instead of keeping connections tied up while clients download JSON over slow networks (crucial on free-tier PostgreSQL connection limits!) |
| **TLS & Channel Binding** | None (in-memory) | `sslmode=require` (plus `&channel_binding=require` if copied from Neon) | Encrypts SQL traffic over the public internet; `PostgresUrlNormalizer` keeps query parameters intact while stripping forbidden `user:pass@` authority text |
| **Starter Data Seeding** | `app.seed.questions=true` (`1,000` curated CSV rows) | `SEED_QUESTIONS=false` (`0` rows until Admin imports CSV) | Production starts clean with your Admin account(s) only |

---

## 4. All 9 Entities — Table & Column Guide

### 4.1 [User.java](../backend/src/main/java/com/quizroyale/quiz_royale/entities/user/User.java) → `users`
Implements **`java.security.Principal`** (`getName()` returns `username`) so `User` works directly as the logged-in user for both HTTP (`@AuthenticationPrincipal`) and WebSocket (`Principal`) controllers!
- `id` (PK), `username` (`length = 50`, UNIQUE, NOT NULL), `email` (`length = 100`, UNIQUE, NOT NULL), `password` (NOT NULL, BCrypt hash), `role` (`Role`: `PLAYER`, `ADMIN`), `created_at` (`LocalDateTime`, `@CreationTimestamp`, `updatable = false`).

### 4.2 [Question.java](../backend/src/main/java/com/quizroyale/quiz_royale/entities/question/Question.java) → `questions`
- `id` (PK), `question_text` (`TEXT`), `option_a`..`option_d` (`VARCHAR(500)`), `correct_option` (`OptionChoice`: `A`, `B`, `C`, `D`, `length = 1`), `explanation` (`TEXT`), `category` (`Category`: `DSA`, `JAVA`, `PYTHON`, `CPP`, `OOPS`, `DBMS`, `OPERATING_SYSTEMS`, `COMPUTER_NETWORKS`, `SYSTEM_DESIGN`, `length = 30`), `difficulty` (`Difficulty`: `EASY`, `MEDIUM`, `HARD`, `length = 10`), `created_at` & `updated_at` (`LocalDateTime`).
- `Category` stores pretty display labels (`"DSA"`, `"Java"`, `"Python"`, `"C++"`, `"OOPS"`, `"DBMS"`, `"Operating Systems"`, `"Computer Networks"`, `"System Design"`).

### 4.3 [PracticeSession.java](../backend/src/main/java/com/quizroyale/quiz_royale/entities/practice/PracticeSession.java) → `practice_sessions`
- `id` (PK), `user_id` (FK → `users.id`, LAZY), nullable `category` (`length = 30`), nullable `difficulty` (`length = 10`), `mode` (`PracticeMode`: `TIMED`, `UNTIMED`, `length = 15`), `status` (`PracticeStatus`: `IN_PROGRESS`, `COMPLETED`, `length = 20`), nullable `duration_seconds` (`30s..1800s` for `TIMED`, `null` for `UNTIMED`), `total_questions`, `current_question_index`, `score`, `started_at` (`Instant`), `session_deadline` (`Instant`), `created_at` (`Instant`, `@CreationTimestamp`, `updatable = false`), `completed_at` (`Instant`).
- `@OneToMany` `questions` sorted by `@OrderBy("questionOrder ASC")` with `CascadeType.ALL` & `orphanRemoval = true`.

### 4.4 [PracticeQuestion.java](../backend/src/main/java/com/quizroyale/quiz_royale/entities/practice/PracticeQuestion.java) → `practice_questions`
- `id` (PK), `session_id` (FK → `practice_sessions.id`), `question_order`, `source_question_id` (`BIGINT NOT NULL`, no FK), snapshot columns (`question_text`, `option_a`..`option_d`, `correct_option`, `explanation`, `category`, `difficulty`), player answer columns (`selected_option`, `answered`, `correct`, `timed_out`, `answered_at`).

### 4.5 [UserCategoryStats.java](../backend/src/main/java/com/quizroyale/quiz_royale/entities/practice/UserCategoryStats.java) → `user_category_stats`
- `@UniqueConstraint(columnNames = {"user_id", "category"})` keeps one cumulative stats row per user per subject.
- `id` (PK), `user_id` (FK → `users.id`), `category`, `answered_count`, `correct_count`, plus helper `recordAttempt(boolean isCorrect)`.

### 4.6 [BattleRoom.java](../backend/src/main/java/com/quizroyale/quiz_royale/entities/battle/BattleRoom.java) → `battle_rooms`
- `id` (PK), `room_code` (`length = 8`, UNIQUE — service generates 6 chars from `"ABCDEFGHJKLMNPQRSTUVWXYZ23456789"`, skipping lookalikes `0`/`O`/`1`/`I`; width `8` leaves spare room if code length grows later without altering the SQL table), `host_user_id` (FK → `users.id`), optional `category` & `difficulty`, `question_count` (`1..50`), `duration_seconds` (whole-battle timer, e.g. `30s..1800s`), `max_players`, `status` (`RoomStatus`: `WAITING`, `IN_PROGRESS`, `COMPLETED`, `CANCELLED`), `match_deadline` (`Instant` shared battle end timestamp), `created_at` (`updatable = false`), `started_at`, `completed_at`.
- `@OneToMany` `participants` (`@OrderBy("joinedAt ASC, id ASC")`) and `questions` (`@OrderBy("questionOrder ASC")`).

### 4.7 [BattleParticipant.java](../backend/src/main/java/com/quizroyale/quiz_royale/entities/battle/BattleParticipant.java) → `battle_participants`
- `@UniqueConstraint(columnNames = {"room_id", "user_id"})` guarantees one row per player in each room.
- `id` (PK), `room_id` (FK → `battle_rooms.id`), `user_id` (FK → `users.id`), `is_host`, `is_ready`, `is_connected` (default `true`), `disconnected_at`, `current_question_index` (each player's independent position, advancing only on `Next`), `question_started_at`, `answered_count`, `is_finished`, `score`, `correct_answers`, `total_response_time_ms`, nullable `final_rank`, `joined_at` (`updatable = false`).
- **3-Step Ranking Tie-Breaker (`COMPLETED`):** `score DESC` → `totalResponseTimeMs ASC` → `joinedAt ASC`.

### 4.8 [BattleQuestion.java](../backend/src/main/java/com/quizroyale/quiz_royale/entities/battle/BattleQuestion.java) → `battle_questions`
- `id` (PK), `room_id` (FK → `battle_rooms.id`), `question_order`, `source_question_id` (`BIGINT NOT NULL`, no FK), snapshot columns (`question_text`, `option_a`..`option_d`, `correct_option`, `explanation`, `category`, `difficulty`).

### 4.9 [BattleAnswer.java](../backend/src/main/java/com/quizroyale/quiz_royale/entities/battle/BattleAnswer.java) → `battle_answers`
- `@UniqueConstraint(columnNames = {"battle_question_id", "user_id"})` guarantees **at most 1 answer per player per question inside SQL**.
- `id` (PK), `battle_question_id` (FK), `participant_id` (FK), `user_id` (`BIGINT NOT NULL`), `selected_option`, `is_correct`, `points_awarded` (`0` or `100`), `response_time_ms`, `submitted_at`.
- **Why store `user_id` alongside `participant_id`?** Storing `user_id` right inside `battle_answers` lets the unique rule `{"battle_question_id", "user_id"}`, duplicate check `existsByBattleQuestionIdAndUserId(...)`, and per-player review lookup `findByBattleQuestionRoomIdAndUserId(...)` run cleanly!

---

## 5. All 8 Repositories & Custom Database Queries

| Repository | Queries Inside & Plain Reason Each Exists |
|---|---|
| **[UserRepository](../backend/src/main/java/com/quizroyale/quiz_royale/repositories/user/UserRepository.java)** | `findByEmail`, `findByUsername`, `findByUsernameOrEmail` (lets users log in with either handle or lowercase email), `existsByEmail`, `existsByUsername` |
| **[QuestionRepository](../backend/src/main/java/com/quizroyale/quiz_royale/repositories/question/QuestionRepository.java)** | `existsByQuestionTextIgnoreCase` / `existsByQuestionTextIgnoreCaseAndIdNot` (edit skips itself when checking duplicates), `countByCategory`, **`countGroupedByCategoryAndDifficulty()`** (`SELECT q.category, q.difficulty, COUNT(q) FROM Question q GROUP BY q.category, q.difficulty` — 1 query instead of 27 `COUNT(*)` calls!), **`findAllLowercaseQuestionTexts()`** (`SELECT LOWER(q.questionText) FROM Question q` loaded once into a Java `HashSet` per CSV import), and 4 filtered `*OrderByIdDesc` methods |
| **[PracticeSessionRepository](../backend/src/main/java/com/quizroyale/quiz_royale/repositories/practice/PracticeSessionRepository.java)** | Extends `JpaRepository<PracticeSession, Long>`, adds **`@EntityGraph(attributePaths = {"user", "questions"}) Optional<PracticeSession> findById(Long id)`** (loads session, owner, and snapshots in one SQL join), `findByUserId` / `findByUserIdAndStatus` (cleanup on logout or new session start), and `findStaleSessions` (periodic TTL purge) |
| **[UserCategoryStatsRepository](../backend/src/main/java/com/quizroyale/quiz_royale/repositories/practice/UserCategoryStatsRepository.java)** | `findByUserIdAndCategory` (find existing stat row or create on first attempt), `findByUserId` (load all subject scores for `/practice` cards) |
| **[BattleRoomRepository](../backend/src/main/java/com/quizroyale/quiz_royale/repositories/battle/BattleRoomRepository.java)** | `findByRoomCode`, `existsByRoomCode`, **`findJoinableOrActiveRoomsForUser(userId, waitingStatus, inProgressStatus)`** (open waiting rooms + matches where the caller is playing), `findRoomsByParticipantUserIdAndStatusIn` (logout disconnect check), and `findStaleRooms` (periodic TTL purge) |
| **[BattleParticipantRepository](../backend/src/main/java/com/quizroyale/quiz_royale/repositories/battle/BattleParticipantRepository.java)** | `findByRoomIdAndUserId`, **`findActiveParticipationsByUsername(username, activeStatuses)`** using **`JOIN FETCH bp.room r`** so background connect/disconnect listeners read `bp.getRoom().getRoomCode()` right away without needing an open lazy session |
| **[BattleQuestionRepository](../backend/src/main/java/com/quizroyale/quiz_royale/repositories/battle/BattleQuestionRepository.java)** | `findByRoomIdAndQuestionOrder` (looks up each player's active question order inside the room) |
| **[BattleAnswerRepository](../backend/src/main/java/com/quizroyale/quiz_royale/repositories/battle/BattleAnswerRepository.java)** | `existsByBattleQuestionIdAndUserId`, `findByBattleQuestionIdAndUserId`, **`findByBattleQuestionRoomIdAndUserId(roomId, userId)`** (loads all answers submitted by one player across the room in 1 query for post-match `review[]`), and **`deleteByRoomIds(roomIds)`** (clears `battle_answers` before cascading finished `BattleRoom` deletions) |

> **Storage Hygiene (Auto-Cleanup vs. Cumulative Stats):** Completed `practice_sessions` and `battle_rooms` are **temporary** — everything clears well before the `24h` JWT expiration (`jwt.expiration-ms=86400000`). Practice sessions delete automatically when you start your next quiz, immediately when you sign out (`POST /api/auth/logout`), or after `60–120m` via `@Scheduled` cleanup; Battle rooms delete once all participants leave/log out after `COMPLETED`/`CANCELLED` or after `30–120m` via `@Scheduled` cleanup (`app.cleanup.interval-ms=900000`). Cumulative subject mastery stays permanently in `user_category_stats`, while current-tab non-repeat question IDs stay client-side in `sessionStorage` (`seenQuestions.ts`) with `0` extra DB rows and clear automatically on logout or tab close!

---

## 6. Step-by-Step SQL Trace: Submitting a Battle Answer & Advancing Self-Paced

Suppose Bob toggles options locally on Question #1 inside a `3m` (`180s`) room (`0` SQL queries while switching picks!) and then clicks **`Next Question`** (`POST /api/battle/rooms/K7M2P9/next` `{"selectedOption":"B"}` after `3.2s`) — or uses the legacy STOMP route `/app/room/K7M2P9/answer`. Inside `BattleService.advanceQuestion` (and shared `recordParticipantAnswer`, wrapped in `synchronized(lockFor("K7M2P9"))` + `TransactionTemplate`):

1. **`SELECT ... FROM users WHERE username = ?`** (`findByUsername`) → loads Bob's `User` row.
2. **`SELECT ... FROM battle_rooms WHERE room_code = ?`** (`findByRoomCode`) → verifies `status = IN_PROGRESS` and checks `now <= match_deadline` (if time already ran out, finalizes scores immediately instead of accepting the pick!).
3. **`SELECT ... FROM battle_participants WHERE room_id = ? AND user_id = ?`** (`findByRoomIdAndUserId`) → confirms Bob is in this room, `!finished`, and holds his current `current_question_index`.
4. **`SELECT ... FROM battle_questions WHERE room_id = ? AND question_order = ?`** (`findByRoomIdAndQuestionOrder`) → loads Bob's active question.
5. **`SELECT ... FROM battle_answers WHERE battle_question_id = ? AND user_id = ?`** (`existsByBattleQuestionIdAndUserId`) → records the answer once (`recordParticipantAnswer`, preventing duplicate submissions).
6. **Flat Scoring & Tie-Break Timing (Java):** `elapsedMs = 3,200`, `pointsAwarded = isCorrect ? 100 : 0`.
7. **`INSERT INTO battle_answers (...) VALUES (...)`** → saves Bob's locked choice, `is_correct = true`, `points_awarded = 100`, `response_time_ms = 3200`.
8. **Advance Caller (`UPDATE battle_participants`):** Adds `+100` pts, `+1` answered, `+3200` ms, and increments **only Bob's** `current_question_index` (or sets `is_finished = true` after the final question) in SQL — live `PROGRESS_UPDATED` broadcasts keep `score=0` and `correctAnswers=0` masked until match completion!
9. **Database `COMMIT`** finishes inside `synchronized(lockFor("K7M2P9"))` *before* calling `finalizeMatch` (if all connected players have `is_finished = true` or `match_deadline` expired) and *before* sending `PROGRESS_UPDATED` / `MATCH_COMPLETED` over STOMP!

---

## 7. Step-by-Step SQL Trace: Advancing a Practice Session

Suppose Alice selects `B` and clicks **`Next Question`** in Practice Session #5 (`POST /api/practice/5/next`, body `{"selectedOption":"B"}`). Inside `PracticeService.nextQuestion` (`@Transactional`):

1. **`SELECT ... FROM practice_sessions WHERE id = 5`** (`findById`) → confirms `session.user.id == alice.id` (`403` otherwise) and checks `now.isAfter(session_deadline)` if `TIMED` (if expired, finalizes all unanswered rows cleanly and returns `COMPLETED`).
2. **`SELECT ... FROM practice_questions WHERE session_id = 5 ORDER BY question_order ASC`** → grabs the active question at `current_question_index`.
3. **Records Pick & Updates Stats:** **`UPDATE practice_questions SET answered = true, selected_option = 'B', correct = ?, timed_out = false, answered_at = ?`** + adds `+1` to `practice_sessions.score` silently in DB if right, plus **`UPDATE`/`INSERT` `user_category_stats`** (`answered_count`, `correct_count`).
4. **Advances (`current_question_index + 1`) OR Completes:** Moves straight to the next question while keeping `score: 0` and `review: []` masked until the last question finishes (or `session_deadline` hits zero), at which point **`COMPLETED`** unlocks the full review & explanations!

---

## 8. Step-by-Step SQL Trace: Startup Seeding & Bulk CSV Import

When `DataInitializer` runs at boot OR an admin uploads a `.csv` file to `POST /api/admin/questions/import`:

1. *(Startup Seeding Only)* **`SELECT COUNT(*) FROM questions`** (`questionRepository.count()`) → if `> 0` on PostgreSQL restart, seeding stops right away (`0` inserts). If `== 0`, opens `classpath:data/questions-seed.csv` into `QuestionImportService.importFromStream`.
2. **Inside `importFromStream` (`@Transactional`):**
   - Checks the 9-column header line (stopping with `400 BAD_REQUEST` if invalid before querying SQL).
   - **`SELECT LOWER(q.question_text) FROM questions q`** (`findAllLowercaseQuestionTexts()`) → loads all existing question texts once into one `HashSet<String>` in memory so importing `1,000+` rows never sends `1,000+` slow duplicate check queries.
3. **Line-by-Line Check in Memory:** Scans every row, skips blank lines, logs invalid lines into `invalidRows` and duplicate lines into `skippedDuplicates`, and collects good rows into `validQuestions`.
4. **Save Good Rows:** Calls `questionRepository.saveAll(validQuestions)` → **`INSERT INTO questions (question_text, option_a, option_b, option_c, option_d, correct_option, explanation, category, difficulty, created_at, updated_at) VALUES (...)`** for every valid non-duplicate row, commits SQL, and returns `CsvImportResponse`.
