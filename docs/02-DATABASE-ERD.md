# 02 — Database Tables, Entities, Repositories & SQL Steps

> **What this guide covers:** Every table in Quiz Royale's database (**9 tables**), why questions are copied into each match, every query interface (**8 repositories**), how old matches clean themselves up, and what SQL runs during a game.
>
> Written in short, plain sentences with **no analogies**. Previous: [01 — Backend Architecture & Startup](./01-ARCHITECTURE-AND-FLOW.md) · Next: [03 — API & WebSocket Reference](./03-API-AND-WEBSOCKET-REFERENCE.md)

---

## Table of Contents

1. [All 9 Tables and How They Link Together](#1-all-9-tables-and-how-they-link-together)
2. [Why We Chose PostgreSQL + JPA (and Not Alternatives)](#2-why-we-chose-postgresql--jpa-and-not-alternatives)
3. [Common JPA Annotations in Plain Words](#3-common-jpa-annotations-in-plain-words)
4. [Why Questions Are Copied Into Each Match (Snapshot Pattern)](#4-why-questions-are-copied-into-each-match-snapshot-pattern)
5. [Every Table Listed Column by Column (All 9 Entities)](#5-every-table-listed-column-by-column-all-9-entities)
6. [Every Query Interface (All 8 Repositories)](#6-every-query-interface-all-8-repositories)
7. [Automatic Cleanup Rules (Keeping the Database Small)](#7-automatic-cleanup-rules-keeping-the-database-small)
8. [Step-by-Step SQL During Play & CSV Import](#8-step-by-step-sql-during-play--csv-import)

---

## 1. All 9 Tables and How They Link Together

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
    practice_sessions ||--o{ practice_questions : "copies"

    users ||--o{ battle_rooms : "hosts"
    battle_rooms ||--o{ battle_participants : "has"
    users ||--o{ battle_participants : "joins"
    battle_rooms ||--o{ battle_questions : "copies"
    battle_questions ||--o{ battle_answers : "gets"
    battle_participants ||--o{ battle_answers : "saves"
```

---

## 2. Why We Chose PostgreSQL + JPA (and Not Alternatives)

| Choice Used | Why We Used It | Why Not the Alternative |
|---|---|---|
| **PostgreSQL (online) + H2 (local)** | Both are standard SQL databases with strong unique rules and safe transactions. H2 needs zero install locally; PostgreSQL saves data safely in the cloud. | **MongoDB (NoSQL):** Harder to enforce strict cross-table rules like "one answer per player per question" and safe multi-row updates. |
| **Spring Data JPA + Hibernate** | Turns Java classes into SQL tables automatically and works the same on both H2 and PostgreSQL. | **Writing raw SQL for everything:** Lots of repetitive code to create 9 tables and copy every result column back into Java objects. |
| **HikariCP + `open-in-view=false`** | Reuses database connections quickly and returns each connection as soon as the service finishes. | **Default `open-in-view=true`:** Keeps connections busy while sending slow replies over the internet, which quickly fills up free cloud databases. |

---

## 3. Common JPA Annotations in Plain Words

| Annotation | What It Does |
|---|---|
| `@Id` + `@GeneratedValue(IDENTITY)` | Database automatically gives each new row an ID (`1`, `2`, `3`...). |
| `@Enumerated(EnumType.STRING)` | Saves enum names as text (`"JAVA"`, `"HARD"`) instead of numbers (`0`, `1`). Reordering enum values later will not corrupt old rows. |
| `@ManyToOne(fetch = FetchType.LAZY)` | Adds a foreign-key link without loading the full parent row unless code actually asks for it. |
| `@OneToMany(cascade = ALL, orphanRemoval = true)` | Deleting a parent deletes its child rows automatically. Removing a child from the Java list also deletes that row in SQL. |
| Helper methods (`addParticipant`, `removeParticipant`, `addQuestion`) | Updates both the parent list and the child's parent pointer so the foreign key saves cleanly. |
| `@OrderBy("...")` | Always loads lists in a predictable order (`question_order` or `joined_at`). |
| `@UniqueConstraint` | Makes the database itself block duplicate rows (for example, the same player answering one question twice). |

---

## 4. Why Questions Are Copied Into Each Match (Snapshot Pattern)

```mermaid
flowchart LR
    Q["questions table (#42)"] -. "Copied when match starts (no FK link)" .-> PQ["practice_questions (source_question_id = 42)"]
    Q -. "Copied when match starts (no FK link)" .-> BQ["battle_questions (source_question_id = 42)"]
    ADM["Admin edits or deletes #42"] --> Q
```

When a Practice drill or Battle starts, [PracticeQuestion.java](../backend/src/main/java/com/quizroyale/quiz_royale/entities/practice/PracticeQuestion.java#L27-L28) and [BattleQuestion.java](../backend/src/main/java/com/quizroyale/quiz_royale/entities/battle/BattleQuestion.java#L25-L26) copy the prompt, options `A–D`, right answer, explanation, category, and difficulty into their own table. `source_question_id` is saved as a plain number with **no foreign key** to `questions`.

- **Why not link directly to `questions` with a foreign key?** Editing a question would rewrite active or finished reviews. Deleting a question would fail with a SQL error.
- **Why not add a `deleted = true` column instead?** That still lets edits change past games and clutters every query with `WHERE deleted = false`. Copying keeps game history completely separate from admin edits (`PracticeIntegrationTest` tests this!).

---

## 5. Every Table Listed Column by Column (All 9 Entities)

### 5.1 [User.java](../backend/src/main/java/com/quizroyale/quiz_royale/entities/user/User.java#L1-L85) (`users`)
Implements `java.security.Principal` (`getName()` returns `username`, `Lines 45–46`) so HTTP and WebSocket code share one user class.
- `id` (`PK`), `username` (`UNIQUE`, max `50`), `email` (`UNIQUE`, max `100`), `password` (BCrypt hash, max `255`), `role` (`PLAYER` or `ADMIN`), `created_at` (never changes).

### 5.2 [Question.java](../backend/src/main/java/com/quizroyale/quiz_royale/entities/question/Question.java#L1-L156) (`questions`)
- `id` (`PK`), `question_text` (`TEXT`), `option_a`..`option_d` (max `500`), `correct_option` (`A|B|C|D`), `explanation` (`TEXT`), `category` (`9` CS subjects), `difficulty` (`EASY|MEDIUM|HARD`), `created_at`, `updated_at`.

### 5.3 [PracticeSession.java](../backend/src/main/java/com/quizroyale/quiz_royale/entities/practice/PracticeSession.java#L1-L167) (`practice_sessions`)
- `id` (`PK`), `user_id` (`FK -> users`), `category` (nullable for Mixed), `difficulty` (nullable for All Levels), `mode` (`TIMED | UNTIMED`), `status` (`IN_PROGRESS | COMPLETED`), `duration_seconds` (nullable), `total_questions`, `current_question_index`, `score`, `started_at`, `session_deadline`, `created_at`, `completed_at`.
- Holds the ordered list `questions` (`@OneToMany`, `cascade = ALL`, `orphanRemoval = true`, ordered by `questionOrder ASC`).

### 5.4 [PracticeQuestion.java](../backend/src/main/java/com/quizroyale/quiz_royale/entities/practice/PracticeQuestion.java#L1-L163) (`practice_questions`)
- `id` (`PK`), `session_id` (`FK -> practice_sessions`), `question_order`, `source_question_id` (plain number, no FK), copied text/options/answer/explanation/category/difficulty, plus the player's attempt (`selected_option`, `answered`, `correct`, `timed_out`, `answered_at`).

### 5.5 [UserCategoryStats.java](../backend/src/main/java/com/quizroyale/quiz_royale/entities/practice/UserCategoryStats.java#L1-L67) (`user_category_stats`)
- One unique row per `(user_id, category)`.
- Columns: `id` (`PK`), `user_id` (`FK`), `category`, `answered_count`, `correct_count`.
- Method `recordAttempt(isCorrect)` (`Lines 41–46`) updates totals. These rows are **never auto-deleted**.

### 5.6 [BattleRoom.java](../backend/src/main/java/com/quizroyale/quiz_royale/entities/battle/BattleRoom.java#L1-L172) (`battle_rooms`)
- `id` (`PK`), `room_code` (`UNIQUE`, max `8` — stores `6`-char codes without `0/O/1/I`), `host_user_id` (`FK`), nullable `category` and `difficulty`, `question_count` (`1–50`), `duration_seconds` (`5–1800`), `max_players` (`2–16`), `status` (`WAITING | IN_PROGRESS | COMPLETED | CANCELLED`), `match_deadline`, `created_at`, `started_at`, `completed_at`.
- Holds `participants` (ordered by `joinedAt ASC, id ASC`) and `questions` (ordered by `questionOrder ASC`), with `addParticipant`, `removeParticipant`, and `addQuestion` helpers (`Lines 91–104`).

### 5.7 [BattleParticipant.java](../backend/src/main/java/com/quizroyale/quiz_royale/entities/battle/BattleParticipant.java#L1-L145) (`battle_participants`)
- One unique row per `(room_id, user_id)` so clicking Join twice cannot add a player twice.
- Tracks lobby flags (`is_host`, `is_ready`), connection (`is_connected`, `disconnected_at`), progress (`current_question_index`, `question_started_at`, `answered_count`, `is_finished`), results (`score`, `correct_answers`, `total_response_time_ms`, `final_rank`), and `joined_at`.

### 5.8 [BattleQuestion.java](../backend/src/main/java/com/quizroyale/quiz_royale/entities/battle/BattleQuestion.java#L1-L125) (`battle_questions`)
- `id` (`PK`), `room_id` (`FK -> battle_rooms`), `question_order`, `source_question_id` (plain number, no FK), and copied text/options/answer/explanation/category/difficulty.

### 5.9 [BattleAnswer.java](../backend/src/main/java/com/quizroyale/quiz_royale/entities/battle/BattleAnswer.java#L1-L103) (`battle_answers`)
- One unique row per `(battle_question_id, user_id)` so a player can only answer each question once.
- Columns: `id` (`PK`), `battle_question_id` (`FK`), `participant_id` (`FK`), `user_id`, `selected_option`, `is_correct`, `points_awarded` (`100` or `0`), `response_time_ms`, `submitted_at`.
- **Why keep `user_id` here too?** Makes it easy to set the unique rule directly on `(battle_question_id, user_id)` and load all of a player's answers in one simple query without extra table joins.

---

## 6. Every Query Interface (All 8 Repositories)

| Repository | Key Methods | Why It Is Written This Way |
|---|---|---|
| **[UserRepository](../backend/src/main/java/com/quizroyale/quiz_royale/repositories/user/UserRepository.java#L1-L21)** | `findByEmail`, `findByUsername`, `findByUsernameOrEmail`, `existsByEmail`, `existsByUsername` | Lets users log in with either their username or email in one query. |
| **[QuestionRepository](../backend/src/main/java/com/quizroyale/quiz_royale/repositories/question/QuestionRepository.java#L1-L37)** | `existsByQuestionTextIgnoreCase`, `existsByQuestionTextIgnoreCaseAndIdNot`, `countGroupedByCategoryAndDifficulty()`, `findAllLowercaseQuestionTexts()`, 4 filtered `*OrderByIdDesc` methods | `GROUP BY` replaces `27` separate count queries with **1**. `findAllLowercaseQuestionTexts()` checks `1,000` CSV rows for duplicates in memory instead of `1,000` separate SQL queries. |
| **[PracticeSessionRepository](../backend/src/main/java/com/quizroyale/quiz_royale/repositories/practice/PracticeSessionRepository.java#L1-L42)** | `@EntityGraph findById`, `findByUserId`, `findByUserIdAndStatus`, `findStaleSessions` | `@EntityGraph` loads the session, user, and questions together in **1** query so nothing crashes after `open-in-view=false` closes the DB connection. |
| **[UserCategoryStatsRepository](../backend/src/main/java/com/quizroyale/quiz_royale/repositories/practice/UserCategoryStatsRepository.java#L1-L17)** | `findByUserIdAndCategory`, `findByUserId` | Loads all 9 subject accuracy rows in 1 query. |
| **[BattleRoomRepository](../backend/src/main/java/com/quizroyale/quiz_royale/repositories/battle/BattleRoomRepository.java#L1-L60)** | `findByRoomCode`, `existsByRoomCode`, `findJoinableOrActiveRoomsForUser`, `findRoomsByParticipantUserIdAndStatusIn`, `findStaleRooms` | Lobby list shows all open `WAITING` rooms plus any `IN_PROGRESS` matches the user is already part of. |
| **[BattleParticipantRepository](../backend/src/main/java/com/quizroyale/quiz_royale/repositories/battle/BattleParticipantRepository.java#L1-L28)** | `findByRoomIdAndUserId`, `findActiveParticipationsByUsername` (`JOIN FETCH bp.room`) | `JOIN FETCH` loads the room code right away so WebSocket disconnect listeners do not hit a lazy-loading error. |
| **[BattleQuestionRepository](../backend/src/main/java/com/quizroyale/quiz_royale/repositories/battle/BattleQuestionRepository.java#L1-L13)** | `findByRoomIdAndQuestionOrder` | Gets the single question a player is currently answering. |
| **[BattleAnswerRepository](../backend/src/main/java/com/quizroyale/quiz_royale/repositories/battle/BattleAnswerRepository.java#L1-L26)** | `existsByBattleQuestionIdAndUserId`, `findByBattleQuestionIdAndUserId`, `findByBattleQuestionRoomIdAndUserId`, `deleteByRoomIds` | Loads all of a player's answers in 1 query, and bulk-deletes `battle_answers` before deleting finished rooms. |

---

## 7. Automatic Cleanup Rules (Keeping the Database Small)

Finished drills and old rooms take up space with no reason to keep them forever. Quiz Royale deletes temporary game rows automatically while keeping permanent accounts and accuracy stats:

| Data | Tables | When It Gets Deleted | Kept Forever? |
|---|---|---|---|
| **Accounts & Question Bank** | `users`, `questions` | Never auto-deleted | Yes |
| **Practice Accuracy Totals** | `user_category_stats` | Never auto-deleted | Yes |
| **Practice Sessions & Copies** | `practice_sessions`, `practice_questions` | 1) On starting a new drill (clears old `COMPLETED` runs); 2) On logout; 3) Every `15` min for `COMPLETED` > `60m` or `IN_PROGRESS` > `120m` | No |
| **Battle Rooms, Copies & Answers** | `battle_answers`, `battle_rooms`, `battle_participants`, `battle_questions` | 1) On `leave` or logout when nobody is still viewing a `COMPLETED`/`CANCELLED` room; 2) Every `15` min for finished/cancelled > `30m`, `WAITING` > `120m`, or expired deadline + `30m`. `BattleService.deleteRooms` deletes `battle_answers` first because it links to both `battle_questions` and `battle_participants`. | No |
| **Seen Question IDs** | Browser `sessionStorage` | Deleted automatically when closing the browser tab, logging out, or when the `24h` JWT expires. | **`0` database rows ever used** |

---

## 8. Step-by-Step SQL During Play & CSV Import

### 8.1 Battle Next Question (`POST /api/battle/rooms/K7M2P9/next`)
Inside the room lock and transaction:
1. Read `battle_rooms` for `K7M2P9`. Check it is `IN_PROGRESS` and before `match_deadline`.
2. Read `battle_participants` for this user. Check `!finished`.
3. Read `battle_questions` for the player's current question number.
4. Check `battle_answers` to make sure they did not already answer this question.
5. **`INSERT INTO battle_answers`** (`selected_option`, `is_correct`, `points_awarded` = `100` or `0`, `response_time_ms`).
6. **`UPDATE battle_participants`** (`score`, `answered_count`, `total_response_time_ms`, move index forward or set `is_finished = true`).
7. Commit the database save **before** unlocking and sending `PROGRESS_UPDATED` (or `MATCH_COMPLETED`).

### 8.2 Solo Practice Next Question (`POST /api/practice/5/next`)
1. Load `practice_sessions` #5 together with its user and questions (`@EntityGraph`). Check ownership and deadline.
2. **`UPDATE practice_questions`** (`answered = true`, `selected_option`, `correct`) and add `1` to `practice_sessions.score` in the DB (still hidden as `0` in JSON while running).
3. **`UPDATE` or `INSERT` `user_category_stats`** for that subject.
4. Move to the next question, or mark `COMPLETED` and unlock `review[]`.

### 8.3 Startup Seed & CSV Upload (`QuestionImportService.importFromStream`)
1. *(Startup only)* `SELECT COUNT(*) FROM questions` — stops right away if rows already exist.
2. Check that the header row has all 9 required columns.
3. Run **1** query (`SELECT LOWER(question_text) FROM questions`) into a `HashSet` in RAM.
4. Parse every non-blank line with `parseCsvLine`, putting duplicates in `skippedDuplicates` and bad rows in `invalidRows`.
5. Save all valid new rows together with `saveAll`.
