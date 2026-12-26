# 00 — Beginner Guide to Java 25, Spring Boot, SQL & WebSockets

> **Who is this guide for?** Someone seeing **Spring Boot**, **databases (SQL/JPA)**, **JWT login tokens**, or **WebSockets + STOMP** for the very first time.
>
> Everything is explained in short, plain sentences with real examples from Quiz Royale. There are **no analogies**. Whenever a deeper low-level detail exists, it sits inside a collapsed **Optional extra technical detail** box so it never interrupts your reading.

---

## Table of Contents

1. [Two Separate Programs Talking Over the Network](#1-two-separate-programs-talking-over-the-network)
2. [Build Tools (`Gradle` vs `npm`) and Why We Chose This Stack](#2-build-tools-gradle-vs-npm-and-why-we-chose-this-stack)
3. [Java 25 Features Used in Quiz Royale](#3-java-25-features-used-in-quiz-royale)
4. [Handling Multiple Players at Once (Threads, Timers & Locks)](#4-handling-multiple-players-at-once-threads-timers--locks)
5. [Spring Boot Basics: Startup, Dependencies & Transactions](#5-spring-boot-basics-startup-dependencies--transactions)
6. [How Databases, Entities, DTOs & Question Snapshots Work](#6-how-databases-entities-dtos--question-snapshots-work)
7. [Security Basics: Passwords (BCrypt), Login Tokens (JWT) & CORS](#7-security-basics-passwords-bcrypt-login-tokens-jwt--cors)
8. [WebSockets & STOMP From Zero](#8-websockets--stomp-from-zero)
9. [Full Timeline: App Startup to Battle Finish](#9-full-timeline-app-startup-to-battle-finish)
10. [Annotation Cheat Sheet & What to Read Next](#10-annotation-cheat-sheet--what-to-read-next)

---

## 1. Two Separate Programs Talking Over the Network

Quiz Royale is **two separate apps** that talk to each other over the internet:

```mermaid
flowchart LR
    U["Browser (React App)"] -->|"1. Normal HTTP requests (JSON)"| T["Spring Boot Server (:8080)"]
    U -->|"2. Live WebSocket (/ws)"| WS["STOMP Message Handler"]
    T --> SVC["Services (Rules, Timers, Scores)"]
    WS --> CTRL["WebSocket Controllers"]
    CTRL --> SVC
    SVC -->|"SQL queries"| DB["Database (H2 local / PostgreSQL online)"]
```

- **Frontend (`frontend/`):** Runs inside the user's web browser. It draws buttons, timers, and questions. It **cannot** touch the database directly. It **never** sees the right answer until the server says the game is finished.
- **Backend (`backend/`):** Runs on a server (your laptop at `localhost:8080` or a cloud server). It checks passwords, reads and writes the database, runs the real timers, and calculates scores. Because players cannot edit server code, the backend is the final judge for every rule.

### How the Browser Reaches the Backend

| Where It Runs | Browser URL | How Requests Reach Port `8080` | Does `CORS` Apply? |
|---|---|---|---|
| **Local dev** | `http://localhost:5173` | Vite's proxy in [vite.config.ts](../frontend/vite.config.ts#L9-L18) forwards `/api` and `/ws` straight to `localhost:8080`. | **No.** To the browser, everything shares one address (`localhost:5173`). |
| **Local Docker backend** | `http://localhost:5173` | Backend runs inside Docker on `8080`. Vite still forwards `/api` and `/ws` to `8080`. | **No** (unless you call `8080` directly from another port). |
| **Online (Production)** | `https://<app>.vercel.app` | The browser calls the backend URL directly (`https://...` and `wss://...`). | **Yes.** The backend must list your Vercel URL inside `CORS_ALLOWED_ORIGINS`. |

*(What is **CORS**? A browser safety rule. By default, a website at Site A is blocked from calling an API at Site B unless Site B replies saying "Site A is allowed.")*

---

## 2. Build Tools (`Gradle` vs `npm`) and Why We Chose This Stack

If you have used JavaScript before, **Gradle** does the same job for Java that **npm** does for JavaScript:

| Job | Frontend (`npm`) | Backend (`Gradle`) | File in Quiz Royale |
|---|---|---|---|
| List libraries | `package.json` | `build.gradle` | [backend/build.gradle](../backend/build.gradle#L1-L45) |
| Pin exact versions | `package-lock.json` | `gradle-wrapper.properties` + `gradlew` | [gradle-wrapper.properties](../backend/gradle/wrapper/gradle-wrapper.properties) |
| Start locally | `npm.cmd run dev` | `.\gradlew.bat bootRun` | Starts server on `:8080` |
| Run tests | *(none set up)* | `.\gradlew.bat clean test` | Runs all `88` tests (`16` files) |
| Build for production | `npm.cmd run build` | `./gradlew bootJar -x test` | Creates one runnable `.jar` file |

### What Each Section of [backend/build.gradle](../backend/build.gradle#L1-L45) Does

- **Lines 1–5 (`plugins`):** Turns on Java building and Spring Boot `4.2.0`. The dependency-management plugin automatically picks library versions that work well together.
- **Lines 10–14 (`java.toolchain`):** Forces Java `25` everywhere (Windows, macOS, and Docker Linux).
- **Lines 21–25 (Spring Boot "starters"):** Each starter pulls in a ready-made group of libraries:
  - `data-jpa` — talks to SQL databases using Java classes.
  - `security` — checks logins, password hashes, and roles.
  - `validation` — checks input rules like `@NotBlank`, `@Email`, and `@Min`.
  - `webmvc` — runs the built-in Tomcat web server and converts Java objects to/from JSON.
  - `websocket` — handles `/ws` live connections and STOMP messages.
- **Lines 26, 27, 35, 38–40:** `devtools` auto-restarts while coding (excluded from production). `h2` and `postgresql` are database drivers. `jjwt 0.12.6` creates and checks JWT login tokens.

### Why We Used These Tools (and Not Alternatives)

| Choice Used | Why We Used It | Why Not the Alternative |
|---|---|---|
| **Gradle Wrapper (`9.9.2`)** | Short config file (`45` lines). `gradlew` downloads the right Gradle version automatically. | **Maven (`pom.xml`):** Much longer XML files and requires installing `mvn` manually unless you add a wrapper. |
| **Spring WebMVC (Tomcat)** | Works naturally with standard SQL/JPA libraries and is straightforward to debug. | **Spring WebFlux:** Uses a different reactive database style that does not work with standard JPA/Hibernate and adds complexity this project does not need. |
| **H2 (local) + PostgreSQL (online)** | Same Java code works in both. Locally, H2 runs in RAM with zero installation. Online, PostgreSQL saves data permanently to disk. | **Docker PostgreSQL for local coding:** Makes every developer start extra containers just to run a quick test or edit a route. |
| **React + TypeScript + Vite** | Fast local reloads, type checking before building, and outputs plain static files that run free on Vercel. | **Next.js (server-rendered):** Pages are behind a login and updated live by WebSockets, so search-engine pre-rendering adds no benefit and would require an extra Node server. |

---

## 3. Java 25 Features Used in Quiz Royale

Here are the Java features you will see in almost every file of `backend/`:

### 3.1 Java `record` (Used for All 24 Files in `dto/`)

A `record` is a short way to create a read-only data container. It saves writing dozens of lines of getters and constructors.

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

Line-by-line:
- **Lines 7–13:** Declares the 5 fields sent as JSON. Once created, those values cannot be changed.
- **Lines 14–22:** Helper method `from(user)` copies only safe fields from the database `User` object (leaving out the `password` hash!).
- **Reading fields:** Call `response.username()`, not `response.getUsername()`.
- **Filling defaults:** In [CreateRoomRequest.java](../backend/src/main/java/com/quizroyale/quiz_royale/dto/battle/CreateRoomRequest.java#L24-L34), a short constructor block sets defaults if the client leaves fields empty (`10` questions, `180` seconds, `8` max players).

**Why `record` instead of Lombok or returning `@Entity` classes?**
- **Not Lombok `@Data`:** Java 25 already includes `record` natively, needs zero extra plugins, and prevents accidental edits to response objects.
- **Not returning `@Entity` directly:** `User` contains a secret `password` hash, and `BattleQuestion` contains `correctOption` and `explanation`. Returning `record` DTOs ensures we only send safe fields.

### 3.2 `int`, `long`, `boolean` vs `Integer`, `Long`, `Boolean`

- **Lowercase (`int`, `long`, `boolean`)** can never be `null`. Used for fields that always have a value (`score`, `answered`).
- **Capitalized (`Integer`, `Long`, `Boolean`)** can be `null`. Used when a value is optional or hidden:
  - `Long id` is `null` before the database saves a new row.
  - `category` is `null` when the player picks "Mixed" subjects.
  - `correctOption` and `correct` in [PracticeQuestionView.java](../backend/src/main/java/com/quizroyale/quiz_royale/dto/practice/PracticeQuestionView.java#L18-L40) are `null` while the quiz is still running so answers stay hidden.

### 3.3 `enum` (Fixed Lists of Allowed Values)

Instead of allowing any random text like `"cpp"` or `"C++"` or `"c plus plus"`, Java `enum` restricts values to one exact list:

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
Line-by-line:
- The database saves exact text names (`"OPERATING_SYSTEMS"`) because of `@Enumerated(EnumType.STRING)`. That way, reordering items in Java later will never break old database rows.
- `getDisplayName()` returns `"Operating Systems"` for clean UI labels.

### 3.4 `Optional`, Streams, and Date/Time Types

- **`Optional<T>`:** Forces you to decide what happens when a database search finds nothing (for example: `.orElseThrow(...)` returns a `404 Not Found` error, and `.orElse(null)` returns `null`).
- **Streams:** Short syntax to filter or sort lists. Here is how Battle Mode sorts final rankings in [BattleService.java](../backend/src/main/java/com/quizroyale/quiz_royale/services/battle/BattleService.java#L1234-L1241):
  ```java
  return room.getParticipants().stream()
          .sorted(Comparator
                  .comparingInt(BattleParticipant::getScore).reversed()
                  .thenComparingLong(BattleParticipant::getTotalResponseTimeMs)
                  .thenComparing(BattleParticipant::getJoinedAt))
          .toList();
  ```
  - Line 1: Starts sorting all players in the room.
  - Line 3: Highest score comes first.
  - Line 4: If scores tie, lower total answer time comes first.
  - Line 5: If times also tie, whoever joined earlier comes first.
- **`Instant` vs `LocalDateTime`:** Deadlines (`sessionDeadline`, `matchDeadline`) use **`Instant`**, which is always UTC time. That makes countdown clocks accurate even when players live in different time zones. Creation dates (`User.createdAt`) use `LocalDateTime`.

---

## 4. Handling Multiple Players at Once (Threads, Timers & Locks)

A **thread** is a single worker inside the Java server running one piece of code at a time. When many players use the app together, three groups of workers share the load:

### 4.1 Three Types of Work Inside the Backend

1. **Normal HTTP workers (Tomcat thread pool):** Tomcat keeps a reusable group of threads (by default `10` to `200`). When a request like `POST /api/practice/5/next` arrives, one worker handles it and goes right back into the pool for the next request.
2. **WebSocket connections (`/ws`):** When a player has a battle tab open and is just reading a question, no messages are being sent. The server does **not** keep a busy thread stuck waiting on each player. It waits quietly and only uses a thread during the brief moment a message actually arrives or goes out. That is why one small server can hold many open battle tabs at once.
3. **Background timer pool (`battle-scheduler`):** Defined in [BattleService.java Lines 85–89](../backend/src/main/java/com/quizroyale/quiz_royale/services/battle/BattleService.java#L85-L89):
   ```java
   private final ScheduledExecutorService scheduler = Executors.newScheduledThreadPool(8, r -> {
       Thread thread = new Thread(r, "battle-scheduler");
       thread.setDaemon(true);
       return thread;
   });
   ```
   - **Why it exists:** Normal web requests only run when a browser sends something. If every player sits idle when the match timer hits `00:00`, or if a player closes their tab and stays gone past `30` seconds, the server needs its own timers to end the match or update the room.
   - **Why `8` threads is enough for hundreds of rooms:** A scheduled timer sits idle until the exact second it is due. A `"battle-scheduler"` thread only wakes up for a few milliseconds to finish the task, then moves on.
   - **Why `setDaemon(true)`:** Java refuses to stop if normal threads are still running. Marking timer threads as daemon threads (and calling `scheduler.shutdownNow()` in `@PreDestroy` at [Lines 124–127](../backend/src/main/java/com/quizroyale/quiz_royale/services/battle/BattleService.java#L124-L127)) lets the server exit cleanly when you stop or redeploy it.

<details>
<summary>Optional extra technical detail (how Tomcat waits on idle sockets)</summary>

Tomcat uses a non-blocking NIO `Poller` backed by OS event notification (`epoll` on Linux, `IOCP` on Windows, `kqueue` on macOS). One poller watches thousands of open TCP connections and hands a socket to a pooled thread only when bytes actually arrive or need to be written.

</details>

### 4.2 Why We Use `1024` Room Locks (`lockStripes`)

Suppose Alice and Bob are in room `K7M2P9`. At the exact same moment:
- Request A receives Bob's last answer.
- Request B (from `battle-scheduler`) triggers the match timeout.

Without a lock, both could see the room as still running, calculate ranks twice, or send `MATCH_COMPLETED` twice.

In [BattleService.java Lines 1135–1137](../backend/src/main/java/com/quizroyale/quiz_royale/services/battle/BattleService.java#L1135-L1137), the server creates **1024 small lock objects** at startup and maps each room code to one of them:
```java
return lockStripes[Math.floorMod(code.hashCode(), 1024)];
```
Any two tasks touching the same room code wait cleanly in line on the same lock, while different rooms run at the same time without waiting for each other (only `~0.098%` chance two different rooms share one lock slot).

**Why not alternatives?**
- **One lock for the whole app:** Every match on the server would wait behind every other match.
- **One new lock saved per room in a map:** Old finished room codes would stay in memory forever unless manually cleaned up. A fixed array of `1024` locks uses tiny permanent memory and never leaks.

<details>
<summary>Optional extra technical detail (why Math.floorMod instead of %)</summary>

Java's `String.hashCode()` can return a negative number. Using `hashCode() % 1024` can give a negative index and throw `ArrayIndexOutOfBoundsException`. `Math.floorMod(..., 1024)` always returns a number from `0` to `1023`.

</details>

### 4.3 `ConcurrentHashMap`, `volatile`, and Database Unique Rules

- **`ConcurrentHashMap`:** A normal `HashMap` can break or crash if two threads edit it at the same time. `BattleService` uses `ConcurrentHashMap` for `activeRoomTimers`, `disconnectTimers`, `roomUserActiveSessions`, and `sessionRoomSubscriptions`.
- **`volatile` ([JwtService.java Lines 25–26](../backend/src/main/java/com/quizroyale/quiz_royale/services/user/JwtService.java#L25-L26)):** Ensures that once one thread saves the decoded JWT signing key into `cachedSigningKey`, every other thread immediately sees the updated value.
- **Database `@UniqueConstraint`:** Even beyond Java locks, SQL itself blocks duplicate rows (for example, one player cannot save two answers for the same battle question).

<details>
<summary>Optional extra technical detail (volatile and CPU caching)</summary>

Without `volatile`, a CPU core may keep reading an older cached copy of a field from its local L1 cache or register instead of main memory. `volatile` inserts a memory visibility barrier so writes by one thread become visible to reads by other threads.

</details>

---

## 5. Spring Boot Basics: Startup, Dependencies & Transactions

Spring Boot mainly does **three things** for this project:

### 5.1 Starting the App (`QuizRoyaleApplication.java`)

In [QuizRoyaleApplication.java](../backend/src/main/java/com/quizroyale/quiz_royale/QuizRoyaleApplication.java#L7-L13):
1. **`@SpringBootApplication`:** Automatically sets up Tomcat, JSON handling, database connections, security, and WebSockets based on `build.gradle`. It also scans our Java files and creates one shared instance (**bean**) of each `@Configuration`, `@RestController`, `@Controller`, `@Service`, and `@Repository` class.
2. **`@EnableScheduling`:** Lets `@Scheduled` cleanup methods in `PracticeService` (`Line 252`) and `BattleService` (`Line 990`) run automatically every `15` minutes.

### 5.2 Constructor Injection (How Classes Receive What They Need)

Instead of manually typing `new UserService(...)` everywhere, each class lists what it needs in its constructor. Spring passes those ready-made objects in automatically:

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
- **Why constructor injection instead of `@Autowired` on fields?** Fields can be marked `final` so they cannot be replaced later. Also, unit tests can pass fake/mock objects straight into `new AuthController(...)` without starting Spring at all.

### 5.3 Database Transactions: `@Transactional` vs `TransactionTemplate`

A **transaction** groups several database writes together (for example: save an answer, add points, update stats). Either **all** of them save, or **none** of them save if an error happens.

- **Normal case (`PracticeService`):** Methods use `@Transactional` (or `@Transactional(readOnly = true)` for read-only calls). Spring starts the transaction before the method begins and saves (commits) when the method finishes.
- **Battle rooms (`BattleService` uses `TransactionTemplate`):** Inside `BattleService`, we combine a room lock (`synchronized`) with a database transaction. If we put `@Transactional` on the method, the lock would unlock *before* Spring finishes saving to the database! Another thread could jump in and read old data.

Using `TransactionTemplate` keeps the save **inside** the lock:

```java
// Pattern used in BattleService.java (Lines 499-578)
synchronized (lock) {
    AdvanceOutcome outcome = transactionTemplate.execute(status -> {
        // 1. Read room & player, check rules, save answer & score
        return new AdvanceOutcome(...);
    }); // <- Database save finishes HERE, BEFORE the lock is released!
}
if (shouldCancelTimer) cancelRoomTimer(code);
publishEvents(outboundEvents); // <- Send WebSocket messages AFTER unlocking
```
Sending WebSocket messages **after** releasing the lock also keeps slow internet connections from holding up the database or blocking other requests.

<details>
<summary>Optional extra technical detail (how @Transactional works under the hood)</summary>

Spring wraps each `@Transactional` bean in an AOP proxy object. The proxy starts the SQL transaction before calling your method and commits or rolls back after your method returns. Because of that, calling `this.otherMethod()` inside the same class skips the proxy and does not start a new transaction.

</details>

---

## 6. How Databases, Entities, DTOs & Question Snapshots Work

Quiz Royale stores data in **9 SQL tables** (defined by **9 `@Entity` Java classes**) and reads/writes them using **8 Repository interfaces**:

- **`users`:** Login accounts. `User` implements `Principal` (`getName()` returns `username`), so the same object identifies the user in both HTTP and WebSocket code.
- **`questions`:** The master bank of `1,000` starter questions plus anything admins add or upload.
- **`practice_sessions`, `practice_questions`, `user_category_stats`:** Solo practice drills and permanent per-subject accuracy totals.
- **`battle_rooms`, `battle_participants`, `battle_questions`, `battle_answers`:** Multiplayer rooms, player progress, room questions, and submitted answers.

### Why Questions Are Copied Into Each Match (Snapshot Pattern)

When a Practice drill or Battle starts, the server **copies** each question's text, options A–D, right answer, and explanation into `practice_questions` or `battle_questions`. It saves `source_question_id` as a plain number with **no database foreign key** pointing back to `questions`.

- **Why do this?** If an admin edits or deletes Question #42 later, ongoing games and finished reviews do **not** break or change past answers. Calling `DELETE /api/admin/questions/42` succeeds cleanly without database errors.

### Why `spring.jpa.open-in-view=false`

By default, Spring keeps a database connection reserved until the whole HTTP reply finishes sending over the network. On free cloud databases that only allow ~10–20 connections, slow user internet connections can use them all up. Setting `open-in-view=false` in [application.properties Line 23](../backend/src/main/resources/application.properties#L23) returns each database connection as soon as the `@Service` method finishes.

---

## 7. Security Basics: Passwords (BCrypt), Login Tokens (JWT) & CORS

HTTP rules live in [SecurityConfig.java](../backend/src/main/java/com/quizroyale/quiz_royale/config/SecurityConfig.java#L1-L162). Tokens are made and checked in [JwtService.java](../backend/src/main/java/com/quizroyale/quiz_royale/services/user/JwtService.java#L1-L89).

### 7.1 Storing Passwords Safely with BCrypt

- We never store raw passwords.
- We do not use fast hashes like MD5 or SHA-256 because modern GPUs can guess billions of them per second.
- **BCrypt** (`SecurityConfig Line 120`) is intentionally slow and automatically adds a unique random **salt** string to every password. Even if two users pick the exact same password, their saved hashes look completely different.

### 7.2 Why Login Tokens (JWT) Instead of Server Cookies

| Topic | Server Sessions + Cookies | JWT Token (`Authorization: Bearer ...`) |
|---|---|---|
| Server memory per user | Stores session data in server RAM (or Redis). | Uses **`0` bytes** of login memory on the server. |
| After a server restart | Everyone gets logged out unless saved externally. | Users stay logged in as long as `JWT_SECRET` stays the same. |
| Vercel frontend + Render backend | Cross-site cookies often get blocked by browsers and need CSRF setup. | Works the same way in both `fetch` calls and WebSocket `CONNECT` headers. |

### 7.3 What Is Inside a JWT Token

A JWT has 3 dot-separated text parts: `header.payload.signature`.
1. **Header:** Which signing algorithm was used (`HS384`).
2. **Payload:** Plain readable info encoded in Base64Url — `username` (`sub`), `userId`, `role`, issue time (`iat`), and expiry time (`exp`, `24` hours later). **Anyone can read it, so we never put passwords inside.**
3. **Signature:** Created using the server's secret `JWT_SECRET`. If someone changes `"role":"PLAYER"` to `"ADMIN"` in the browser, the signature check fails in `JwtService` and the server rejects the token with `401`.

*(Tip: `JwtAuthenticationFilter` is created with `new JwtAuthenticationFilter()` in [SecurityConfig Line 89](../backend/src/main/java/com/quizroyale/quiz_royale/config/SecurityConfig.java#L89) instead of `@Component`. Adding `@Component` would make Spring run the filter twice on every request.)*

---

## 8. WebSockets & STOMP From Zero

### 8.1 Why Normal HTTP Is Not Enough for Live Battles

- **Normal HTTP:** The browser asks, the server answers, and the connection ends. The server **cannot** speak first when Bob joins a room, toggles Ready, or loses internet.
- **Checking every second (polling):** The browser asks `"anything new?"` repeatedly. Most replies are empty, wasting CPU and database reads.
- **Plain WebSocket (`ws://` / `wss://`):** Keeps a 2-way connection open so both sides can send messages anytime. However, plain WebSockets only carry raw text with no built-in rooms, private user channels, or `CONNECT` headers for JWT tokens.

### 8.2 What STOMP Adds on Top of WebSockets

**STOMP** is a simple text message format sent over a WebSocket. It adds:
- **Headers** (so we can send `Authorization: Bearer <token>` on `CONNECT`).
- **Destinations** (like `/topic/room/K7M2P9` for everyone in a room, and `/user/queue/errors` for private errors sent to just one player).
- **Heartbeats** (tiny empty pings every `10` seconds so Wi-Fi routers and cloud servers do not close an idle connection).

### Step-by-Step: What Happens When You Open a Battle Room

1. **Step 1 — Upgrade HTTP to WebSocket (`101 Switching Protocols`):**
   The browser sends a normal request to `/ws` asking to switch to WebSocket:
   ```http
   GET /ws HTTP/1.1
   Host: localhost:8080
   Upgrade: websocket
   Connection: Upgrade
   Origin: http://localhost:5173
   ```
   `SecurityConfig` allows `/ws/**` through here because browsers cannot attach `Authorization` headers to the initial WebSocket request. `WebSocketConfig` checks that `Origin` is allowed, then replies `101 Switching Protocols`. The connection stays open.

2. **Step 2 — Check the JWT Inside STOMP `CONNECT`:**
   Right after `101`, `@stomp/stompjs` sends a `CONNECT` frame ending with a `\0` marker:
   ```text
   CONNECT
   Authorization:Bearer eyJhbGciOiJIUzM4NCJ9...
   accept-version:1.2,1.1,1.0
   heart-beat:10000,10000

   \0
   ```
   `JwtStompAuthInterceptor` in [WebSocketConfig.java Lines 73–115](../backend/src/main/java/com/quizroyale/quiz_royale/config/WebSocketConfig.java#L73-L115) checks the token, loads the `User`, and attaches that user to the open connection (`accessor.setUser(authToken)`). If the token is missing or expired, it rejects the connection right away. Any later `SEND` or `SUBSCRIBE` without a logged-in user is also rejected.

   *(Important code detail on [Line 77](../backend/src/main/java/com/quizroyale/quiz_royale/config/WebSocketConfig.java#L77): we use `MessageHeaderAccessor.getAccessor(...)` so we edit the real message headers directly. Calling `StompHeaderAccessor.wrap(...)` makes a separate copy, so the logged-in user would be lost on later messages!)*

3. **Step 3 — Keep the Connection Alive (`heart-beat:10000,10000`):**
   Every `10` seconds, client and server exchange tiny keep-alive pings. This stops proxies from closing silent tabs and helps the server notice quickly if a player loses internet.

4. **Step 4 — Subscribe and Send Messages (`SimpleBroker`):**

```mermaid
sequenceDiagram
    participant C as "Browser (@stomp/stompjs)"
    participant IN as "Login Check (JwtStompAuthInterceptor)"
    participant CTRL as "BattleWebSocketController"
    participant SVC as "BattleService"
    participant BRK as "SimpleBroker (/topic and /queue)"

    C->>IN: "SUBSCRIBE /topic/room/K7M2P9 and /user/queue/errors"
    IN->>BRK: "User is logged in -> save subscriptions"
    C->>IN: "SEND /app/room/K7M2P9/ready {ready: true}"
    IN->>CTRL: "/app prefix -> run toggleReady()"
    CTRL->>SVC: "Update ready flag in database"
    SVC->>BRK: "Send READY_CHANGED to /topic/room/K7M2P9"
    BRK-->>C: "Deliver update to everyone in room K7M2P9"
```

- **Why `SimpleBroker` instead of RabbitMQ or Redis?** `SimpleBroker` keeps subscriber lists in memory inside our single Java server. There is no extra message server to pay for or manage.

### Why 2+ Backend Servers Need a Shared Broker (Scaling Later)

If you ever run **2 backend servers** behind a load balancer, Server A's RAM and Server B's RAM are separate:

```mermaid
flowchart LR
    Alice["Alice"] -->|"Open WebSocket"| A["Server A (RAM: Alice subscribed)"]
    Bob["Bob"] -->|"Open WebSocket"| B["Server B (RAM: Bob subscribed)"]
    A -.->|"Cannot reach Bob's socket on Server B"| B
```

1. Alice subscribes to `/topic/room/K7M2P9` inside **Server A's** `SimpleBroker`.
2. Bob subscribes to `/topic/room/K7M2P9` inside **Server B's** `SimpleBroker`.
3. When Alice clicks **Next** on Server A, Server A only sends `PROGRESS_UPDATED` to sockets inside Server A's RAM — **Bob never receives it**.

With a shared external broker (**Redis Pub/Sub** or **RabbitMQ**), both servers receive the message and forward it to their connected players:

```mermaid
flowchart LR
    Alice["Alice"] --> A["Server A"]
    Bob["Bob"] --> B["Server B"]
    A -->|"Publish PROGRESS_UPDATED"| BRK["Shared Broker (Redis or RabbitMQ)"]
    BRK -->|"Forward to Server A"| A
    BRK -->|"Forward to Server B"| B
```

- **Why not sticky sessions?** Normal sticky sessions pin one *user* to a server, not an entire room. Pinning by room code complicates routing and drops everyone in that room if that server restarts.
- **Other Quiz Royale data stored in one server's RAM:** Moving to 2+ servers would also replace:
  1. **`lockStripes`** (`synchronized` only locks threads inside one JVM -> switch to PostgreSQL row locks or Redis distributed locks).
  2. **`activeRoomTimers` / `disconnectTimers`** (in-memory `ScheduledExecutorService` -> move to shared scheduled jobs or Redis expiry).
  3. **`roomUserActiveSessions` / `sessionRoomSubscriptions`** (tracks multi-tab WebSocket sessions per room and user — see [06 § 6](06-REALTIME-PRACTICE-AND-BATTLE-DEEP-DIVE.md#multi-tab-aware-per-room-disconnect-safety-lines-9697-680770) -> move to Redis).

- **Why use both REST and STOMP?** Creating rooms, joining, and saving `Next Question` work best over normal HTTP REST because the caller immediately gets back its own private `questions[]` list and clear HTTP error codes (`400`, `403`, `409`). STOMP is used to push live room events to everyone at once.

---

## 9. Full Timeline: App Startup to Battle Finish

1. **Backend starts (`QuizRoyaleApplication` -> `DataInitializer`):** Normalizes the PostgreSQL URL if needed, creates/updates the 9 tables, builds the services (including `1024` room locks and `8` `battle-scheduler` daemon threads), seeds the `ADMIN` account, and loads `1,000` starter questions from [questions-seed.csv](../backend/src/main/resources/data/questions-seed.csv) if `app.seed.questions=true` and the table is empty.
2. **Browser opens (`index.html` -> `main.tsx` -> `App.tsx`):** A tiny script sets light/dark mode before anything paints. `AuthProvider` throws away any expired local JWT (`>24h`) and clears saved seen-question IDs. If a valid token exists, it checks `GET /api/users/me`.
3. **Solo Practice (`/practice`):** Clicking Start shows the `3 -> 2 -> 1` screen while `POST /api/practice/start` picks unseen questions, copies them into `practice_questions`, and sets `sessionDeadline`. Answers save in the background so `Next Question` feels instant. Explanations appear when the session ends.
4. **Live Battle (`/` -> `/battle/:roomCode`):**

```mermaid
sequenceDiagram
    actor Host as "Alice (Host)"
    actor Guest as "Bob (Guest)"
    participant API as "Backend (REST + STOMP + BattleService)"

    Host->>API: "POST /api/battle/rooms (creates K7M2P9, host ready=true)"
    Guest->>API: "POST /api/battle/rooms/K7M2P9/join"
    Host->>API: "Open /ws, CONNECT (JWT), SUBSCRIBE room and user queues"
    Guest->>API: "Open /ws, CONNECT (JWT), SUBSCRIBE room and user queues"
    Guest->>API: "STOMP SEND /app/room/K7M2P9/ready {ready: true}"
    API-->>Host: "/topic/room/K7M2P9 READY_CHANGED"
    API-->>Guest: "/topic/room/K7M2P9 READY_CHANGED"

    Host->>API: "STOMP SEND /app/room/K7M2P9/start {excludeQuestionIds}"
    Note over Host,Guest: "Both screens show 3 -> 2 -> 1 countdown while questions load"
    API-->>Host: "MATCH_STARTED -> browser calls joinRoom() for questions"
    API-->>Guest: "MATCH_STARTED -> browser calls joinRoom() for questions"

    Host->>API: "POST /api/battle/rooms/K7M2P9/next {selectedOption: 'B'}"
    API-->>Guest: "PROGRESS_UPDATED (Host answered 1, scores still hidden as 0)"
    Guest->>API: "POST /api/battle/rooms/K7M2P9/next {selectedOption: 'A'}"
    API-->>Host: "MATCH_COMPLETED (+100 pts/correct and unlocked review)"
    API-->>Guest: "MATCH_COMPLETED (+100 pts/correct and unlocked review)"
```

---

## 10. Annotation Cheat Sheet & What to Read Next

| Group | Annotation | What It Means | Used In |
|---|---|---|---|
| **Startup & Setup** | `@SpringBootApplication`, `@EnableScheduling` | Turns on auto-setup and timed `@Scheduled` background jobs | [QuizRoyaleApplication.java](../backend/src/main/java/com/quizroyale/quiz_royale/QuizRoyaleApplication.java) |
| | `@Configuration`, `@Bean` | Marks setup classes and methods that create shared objects | `config/` |
| | `@Value("${key:default}")` | Reads a setting from `.properties` or cloud env vars | `SecurityConfig`, `JwtService`, `WebSocketConfig`, `BattleService`, `DataInitializer` |
| | `@Scheduled`, `@EventListener`, `@PreDestroy` | Runs cleanup timers, listens for socket connect/disconnect, stops timers on shutdown | `PracticeService`, `BattleService` |
| **HTTP Routes** | `@RestController`, `@RequestMapping`, `@Get/@Post/@Put/@DeleteMapping` | Maps URLs to Java methods and returns JSON | 6 HTTP controllers |
| | `@PathVariable`, `@RequestParam`, `@RequestBody`, `@Valid`, `@AuthenticationPrincipal` | Reads URL pieces, query params, validated JSON, and the logged-in `User` | 6 HTTP controllers |
| **Errors** | `@RestControllerAdvice`, `@ExceptionHandler` | Turns exceptions into clean JSON error replies | [GlobalExceptionHandler.java](../backend/src/main/java/com/quizroyale/quiz_royale/config/GlobalExceptionHandler.java) |
| **WebSockets** | `@EnableWebSocketMessageBroker`, `@Controller`, `@MessageMapping`, `@DestinationVariable`, `@Payload`, `@SendTo`, `@SendToUser`, `@MessageExceptionHandler` | Sets up `/ws` + STOMP destinations and handles live message errors | `WebSocketConfig`, `BattleWebSocketController`, `WebSocketPingController` |
| **Database** | `@Entity`, `@Table`, `@Id`, `@GeneratedValue`, `@Column`, `@Enumerated`, `@ManyToOne`, `@OneToMany`, `@OrderBy`, `@UniqueConstraint`, `@EntityGraph`, `@Query`, `@Modifying`, `@Transactional` | Links Java classes to SQL tables, sets rules, runs queries, and groups writes safely | `entities/`, `repositories/`, `services/` |

### Next Guides
- **[01 — Backend Architecture & Startup](01-ARCHITECTURE-AND-FLOW.md)**
- **[02 — Database Tables & Queries](02-DATABASE-ERD.md)**
- **[03 — API & WebSocket Reference](03-API-AND-WEBSOCKET-REFERENCE.md)**
- **[04 — Frontend & TypeScript Guide](04-FRONTEND-AND-REALTIME-GUIDE.md)**
- **[05 — Testing, Docker & Deployment](05-DEPLOYMENT-GUIDE.md)**
- **[06 — Practice & Battle Deep Dive](06-REALTIME-PRACTICE-AND-BATTLE-DEEP-DIVE.md)**
