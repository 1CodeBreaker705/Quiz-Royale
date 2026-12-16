# 02 — Database Schema, All 9 JPA Entities, All 8 Repositories & SQL Traces

> **What this guide covers:** Complete relational database architecture (`erDiagram`), why Quiz Royale chose **PostgreSQL + JPA/Hibernate + HikariCP** over raw JDBC or NoSQL, every single column and constraint across all **9 `@Entity` classes**, every custom JPQL/`@EntityGraph` query across all **8 Repository interfaces**, the **Snapshot Pattern**, automatic DB hygiene vs. `24h` JWT expiry, and real step-by-step SQL traces. Zero analogies anywhere.

---

## Table of Contents

1. [Complete Entity-Relationship Diagram (All 9 Tables)](#1-complete-entity-relationship-diagram-all-9-tables)
2. [Technology Choices: JPA/Hibernate + PostgreSQL vs. Alternatives](#2-technology-choices-jpahibernate--postgresql-vs-alternatives)
3. [JPA Annotations & Mapping Mechanics Explained](#3-jpa-annotations--mapping-mechanics-explained)
4. [The Snapshot Pattern (`source_question_id` Without FK Constraints)](#4-the-snapshot-pattern-source_question_id-without-fk-constraints)
5. [Every Entity Class Inspected Column-by-Column (All 9 Entities)](#5-every-entity-class-inspected-column-by-column-all-9-entities)
6. [Every Repository Interface & Custom Query (All 8 Repositories)](#6-every-repository-interface--custom-query-all-8-repositories)
7. [Storage Hygiene: Auto-Cleanup Rules vs. `24h` Session Lifetime](#7-storage-hygiene-auto-cleanup-rules-vs-24h-session-lifetime)
8. [Worked SQL Execution Traces (Battle, Practice & Bulk CSV Import)](#8-worked-sql-execution-traces-battle-practice--bulk-csv-import)

---

## 1. Complete Entity-Relationship Diagram (All 9 Tables)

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

## 2. Technology Choices: JPA/Hibernate + PostgreSQL vs. Alternatives

| Choice Used | Why Used in Quiz Royale | Why Not the Alternative |
|---|---|---|
| **PostgreSQL (Prod) + H2 (Dev)** | Same SQL relational schema (`@UniqueConstraint`, ACID commits, foreign keys) protects user accounts, battle answers (`battle_answers(battle_question_id, user_id)`), and stats identically across zero-install H2 tests and production Postgres | **NoSQL (MongoDB):** Lacks multi-table relational integrity guarantees cleanly across concurrent participant updates, room joins, and unique per-question answer constraints |
| **Spring Data JPA + Hibernate** | Generates CRUD & derived SQL automatically across H2 + Postgres, manages parent-child cascades (`CascadeType.ALL + orphanRemoval`), handles optimistic dirty checking, and integrates cleanly with `TransactionTemplate` | **Raw JDBC `JdbcTemplate` / Manual SQL Strings:** Requires writing boilerplate `ResultSet` row mappers and vendor-specific SQL `CREATE TABLE` DDL manually for all 9 tables |
| **HikariCP + `open-in-view=false`** | Reuses pooled DB connections in milliseconds and returns each connection immediately when `@Service` exits | **Default `open-in-view=true`:** Keeps connections open across HTTP JSON transmission, draining free-tier Postgres pools (~10–20 connections) and hiding N+1 lazy-loading bugs |

---

## 3. JPA Annotations & Mapping Mechanics Explained

| JPA Annotation / Feature | Technical Effect in SQL / Hibernate | Exact Purpose in Quiz Royale |
|---|---|---|
| `@Id` + `@GeneratedValue(strategy = GenerationType.IDENTITY)` | Delegates `BIGINT` auto-increment PK assignment (`1, 2, 3...`) to SQL `IDENTITY` sequence columns | Works uniformly in both H2 and PostgreSQL |
| `@Enumerated(EnumType.STRING)` | Stores `"JAVA"`, `"WAITING"`, `"HARD"` strings instead of integer array ordinals (`0`, `1`, `2`) | Adding or reordering Java enum constants never scrambles existing saved database rows |
| `@ManyToOne(fetch = FetchType.LAZY)` | Generates Foreign Key without issuing extra parent `SELECT`s until accessed inside an active transaction | Avoids loading full `User` records needlessly on every child query |
| `@OneToMany(mappedBy = "...", cascade = ALL, orphanRemoval = true)` | Saves/deletes children alongside parents (`cascade = ALL`) and emits SQL `DELETE` if removed from the Java collection (`orphanRemoval`) | Removing a `WAITING` player from `BattleRoom.participants` deletes their DB row cleanly on commit |
| Bidirectional Helpers (`addParticipant`, `removeParticipant`, `addQuestion`) | Sets **both** `list.add(child)` and `child.setParent(this)` | Since `mappedBy` declares the child entity owns the FK column, omitting `child.setParent(this)` saves `null` FK or breaks `orphanRemoval` |
| `@OrderBy("...")` | Emits SQL `ORDER BY` on collection load | Orders `questions` by `question_order ASC` and lobby players by `joined_at ASC, id ASC` |
| `@UniqueConstraint(columnNames = {...})` | Database-level `UNIQUE` index rejecting simultaneous duplicate inserts cleanly | Enforces at most 1 answer per `(battle_question_id, user_id)` even under race conditions |

---

## 4. The Snapshot Pattern (`source_question_id` Without FK Constraints)

```mermaid
flowchart LR
    Q["Master Catalog: questions (#42)"] -. "Copied on Start (no FK link)" .-> PQ["practice_questions (source_question_id = 42)"]
    Q -. "Copied on Start (no FK link)" .-> BQ["battle_questions (source_question_id = 42)"]
    ADM["Admin PUT / DELETE /api/admin/questions/42"] --> Q
```

When a Practice session or Battle match starts, [PracticeQuestion.java](../backend/src/main/java/com/quizroyale/quiz_royale/entities/practice/PracticeQuestion.java#L27-L28) and [BattleQuestion.java](../backend/src/main/java/com/quizroyale/quiz_royale/entities/battle/BattleQuestion.java#L25-L26) copy the prompt, options `A–D`, `correctOption`, `explanation`, `category`, and `difficulty` directly into child snapshot rows while storing `source_question_id` as a plain `BIGINT NOT NULL` with **zero Foreign Key constraint**.

- **Why not a Foreign Key `REFERENCES questions(id)`?** If an admin edits question #42 (`PUT`) or hard-deletes it (`DELETE`), a Foreign Key either fails with a constraint violation (`500`) or mutates answers/explanations mid-match and in post-match reviews.
- **Why not a soft-delete `deleted = true` column?** Soft-deletes clutter every catalog query and still fail to protect active matches if an admin edits typo/answer text on a live question! Snapshots isolate gameplay history cleanly (`PracticeIntegrationTest` verifies hard deletion leaves active/completed reviews completely intact!).

---

## 5. Every Entity Class Inspected Column-by-Column (All 9 Entities)

### 5.1 [User.java](../backend/src/main/java/com/quizroyale/quiz_royale/entities/user/User.java#L1-L85) (`users`)
Implements **`java.security.Principal`** (`getName()` returns `username`, `Lines 45–46`) so controllers receive one unified user object over HTTP (`@AuthenticationPrincipal User`) and STOMP (`Principal`).
- `id` (`BIGINT PK`), `username` (`VARCHAR(50) UNIQUE NOT NULL`), `email` (`VARCHAR(100) UNIQUE NOT NULL`), `password` (`VARCHAR(255) NOT NULL` BCrypt hash), `role` (`Role`: `PLAYER` | `ADMIN`), `created_at` (`@CreationTimestamp`, `updatable = false`).

### 5.2 [Question.java](../backend/src/main/java/com/quizroyale/quiz_royale/entities/question/Question.java#L1-L156) (`questions`)
- `id` (`PK`), `question_text` (`TEXT NOT NULL`), `option_a`..`option_d` (`VARCHAR(500) NOT NULL`), `correct_option` (`OptionChoice`: `A|B|C|D`, `length = 1`), `explanation` (`TEXT NOT NULL`), `category` (`Category`: `9` subjects, `length = 30`), `difficulty` (`Difficulty`: `EASY|MEDIUM|HARD`, `length = 10`), `created_at` (`updatable = false`), `updated_at` (`@UpdateTimestamp`).

### 5.3 [PracticeSession.java](../backend/src/main/java/com/quizroyale/quiz_royale/entities/practice/PracticeSession.java#L1-L167) (`practice_sessions`)
- `id` (`PK`), `user_id` (`FK -> users.id`, `LAZY`), `category` (nullable for Mixed), `difficulty` (nullable for All Levels), `mode` (`PracticeMode`: `TIMED | UNTIMED`), `status` (`PracticeStatus`: `IN_PROGRESS | COMPLETED`), `duration_seconds` (nullable `Integer`), `total_questions`, `current_question_index`, `score`, `started_at` (`Instant`), `session_deadline` (`Instant`), `created_at` (`@CreationTimestamp`, `updatable = false`), `completed_at` (`Instant`).
- `@OneToMany(mappedBy = "session", cascade = CascadeType.ALL, orphanRemoval = true)` `@OrderBy("questionOrder ASC")` `questions` (`Lines 66–68`).

### 5.4 [PracticeQuestion.java](../backend/src/main/java/com/quizroyale/quiz_royale/entities/practice/PracticeQuestion.java#L1-L163) (`practice_questions`)
- `id` (`PK`), `session_id` (`FK -> practice_sessions.id`), `question_order`, `source_question_id` (`BIGINT NOT NULL`, no FK), copied snapshot columns (`question_text`..`difficulty`), plus attempt state (`selected_option`, `answered`, `correct`, `timed_out`, `answered_at`).

### 5.5 [UserCategoryStats.java](../backend/src/main/java/com/quizroyale/quiz_royale/entities/practice/UserCategoryStats.java#L1-L67) (`user_category_stats`)
- `@UniqueConstraint(columnNames = {"user_id", "category"})` enforces exactly one cumulative mastery row per user per subject.
- `id` (`PK`), `user_id` (`FK`), `category` (`length = 30`), `answered_count`, `correct_count`, plus `recordAttempt(boolean isCorrect)` (`Lines 41–46`). Never wiped by session cleanup!

### 5.6 [BattleRoom.java](../backend/src/main/java/com/quizroyale/quiz_royale/entities/battle/BattleRoom.java#L1-L172) (`battle_rooms`)
- `id` (`PK`), `room_code` (`VARCHAR(8) UNIQUE NOT NULL` — stores 6-char codes avoiding `0/O/1/I`, leaving width 8 if extended later without DDL schema changes), `host_user_id` (`FK`), nullable `category` & `difficulty`, `question_count` (`1–50`), `duration_seconds` (`5–1800`), `max_players` (`2–8`), `status` (`RoomStatus`: `WAITING | IN_PROGRESS | COMPLETED | CANCELLED`), `match_deadline` (`Instant`), `created_at`, `started_at`, `completed_at`.
- `@OneToMany` `participants` (`@OrderBy("joinedAt ASC, id ASC")`) and `questions` (`@OrderBy("questionOrder ASC")`), with two-way `addParticipant`, `removeParticipant`, and `addQuestion` helpers (`Lines 91–104`).

### 5.7 [BattleParticipant.java](../backend/src/main/java/com/quizroyale/quiz_royale/entities/battle/BattleParticipant.java#L1-L145) (`battle_participants`)
- `@UniqueConstraint(columnNames = {"room_id", "user_id"})` prevents duplicate participant rows if a player clicks join twice concurrently.
- Tracks identity (`room_id`, `user_id`, `is_host`, `is_ready`), network presence (`is_connected`, `disconnected_at`), independent progress (`current_question_index`, `question_started_at`, `answered_count`, `is_finished`), scoring & tie-breakers (`score`, `correct_answers`, `total_response_time_ms`, `final_rank`), and `joined_at`.

### 5.8 [BattleQuestion.java](../backend/src/main/java/com/quizroyale/quiz_royale/entities/battle/BattleQuestion.java#L1-L125) (`battle_questions`)
- `id` (`PK`), `room_id` (`FK -> battle_rooms.id`), `question_order`, `source_question_id` (`BIGINT NOT NULL`, no FK), and copied immutable snapshot columns (`question_text`..`difficulty`).

### 5.9 [BattleAnswer.java](../backend/src/main/java/com/quizroyale/quiz_royale/entities/battle/BattleAnswer.java#L1-L103) (`battle_answers`)
- `@UniqueConstraint(columnNames = {"battle_question_id", "user_id"})` guarantees atomically in SQL that one user records at most 1 answer per question.
- `id` (`PK`), `battle_question_id` (`FK`), `participant_id` (`FK`), **`user_id` (`BIGINT NOT NULL`)**, `selected_option`, `is_correct`, `points_awarded` (`100` or `0`), `response_time_ms`, `submitted_at`.
- **Why store `user_id` redundantly alongside `participant_id`?** Allows defining the compact `@UniqueConstraint(columnNames = {"battle_question_id", "user_id"})` directly on `battle_answers` and querying `existsByBattleQuestionIdAndUserId` & `findByBattleQuestionRoomIdAndUserId` without extra joins!

---

## 6. Every Repository Interface & Custom Query (All 8 Repositories)

| Repository & Source | Methods Defined | Why This Query Design Exists (Instead of Naive Alternatives) |
|---|---|---|
| **[UserRepository](../backend/src/main/java/com/quizroyale/quiz_royale/repositories/user/UserRepository.java#L1-L21)** | `findByEmail`, `findByUsername`, `findByUsernameOrEmail`, `existsByEmail`, `existsByUsername` | `findByUsernameOrEmail(identifier, identifier.toLowerCase())` supports login with either username or email in one `SELECT` |
| **[QuestionRepository](../backend/src/main/java/com/quizroyale/quiz_royale/repositories/question/QuestionRepository.java#L1-L37)** | `existsByQuestionTextIgnoreCase`, `existsByQuestionTextIgnoreCaseAndIdNot`, `countByCategory`, `countGroupedByCategoryAndDifficulty()`, `findAllLowercaseQuestionTexts()`, 4 filtered `*OrderByIdDesc` methods | `countGroupedByCategoryAndDifficulty()` replaces `27` separate `COUNT(*)` calls with **1** SQL `GROUP BY`; `findAllLowercaseQuestionTexts()` loads existing texts once per CSV upload (`HashSet` deduplication in RAM instead of `1,000` per-row queries!) |
| **[PracticeSessionRepository](../backend/src/main/java/com/quizroyale/quiz_royale/repositories/practice/PracticeSessionRepository.java#L1-L42)** | `@EntityGraph(attributePaths = {"user", "questions"}) findById`, `findByUserId`, `findByUserIdAndStatus`, `findStaleSessions(...)` | `@EntityGraph` prevents the **N+1 query bug** under `open-in-view=false`, loading `practice_sessions + users + practice_questions` in 1 joined SQL read instead of separate lazy fetches |
| **[UserCategoryStatsRepository](../backend/src/main/java/com/quizroyale/quiz_royale/repositories/practice/UserCategoryStatsRepository.java#L1-L17)** | `findByUserIdAndCategory`, `findByUserId` | Fetches player accuracy stats across all 9 categories cleanly in 1 query |
| **[BattleRoomRepository](../backend/src/main/java/com/quizroyale/quiz_royale/repositories/battle/BattleRoomRepository.java#L1-L60)** | `findByRoomCode`, `existsByRoomCode`, `findJoinableOrActiveRoomsForUser(...)`, `findRoomsByParticipantUserIdAndStatusIn(...)`, `findStaleRooms(...)` | `findJoinableOrActiveRoomsForUser` uses `DISTINCT` + `LEFT JOIN r.participants` so lobbies show open `WAITING` rooms plus active `IN_PROGRESS` matches the viewer already joined |
| **[BattleParticipantRepository](../backend/src/main/java/com/quizroyale/quiz_royale/repositories/battle/BattleParticipantRepository.java#L1-L28)** | `findByRoomIdAndUserId`, `@Query JOIN FETCH bp.room r` `findActiveParticipationsByUsername(...)` | `JOIN FETCH bp.room r` prevents `LazyInitializationException` when WebSocket connect/disconnect listeners read `bp.getRoom().getRoomCode()` outside `@Transactional` |
| **[BattleQuestionRepository](../backend/src/main/java/com/quizroyale/quiz_royale/repositories/battle/BattleQuestionRepository.java#L1-L13)** | `findByRoomIdAndQuestionOrder` | Resolves a player's current question row inside `submitAnswer` / `advanceQuestion` |
| **[BattleAnswerRepository](../backend/src/main/java/com/quizroyale/quiz_royale/repositories/battle/BattleAnswerRepository.java#L1-L26)** | `existsByBattleQuestionIdAndUserId`, `findByBattleQuestionIdAndUserId`, `findByBattleQuestionRoomIdAndUserId`, `@Modifying DELETE` `deleteByRoomIds` | `findByBattleQuestionRoomIdAndUserId` loads all answers of a room viewer in 1 SQL `SELECT`; `deleteByRoomIds` removes foreign-keyed `battle_answers` rows before cascading room deletion! |

---

## 7. Storage Hygiene: Auto-Cleanup Rules vs. `24h` Session Lifetime

Quiz Royale distinguishes **permanent cumulative mastery** from **temporary session/room snapshots** so cloud PostgreSQL free tiers do not accumulate dead gameplay rows — well ahead of the `24h` (`jwt.expiration-ms=86400000`) token expiration:

| Data Category | Tables | When Deleted Automatically | Preserved After Deletion? |
|---|---|---|---|
| **Master Question Catalog & Auth Accounts** | `questions`, `users` | Never auto-deleted | Permanent (`Admin` CRUD / CSV only) |
| **Lifetime Practice Accuracy** | `user_category_stats` | Never auto-deleted | Permanent (`answered_count`, `correct_count` survive session deletion) |
| **Temporary Solo Practice Snapshots** | `practice_sessions` -> `practice_questions` (cascade) | 1) On next `startSession` (deletes user's prior `COMPLETED` sessions); 2) Immediately on `POST /api/auth/logout` (`cleanupSessionsOnLogout`); 3) `@Scheduled cleanupStalePracticeSessions` every `15m` (`COMPLETED` > `60m`, `IN_PROGRESS` > `120m` or `sessionDeadline + 60m`) | No — ephemeral session rows clear cleanly within 1–2h max |
| **Temporary Battle Room Snapshots** | `battle_answers`, then `battle_rooms` -> `battle_participants` + `battle_questions` (cascade) | 1) Immediately in `leaveRoom` / `handleUserLogout` (`POST /api/auth/logout`) when `0` connected viewers remain on `COMPLETED`/`CANCELLED` room; 2) `@Scheduled cleanupStaleBattleRooms` every `15m` (`COMPLETED`/`CANCELLED` > `30m`, `WAITING` > `120m`, expired `matchDeadline + 30m`). Note: `BattleService.deleteRooms` runs bulk JPQL `answerRepository.deleteByRoomIds(roomIds)` first because `battle_answers` holds FK constraints to both `battle_questions` and `battle_participants`. | No — cleared cleanly once players exit or TTL expires |
| **Client Non-Repeat Tracking (`seenQuestionIds`)** | Browser `sessionStorage['qr_seen_questions_<userId>']` | Automatically freed by the browser whenever the user **closes the tab**, and explicitly cleared on **Sign out** or **>24h token expiry** (`clearSeenQuestionIds()`) | **`0` DB rows ever stored** (`excludeQuestionIds` is strictly ephemeral tab state!) |

---

## 8. Worked SQL Execution Traces (Battle, Practice & Bulk CSV Import)

### 8.1 Battle Next Question (`POST /api/battle/rooms/K7M2P9/next` `{"selectedOption":"B"}`)
Inside `synchronized(lockFor("K7M2P9"))` -> `transactionTemplate.execute(...)`:
1. `SELECT ... FROM battle_rooms WHERE room_code = 'K7M2P9'` (`findRoomOrThrow`) -> checks `IN_PROGRESS` and `now <= match_deadline`.
2. `SELECT ... FROM battle_participants WHERE room_id = ? AND user_id = ?` -> loads caller's `current_question_index` and checks `!finished`.
3. `SELECT ... FROM battle_questions WHERE room_id = ? AND question_order = ?` -> retrieves caller's active question snapshot.
4. `SELECT ... FROM battle_answers WHERE battle_question_id = ? AND user_id = ?` (`existsByBattleQuestionIdAndUserId`) -> prevents duplicate submissions.
5. **`INSERT INTO battle_answers (...)`** -> records `selected_option = 'B'`, `is_correct`, `points_awarded` (`100` or `0`), `response_time_ms`, `submitted_at`.
6. **`UPDATE battle_participants SET score = ?, answered_count = ?, total_response_time_ms = ?, current_question_index = ?, question_started_at = ?`** -> advances **only the caller** (or sets `is_finished = true` on final question).
7. Transaction **commits** before releasing `lockFor("K7M2P9")`; `publishEvents` broadcasts `PROGRESS_UPDATED` (or `MATCH_COMPLETED` if all connected players finished) afterward.

### 8.2 Solo Practice Next Question (`POST /api/practice/5/next` `{"selectedOption":"B"}`)
Inside `PracticeService.nextQuestion` (`@Transactional`):
1. **`SELECT ... FROM practice_sessions ps LEFT JOIN FETCH users LEFT JOIN FETCH practice_questions WHERE ps.id = 5`** (`@EntityGraph findById`) -> checks ownership (`403` if mismatched user) and checks `session_deadline` if `TIMED`.
2. **`UPDATE practice_questions SET answered = true, selected_option = 'B', correct = ?, timed_out = false, answered_at = ?`** + increments `practice_sessions.score` silently in DB if right (`score` stays `0` in `IN_PROGRESS` DTO JSON!).
3. **`SELECT` then `UPDATE`/`INSERT user_category_stats`** -> increments cumulative subject `answered_count` / `correct_count`.
4. Advances `current_question_index` (or marks `status = COMPLETED`, clears `session_deadline = null`, and unlocks full `review[]`).

### 8.3 Startup Seed & CSV Import (`QuestionImportService.importFromStream`)
1. *(Startup Only)* `SELECT COUNT(*) FROM questions` -> skips immediately if `> 0`.
2. Validates 9-column header (`questionText..difficulty`).
3. **`SELECT LOWER(q.question_text) FROM questions q`** (`findAllLowercaseQuestionTexts`) -> builds one `HashSet<String>` in RAM.
4. Parses every non-blank CSV line (`parseCsvLine`), collects duplicates in `skippedDuplicates` and bad rows in `invalidRows`.
5. **`INSERT INTO questions (...)`** batch-saves all valid non-duplicate questions via `questionRepository.saveAll(validQuestions)`.
