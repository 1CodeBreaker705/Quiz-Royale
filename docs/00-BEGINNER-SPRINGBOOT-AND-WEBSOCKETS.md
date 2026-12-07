# 00 — Complete Beginner's Guide to Java 25, Spring Boot, SQL & WebSockets (Through Quiz Royale)

> **Who is this guide for?** Someone seeing **Spring Boot**, **JPA/SQL**, **JWT security**, or **WebSockets + STOMP** for the very first time. Every single concept is built from ground zero using **plain technical explanations**, **real line-by-line code from Quiz Royale**, **concrete JSON/byte/SQL examples**, **Mermaid diagrams**, and **Why We Used X vs. Why Not Alternatives** tables — with zero analogies anywhere.

---

## Table of Contents

1. [The Big Picture: Two Separate Programs Talking Over a Network](#1-the-big-picture-two-separate-programs-talking-over-a-network)
2. [Build Tools (`Gradle` vs `npm`), Dependencies & Stack Decisions](#2-build-tools-gradle-vs-npm-dependencies--stack-decisions)
3. [Java 25 Language Features Used Throughout Quiz Royale](#3-java-25-language-features-used-throughout-quiz-royale)
4. [Concurrency Primitives: Threads, Pools, Daemon Threads, Locks & `volatile`](#4-concurrency-primitives-threads-pools-daemon-threads-locks--volatile)
5. [Spring Boot From Zero: IoC Container, Beans, Constructor Injection & Transactions](#5-spring-boot-from-zero-ioc-container-beans-constructor-injection--transactions)
6. [How Databases, Entities, DTOs & the Snapshot Pattern Work](#6-how-databases-entities-dtos--the-snapshot-pattern-work)
7. [Authentication & Security From Zero: BCrypt Passwords, Stateless JWT & CORS](#7-authentication--security-from-zero-bcrypt-passwords-stateless-jwt--cors)
8. [WebSockets & STOMP From Byte Zero (First Principles to Live Code)](#8-websockets--stomp-from-byte-zero-first-principles-to-live-code)
9. [Complete Timeline From App Start to Live Multiplayer Battle End](#9-complete-timeline-from-app-start-to-live-multiplayer-battle-end)
10. [Complete Spring Boot & Java Annotation Cheat Sheet + Roadmap](#10-complete-spring-boot--java-annotation-cheat-sheet--roadmap)

---

## 1. The Big Picture: Two Separate Programs Talking Over a Network

Quiz Royale is **two independent applications** that communicate strictly over network protocols (`HTTP/JSON` and `WebSocket/STOMP`):

```mermaid
flowchart LR
    U["Browser (React 19 + TS)"] -->|"1. HTTP/REST JSON (GET/POST/PUT/DELETE)"| T["Embedded Tomcat (:8080 HTTP Worker Pool)"]
    U -->|"2. WebSocket /ws + STOMP Frames"| NIO["Tomcat NIO Poller -> STOMP SimpleBroker"]
    T --> SVC["Java @Service Layer (Business Rules & Locks)"]
    NIO --> CTRL["STOMP @Controller (@MessageMapping)"]
    CTRL --> SVC
    SVC -->|"JDBC SQL Queries (HikariCP Pool)"| DB["H2 RAM DB (Dev) / PostgreSQL (Prod)"]
```

| Program | Language & Framework | Runs Where | Responsibilities | Strict Security Boundary |
|---|---|---|---|---|
| **Frontend** (`frontend/`) | TypeScript `5.8.3`, React `19.1.0`, Vite `6.3.5`, Tailwind CSS `v4`, `@stomp/stompjs` `7.1.1` | Inside the user's web browser (Chrome/Firefox/Safari) | Renders UI routes (`/auth`, `/`, `/practice`, `/battle/:roomCode`, `/socket-test`, `/admin`), stores JWT in `localStorage`, tracks current-tab `seenQuestionIds` in `sessionStorage`, sends REST + STOMP messages, renders visual `250ms` countdowns & `3 -> 2 -> 1` launch screen | **Untrusted display client:** cannot talk directly to SQL, cannot award points, and never sees `correctOption` or `explanation` until backend marks the session/room `COMPLETED` |
| **Backend** (`backend/`) | Java `25`, Spring Boot `4.2.0`, Embedded Tomcat, Spring Security + `jjwt 0.12.6`, Spring Data JPA + Hibernate, Spring WebSocket + STOMP | Always-on server JVM (`localhost:8080` or Docker container) | Hashes passwords (`BCrypt`), issues/verifies `24h` HMAC JWTs, runs SQL via HikariCP, enforces server clocks (`Instant.now()`), computes Practice (`+1`) and Battle (`+100`) scores, tracks active tab IDs, coordinates concurrent room edits via locks | **Authoritative source of truth:** validates every permission, deadline, and score on the server before updating the DB or publishing events |

### How Requests Travel Between Browser and Backend in All 3 Environments

| Environment | Browser Address | How `/api/*` and `/ws` Reach Port `8080` | Does Browser `CORS` Apply? |
|---|---|---|---|
| **1. Local Development** | `http://localhost:5173` | Vite's dev proxy in [vite.config.ts](../frontend/vite.config.ts#L9-L18) intercepts `/api` -> `http://localhost:8080` and `/ws` (`ws: true`) -> `ws://localhost:8080` | **No** — to Chrome, every URL shares the `http://localhost:5173` origin |
| **2. Local Docker Backend** | `http://localhost:5173` (Vite) | Backend runs in [backend/Dockerfile](../backend/Dockerfile) on `8080` (`--env-file backend/.env`), and Vite dev server proxies `/api` + `/ws` to `8080` | Same `5173` proxy origin (or if accessed cross-port, `CORS_ALLOWED_ORIGINS` covers it) |
| **3. Production Cloud** | `https://<app>.vercel.app` | Browser downloads static JS from Vercel (`VITE_API_BASE_URL` baked at build time in [api.ts](../frontend/src/services/api.ts#L21)) and opens direct `https://` REST and `wss://` WebSocket connections ([useBattleSocket.ts](../frontend/src/services/useBattleSocket.ts#L16-L31)) | **Yes — Different origins:** Chrome sends an automatic `OPTIONS` preflight check before `POST`/`PUT`/`DELETE`/JSON calls; backend `CORS_ALLOWED_ORIGINS` must list your exact `https://<app>.vercel.app` origin |

---

## 2. Build Tools (`Gradle` vs `npm`), Dependencies & Stack Decisions

If you know JavaScript/Node (`npm` + `package.json`), **Gradle** is Java's exact counterpart:

| Concept | Frontend (`npm`) | Backend (`Gradle`) | Exact Quiz Royale File |
|---|---|---|---|
| Package manifest | `package.json` | `build.gradle` (`45` lines) | [backend/build.gradle](../backend/build.gradle#L1-L45) |
| Version lockfile / wrapper | `package-lock.json` | `gradle-wrapper.properties` + `gradlew` / `gradlew.bat` | [gradle-wrapper.properties](../backend/gradle/wrapper/gradle-wrapper.properties) |
| Run locally | `npm.cmd run dev` | `.\gradlew.bat bootRun` | Runs Tomcat + Spring Boot on `:8080` |
| Run test suite | *(none configured in pkg)* | `.\gradlew.bat clean test` | Executes all **`91` JUnit tests across `16` suites** |
| Production build | `npm.cmd run build` (`dist/`) | `./gradlew bootJar -x test` (`*-SNAPSHOT.jar`) | Packaged inside [backend/Dockerfile](../backend/Dockerfile#L13) |

### Line-by-Line Inside [backend/build.gradle](../backend/build.gradle#L1-L45)

1. **`Lines 1–5` (`plugins`):** Activates Java compilation, Spring Boot `4.2.0` (`bootRun`, `bootJar`), and `io.spring.dependency-management` (`1.1.7` auto-aligns compatible library versions so JPA, Security, Jackson, and WebSockets never mismatch).
2. **`Lines 10–14` (`java.toolchain`):** Pins **Java `25`** compilation and bytecode target across Windows laptops, macOS, and Linux Docker builders.
3. **`Lines 21–25` (Spring Boot Starters):** Bundles curated dependencies:
   - `spring-boot-starter-data-jpa` -> Hibernate ORM, JPA API, HikariCP connection pool
   - `spring-boot-starter-security` -> Filter chain, BCrypt encoder, role authorization
   - `spring-boot-starter-validation` -> Hibernate Validator (`@NotBlank`, `@Email`, `@Min`, `@Max`, `@Pattern`)
   - `spring-boot-starter-webmvc` -> Embedded Tomcat HTTP server, `@RestController`, Jackson 3 JSON serializer, multipart uploads
   - `spring-boot-starter-websocket` -> Server `/ws` upgrade handler, STOMP parser, `SimpleBroker`
4. **`Lines 26, 27, 35, 38–40`:** `devtools` (dev auto-reload, excluded from production JARs automatically), `postgresql` & `h2` (`runtimeOnly` so application logic never imports vendor driver internals directly), and `jjwt 0.12.6` (`api`, `impl`, `jackson`) for JWT cryptography.

### Why This Tech Stack? (Why Used vs. Why Not Alternatives)

| Choice Used | Why We Used It in Quiz Royale | Why Not the Alternative |
|---|---|---|
| **Gradle Wrapper (`9.9.2`)** | Concise Groovy DSL (`45` lines vs verbose XML) and `gradlew` downloads the pinned Gradle binary automatically even if a machine only has a JDK installed | **Apache Maven (`pom.xml`):** More verbose XML configuration; requires global `mvn` installation unless an extra Maven Wrapper is committed |
| **Spring WebMVC (Tomcat)** | Integrates cleanly with blocking JDBC/Hibernate/JPA (`@Transactional`, `ThreadLocal` `SecurityContextHolder`, HikariCP) with mature STOMP WebSocket support | **Spring WebFlux (Netty Reactive):** Requires R2DBC reactive drivers instead of standard JPA/Hibernate and complicates transaction/security debugging for small-to-medium apps without millions of concurrent streams |
| **H2 (Dev) + PostgreSQL (Prod)** | Same JPA code runs in-memory locally (`create-drop` -> `0` DB installation steps) and cleanly on disk in PostgreSQL (`sslmode=require`) online | **Running Docker Compose Postgres locally:** Forces every local developer to boot extra database containers and volumes just to tweak Java endpoints or run JUnit tests |
| **React + TypeScript + Vite SPA** | Instant Vite HMR locally, strict compile-time DTO type guarantees (`types/api.ts`), and builds purely static JS/CSS/HTML (`dist/`) runnable on global CDN edges | **Next.js SSR / Server Actions:** Quiz Royale is an authenticated dashboard + real-time WebSocket game requiring no public SEO HTML pre-rendering; SSR would add an unnecessary Node server tier |

---

## 3. Java 25 Language Features Used Throughout Quiz Royale

Even if you know JavaScript/TypeScript or Python, six modern Java constructs explain nearly every line of Java inside `backend/`:

### 3.1 Java `record` Contracts (All 27 Files in `dto/`)

In older Java, representing one JSON response took ~60 lines of boilerplate getters, constructors, `equals`, and `hashCode`. A **`record`** creates a compact **immutable** data carrier:

```java
// backend/src/main/java/com/quizroyale/quiz_royale/dto/user/UserResponse.java (Lines 7-23)
public record UserResponse(
        Long id,
        String username,
        String email,
        String role,
        LocalDateTime createdAt
) {
    public static UserResponse from(User user) {
        return new UserResponse(
                user.getId(),
                user.getUsername(),
                user.getEmail(),
                user.getRole().name(),
                user.getCreatedAt()
        );
    }
}
```

**What Java generates automatically for a `record`:**
1. **`private final` fields:** Cannot be reassigned after construction (prevents accidental mutation bugs between service and JSON output).
2. **Canonical constructor:** Takes all listed components in order.
3. **Accessor methods without `get`:** Call `response.username()`, **not** `response.getUsername()`.
4. **Compact validation / default-filling constructor block:** Look at [CreateRoomRequest.java](../backend/src/main/java/com/quizroyale/quiz_royale/dto/battle/CreateRoomRequest.java#L24-L34):
   ```java
   public CreateRoomRequest {
       if (questionCount == null) questionCount = 10;
       if (durationSeconds == null) durationSeconds = 180;
       if (maxPlayers == null) maxPlayers = 8;
   }
   ```
   A compact constructor runs right before assigning fields so omitted JSON values cleanly receive safe defaults (`10Q`, `180s`, `8` players).

**Why `record` DTOs vs. Lombok `@Data` vs. Returning `@Entity` Classes?**
- **Why not Lombok `@Data`?** Java 25 has native `record` syntax built straight into the compiler — zero annotation-processor plugins needed and guaranteed immutability (`@Data` generates public setters, breaking immutability and creating infinite recursion in bidirectional `@OneToMany` entities!).
- **Why not return JPA `@Entity` classes directly?** `User` carries a secret `password` hash, `BattleQuestion` carries `correctOption` & `explanation`, and lazy collections crash with `LazyInitializationException` once `open-in-view=false` closes the DB connection after the service returns. DTO `record`s copy strictly safe fields synchronously inside the transaction.

### 3.2 Primitive (`int`, `long`, `boolean`) vs. Reference Types (`Integer`, `Long`, `Boolean`)

- **Lowercase primitives (`int`, `long`, `boolean`)** always hold a value (`0` or `false` default) and can never be `null` (`score`, `questionNumber`, `answered`).
- **Capitalized wrapper objects (`Integer`, `Long`, `Boolean`)** can hold `null`:
  - Database IDs (`Long id`) are `null` before `INSERT` and populated by PostgreSQL/H2 `IDENTITY` generation.
  - Optional inputs (`StartPracticeRequest.durationSeconds` is `null` in `UNTIMED` mode; `category` is `null` for Mixed).
  - Spoiler masking: [PracticeQuestionView.java](../backend/src/main/java/com/quizroyale/quiz_royale/dto/practice/PracticeQuestionView.java#L18-L40) uses `String correctOption` and `Boolean correct` so active questions send `null` in JSON until `PracticeStatus.COMPLETED`.

### 3.3 Type-Safe `enum` Values With Properties

In SQL databases and JSON APIs, raw integer codes (`1 = Easy`) or free strings (`"C++"`, `"cpp"`, `"CPP"`) invite invalid values. Java enums lock inputs cleanly:

```java
// backend/.../entities/question/Question.java (Lines 131-151)
public enum Category {
    DSA("DSA"),
    JAVA("Java"),
    PYTHON("Python"),
    CPP("C++"),
    OOPS("OOPS"),
    DBMS("DBMS"),
    OPERATING_SYSTEMS("Operating Systems"),
    COMPUTER_NETWORKS("Computer Networks"),
    SYSTEM_DESIGN("System Design");

    private final String displayName;
    Category(String displayName) { this.displayName = displayName; }
    public String getDisplayName() { return displayName; }
}
```
Notice how clean this is: API JSON uses stable enum keys (`"OPERATING_SYSTEMS"`), JPA persists `@Enumerated(EnumType.STRING)` text rather than ordinal integers (so inserting a new enum item never corrupts old DB rows), and `getDisplayName()` supplies `"Operating Systems"` for React labels.

### 3.4 `Optional<T>`, Functional Streams, and Time Types (`Instant` vs `LocalDateTime`)

- **`Optional<T>`:** Forces explicit handling when a query finds zero rows (`roomRepository.findByRoomCode(code).orElseThrow(...)` -> `404 Not Found`; `userRepository.findByUsername(name).orElse(null)` -> clean null check).
- **Java Streams & Method References (`::`):** Readable collection transforms:
  ```java
  // BattleService.java (Lines 1273-1280): 3-tier tie-breaker comparator
  return room.getParticipants().stream()
          .sorted(Comparator
                  .comparingInt(BattleParticipant::getScore).reversed()
                  .thenComparingLong(BattleParticipant::getTotalResponseTimeMs)
                  .thenComparing(BattleParticipant::getJoinedAt))
          .toList();
  ```
- **`Instant` vs. `LocalDateTime`:** Countdown deadlines (`sessionDeadline`, `matchDeadline`) and match timestamps use UTC **`Instant`** (`"2026-12-01T10:00:30Z"`) so every browser calculates exact millisecond differences (`new Date(deadline).getTime() - Date.now()`) cleanly across user timezones. Local audit fields (`User.createdAt`) use `LocalDateTime`.

---

## 4. Concurrency Primitives: Threads, Pools, Daemon Threads, Locks & `volatile`

Understanding how multiple players execute code simultaneously prevents almost all backend concurrency confusion:

### 4.1 Three Kinds of Execution Inside the Single Backend JVM Process

1. **Tomcat HTTP Worker Thread Pool (`webmvc`):** Embedded Tomcat keeps a reusable pool of HTTP threads (default `10` idle minimum up to `200` maximum). When `POST /api/practice/5/next` arrives, Tomcat borrows one worker thread, executes `SecurityFilterChain -> PracticeController -> PracticeService -> SQL`, sends JSON back, and returns that same thread to the pool cleanly (`0` per-request thread spawn/teardown overhead).
2. **Tomcat NIO Poller (`Selector`) + Pooled WebSocket Channel Threads:** Idle open `/ws` TCP sockets hold **`0` Java worker threads** while waiting. Tomcat's non-blocking NIO `Poller` uses OS kernel event notification (`epoll` on Linux, `IOCP` on Windows, `kqueue` on macOS) to watch thousands of silent open connections passively, waking up pooled STOMP inbound/outbound channel threads **only during the millisecond a STOMP frame actually arrives or goes out**.
3. **Dedicated Background Timer Pool (`battle-scheduler`):** Defined in [BattleService.java Lines 84–88](../backend/src/main/java/com/quizroyale/quiz_royale/services/battle/BattleService.java#L84-L88):
   ```java
   private final ScheduledExecutorService scheduler = Executors.newScheduledThreadPool(4, r -> {
       Thread thread = new Thread(r, "battle-scheduler");
       thread.setDaemon(true);
       return thread;
   });
   ```
   - **Why `battle-scheduler` exists:** Web request threads run *only* when a client sends a frame. If every player sits silently reading Question 1 when the `3m` continuous battle clock expires — or if Bob disconnects and stays offline past `30s` — the backend itself must still finalize scores or remove Bob proactively.
   - **Why `4` threads supports hundreds of rooms (`not` capped at 4 rooms):** Calling `scheduler.schedule(...)` stores a lightweight `ScheduledFuture<?>` inside the scheduler's delay heap consuming **`0` active CPU threads** while waiting. A `"battle-scheduler"` thread wakes up **only for a few milliseconds when a timer actually hits zero**, then immediately loops to the next due task. Having `4` threads prevents simultaneous timeouts from waiting behind a single slow DB transaction without wasting thread stack RAM on small cloud containers.
   - **Why `thread.setDaemon(true)` + `@PreDestroy`:** The JVM does **not** shut down while non-daemon user threads remain alive. Marking background timer threads `daemon = true` (paired with `scheduler.shutdownNow()` in [`@PreDestroy shutdownScheduler()` Lines 119–122](../backend/src/main/java/com/quizroyale/quiz_royale/services/battle/BattleService.java#L119-L122)) ensures local stops and Docker container deployments exit cleanly without hanging.

### 4.2 Why We Use `256` Striped Room Locks (`lockStripes`)

Suppose Alice and Bob are in room `K7M2P9` (`questionCount = 2`), Alice finished Q2 already, and at `t = 14.800s`:
- Thread A receives Bob's `POST /api/battle/rooms/K7M2P9/next`.
- Thread B (`battle-scheduler`) triggers `completeMatchByTimeout("K7M2P9")` at the exact same millisecond.

Without locking, both threads could read `room.status == IN_PROGRESS`, race to compute ranks, or double-broadcast `MATCH_COMPLETED`.

- **Quiz Royale's Solution ([BattleService.java Lines 68, 89, 114–116, 1176–1178](../backend/src/main/java/com/quizroyale/quiz_royale/services/battle/BattleService.java#L1176-L1178)):**
  Allocates `256` plain mutex objects once at startup (`lockStripes`), mapping room codes deterministically:
  `return lockStripes[Math.floorMod(code.hashCode(), 256)];`
  *(Note why `Math.floorMod` is essential over raw `code.hashCode() % 256`: `String.hashCode()` can be **negative**! `%` can return `-42` and crash with `ArrayIndexOutOfBoundsException`, whereas `Math.floorMod` always returns `0..255`!)*
- **Why Not Alternatives?**
  - **Why not a single global lock (`synchronized(this)`)?** Every match on the entire server would queue behind one lock, stalling Room B while Room A waits on SQL.
  - **Why not a `ConcurrentHashMap<String, Object>` creating one lock per roomCode?** Uncleaned map entries for thousands of finished temporary rooms would gradually leak RAM over months; fixed `256` stripes use permanent tiny fixed memory (`~4 KB`) with zero cleanup leaks and negligible collision rate!

### 4.3 `ConcurrentHashMap`, `volatile`, and SQL `@UniqueConstraint`

- **`ConcurrentHashMap`:** Standard Java `HashMap` throws `ConcurrentModificationException` or enters corrupted infinite lookup loops when accessed concurrently without external locks. `BattleService` uses `ConcurrentHashMap` for `activeRoomTimers`, `disconnectTimers`, and `userActiveSessions` (`ConcurrentHashMap.newKeySet()` for thread-safe multi-tab tracking).
- **`volatile` ([JwtService.java Lines 25–26](../backend/src/main/java/com/quizroyale/quiz_royale/services/user/JwtService.java#L25-L26)):** Modern CPU cores cache field reads locally in L1/registers. Without `volatile`, Thread A initializing `cachedSigningKey` might publish a half-constructed reference or keep stale copies invisible to Thread B. `volatile` enforces memory visibility barriers across CPU threads so every HTTP/STOMP check reads the latest initialized key cleanly.
- **SQL `@UniqueConstraint`:** Even beyond JVM locks, SQL guarantees uniqueness (`battle_answers(battle_question_id, user_id)`, `battle_participants(room_id, user_id)`, `user_category_stats(user_id, category)`).

---

## 5. Spring Boot From Zero: IoC Container, Beans, Constructor Injection & Transactions

If you have never used Spring Boot before, it only does **three core jobs**:

### 5.1 What Happens at `SpringApplication.run(...)`

In [QuizRoyaleApplication.java](../backend/src/main/java/com/quizroyale/quiz_royale/QuizRoyaleApplication.java#L7-L13):
1. **`@SpringBootApplication`** combines:
   - **Auto-Configuration:** Inspects `build.gradle` classpath -> configures Tomcat, Jackson, HikariCP + Hibernate, Spring Security, Validation, and STOMP WebSockets automatically.
   - **Component Scan:** Walks `com.quizroyale.quiz_royale.*` registering classes marked `@Configuration`, `@RestController`, `@Controller`, `@Service`, `@Repository`, and `@RestControllerAdvice` as managed singletons (**Beans**) inside Spring's **IoC (Inversion of Control) Container** (`ApplicationContext`).
2. **`@EnableScheduling`** starts Spring's scheduled background task runner so `@Scheduled` cleanup methods in `PracticeService` (`Line 294`) and `BattleService` (`Line 1031`) run every `15` minutes (`app.cleanup.interval-ms=900000`).

### 5.2 Dependency Injection (Constructor Injection vs. Field `@Autowired`)

Instead of calling `new QuestionService(new QuestionRepository())` manually inside controllers, Spring resolves dependencies bottom-up and passes them into constructors automatically:

```java
// AuthController.java (Lines 18-34)
@RestController
@RequestMapping("/api/auth")
public class AuthController {
    private final UserService userService;
    private final PracticeService practiceService;
    private final BattleService battleService;

    public AuthController(
            UserService userService,
            PracticeService practiceService,
            BattleService battleService
    ) {
        this.userService = userService;
        this.practiceService = practiceService;
        this.battleService = battleService;
    }
}
```

**Why Constructor Injection (`private final`) vs. Alternatives?**
- **Why not `@Autowired` directly on fields?** Field injection hides missing dependencies until runtime reflection runs, prevents marking fields immutable `final`, and forces brittle reflection hacks in unit tests. With constructor injection, plain Java unit tests (`PracticeServiceTest`, `UserServiceTest`, `BattleServiceTest`) instantiate `new UserService(mockRepo, encoder, jwtService)` directly with zero Spring container startup!
- **Why not `static` global singletons (`UserService.getInstance()`)?** Static globals cannot easily be swapped with mocks during tests and break clean Spring transaction proxies.

### 5.3 `@Transactional` Proxies vs. Programmatic `TransactionTemplate` (Crucial Bug Prevention)

An ACID database transaction ensures multi-table edits (`INSERT` answer + `UPDATE` participant score + `UPDATE` stats) either **commit all together** or **roll back cleanly together** if any step fails.

- **Normal case (`PracticeService`):** Public service methods carry `@Transactional` (or `@Transactional(readOnly = true)` for reads, skipping Hibernate dirty-checking snapshots to save RAM/CPU). At runtime, Spring wraps `PracticeService` in an **AOP Proxy**:
  ```text
  PracticeController -> [Spring AOP Proxy: BEGIN TRANSACTION] -> PracticeService.nextQuestion() -> [Proxy: COMMIT / ROLLBACK]
  ```
  *Important rule:* Calling `this.helperMethod()` inside the same Java class skips the outer AOP proxy! Put `@Transactional` on the external entry method (`startSession`, `nextQuestion`, `getSession`), OR split into a separate injected `@Service`.
- **Concurrent room case (`BattleService` uses `TransactionTemplate` instead of `@Transactional`):**
  Suppose `BattleService.advanceQuestion` used `@Transactional` alongside `synchronized (lockFor(code))`:
  1. Thread A acquires `lockFor("K7M2P9")` -> proxy actually starts SQL TX *before* entering the method!
  2. Thread A finishes method logic -> **releases `synchronized (lock)`** -> **ONLY THEN does the Spring Proxy commit SQL!**
  3. In that tiny window between unlocking and SQL commit, Thread B enters `synchronized (lock)` and reads **stale uncommitted rows** from the database!

  **Why Quiz Royale solves this cleanly with `TransactionTemplate`:**
  ```java
  // Actual pattern in BattleService.java (Lines 597-676)
  synchronized (lock) {
      AdvanceOutcome outcome = transactionTemplate.execute(status -> {
          // 1. Read DB, update rows, saveAll
          return new AdvanceOutcome(...);
      }); // <- SQL COMMIT finishes right here BEFORE synchronized (lock) unlocks!
  }
  if (shouldCancelTimer) cancelRoomTimer(code);
  publishEvents(outboundEvents); // <- WebSocket I/O happens outside both DB transaction and lock!
  ```
  Wait: keeping network WebSocket pushes (`publishEvents`) **outside** both the SQL transaction AND the `synchronized` lock ensures slow client sockets never stall database locks or room threads!

---

## 6. How Databases, Entities, DTOs & the Snapshot Pattern Work

Quiz Royale maps **9 Java `@Entity` classes** directly to **9 SQL tables**, operated via **8 Spring Data JPA Repository interfaces**:

- **`users` ([User.java](../backend/src/main/java/com/quizroyale/quiz_royale/entities/user/User.java)):** Implements `java.security.Principal` (`getName() -> username`) so the exact same entity serves as HTTP `@AuthenticationPrincipal User` AND WebSocket STOMP `Principal`!
- **`questions` ([Question.java](../backend/src/main/java/com/quizroyale/quiz_royale/entities/question/Question.java)):** Master catalog (`1,000` seeded rows + Admin edits/uploads).
- **`practice_sessions` + `practice_questions` + `user_category_stats`:** Solo practice execution & permanent aggregate stats.
- **`battle_rooms` + `battle_participants` + `battle_questions` + `battle_answers`:** Multiplayer battle execution.

### Why We Use the Snapshot Pattern Without a SQL Foreign Key (`practice_questions` / `battle_questions`)

Both `PracticeQuestion` and `BattleQuestion` copy `questionText`, `optionA`–`D`, `correctOption`, `explanation`, `category`, and `difficulty` straight into their own tables at match start, storing `source_question_id` cleanly as a `BIGINT NOT NULL` with **no `FOREIGN KEY` referencing `questions(id)`**.

- **Why not a Foreign Key `REFERENCES questions(id)`?** If Question #42 has a Foreign Key from 50 past matches, an admin editing typo fixes in `questions` would rewrite history, and calling `DELETE /api/admin/questions/42` would throw a SQL Foreign Key constraint error (`500`).
- **Why not soft-delete (`is_deleted = true`) on `questions`?** Soft-deletes clutter every admin query (`WHERE is_deleted = false`) and still cannot stop question wording edits from mutating past session reviews. Snapshots completely decouple active catalog maintenance from ongoing/finished games (explicitly tested in [PracticeIntegrationTest.java](../backend/src/test/java/com/quizroyale/quiz_royale/PracticeIntegrationTest.java#L120-L202))!

### Why `spring.jpa.open-in-view=false` (`application.properties Line 23`)

Spring Boot sets `open-in-view=true` by default, keeping a valuable HikariCP DB connection checked out across the entire HTTP JSON serialization & network transfer phase. Under slow mobile connections on free-tier PostgreSQL plans (`~10–20` max connections), holding DB sockets idle exhausts the pool quickly! Setting **`open-in-view=false`** releases the connection back to HikariCP immediately when `@Service` finishes, while forcing clean explicit loading via `@EntityGraph` (`PracticeSessionRepository.findById`) and `JOIN FETCH` (`BattleParticipantRepository.findActiveParticipationsByUsername`) — preventing slow N+1 query bugs cleanly!

---

## 7. Authentication & Security From Zero: BCrypt Passwords, Stateless JWT & CORS

Quiz Royale secures HTTP routes in [SecurityConfig.java](../backend/src/main/java/com/quizroyale/quiz_royale/config/SecurityConfig.java#L1-L162) and mints/verifies tokens in [JwtService.java](../backend/src/main/java/com/quizroyale/quiz_royale/services/user/JwtService.java#L1-L89).

### 7.1 Passwords: Why `BCryptPasswordEncoder` (and Not Plaintext or SHA-256)

- **Never plaintext:** Anyone reading SQL sees raw user passwords.
- **Why not fast hashes (`MD5`/`SHA-256`)?** GPUs compute billions of unsalted SHA-256 guesses per second (`rainbow tables` crack common passwords instantly).
- **Why `BCrypt` (`SecurityConfig Line 120`):** Intentionally slow adaptive hashing (default `strength = 10` key-stretching rounds) AND embeds a unique cryptographically random **salt** inside every `$2a$10$...` output string so identical passwords across two users produce completely unrelated hashes.

### 7.2 Stateless JWT (`SessionCreationPolicy.STATELESS`) vs. Server Session Cookies

| Feature | Stateful Server Sessions (`HttpSession` + Cookies) | Stateless JWT (`Authorization: Bearer <token>`) Used Here |
|---|---|---|
| Server RAM needed per logged-in user | Keeps session objects in backend heap (`or external Redis session store`) | **`0` bytes** of login session RAM on backend |
| Scaling / Rebuilding containers | Restarting backend logs everyone out unless external session store exists | Tokens stay valid across container restarts cleanly as long as `JWT_SECRET` matches |
| Cross-Origin Frontend (`Vercel` -> `Render`) + WebSockets | Subject to third-party cookie restrictions (`SameSite=None; Secure`) and CSRF vulnerabilities | Browser attaches explicit `Authorization: Bearer <jwt>` in both REST calls and STOMP `CONNECT` frames (`CSRF` disabled cleanly at Line 66!) |

### 7.3 Inside a Quiz Royale JWT ([JwtService.java Lines 39–79](../backend/src/main/java/com/quizroyale/quiz_royale/services/user/JwtService.java#L39-L79))

A JWT consists of 3 **Base64Url** segments separated by dots (`header.payload.signature`):
- **Header:** `{"alg":"HS384"}` (chosen automatically by `jjwt` for our 48-byte key).
- **Payload (Claims):** `{"sub":"alice","userId":2,"role":"PLAYER","iat":1796...,"exp":1796...}` (`+86,400,000 ms` = `24` hours). *Base64 is encoding, NOT encryption — React reads `exp` directly in `AuthContext.tsx`!*
- **Signature (`HMAC`):** Computed by combining `header.payload` + decoded `secretKey` (`jwt.secret`, minimum `32` bytes / `256` bits). If a client edits `"role":"PLAYER"` to `"ADMIN"`, `JwtService.getClaims(token)` detects signature mismatch (`JwtException`) and `JwtAuthenticationFilter` leaves the request unauthenticated (`401`).

*(Remember: Why is `JwtAuthenticationFilter` created with `new JwtAuthenticationFilter()` in [SecurityConfig.java Line 89](../backend/src/main/java/com/quizroyale/quiz_royale/config/SecurityConfig.java#L89) instead of `@Component`? Spring Boot auto-registers any `@Component` `Filter` bean straight onto Tomcat's global filter chain AND Spring Security's chain would register it again — executing JWT DB lookups twice per HTTP request!)*

---

## 8. WebSockets & STOMP From Byte Zero (First Principles to Live Code)

### 8.1 Why Plain HTTP Cannot Drive Live Multiplayer Rooms

1. **Standard HTTP REST (`fetch`):** Client opens connection -> sends request -> server replies -> connection finishes. **The server cannot initiate a push message to Chrome** when Bob clicks "Ready", answers a question, or loses Wi-Fi.
2. **Short Polling (`setInterval GET`):** Chrome asks every 500ms `"Anything new?"`. Most replies are empty `200 OK` responses wasting HTTP headers, CPU, and HikariCP database queries — plus delays of up to the poll interval!
3. **Long Polling:** Chrome sends a `GET` that blocks an HTTP thread until an event occurs, wasting worker threads and reconnecting repeatedly.
4. **Server-Sent Events (`SSE`):** Persistent **1-way** stream (`Server -> Client` only). Good for live notifications, but sending messages back (`Client -> Server`) still needs separate HTTP POST calls without unified frame heartbeats.
5. **Raw WebSocket (`ws://` / `wss://`):** Full-duplex **2-way persistent TCP socket**, **but** gives you only an unstructured pipe of text/binary bytes: no topic routing (`/topic/room/...`), no private user delivery (`/user/queue/...`), no built-in client headers on standard browser `new WebSocket()` handshake to carry JWT cleanly!

### 8.2 How WebSocket Upgrade + STOMP Protocol Solve Every Limitation

**STOMP (Simple Text Oriented Messaging Protocol)** runs clean text command frames directly inside the persistent WebSocket stream — giving WebSockets clean routes, headers, pub/sub topics, and heartbeats!

#### Step-by-Step Wire Walkthrough (Using Exact Quiz Royale Messages)

1. **Step 1 — Opening the Pipe via HTTP `101 Switching Protocols`:**
   `@stomp/stompjs` inside [useBattleSocket.ts Lines 89–138](../frontend/src/services/useBattleSocket.ts#L89-L138) opens a browser WebSocket to `/ws` (`SecurityConfig Line 83` allows `/ws/**` at HTTP level because browser `new WebSocket()` cannot attach HTTP `Authorization` headers, while `WebSocketConfig Line 51` checks the request `Origin` against `allowedOriginPatterns`):
   ```http
   GET /ws HTTP/1.1
   Host: localhost:8080
   Upgrade: websocket
   Connection: Upgrade
   Origin: http://localhost:5173
   Sec-WebSocket-Key: dGhlIHNhbXBsZSBub25jZQ==
   ```
   Tomcat validates `Origin` and replies:
   ```http
   HTTP/1.1 101 Switching Protocols
   Upgrade: websocket
   Connection: Upgrade
   Sec-WebSocket-Accept: s3pPLMBiTxaQ9kYGzzhZRbK+xOo=
   ```
   The TCP socket does **not** close — it switches permanently into bidirectional WebSocket framing, consuming **`0` busy worker threads** while idle via Tomcat's NIO `Poller`.

2. **Step 2 — Authenticating Inside STOMP `CONNECT` (`ChannelInterceptor`):**
   Immediately after `101`, Chrome sends a STOMP `CONNECT` frame carrying your JWT inside native STOMP headers (each frame terminates with a `\0` null byte):
   ```text
   CONNECT
   Authorization:Bearer eyJhbGciOiJIUzM4NCJ9...
   accept-version:1.2,1.1,1.0
   heart-beat:10000,10000

   \0
   ```
   Inside [WebSocketConfig.java Lines 73–115](../backend/src/main/java/com/quizroyale/quiz_royale/config/WebSocketConfig.java#L73-L115), **`JwtStompAuthInterceptor`** (implementing `ChannelInterceptor`) intercepts every inbound message in `preSend`:
   - Reads the mutable accessor via **`MessageHeaderAccessor.getAccessor(message, StompHeaderAccessor.class)`** (`Line 77` — critically NOT `StompHeaderAccessor.wrap(message)`! `.wrap(...)` clones a separate copy so `setUser(...)` would be silently lost on later frames, whereas `getAccessor(...)` mutates the real live session headers directly!).
   - On `CONNECT`: checks `"Bearer "`, calls `jwtService.extractUsernameIfValid(token)`, loads `User` from SQL, builds `UsernamePasswordAuthenticationToken(user, null, [ROLE_...])`, and binds **`accessor.setUser(authToken)`** (`Line 105`). Missing/invalid tokens throw `MessageDeliveryException`, terminating the socket cleanly!
   - On `SEND` or `SUBSCRIBE` (`Lines 106–111`): rejects `"Unauthenticated STOMP session"` immediately if `accessor.getUser() == null`.
   - Spring replies `CONNECTED` back to the client!

3. **Step 3 — Why `heart-beat:10000,10000` (`10s`) Matters:**
   While players read a question silently for `25s`, zero STOMP messages travel. Home Wi-Fi routers, mobile NAT gateways, and cloud proxies (Render/AWS/Nginx) aggressively kill silent TCP connections! `heartbeatIncoming: 10000` + `heartbeatOutgoing: 10000` sends tiny 1-byte newline keep-alives every `10s` both ways so sockets stay open AND dead tabs get detected promptly so `BattleService`'s `30s` disconnect grace timer starts accurately!

4. **Step 4 — Subscribing, Sending & Spring's `SimpleBroker` Routing:**
   ```mermaid
   sequenceDiagram
       participant C as Browser (@stomp/stompjs)
       participant IN as clientInboundChannel (JwtStompAuthInterceptor)
       participant CTRL as BattleWebSocketController (@MessageMapping)
       participant SVC as BattleService
       participant BRK as SimpleBroker (/topic and /queue)

       C->>IN: SUBSCRIBE /topic/room/K7M2P9 and /user/queue/battle
       IN->>BRK: accessor.getUser() != null -> Register subscriptions
       C->>IN: SEND /app/room/K7M2P9/ready {"ready":true}
       IN->>CTRL: Route prefix /app -> toggleReady(roomCode, req, principal)
       CTRL->>SVC: battleService.toggleReady(principal.getName(), ...)
       SVC->>BRK: convertAndSend("/topic/room/K7M2P9", READY_CHANGED event)
       BRK-->>C: MESSAGE /topic/room/K7M2P9 (delivered to all subscribed room tabs)
   ```
   - **Why `SimpleBroker` vs. RabbitMQ/ActiveMQ External STOMP Relay?** `enableSimpleBroker("/topic", "/queue")` (`WebSocketConfig Line 57`) stores topic subscribers cleanly in memory inside our single JVM with zero external broker servers to pay for or operate. Scaling horizontally across `2+` backend instances later would replace `enableSimpleBroker` with `enableStompBrokerRelay` connected to RabbitMQ or Redis Pub/Sub.
   - **Why Quiz Royale uses Hybrid REST + STOMP (not 100% STOMP):** `POST /api/battle/rooms`, `POST /join`, and `POST /next` use normal REST HTTP so the caller gets direct guaranteed synchronous responses (`201`, personalized `questions[]`, exact `400`/`409`/`403` status codes cleanly handled by `useSerializedStepQueue` and `try/catch`), while room-wide events (`PLAYER_JOINED`, `READY_CHANGED`, `MATCH_STARTED`, `PROGRESS_UPDATED`, `MATCH_COMPLETED`, `ROOM_CANCELLED`) fan out instantaneously via STOMP!

---

## 9. Complete Timeline From App Start to Live Multiplayer Battle End

1. **Backend Boot (`QuizRoyaleApplication` -> `DataInitializer`):**
   `DatabaseUrlConfig` + `PostgresUrlNormalizer` normalize cloud `postgresql://` / embedded-password URLs before HikariCP connects -> Hibernate creates/updates the 9 tables -> Spring wires all 8 repositories, 6 `@Service` beans (`BattleService` creates `256` room locks + `4` `"battle-scheduler"` daemon threads), `SecurityFilterChain`, and `WebSocketConfig` -> `DataInitializer` creates `ADMIN` and seeds `1,000` curated questions from [questions-seed.csv](../backend/src/main/resources/data/questions-seed.csv) (`112` DSA + `111` each in the other 8 subjects) when `app.seed.questions=true` and `questions` is empty.
2. **Browser Boot (`index.html` -> `main.tsx` -> `App.tsx`):**
   `<head>` script applies saved/preferred `data-theme` before paint -> `AuthProvider` discards expired local JWTs (`>24h`) synchronously (`isTokenExpired` + `clearSeenQuestionIds()`) and verifies active tokens via `GET /api/users/me`.
3. **Solo Practice (`/practice`):**
   Clicking Begin / Quick Drill runs `<MatchCountdownOverlay />` (`3 -> 2 -> 1`, `550ms`/step) in `Promise.all` alongside `POST /api/practice/start` (passing `excludeQuestionIds` from tab-scoped `sessionStorage`). `PracticeService` sweeps old completed sessions for that user, draws unseen questions first (`selectQuestionsWithExclusions`), snapshots rows into `practice_questions`, sets `sessionDeadline`, and returns spoiler-free `questions[]`. Players toggle options freely at `0ms`, jump instantaneously on `Next Question` while `useSerializedStepQueue` records `POST /next` sequentially in the background, and review full explanations once `COMPLETED` or timed out.
4. **Live Battle (`/` -> `/battle/:roomCode`):**

```mermaid
sequenceDiagram
    actor Host as Alice (Host)
    actor Guest as Bob (Guest)
    participant API as Backend (BattleController / BattleWebSocketController / BattleService)

    Host->>API: POST /api/battle/rooms (code K7M2P9, host ready=true)
    Guest->>API: POST /api/battle/rooms/K7M2P9/join
    Host->>API: /ws + STOMP CONNECT (JWT) + SUB /topic/room/K7M2P9 and /user/queue/battle
    Guest->>API: /ws + STOMP CONNECT (JWT) + SUB /topic/room/K7M2P9 and /user/queue/battle
    Guest->>API: STOMP SEND /app/room/K7M2P9/ready {"ready":true}
    API-->>Host: /topic/room/K7M2P9 READY_CHANGED
    API-->>Guest: /topic/room/K7M2P9 READY_CHANGED

    Host->>API: STOMP SEND /app/room/K7M2P9/start {"excludeQuestionIds":[...]}
    Note over Host,Guest: Both screens show 3 -> 2 -> 1 MatchCountdownOverlay while start and join run
    Note over API: synchronized lockFor -> TransactionTemplate: snapshot questions + set IN_PROGRESS + deadline -> scheduleMatchTimeout
    API-->>Host: /topic/room/K7M2P9 MATCH_STARTED -> joinRoom fetches spoiler-free questions[]
    API-->>Guest: /topic/room/K7M2P9 MATCH_STARTED -> joinRoom fetches spoiler-free questions[]

    Note over Host: Toggles options A-D locally at 0ms (no auto-lock)
    Host->>API: POST /api/battle/rooms/K7M2P9/next {"selectedOption":"B"} (queued async while UI jumps to Q2)
    API-->>Guest: /topic/room/K7M2P9 PROGRESS_UPDATED (Host 1/2 answered, live scores masked as 0)

    Guest->>API: POST /api/battle/rooms/K7M2P9/next {"selectedOption":"A"}
    Note over API: All connected players finished OR continuous matchDeadline expired -> finalizeMatch ranks and unlocks
    API-->>Host: /topic/room/K7M2P9 MATCH_COMPLETED (+100 pts/correct and unlocked review[])
    API-->>Guest: /topic/room/K7M2P9 MATCH_COMPLETED (+100 pts/correct and unlocked review[])
```

---

## 10. Complete Spring Boot & Java Annotation Cheat Sheet + Roadmap

| Category | Annotation | Plain Technical Behavior | Where Used |
|---|---|---|---|
| **Boot & Beans** | `@SpringBootApplication`, `@EnableScheduling` | Starts component scanning, auto-configuration, and periodic `@Scheduled` background sweeps | [QuizRoyaleApplication.java](../backend/src/main/java/com/quizroyale/quiz_royale/QuizRoyaleApplication.java) |
| | `@Configuration`, `@Bean` | Factory classes registering framework objects (`SecurityFilterChain`, `PasswordEncoder`, `CommandLineRunner`, `BeanPostProcessor`) | `config/` |
| | `@Value("${key:default}")` | Binds property or OS env vars (missing required properties without `:default` fail fast at startup) | `SecurityConfig`, `JwtService`, `WebSocketConfig`, `BattleService`, `DataInitializer` |
| | `@Scheduled`, `@EventListener`, `@PreDestroy` | Timed DB cleanup (`fixedDelayString`), STOMP connect/disconnect listeners, graceful scheduler shutdown | `PracticeService`, `BattleService` |
| **HTTP MVC** | `@RestController`, `@RequestMapping`, `@Get/@Post/@Put/@DeleteMapping` | Handles HTTP verbs and serializes return values straight to JSON via Jackson 3 (`tools.jackson...`) | 6 HTTP controllers |
| | `@PathVariable`, `@RequestParam`, `@RequestBody`, `@Valid`, `@AuthenticationPrincipal` | Binds URL pieces, query/file parts, validated JSON DTOs, and current authenticated `User` | 6 HTTP controllers |
| **Errors** | `@RestControllerAdvice`, `@ExceptionHandler` | Intercepts exceptions across all REST endpoints returning unified JSON errors | [GlobalExceptionHandler.java](../backend/src/main/java/com/quizroyale/quiz_royale/config/GlobalExceptionHandler.java) |
| **WebSocket** | `@EnableWebSocketMessageBroker`, `@Controller`, `@MessageMapping`, `@DestinationVariable`, `@Payload`, `@SendTo`, `@SendToUser`, `@MessageExceptionHandler` | Configures `/ws` + STOMP routes and maps `/app/...` frames and errors cleanly | `WebSocketConfig`, `BattleWebSocketController`, `WebSocketPingController` |
| **JPA / SQL** | `@Entity`, `@Table`, `@Id`, `@GeneratedValue`, `@Column`, `@Enumerated`, `@ManyToOne`, `@OneToMany`, `@OrderBy`, `@UniqueConstraint`, `@EntityGraph`, `@Query`, `@Modifying`, `@Transactional` | Maps objects to SQL tables, defines lazy relations, prevents N+1 queries, enforces DB uniqueness, and scopes atomic commits | `entities/`, `repositories/`, `services/` |

### Study Next (Docs `01` through `06`)
- **[01 — Backend Architecture, Line-by-Line Config, Security & CSV Import](01-ARCHITECTURE-AND-FLOW.md)**
- **[02 — Database Schema, All 9 Entities & All 8 Repositories](02-DATABASE-ERD.md)**
- **[03 — Complete REST API, STOMP Channels, 27 DTOs & All 7 Services](03-API-AND-WEBSOCKET-REFERENCE.md)**
- **[04 — Frontend TypeScript Course & Every UI Component/Page](04-FRONTEND-AND-REALTIME-GUIDE.md)**
- **[05 — Testing Suite (`91` Tests), Docker & Production Cloud Deployment](05-DEPLOYMENT-GUIDE.md)**
- **[06 — Real-Time Practice & Battle Concurrency Deep Dive](06-REALTIME-PRACTICE-AND-BATTLE-DEEP-DIVE.md)**
