# 00 — Complete Beginner's Guide to Java 25, Spring Boot, SQL & WebSockets (Through Quiz Royale)

> **Who is this guide for?** Anyone reading this codebase who wants to understand **every single part** as if they wrote it themselves. Every Java keyword, Spring Boot feature, database rule, and real-time WebSocket message is explained in **simple, everyday language** using real code and real data examples from **Quiz Royale** — no dense textbook terms and no silly analogies.

---

## Table of Contents
1. [How the Two Programs Talk to Each Other (Local Dev, Docker & Cloud)](#1-how-the-two-programs-talk-to-each-other-local-dev-docker--cloud)
2. [How Packages & Commands Work (`npm` vs `Gradle`) + What Every Backend Tool Does](#2-how-packages--commands-work-npm-vs-gradle--what-every-backend-tool-does)
3. [Java 25 Basics Made Easy (`record`, Boxed Types, `enum`, `Optional`, Locks)](#3-java-25-basics-made-easy-record-boxed-types-enum-optional-locks)
4. [How Spring Boot Starts & Connects Files Together (`@Service`, `@Transactional`, Annotations)](#4-how-spring-boot-starts--connects-files-together-service-transactional-annotations)
5. [How Data Is Saved in SQL & Sent Safely to the Browser (Entities, DTOs, Snapshot Pattern)](#5-how-data-is-saved-in-sql--sent-safely-to-the-browser-entities-dtos-snapshot-pattern)
6. [How Logins, Tokens (`JWT`), Permissions & Browser Security (`CORS`) Work](#6-how-logins-tokens-jwt-permissions--browser-security-cors-work)
7. [How Live Multiplayer (`WebSockets` + `STOMP`) Works Step by Step](#7-how-live-multiplayer-websockets--stomp-works-step-by-step)
8. [Full Story From Button Click to Database (Startup → Login → Practice → Battle)](#8-full-story-from-button-click-to-database-startup--login--practice--battle)
9. [Study Roadmap for Docs 01–06](#9-study-roadmap-for-docs-0106)

---

## 1. How the Two Programs Talk to Each Other (Local Dev, Docker & Cloud)

Quiz Royale is actually **two separate apps** running side by side:

| App | Folder & Tools Used | What It Is Responsible For | What It Cannot Do |
|---|---|---|---|
| **Frontend** | `frontend/` — React `19.1.0`, TypeScript `5.8.3`, Vite `6.3.5`, Tailwind CSS v4 (`4.3.5`), `@stomp/stompjs` `7.1.1` | Shows the web pages (`/auth`, `/`, `/practice`, `/battle/:roomCode`, `/socket-test`, `/admin`), stores your login token in the browser, sends requests/messages, and draws the countdown clock every `250ms` | **Display only:** cannot open the database directly, cannot decide points, and never receives the right answer (`correctOption`) until you submit or time runs out |
| **Backend** | `backend/` — Java `25`, Spring Boot `4.2.0`, built-in Tomcat web server (`8080`), H2 (dev) / PostgreSQL `16` (prod), `jjwt 0.12.6` | Checks passwords, creates & verifies login tokens (`JWT`), reads/saves database tables, tracks the official clock (`Instant.now()`), enforces the continuous battle deadline, awards points (`+100` per correct battle answer, revealed at match end), and prevents players from colliding in rooms | **Full control:** every rule, timer, and score is checked and saved here |

### How Browser Requests Reach Port `8080` in Different Setups

| Setup | Address You Open in Chrome | How Requests Reach Backend Port `8080` | Does Browser Cross-Domain Security (`CORS`) Apply? |
|---|---|---|---|
| **1. On Your Laptop (Dev)** | `http://localhost:5173` | [vite.config.ts](../frontend/vite.config.ts) automatically forwards `/api` to `http://localhost:8080` and `/ws` (`ws: true`) to `ws://localhost:8080` | Browser thinks everything comes from port `5173`, so Chrome stays happy with zero extra config |
| **2. Local Backend Docker Container** | `http://localhost:5173` (Vite) | Run [backend/Dockerfile](../backend/Dockerfile) locally with `--env-file backend/.env` on `8080` pointing to Cloud/local PostgreSQL; Vite (`npm run dev`) forwards `/api` and `/ws` to `8080` *(no Docker Compose is needed or used)* | Browser talks to Vite on `5173` (or `:5173` origin in `CORS_ALLOWED_ORIGINS`) |
| **3. Hosted Online (e.g. Vercel + Render)** | `https://<app>.vercel.app` | [api.ts](../frontend/src/services/api.ts) reads `VITE_API_BASE_URL`, and [useBattleSocket.ts](../frontend/src/services/useBattleSocket.ts) builds `wss://<backend>/ws` | **Yes — Different websites:** Before allowing `POST` or `GET`, Chrome sends an `OPTIONS` check asking the backend if that frontend URL is allowed. Backend `CORS_ALLOWED_ORIGINS` must list `https://<app>.vercel.app` |

---

## 2. How Packages & Commands Work (`npm` vs `Gradle`) + What Every Backend Tool Does

Java uses **Gradle** in the exact same way JavaScript projects use **npm**:

| Frontend (`npm` / `vite`) | Backend (`Gradle`) | What It Does in Plain Words |
|---|---|---|
| `npm` + [package.json](../frontend/package.json) | [gradlew.bat](../backend/gradlew.bat) + [build.gradle](../backend/build.gradle) | Lists all third-party libraries and runs dev, test, and build commands |
| `package-lock.json` | [gradle-wrapper.properties](../backend/gradle/wrapper/gradle-wrapper.properties) | Pins Gradle version `9.9.2`. Running `.\gradlew.bat` downloads Gradle automatically if you don't have it |
| `"name"` in `package.json` | [settings.gradle](../backend/settings.gradle) | Sets the project name: `rootProject.name = 'quiz-royale'` |
| `npm run dev` | `.\gradlew.bat bootRun` | Starts your local server (React on `5173` vs Java on `8080`) |
| `npm run build` (`tsc -b && vite build`) | `./gradlew bootJar -x test` | Packs code for production (`dist/` folder vs a single runnable `*-SNAPSHOT.jar` file) |
| `npm test` | `.\gradlew.bat clean test` | Runs all `87` automated backend tests across `16` test files |

### What Every Line in [backend/build.gradle](../backend/build.gradle) (`Lines 1–45`) Installs
- **Lines `1–5` (`plugins`):** Adds Spring Boot commands (`bootRun`, `bootJar`) and automatically keeps library versions matching so packages don't conflict.
- **Lines `10–14` (`java.toolchain`):** Tells Gradle to compile using **Java `25`**.
- **Lines `21–25` (Spring Boot Feature Packs / "Starters"):**
  - `spring-boot-starter-data-jpa` → Gives us SQL table saving & searching without writing manual connection code.
  - `spring-boot-starter-security` → Adds password scrambling (`BCrypt`), permission rules (`ADMIN` vs `PLAYER`), and request checks.
  - `spring-boot-starter-validation` → Checks incoming data rules (like `@NotBlank`, `@Email`, `@Min`, `@Max`) automatically.
  - `spring-boot-starter-webmvc` → Starts the web server (Tomcat), lets us create URL routes (`@RestController`), turns Java objects into JSON and back, and accepts file uploads (`.csv`).
  - `spring-boot-starter-websocket` → Turns on `/ws` live connections so the server can push room updates instantly to all players.
- **Extra Lines (`26–40`):**
  - `developmentOnly 'spring-boot-devtools'` (`Line 26`): auto-restarts the backend locally when you save a Java file; automatically excluded from production builds.
  - `runtimeOnly 'com.h2database:h2'` & `'org.postgresql:postgresql'` (`Lines 27, 35`): attaches both database engines (`H2` in memory locally, `PostgreSQL` in production) while our Java code uses generic JPA methods that work on both.
  - `io.jsonwebtoken:jjwt-*` (`0.12.6`, `Lines 38–40`): the library that creates and checks `JWT` login tokens inside `JwtService`.

### Plain Explanation of Every Backend Tool Name You Will See
- **Embedded Tomcat:** A built-in web server bundled right inside Spring Boot. Running `java -jar app.jar` immediately opens port `8080` for HTTP and WebSocket traffic — no separate Nginx/Apache install needed locally.
- **H2 vs. PostgreSQL:** Both store tables and run SQL queries. **H2** stores data in your computer's RAM (`jdbc:h2:mem:quiz_royale;DB_CLOSE_DELAY=-1`) so local dev starts in seconds with zero installs — `;DB_CLOSE_DELAY=-1` stops H2 from deleting tables if no request is active for a moment. **PostgreSQL** saves tables safely to disk so production data survives restarts.
- **HikariCP:** A manager that keeps a small group of open database connections ready. When a request needs to read or save data, it borrows an open connection for a few milliseconds instead of wasting time opening a brand-new database login every time.
- **Hibernate ORM & Spring Data JPA:** Writing raw SQL strings for every insert and edit gets repetitive fast. **JPA** gives us simple `@Entity` annotations on Java classes, and **Hibernate** automatically writes the matching `CREATE TABLE`, `SELECT`, `INSERT`, and `UPDATE` SQL queries behind the scenes.
- **Jackson (`tools.jackson.databind.ObjectMapper`):** Spring Boot `4.2.0` uses Jackson 3 (notice `tools.jackson...`, instead of older `com.fasterxml.jackson...`). Jackson automatically turns Java objects into JSON text (to send to React) and turns incoming JSON text back into Java objects.
- **BCrypt (`BCryptPasswordEncoder`):** Scrambles passwords one-way with random salt data before saving them to SQL. Even an admin looking at the `users` table cannot read anyone's password.

---

## 3. Java 25 Basics Made Easy (`record`, Boxed Types, `enum`, `Optional`, Locks)

If you haven't worked much with modern Java, six short Java features cover almost everything inside `backend/`.

### 3.1 Java `record` Types (Used for All 26 Request/Response Shapes)
In TypeScript you write an `interface` to describe what JSON looks like:
```ts
// frontend/src/types/api.ts
export interface UserResponse {
  id: number; username: string; email: string; role: 'PLAYER' | 'ADMIN'; createdAt: string;
}
```
In older Java, creating one data class like that took 60 lines of private variables, constructors, and `getX()` / `setX()` functions.

A **Java `record`** creates a clean, read-only data container in a few lines. Quiz Royale uses **`26` top-level `record` files** inside `dto/` to receive requests and send answers:

```java
// Actual file: backend/.../dto/user/UserResponse.java
public record UserResponse(
        Long id,
        String username,
        String email,
        String role,
        LocalDateTime createdAt
) {
    // Helper function that converts a User database row into safe JSON data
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

**What Java gives you automatically when you write `public record UserResponse(...)`:**
1. **Read-only fields:** Once created, none of the fields can be changed (`no set...() methods`).
2. **Constructor:** `new UserResponse(id, username, email, role, createdAt)`.
3. **Reader functions named after each field (no `get` prefix!):** Call `user.username()`, **not** `user.getUsername()`.
   *(By contrast, SQL `@Entity` classes like `User` and `BattleRoom` are normal classes with `getUsername()` / `setUsername(...)` because Hibernate updates fields when rows change.)*
4. **Automatic `equals()`, `toString()`, and JSON conversion** via Jackson (`@RestController` reads incoming JSON into `LoginRequest` and writes returned `UserResponse` back out as JSON automatically).

#### Filling Missing Default Values Inside a `record`
If the frontend leaves out an optional number like `questionCount`, a `record` can fill defaults in a short constructor block before locking the fields:

```java
// Actual code: backend/.../dto/battle/CreateRoomRequest.java
public record CreateRoomRequest(
        Category category,
        Difficulty difficulty,
        @Min(value = 1, message = "Question count must be at least 1")
        @Max(value = 50, message = "Question count cannot exceed 50")
        Integer questionCount,
        @Min(value = 5, message = "Battle time limit must be at least 5 seconds")
        @Max(value = 1800, message = "Battle time limit cannot exceed 30 minutes (1800 seconds)")
        Integer durationSeconds,
        @Min(value = 2, message = "Max players must be at least 2")
        @Max(value = 8, message = "Max players cannot exceed 8")
        Integer maxPlayers
) {
    public CreateRoomRequest { // Runs automatically right before saving the fields
        if (questionCount == null) questionCount = 10;
        if (durationSeconds == null) durationSeconds = 180;
        if (maxPlayers == null) maxPlayers = 8;
    }
}
```

#### Extra Constructors & Helper Types Inside Records
Records can also define secondary constructors or tiny helper types right inside `{ ... }`:
- [AuthResponse.java](../backend/src/main/java/com/quizroyale/quiz_royale/dto/user/AuthResponse.java): secondary constructor `AuthResponse(String token, UserResponse user)` fills `"Bearer"` automatically by calling `this(token, "Bearer", user);`.
- [CategoryStatsResponse.java](../backend/src/main/java/com/quizroyale/quiz_royale/dto/practice/CategoryStatsResponse.java): computes `accuracyPercentage` rounded to `0.1%`: `(answeredCount > 0) ? Math.round((correctCount * 1000.0) / answeredCount) / 10.0 : 0.0`.
- [CsvImportResponse.java](../backend/src/main/java/com/quizroyale/quiz_royale/dto/question/CsvImportResponse.java): defines a small nested `record RowIssue(int rowNumber, String detail) {}` to list bad CSV rows.
- [BattleRoomEvent.java](../backend/src/main/java/com/quizroyale/quiz_royale/dto/battle/BattleRoomEvent.java): defines a nested `enum EventType { PLAYER_JOINED, ..., ROOM_CANCELLED }`.

### 3.2 Simple Types (`int`, `long`, `boolean`) vs. Nullable Object Types (`Integer`, `Long`, `Boolean`)
In Java, lowercase simple types (`int`, `long`, `boolean`) **always hold a value and can never be `null`**. Capitalized types (`Integer`, `Long`, `Boolean`) **can be `null`**:

| When Quiz Royale Uses Each | Type | Why |
|---|---|---|
| Scores, counts, flags that always exist (`score`, `totalQuestions`, `answered`) | `int`, `long`, `boolean` | Faster, guaranteed not empty |
| Database ID before saving (`Long id`), optional settings (`durationSeconds` in `UNTIMED` Practice, or `CreateRoomRequest.durationSeconds`) | `Long`, `Integer` | Must allow `null` (so `CreateRoomRequest` and `StartPracticeRequest` know when a field was left out) |
| Fields hidden before completion (`PracticeQuestionView.correct`, `PracticeQuestionView.timedOut`, `PracticeQuestionView.correctOption`) | **`Boolean`** / **`String`** | Stay `null` while `IN_PROGRESS` and unlock only once the Practice session reaches `COMPLETED`! |

### 3.3 Java `enum` Types With Extra Information
An `enum` locks a value to a strict fixed list (so nobody can save `"PHYSICS"` or a typo into `category`). In Java, each enum choice can also carry helper text like a pretty display name:

```java
// From entities/question/Question.java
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
Spring automatically turns `"category": "OPERATING_SYSTEMS"` in JSON into `Category.OPERATING_SYSTEMS` (or rejects unknown names with `400 Bad Request`), and `category.getDisplayName()` gives the UI `"Operating Systems"`.

### 3.4 `Optional<T>`, Streams, Dates & Maps
- **`Optional<T>` (forces you to handle missing database rows safely):** Database finders like `roomRepository.findByRoomCode(code)` return `Optional<BattleRoom>` instead of risking an unexpected `NullPointerException` crash:
  ```java
  // Throw 404 Not Found if room doesn't exist (BattleService.java):
  return roomRepository.findByRoomCode(code)
          .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Battle room not found: " + code));

  // Or safely turn missing user into null (SecurityConfig.java):
  User user = userRepository.findByUsername(username).orElse(null);
  ```
- **Streams + Method References (`::`):** Work just like JS `.filter().map().sort()`:
  ```java
  // BattleService.java: rank players by highest score -> fastest total time -> earliest join
  return room.getParticipants().stream()
          .sorted(Comparator
                  .comparingInt(BattleParticipant::getScore).reversed()
                  .thenComparingLong(BattleParticipant::getTotalResponseTimeMs)
                  .thenComparing(BattleParticipant::getJoinedAt))
          .toList();
  ```
- **`Instant` vs `LocalDateTime`:**
  - `Instant` stores exact world UTC time (`...Z`), used for countdown clocks (`sessionDeadline` in Practice, `matchDeadline` in Battle) so every browser computes `new Date(deadline).getTime() - Date.now()` accurately across timezones.
  - `LocalDateTime` stores a local timestamp (`User.createdAt`, `Question.createdAt`).

### 3.5 Why Java Needs Room Locks, Thread Pools & Daemon Threads (`synchronized`, `ConcurrentHashMap`, `setDaemon(true)`, `volatile`)
A **thread** is a single running sequence of Java instructions. Here is how Quiz Royale's single backend JVM uses multiple thread pools concurrently:

- **Tomcat HTTP worker thread pool (reused, not created/destroyed per request):** Spring WebMVC (`spring-boot-starter-webmvc`) keeps a **reusable pool** of worker threads (`10` minimum spare to `200` max by default in embedded Tomcat). When an HTTP request arrives, Tomcat assigns an idle pooled thread to run filters, controller logic, and blocking SQL (`HikariCP`), sends the response, and immediately **returns that same thread to the pool** so the OS never pays to spawn and destroy threads on every API call. One slow DB query for User A only keeps User A's worker thread busy, leaving the remaining pooled threads free for User B. *(Note: Choosing blocking thread-per-request HTTP handling is Spring WebMVC + JPA/JDBC's design, not a Java language limit — Java also supports non-blocking Netty event loops via Spring WebFlux and lightweight Java 25 Virtual Threads.)*
- **Background countdown pool (`battle-scheduler`, `Executors.newScheduledThreadPool(4, ...)` at `BattleService` `Lines 78–82`):** HTTP request threads only run when reacting to an incoming HTTP call from a browser. During a multiplayer battle, if players sit idle on Question 1 when the continuous battle timer (`durationSeconds`, `30s–30m`) hits zero, or if Alice loses Wi-Fi and stays gone for `30` seconds, **the server must still act automatically with zero incoming requests**.
  - **Why `4` threads does NOT mean max `4` battle rooms:** Scheduled deadlines (`activeRoomTimers` and `disconnectTimers`) wait inside the scheduler's in-memory delay queue (`ScheduledFuture`) holding **`0` active CPU threads** while counting down. One of the `4` reusable `"battle-scheduler"` threads wakes up **only when a timer actually expires** (`completeMatchByTimeout` or `30s` grace cleanup) and returns right afterward to handle the next due task. Having `4` threads prevents simultaneous match timeouts from queuing behind a single thread without adding wasted RAM or context-switching overhead on `0.5–1` vCPU containers.
- **What a "daemon thread" (`thread.setDaemon(true)`) is and why `BattleService` uses it:** Java classifies every thread as either a **normal (user) thread** or a **daemon thread**. Java will **not** exit/stop completely while any normal user thread is still alive — whereas a **daemon thread** (`thread.setDaemon(true)`) is a background service thread that Java automatically stops when the main application shuts down. Marking the `4` `"battle-scheduler"` timer threads as daemon threads (together with `@PreDestroy shutdownScheduler()` at `Lines 113–116`) ensures that stopping the backend locally or restarting a Docker container never hangs waiting on idle countdown timers.

Suppose Alice and Bob submit answers (or both click `Next` on their final question) at the exact same millisecond. Two Java threads enter `BattleService` side-by-side! Without locking:
- Both threads could read the old participant state and neither would detect that all connected players finished.
- Or two answer/score updates could overwrite each other.

Quiz Royale prevents collisions using four safeguards:
1. **`synchronized (lockFor(code))`:** Creates `256` simple lock objects (`lockStripes[Math.floorMod(code.hashCode(), 256)]`). Only one thread at a time can enter a locked block for room `K7M2P9`, while threads handling room `A4B7C2` usually map to a different slot and run without waiting!
2. **`ConcurrentHashMap`:** A special thread-safe map (normal `HashMap` can corrupt data when two threads modify it simultaneously) storing active countdown timers (`activeRoomTimers`, `disconnectTimers`) and each user's open WebSocket tab IDs (`userActiveSessions`).
3. **`volatile`:** Each CPU core keeps its own small fast memory cache; without `volatile`, Thread A could update a variable in its local CPU cache before Thread B sees the update. Marking `cachedSigningKey` as `volatile` in `JwtService` forces every thread to read/write the latest value straight from shared RAM.
4. **Database `@UniqueConstraint`:** `battle_answers(battle_question_id, user_id)` enforces at the SQL database level itself that one user can never save two answers for the same question, even under simultaneous threads.

---

## 4. How Spring Boot Starts & Connects Files Together (`@Service`, `@Transactional`, Annotations)

### 4.1 What Happens When [QuizRoyaleApplication.java](../backend/src/main/java/com/quizroyale/quiz_royale/QuizRoyaleApplication.java) Starts

```java
@SpringBootApplication
public class QuizRoyaleApplication {
    public static void main(String[] args) {
        SpringApplication.run(QuizRoyaleApplication.class, args);
    }
}
```
`@SpringBootApplication` tells Spring to do three jobs when the app starts:
1. **Auto-setup tools** from `build.gradle`: sees `webmvc` → starts Tomcat on port `8080`; sees `data-jpa` → connects HikariCP + Hibernate to H2 or PostgreSQL; sees `security` → sets up login filters; sees `websocket` → turns on `/ws` live channels.
2. **Scan every folder** under `com.quizroyale.quiz_royale.*` for classes marked `@RestController`, `@Controller`, `@Service`, `@Repository`, or `@Configuration`.
3. **Create one shared copy of each class** (called a "Bean") at startup and pass it wherever needed.

### 4.2 Why Nobody Writes `new UserService()` Manually
Without Spring, every controller would have to manually build `new UserService(new UserRepository(...), new BCryptPasswordEncoder(), new JwtService())`. Instead, Spring wires constructors automatically:

```java
// 1. Repository interface -> Spring generates the real SQL queries at startup
public interface UserRepository extends JpaRepository<User, Long> { ... }

// 2. Service declares what it needs in its constructor -> Spring passes them in automatically
@Service
public class UserService {
    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;

    public UserService(UserRepository userRepository, PasswordEncoder passwordEncoder, JwtService jwtService) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
        this.jwtService = jwtService;
    }
}

// 3. Controller asks for UserService -> Spring passes shared services
@RestController
@RequestMapping("/api/auth")
public class AuthController {
    private final UserService userService;
    private final PracticeService practiceService;
    private final BattleService battleService;
    public AuthController(UserService userService, PracticeService practiceService, BattleService battleService) {
        this.userService = userService;
        this.practiceService = practiceService;
        this.battleService = battleService;
    }
}
```

**Why pass dependencies in the constructor (`private final`)?**
1. Dependencies are locked (`final`) — nothing can change or clear them later.
2. Unit tests (`UserServiceTest`, `PracticeServiceTest`, `QuestionServiceTest`, `BattleServiceTest`) can simply call `new UserService(fakeRepo, ...)` and test logic in milliseconds without starting Tomcat or a real database!

### 4.3 How Saving Everything Together Works (`@Transactional` & `TransactionTemplate`)
Adding **`@Transactional`** on a service method tells Spring:
*"Start one database transaction before this method runs. If everything succeeds, save all SQL edits together at the end. If any error is thrown, undo everything cleanly so half-saved data never happens."*

How Spring runs `@Transactional`: Spring wraps your `@Service` inside an outer helper layer that opens the DB transaction before entering your method and commits right after your method finishes:

```text
PracticeController ──> [Spring Wrapper: open DB transaction] ──> PracticeService.nextQuestion() ──> [Wrapper: commit SQL]
```

**Two important rules this explains in Quiz Royale:**
1. **Calling `this.someMethod()` skips the wrapper:** Only calls coming *from outside* (like Controller → Service) cross the Spring wrapper, which is why public methods (`startSession`, `submitAnswer`, `nextQuestion`) carry `@Transactional`.
2. **Why `BattleService` uses `TransactionTemplate` instead of `@Transactional`:**
   Look at `BattleService.submitAnswer()`. It locks the room with `synchronized (lock)`. If that method used `@Transactional`, Spring would commit SQL **after** the whole method returned — meaning `synchronized (lock)` would unlock **before** PostgreSQL/H2 saved the new score! Another thread entering the lock could read old points!
   Instead, `BattleService` calls `transactionTemplate.execute(...)` **inside** the `synchronized` block so the SQL commit finishes *while the lock is still held*, and only then sends STOMP WebSocket broadcasts (`publishEvents`).

### 4.4 Why `JwtAuthenticationFilter` Is Created With `new` Instead of `@Component`
Inside [SecurityConfig.java Line 89 & 123](../backend/src/main/java/com/quizroyale/quiz_royale/config/SecurityConfig.java#L89-L127), `JwtAuthenticationFilter` is created directly with `.addFilterBefore(new JwtAuthenticationFilter(), ...)`. If you added `@Component` on a filter extending `OncePerRequestFilter`, Spring Boot would register it globally on Tomcat **and** inside `SecurityFilterChain`, causing every request's JWT check to run twice!

### 4.5 Backend Folder Layout (`backend/src/main/java/com/quizroyale/quiz_royale/`)

```text
com.quizroyale.quiz_royale/
├── QuizRoyaleApplication.java      # App starting point (main method)
├── config/                         # 6 startup & cross-cutting setup files
│   ├── DatabaseUrlConfig.java      # Normalizes DataSourceProperties before HikariCP builds the DB pool
│   ├── PostgresUrlNormalizer.java  # Converts postgres:// or jdbc:postgresql://user:pass@ into clean JDBC URLs
│   ├── SecurityConfig.java         # Who can access which URL, CORS, BCrypt, JWT check
│   ├── WebSocketConfig.java        # /ws connection door, broadcast/private queues, JWT check
│   ├── DataInitializer.java        # Startup seed: default admin + 1,000 starter CSV questions
│   └── GlobalExceptionHandler.java # Turns Java errors into clean JSON error responses
├── controllers/                    # 8 HTTP REST & live STOMP entry doors
│   ├── user/        AuthController, UserController
│   ├── question/    QuestionController, AdminQuestionController
│   ├── practice/    PracticeController
│   ├── battle/      BattleController, BattleWebSocketController
│   └── websocket/   WebSocketPingController
├── dto/                            # 27 read-only Java record request/response shapes
├── entities/                       # 9 SQL table classes (@Entity)
├── repositories/                   # 8 Spring Data JPA SQL query interfaces
└── services/                       # 7 files: 6 Spring @Service classes + PasswordPolicy helper
    ├── user/        UserService, JwtService, PasswordPolicy
    ├── question/    QuestionService, QuestionImportService
    ├── practice/    PracticeService
    └── battle/      BattleService
```

### 4.6 Complete Annotation Cheat Sheet (What Every `@...` Tag Does)

| Group | Annotation | Plain Meaning | Where Used |
|---|---|---|---|
| **Startup & Setup** | `@Configuration` + `@Bean` | Setup classes that create ready-to-use objects (`SecurityFilterChain`, `PasswordEncoder`, startup seed) | `SecurityConfig`, `DataInitializer` |
| | `@Value("${key:default}")` | Reads a setting from `application*.properties` or OS env vars (without `:default` in `prod`, startup refuses to boot if missing!) | `JwtService`, `SecurityConfig`, `BattleService`, `DataInitializer` |
| | `@EventListener` | Runs a method automatically whenever someone's WebSocket connects or drops (`SessionConnectedEvent`, `SessionDisconnectEvent`) | `BattleService` presence tracking |
| | `@PreDestroy` | Stops background timer threads cleanly when Tomcat shuts down (`scheduler.shutdownNow()`) | `BattleService` |
| **HTTP Routes** | `@RestController` | Receives HTTP calls and turns return values into JSON automatically | `AuthController`, `UserController`, `PracticeController`, `BattleController`, `QuestionController`, `AdminQuestionController` |
| | `@RequestMapping` + `@GetMapping` / `@PostMapping` / `@PutMapping` / `@DeleteMapping` | Maps URL paths & HTTP methods; returning `ResponseEntity<T>` lets us pick exact status codes (`201`, `204`, `200`) | All 6 REST controllers |
| | `@PathVariable`, `@RequestParam` | Reads `{roomCode}`/`{id}` from URL paths, `?category=` query params, or `"file"` file uploads | `BattleController`, `AdminQuestionController`, `PracticeController` |
| | `@RequestBody` + `@Valid` | Reads JSON into a `record` and verifies rules like `@NotBlank`, `@Email`, `@Size`, `@Min`, `@Max`, `@NotNull` automatically | `AuthController`, `PracticeController`, `BattleController`, `AdminQuestionController` |
| | `@AuthenticationPrincipal` | Hands your controller the currently logged-in `User` found by `JwtAuthenticationFilter` | `UserController`, `PracticeController`, `BattleController` |
| **Error Handling** | `@RestControllerAdvice` + `@ExceptionHandler` | One global error catcher across all REST controllers — formats failures into `{ timestamp, status, error, message, errors? }` JSON | `GlobalExceptionHandler` |
| **WebSockets** | `@Controller` + `@MessageMapping` + `@DestinationVariable` | Receives live STOMP messages sent to `/app/...` | `BattleWebSocketController`, `WebSocketPingController` |
| | `@SendTo`, `@SendToUser`, `@MessageExceptionHandler` | Sends live messages to `/topic/...` (everyone) or `/user/queue/...` (one player only, including errors to `/user/queue/errors`) | `WebSocketPingController`, `BattleWebSocketController` |
| **Database (JPA)** | `@Entity`, `@Table`, `@Id`, `@GeneratedValue` | Links a Java class to a SQL table with auto-increment `BIGINT` ID | All 9 classes in `entities/` |
| | `@Enumerated(EnumType.STRING)` | Saves `"JAVA"`, `"WAITING"` words in SQL instead of numbers (`0`, `1`) so reordering enums later never mixes up old data | `User`, `Question`, `PracticeSession`, `BattleRoom`, etc. |
| | `@ManyToOne(fetch = LAZY)`, `@OneToMany`, `@OrderBy` | Links child rows to a parent via SQL Foreign Keys; saving/deleting the parent updates child rows automatically (`cascade = ALL`), and removing a child from the Java list deletes its SQL row too (`orphanRemoval = true`) | `BattleRoom`, `PracticeSession`, `UserCategoryStats`, `BattleAnswer` |
| | `@UniqueConstraint` | Blocks duplicate column combinations right inside SQL (`battle_answers(battle_question_id, user_id)`) | `UserCategoryStats`, `BattleParticipant`, `BattleAnswer` |
| | `@Query`, `@Param`, `@Transactional` | Custom JPQL SQL queries and transaction wrappers (`readOnly = true` skips unnecessary edit tracking on read queries) | `QuestionRepository`, `BattleRoomRepository`, `BattleParticipantRepository`, services |

### 4.7 Spring Boot 4.2, Jackson 3 & Java 25 Upgrades (Extra Info)

If you have read older Spring Boot `2.x` or `3.x` tutorials online, you will notice four important modern differences in Quiz Royale:

1. **Jackson 3 uses `tools.jackson...` instead of `com.fasterxml.jackson...`:** [SecurityConfig.java Line 29](../backend/src/main/java/com/quizroyale/quiz_royale/config/SecurityConfig.java#L29) imports `tools.jackson.databind.ObjectMapper`. Spring Boot `4.2` ships Jackson 3 with updated package names, so importing old `com.fasterxml.jackson` packages fails compilation.
2. **Modular autoconfiguration packages (`DataSourceProperties`):** In Spring Boot `4.2`, database properties live in `org.springframework.boot.jdbc.autoconfigure.DataSourceProperties` ([DatabaseUrlConfig.java Line 6](../backend/src/main/java/com/quizroyale/quiz_royale/config/DatabaseUrlConfig.java#L6)), rather than the older combined `spring-boot-autoconfigure` package.
3. **`org.postgresql:postgresql` is `runtimeOnly` in Gradle:** [backend/build.gradle Line 27](../backend/build.gradle#L27) loads the PostgreSQL driver only at runtime so Java business logic stays database-agnostic. That is why [PostgresUrlNormalizerTest.java Line 15](../backend/src/test/java/com/quizroyale/quiz_royale/config/PostgresUrlNormalizerTest.java#L15) loads `Class.forName("org.postgresql.Driver")` dynamically when testing URL acceptance.
4. **`PasswordPolicy` is a pure utility class (`7` files in `services/`, `6` `@Service` beans):** [PasswordPolicy.java](../backend/src/main/java/com/quizroyale/quiz_royale/services/user/PasswordPolicy.java) uses a `private` constructor and `static` helper methods so DTO validation (`@Pattern` in `RegisterRequest`), `UserService`, and startup `DataInitializer` all share one single password rule source without creating an extra Spring bean.

---

## 5. How Data Is Saved in SQL & Sent Safely to the Browser (Entities, DTOs, Snapshot Pattern)

### 5.1 Three Concrete Reasons Controllers Return `DTO` Records Instead of Raw Database Entities
1. **Hiding Sensitive or Cheat Data:**
   - [User.java](../backend/src/main/java/com/quizroyale/quiz_royale/entities/user/User.java) holds the BCrypt `password` hash; [UserResponse.java](../backend/src/main/java/com/quizroyale/quiz_royale/dto/user/UserResponse.java) leaves `password` completely out.
   - [PracticeQuestion.java](../backend/src/main/java/com/quizroyale/quiz_royale/entities/practice/PracticeQuestion.java) holds `correctOption` & `explanation`; [PracticeQuestionView.java](../backend/src/main/java/com/quizroyale/quiz_royale/dto/practice/PracticeQuestionView.java) sends `null` for `correctOption`, `explanation`, `correct`, and `timedOut` until the entire session reaches `COMPLETED`. And [BattleQuestionView.java](../backend/src/main/java/com/quizroyale/quiz_royale/dto/battle/BattleQuestionView.java) does not even contain a `correctOption` field!
2. **Preventing Closed-Connection Crashes (`open-in-view=false`):**
   [application.properties Line 23](../backend/src/main/resources/application.properties#L23) sets `spring.jpa.open-in-view=false`. That closes the SQL connection immediately when `@Service` returns so slow internet downloads never hold open DB connections. If a controller returned a raw `BattleRoom` entity whose lazy child list hadn't been loaded yet, Jackson turning it into JSON would crash. Returning clean `record` DTOs from `@Service` ensures all needed fields are ready before the DB connection closes.
3. **Keeping Frontend Types Stable:** Changing an internal database column name later doesn't break frontend TypeScript interfaces ([types/api.ts](../frontend/src/types/api.ts)).

### 5.2 How Spring Data JPA Generates SQL Automatically
Inside `repositories/`, we only write **Java interfaces** extending `JpaRepository<Entity, Long>` — Spring builds all the SQL code automatically:

```java
// Actual code: repositories/question/QuestionRepository.java
public interface QuestionRepository extends JpaRepository<Question, Long> {
    // 1. Method-name queries: Spring reads the method name and writes the WHERE clause!
    boolean existsByQuestionTextIgnoreCase(String questionText);
    List<Question> findByCategoryAndDifficultyOrderByIdDesc(Category category, Difficulty difficulty);

    // 2. Explicit JPQL (@Query uses Java class/field names, works on BOTH H2 and PostgreSQL!):
    @Query("SELECT q.category, q.difficulty, COUNT(q) FROM Question q GROUP BY q.category, q.difficulty")
    List<Object[]> countGroupedByCategoryAndDifficulty();
}
```

**Important Hibernate behaviors used across Quiz Royale:**
- **Auto-Saving Changes Inside a Transaction ("Dirty Checking"):** Inside a `@Transactional` method, if you load a row and call a setter (like `participant.setScore(...)` or `existing.setQuestionText(...)`), Hibernate compares old and new values on commit and runs SQL `UPDATE` automatically.
- **`JOIN FETCH` for Background Listeners:** `BattleParticipantRepository.findActiveParticipationsByUsername` uses `JOIN FETCH bp.room r` so WebSocket connect/disconnect listeners (running outside a transaction) load the room immediately and can read `bp.getRoom().getRoomCode()` without crashing (`LazyInitializationException` happens if Hibernate tries to load missing SQL rows after the DB connection has closed).
- **`orphanRemoval = true`:** Removing a player from `room.getParticipants()` automatically executes `DELETE FROM battle_participants WHERE id = ?` on commit.
- **`User implements Principal` ([User.java#L11,L45-L46](../backend/src/main/java/com/quizroyale/quiz_royale/entities/user/User.java#L11)):** By implementing Java's `Principal` interface (`getName()` returns `username`), our `User` database entity acts **directly** as both HTTP `@AuthenticationPrincipal User` and STOMP WebSocket `Principal`.
- **Two-Way Link Helpers (`addParticipant`, `removeParticipant`, `addQuestion`):** Inside [BattleRoom.java](../backend/src/main/java/com/quizroyale/quiz_royale/entities/battle/BattleRoom.java#L98-L111) and [PracticeSession.java](../backend/src/main/java/com/quizroyale/quiz_royale/entities/practice/PracticeSession.java#L95), the SQL Foreign Key lives on the child row (`participant.setRoom(this)`). Calling `room.addParticipant(p)` updates **both** the Java list and the child's pointer together so inserts and `orphanRemoval` deletes always stay in sync.

### 5.3 The Snapshot Pattern (`source_question_id` Without a Database Foreign Key)
When a solo practice session or live battle starts, Quiz Royale **copies** `questionText`, `optionA`–`D`, `correctOption`, `explanation`, `category`, and `difficulty` into dedicated snapshot rows in `practice_questions` or `battle_questions`. `source_question_id` (`BIGINT NOT NULL`) has **no SQL Foreign Key** pointing to `questions.id`.

**Why?** Admins can edit questions (`PUT /api/admin/questions/{id}`) or hard-delete them (`DELETE /api/admin/questions/{id}`) anytime without SQL Foreign Key errors and without altering old practice reviews or battle scoreboards (verified directly in `PracticeIntegrationTest`).

---

## 6. How Logins, Tokens (`JWT`), Permissions & Browser Security (`CORS`) Work

### 6.1 Every Incoming HTTP Request Goes Through These Steps ([SecurityConfig.java#L63-L161](../backend/src/main/java/com/quizroyale/quiz_royale/config/SecurityConfig.java#L63-L161))
If you know Express middleware (`app.use(cors())` → `verifyJwt` → `requireRole` → routes → error handler), Spring Security runs in the exact same order:

```mermaid
flowchart LR
    REQ["HTTP Request<br/>Authorization: Bearer eyJ..."] --> CORS["1. CorsConfigurationSource<br/>SecurityConfig L105-116"]
    CORS --> JWT["2. JwtAuthenticationFilter<br/>SecurityConfig L123-161"]
    JWT --> AUTH["3. authorizeHttpRequests<br/>SecurityConfig L78-88"]
    AUTH -- "401 / 403" --> ERR1["writeJsonError() L94-103"]
    AUTH -- Allowed --> DS["4. Controller Method"]
    DS --> VAL["5. @Valid Validation"]
    VAL -- Fails rules --> GEH["GlobalExceptionHandler -> 400 JSON"]
    VAL -- Valid --> SVC["6. @Service -> @Repository -> SQL"]
```

What happens step by step when React calls `POST /api/practice/start`:
1. **Browser Cross-Domain Permission (`CORS`, `Lines 103–114`):** Checks the request `Origin` against `allowedOrigins` (`setAllowedOriginPatterns`), allows `GET, POST, PUT, PATCH, DELETE, OPTIONS` and headers `Authorization, Content-Type`, and sets `allowCredentials = true`. Browser `OPTIONS` permission checks are answered right here before checking any JWT.
2. **No Login Sessions on Server (`Lines 66–71`):** Disables cookies, CSRF cookie checks, and HTML form logins (`SessionCreationPolicy.STATELESS`) so zero login sessions sit in server RAM — every API call brings its own JWT.
3. **`JwtAuthenticationFilter` (`Lines 121–159`):** Reads `Authorization: Bearer <token>`, verifies the signature & 24h expiry via `jwtService.extractUsernameIfValid(token)`, fetches `User` from the DB (`Line 141`), wraps `user` + `SimpleGrantedAuthority("ROLE_" + user.getRole().name())` into `UsernamePasswordAuthenticationToken`, and saves it onto the current request (`SecurityContextHolder`, `Line 153`) so `@AuthenticationPrincipal User` works inside controllers.
4. **URL Permission Rules (`Lines 78–86`, checked top-to-bottom!):**
   - `"/api/auth/**"` & `"/ws/**"` → `.permitAll()` (anyone can open them)
   - `"/api/admin/**"` → `.hasRole("ADMIN")` (admins only)
   - `"/api/users/me"` → `.authenticated()` *(must sit **above** `/api/users/**` so regular `PLAYER` accounts can load their own profile!)*
   - `"/api/users/**"` → `.hasRole("ADMIN")`
   - Everything else → `.authenticated()` (any signed-in user)
5. **Clean JSON Errors (`Lines 72–77, 92–101` & `GlobalExceptionHandler`):** Uses Jackson `ObjectMapper` so rejected logins (`401`), forbidden pages (`403`), and bad form inputs (`400`) return clean JSON instead of HTML error pages.

### 6.2 How `JwtService` Creates & Verifies Login Tokens ([JwtService.java](../backend/src/main/java/com/quizroyale/quiz_royale/services/user/JwtService.java))
- **Password Scrambling + Random `salt`:** Passwords are scrambled using `BCryptPasswordEncoder` (`SecurityConfig Line 118`) so plain passwords are never stored. BCrypt automatically mixes a fresh random text string called a **salt** into each password before scrambling it (`$2a$10$...`), so even if two users pick the exact same password, their stored database strings look completely different.
- **How `ADMIN` vs `PLAYER` Roles Work:** Public sign-up (`UserService.register`) accepts only `username`, `email`, and `password` (requiring a strong password via `PasswordPolicy`) and **always saves `User.Role.PLAYER`**. There is intentionally no public sign-up option to request `ADMIN`. Instead, `DataInitializer` automatically creates the configured `User.Role.ADMIN` account(s) at startup from `ADMIN_USERNAME` / `ADMIN_EMAIL` / `ADMIN_PASSWORD` (rejecting weak admin passwords in `prod`; explained in full in [01-ARCHITECTURE-AND-FLOW § 9.1](01-ARCHITECTURE-AND-FLOW.md#91-startup-database-seeding-datainitializerjava-lines-159)).
- **`generateToken(User)` (`Lines 39–51`):** Creates a 3-part signed string (`header.payload.signature`) storing `sub` (`username`), `userId`, `role` (`PLAYER` or `ADMIN`), issued time (`iat`), and expiration time (`exp`, `now + 86400000 ms` = `24 hours`).
- **What `Base64` Means & Cached Signing Key (`Lines 25–37`):** Environment variables and `.properties` files only safely store normal printable characters, whereas a cryptographic key is raw binary bytes. **Base64** is simply a reversible encoding format that writes binary bytes as standard text (`A–Z`, `a–z`, `0–9`, `+`, `/`, `=`). Decoding `jwt.secret` from Base64 on every HTTP request wastes CPU, so `getSigningKey()` decodes it once, caches the `SecretKey` in a `volatile` field (`cachedSigningKey`), and only recalculates it if `secretKey` changes.
- **What `HMAC` Validation Means (`Lines 61–79`):** **HMAC** (Hash-based Message Authentication Code) combines the token's `header.payload` text with the server's secret `SecretKey` in a one-way cryptographic formula to produce the 3rd part (`signature`). Anyone (including the browser) can Base64-decode the middle `payload` to see `"role": "PLAYER"`, **but** if someone tries editing it to `"ADMIN"`, `extractUsernameIfValid(token)` recomputes the HMAC using the server's `SecretKey`, sees that the signature doesn't match, and rejects the request (`401`).

### 6.3 Every HTTP Status Code Used by Quiz Royale

| Code | When the Backend Returns It |
|---|---|
| `200 OK` | `login`, `/api/users/me`, `/api/questions/categories`, practice answer/next/get/stats, battle join/ready/start/cancel/get/list, CSV import |
| `201 Created` | `register`, admin create question, start practice, create battle room |
| `204 No Content` | Logout (`POST /api/auth/logout`), admin delete question, leave battle room |
| `400 Bad Request` | `@Valid` field errors (`errors` map), bad JSON/enum, insufficient bank questions, `<2` players or unready players on start |
| `401 Unauthorized` | Missing/expired/tampered JWT or wrong password on login |
| `403 Forbidden` | `PLAYER` calls `/api/admin/**` or `/api/users`, reading someone else's practice session, peeking into an active/finished battle you are not in |
| `404 Not Found` | Unknown `id`, `sessionId`, or `roomCode` |
| `409 Conflict` | Duplicate email/username/question, re-answering already answered practice question, joining a full or already-started room |
| `413 Payload Too Large` | Uploaded CSV file exceeds `5 MB` limit |

---

## 7. How Live Multiplayer (`WebSockets` + `STOMP`) Works Step by Step

### 7.1 Why STOMP Over WebSocket Beats Regular REST & Polling

| Option | How It Works | Why It Does or Doesn't Work for Live Battles |
|---|---|---|
| Regular REST (`fetch`) | Browser asks → Server answers → Connection closes | Server cannot push `"Bob joined"`, live opponent progress, or `"Battle ended"` unless React keeps asking manually |
| HTTP Polling (`setInterval`) | Browser sends repeated `GET` checks every N ms | Wastes network traffic and adds unnecessary delay between when an opponent finishes or drops and when everyone sees it |
| Raw WebSocket (`/ws`) | Keeps 1 live two-way channel open (`HTTP 101 Switching Protocols`) | Only sends plain unformatted text — **has no named routes (`/app/...`), no room broadcast channels (`/topic/...`), no private user queues (`/user/queue/...`), and browser WebSockets cannot send HTTP `Authorization` headers when opening** |
| **STOMP over WebSocket** | Standard lightweight text/JSON format over WebSocket (`CONNECT`, `SUBSCRIBE`, `SEND`, `MESSAGE`, `ERROR`) | Adds STOMP headers (carrying JWT on `CONNECT`!), channel routes, public room topics, private per-player replies, and automatic `10s` keep-alive heartbeats |

### 7.2 Exact Messages Sent Over the Wire (`@stomp/stompjs` ↔ Spring Boot)

**Step 1 — Open WebSocket pipe:** Browser requests `GET /ws` asking to `Upgrade: websocket`; Tomcat replies **`101 Switching Protocols`**.

**Step 2 — Client logs in over STOMP (`CONNECT` carrying JWT):**
```text
CONNECT
Authorization:Bearer eyJhbGciOiJIUzM4NCJ9...
accept-version:1.2,1.1,1.0
heart-beat:10000,10000

\0
```
*(Every STOMP frame ends with a `\0` null byte.)*

> **Why `SecurityConfig` permits `/ws/**` ([Line 81](../backend/src/main/java/com/quizroyale/quiz_royale/config/SecurityConfig.java#L81)):** Browser `new WebSocket(url)` cannot set HTTP `Authorization` headers during Step 1, and putting JWTs inside `?token=...` query strings exposes tokens in proxy logs. So HTTP lets Step 1 open (origin-checked via `setAllowedOriginPatterns` in [WebSocketConfig Line 50](../backend/src/main/java/com/quizroyale/quiz_royale/config/WebSocketConfig.java#L50)), and **`JwtStompAuthInterceptor`** enforces the JWT immediately on Step 2 (`STOMP CONNECT`). Missing or invalid tokens throw `MessageDeliveryException` and close the socket right away.

**Step 3 — Client listens to channels (`SUBSCRIBE`):**
```text
SUBSCRIBE
id:sub-0
destination:/topic/room/K7M2P9

\0
```
```text
SUBSCRIBE
id:sub-1
destination:/user/queue/battle

\0
```
*(Plus `/user/queue/errors` so rejected actions pop up as warning toasts in React.)*

**Step 4 — Client sends answer (`SEND`):**
```text
SEND
destination:/app/room/K7M2P9/answer
content-type:application/json

{"questionNumber":1,"selectedOption":"B"}\0
```

**Step 5 — Server pushes back two different `MESSAGE` frames (without spoiling the right answer or live score):**
- **Privately ONLY to the player who answered (`/user/queue/battle` → `BattleSubmissionAck`):**
  `{"accepted":true,"questionNumber":1,"selectedOption":"B","reason":null,"timestamp":"..."}`
- **Publicly to everyone in the room (`/topic/room/K7M2P9` → `BattleRoomEvent`):**
  `{"type":"PROGRESS_UPDATED","roomCode":"K7M2P9","message":"alice answered question 1 of 5","leaderboard":[...],...}` *(note: `score` and `correctAnswers` stay masked as `0` until `MATCH_COMPLETED`!)*

### 7.3 How Spring Routes STOMP Internally ([WebSocketConfig.java](../backend/src/main/java/com/quizroyale/quiz_royale/config/WebSocketConfig.java#L55-L115))

```text
Client SEND /app/room/K7M2P9/answer
  └─> clientInboundChannel -> JwtStompAuthInterceptor (checks accessor.getUser() != null!)
        └─> Prefix "/app" invokes BattleWebSocketController.submitAnswer()
              └─> BattleService saves answer & calls:
                    ├─> convertAndSendToUser("alice", "/queue/battle", ack) -> ONLY Alice's /user/queue/battle
                    └─> convertAndSend("/topic/room/K7M2P9", event)         -> ALL room subscribers via SimpleBroker
```

- **Why `HTTP 101 Switching Protocols`, `SimpleBroker`, `ChannelInterceptor`, and `Principal` Exist Together:**
  1. **`HTTP 101 Switching Protocols` (`Upgrade: websocket`) & Non-Blocking NIO Idle Sockets:** Regular HTTP is strictly request-then-close, so the server cannot push a surprise question to your screen later. Connecting to `/ws` starts with a normal HTTP request carrying `Upgrade: websocket`; Spring replies `101 Switching Protocols` and keeps that TCP socket open indefinitely. **Important:** Open idle WebSockets hold **`0` worker threads** while waiting — Tomcat's NIO `Poller` uses OS socket event notification (`Selector`) to watch open connections passively, and Spring's pooled inbound/outbound STOMP channel threads wake up **only for the milliseconds** needed to send or receive a frame before returning cleanly to their pools.
  2. **`ChannelInterceptor` (`JwtStompAuthInterceptor`):** An **interceptor** is code Spring runs automatically before forwarding an incoming message. Here, `JwtStompAuthInterceptor` inspects the initial STOMP `CONNECT` frame, validates its `Authorization: Bearer <token>` JWT, and rejects unauthenticated sockets before they ever subscribe to a room.
  3. **`Principal` (`accessor.setUser(authToken)`):** **`Principal`** is standard Java's interface representing the currently authenticated user. Because our `User` class implements `Principal` (`getName()` returns `username`), Spring can automatically inject `Principal` into any `@MessageMapping` controller method (such as `BattleController`) so the server knows with certainty *who* clicked `"READY"` or `"SUBMIT"`, without trusting any username field sent in JSON.
  4. **`SimpleBroker` (`enableSimpleBroker("/topic", "/queue")`):** Spring's built-in in-memory message router (**broker**). When `BattleService` sends an updated room JSON object to `/topic/battle/K7M2P9`, `SimpleBroker` checks its RAM list of open WebSocket sessions subscribed to `/topic/battle/K7M2P9` and pushes that JSON frame down every matching socket immediately.
- **Important Detail (`WebSocketConfig Line 77`):** `JwtStompAuthInterceptor` calls `MessageHeaderAccessor.getAccessor(message, StompHeaderAccessor.class)` instead of `StompHeaderAccessor.wrap(message)`. `getAccessor` modifies the real message headers directly (unlike `wrap`, which makes a separate copy), ensuring `accessor.setUser(authToken)` stays attached to the WebSocket session for every later `SEND`, `SUBSCRIBE`, and `DISCONNECT` frame!
- **Why `heart-beat:10000,10000` Is Used (+ Multiple Tabs & 30s Disconnect Grace):** During a `15s` quiz countdown or while waiting in a lobby, a player might not send any STOMP message for several seconds. Network equipment (home Wi-Fi routers, mobile NAT gateways, and cloud proxies/load balancers) often drops connections that appear completely silent, and TCP does not always report a broken Wi-Fi signal immediately. Setting **`heart-beat:10000,10000`** tells browser and server to exchange tiny automatic ping signals every `10,000 ms` (`10s`) when idle. That keeps live sockets open AND lets Spring notice a dropped connection promptly so the `30s` reconnect grace timer starts accurately. `BattleService` also tracks open tab IDs per username in `userActiveSessions`, so closing a spare browser tab keeps you online — only closing your **last** active tab starts the `30s` reconnect grace timer.

---

## 8. Full Story From Button Click to Database (Startup → Login → Practice → Battle)

1. **Backend Startup (`QuizRoyaleApplication` → `DataInitializer`):**
   `DatabaseUrlConfig` (`PostgresUrlNormalizer`) normalizes any `postgresql://` / `jdbc:postgresql://user:pass@...` URL first → HikariCP connects (`H2` memory DB locally, `PostgreSQL` in `prod`) → Hibernate builds the 9 SQL tables → Spring creates all 8 repositories, all 6 `@Service` beans (+ static `PasswordPolicy`, where `BattleService` allocates `256` per-room locks + `4`-thread `battle-scheduler` daemon timer pool, and `@EnableScheduling` runs background DB cleanup), `SecurityFilterChain`, and `WebSocketConfig` → `DataInitializer.seedInitialData` safely seeds (only if missing, so restarts never duplicate data) the `ADMIN` account and `1,000` starter questions from [questions-seed.csv](../backend/src/main/resources/data/questions-seed.csv) (`112` for DSA and `111` each for Java, Python, C++, OOPS, DBMS, OS, CN, and System Design) when the `questions` table is empty.
2. **Browser Startup (`index.html` → `main.tsx` → `App.tsx`):**
   A small `<script>` in `<head>` sets `<html data-theme="...">` right away before paint so dark mode doesn't flash white → `AuthProvider` discards expired local JWTs (`>24h`) synchronously and verifies active tokens with `GET /api/users/me` (`200` restores session, `401` signs out to `/auth`).
3. **Sign In / Register / Logout (`/auth`):** `POST /api/auth/register` or `/login` verifies BCrypt password hash, returns `AuthResponse` (`24h` JWT), and saves it in `localStorage`; signing out calls `POST /api/auth/logout` to clean up finished/active Practice rows and viewerless Battle rooms while clearing browser-tracked `seenQuestionIds` (which live in tab-scoped `sessionStorage` so closing the tab also frees them immediately).
4. **Solo Practice (`/practice` → `/practice/:sessionId`):**
   - Starting runs a synchronized `3 -> 2 -> 1` countdown overlay ([MatchCountdownOverlay.tsx](../frontend/src/components/MatchCountdownOverlay.tsx)) concurrently with `POST /api/practice/start` so backend unseen-first selection happens behind the screen: frontend passes per-user seen IDs (`seenQuestions.ts`) in `excludeQuestionIds`; `POST /api/practice/start` cleans prior `COMPLETED` sessions for that user, draws unseen questions randomly first (`selectQuestionsWithExclusions`) before wrapping randomly once exhausted, copies them into `practice_questions` snapshot rows (`source_question_id` without a FK), sets a single whole-session `sessionDeadline` if `TIMED` (default `180s` / `3` min; presets `30s`–`30m`), and sends `correctOption: null`, `explanation: null`, and `score: 0`.
   - React recalculates remaining seconds every `250ms` using `sessionDeadline - Date.now()`, listens for `A–D` / `1–4` + `Enter` hotkeys, and submits your pick in 1 click when you press **`Next Question`** (`POST /api/practice/{sessionId}/next`).
   - Right/wrong badges, score, and beginner-friendly explanations unlock together in `review[]` only once the session finishes (`COMPLETED`) or `sessionDeadline` expires!
5. **Live Battle (`/` → `/battle/:roomCode`):**

```mermaid
sequenceDiagram
    actor Host as Alice (Host)
    actor Guest as Bob (Guest)
    participant API as Backend (BattleController / BattleWebSocketController / BattleService)

    Host->>API: POST /api/battle/rooms (code K7M2P9; host ready=true)
    Guest->>API: POST /api/battle/rooms/K7M2P9/join
    Host->>API: /ws + STOMP CONNECT (JWT) + SUB /topic/room/K7M2P9 & /user/queue/battle
    Guest->>API: /ws + STOMP CONNECT (JWT) + SUB /topic/room/K7M2P9 & /user/queue/battle
    Guest->>API: STOMP SEND /app/room/K7M2P9/ready {"ready":true}
    API-->>Host: /topic/room/K7M2P9 READY_CHANGED
    API-->>Guest: /topic/room/K7M2P9 READY_CHANGED

    Host->>API: STOMP SEND /app/room/K7M2P9/start
    Note over API: synchronized(lockFor("K7M2P9")) + TransactionTemplate:<br/>snapshot BattleQuestion rows & set IN_PROGRESS + matchDeadline -> scheduleMatchTimeout
    API-->>Host: /topic/room/K7M2P9 MATCH_STARTED -> Host calls joinRoom (loads spoiler-free questions[])
    API-->>Guest: /topic/room/K7M2P9 MATCH_STARTED -> Guest calls joinRoom (loads spoiler-free questions[])

    Note over Host: Host toggles options A-D freely locally (0ms, zero auto-lock!)
    Host->>API: POST /api/battle/rooms/K7M2P9/next {"selectedOption":"B"} (Background queue locks Q1 while UI jumps to Q2 at 0ms!)
    API-->>Guest: /topic/room/K7M2P9 PROGRESS_UPDATED (Host answered 1/2, live scores masked as 0)

    Guest->>API: POST /api/battle/rooms/K7M2P9/next {"selectedOption":"A"} (Self-paced: each player advances on Next!)
    Note over API: When every connected player clicks Next past the last question<br/>(OR continuous matchDeadline runs out), finalizeMatch unlocks scores & review[]
    API-->>Host: /topic/room/K7M2P9 MATCH_COMPLETED (+100 pts/correct + unlocked review[])
    API-->>Guest: /topic/room/K7M2P9 MATCH_COMPLETED (+100 pts/correct + unlocked review[])
```

> **Scoring & Tie-Breaker Rules (No Speed Bonus, Masked Live Until End):**
> - Right answers award a flat **`100` points** each (`0` pts for wrong or unanswered questions); while `IN_PROGRESS`, live `score` and `correctAnswers` stay `0` and right answers/explanations stay hidden so players focus at their own pace without spoilers.
> - Ties break in 3 levels: `score DESC` → `totalResponseTimeMs ASC` (faster cumulative response time wins) → `joinedAt ASC`.
> - Clicking **`Next`** moves **only you** to the next question; the whole-battle timer (`durationSeconds` from `30s` up to `30m`) never pauses, and if it hits `0`, scores finalize automatically for every player regardless of how many questions they reached.

---

## 9. Study Roadmap for Docs 01–06

| Next Guide | What It Covers Line-by-Line |
|---|---|
| **[01-ARCHITECTURE-AND-FLOW.md](01-ARCHITECTURE-AND-FLOW.md)** | `build.gradle`, `application*.properties`, `SecurityConfig`, `JwtService`, `WebSocketConfig`, `DataInitializer` seeding, CSV upload pipeline, `GlobalExceptionHandler` |
| **[02-DATABASE-ERD.md](02-DATABASE-ERD.md)** | Visual 9-table ERD, Snapshot Pattern, all 9 JPA entities, all 8 repositories, SQL execution traces |
| **[03-API-AND-WEBSOCKET-REFERENCE.md](03-API-AND-WEBSOCKET-REFERENCE.md)** | All 8 controllers, real JSON payloads, all 26 DTO records, Battle State Machine, all 7 service files (`6` `@Service` beans + `PasswordPolicy`) |
| **[04-FRONTEND-AND-REALTIME-GUIDE.md](04-FRONTEND-AND-REALTIME-GUIDE.md)** | TypeScript from zero, React startup, Tailwind v4 dark/light theme, `AuthContext`, `api.ts`, `useBattleSocket.ts`, `useQuizControls.ts`, all 6 pages |
| **[05-DEPLOYMENT-GUIDE.md](05-DEPLOYMENT-GUIDE.md)** | Local setup, `backend/Dockerfile`, `.dockerignore`, `.env.example`, all 16 test suites (`87` tests), Vercel + Render/Railway + Neon hosting, troubleshooting |
| **[06-REALTIME-PRACTICE-AND-BATTLE-DEEP-DIVE.md](06-REALTIME-PRACTICE-AND-BATTLE-DEEP-DIVE.md)** | Step-by-step Practice & Battle WebSocket deep dive, per-room locks, timers, 2-player & 4-player live examples |
