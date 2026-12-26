# 01 — Backend Architecture, Startup, Security & CSV Import

> **What this guide covers:** How the Spring Boot backend (`backend/`) is organized, how it boots up from `main()` to port `8080`, how login security and WebSocket authentication work, how uploaded CSV files are read, and how errors are turned into clean JSON.
>
> Written in short, plain sentences with **no analogies**. Previous: [00 — Beginner Guide](./00-BEGINNER-SPRINGBOOT-AND-WEBSOCKETS.md) · Next: [02 — Database Tables & Queries](./02-DATABASE-ERD.md)

---

## Table of Contents

1. [How the Backend Is Organized (4 Layers)](#1-how-the-backend-is-organized-4-layers)
2. [6 Startup Steps (`main()` to Port `8080`)](#2-6-startup-steps-main-to-port-8080)
3. [Gradle Build Files (`settings.gradle` & `build.gradle`)](#3-gradle-build-files-settingsgradle--buildgradle)
4. [Settings Files (`application.properties` vs `application-prod.properties`)](#4-settings-files-applicationproperties-vs-application-prodproperties)
5. [Database URL Fixer & HTTP Login Check (`DatabaseUrlConfig` + `SecurityConfig`)](#5-database-url-fixer--http-login-check-databaseurlconfig--securityconfig)
6. [Creating & Checking Login Tokens (`JwtService.java`)](#6-creating--checking-login-tokens-jwtservicejava)
7. [Live WebSocket Setup & Login Check (`WebSocketConfig.java`)](#7-live-websocket-setup--login-check-websocketconfigjava)
8. [The 3 Main Flows (Auth, Solo Practice, Live Battle)](#8-the-3-main-flows-auth-solo-practice-live-battle)
9. [Startup Seeding & CSV Upload (`DataInitializer` + `QuestionImportService`)](#9-startup-seeding--csv-upload-datainitializer--questionimportservice)
10. [Clean JSON Error Replies (`GlobalExceptionHandler.java`)](#10-clean-json-error-replies-globalexceptionhandlerjava)
11. [Things That Will Break If You Change Them](#11-things-that-will-break-if-you-change-them)

---

## 1. How the Backend Is Organized (4 Layers)

```mermaid
flowchart TB
    Browser["Browser (React App)"] --> REST["REST requests (/api/*)"]
    Browser --> WS["WebSocket (/ws)"]

    subgraph Backend["Spring Boot Backend (:8080)"]
        SEC["SecurityConfig (checks CORS and JWT token)"]
        WSC["WebSocketConfig (checks origin and STOMP JWT)"]
        CTRL["Controllers (8 files: receive requests)"]
        SVC["Services (6 classes + PasswordPolicy: app rules)"]
        BRK["SimpleBroker (sends live updates to /topic and /queue)"]
        REPO["Repositories (8 files: SQL read and write)"]

        SEC --> CTRL
        WSC --> CTRL
        CTRL --> SVC
        SVC --> REPO
        SVC --> BRK
    end

    REST --> SEC
    WS --> WSC
    REPO --> DB["Database (H2 local / PostgreSQL online)"]
```

Every folder inside `backend/src/main/java/com/quizroyale/quiz_royale/` has one clear job:

| Folder | What It Does | What We Keep Out of It |
|---|---|---|
| **`config/`** (`6` files) | Sets up database URL fixing, security, WebSockets, starter data, and error JSON. | Quiz scoring or room rules. |
| **`controllers/`** (`8` files) | Receives HTTP/STOMP requests, checks input format (`@Valid`), calls a service, and returns JSON. | Direct database queries. |
| **`services/`** (`7` files) | Holds all game rules, timers, locks, password checks, CSV parsing, and cleanup jobs. | Returning raw database entities containing passwords or right answers. |
| **`entities/` & `repositories/`** (`9` + `8` files) | Defines the 9 SQL tables and the queries that read and write them. | HTTP code or WebSocket sending. |

---

## 2. 6 Startup Steps (`main()` to Port `8080`)

When you run `.\gradlew.bat bootRun` (local) or `java -jar app.jar` (Docker), Spring Boot runs these steps in order:

1. **Start Java:** [QuizRoyaleApplication.java](../backend/src/main/java/com/quizroyale/quiz_royale/QuizRoyaleApplication.java#L1-L15) calls `SpringApplication.run(...)`. `@EnableScheduling` turns on timed cleanup tasks.
2. **Load settings:** Reads [application.properties](../backend/src/main/resources/application.properties). If `SPRING_PROFILES_ACTIVE=prod` is set, [application-prod.properties](../backend/src/main/resources/application-prod.properties) overrides matching keys.
3. **Fix DB URL & open database pool:** [DatabaseUrlConfig.java](../backend/src/main/java/com/quizroyale/quiz_royale/config/DatabaseUrlConfig.java) cleans up cloud PostgreSQL URLs before HikariCP opens database connections. Then Hibernate creates or updates all `9` tables.
4. **Create app classes:** Spring creates the 8 repositories, 6 services (`BattleService` creates `1024` room locks and `8` background timer threads), security rules, WebSocket rules, and 8 controllers.
5. **Seed starter data:** [DataInitializer.java](../backend/src/main/java/com/quizroyale/quiz_royale/config/DataInitializer.java#L20-L58) checks the admin password (required to be strong in production), creates the `ADMIN` account if missing, and loads `1,000` questions from [questions-seed.csv](../backend/src/main/resources/data/questions-seed.csv) **only when `app.seed.questions=true` and the `questions` table is empty**.
6. **Start listening:** Tomcat opens port `8080` (or `$PORT` in the cloud). `GET /api/auth/health` now returns `200 {"status":"UP"}`.

---

## 3. Gradle Build Files (`settings.gradle` & `build.gradle`)

- **[backend/settings.gradle](../backend/settings.gradle#L1):** Sets `rootProject.name = 'quiz-royale'`, which names the built file `quiz-royale-0.0.1-SNAPSHOT.jar`.
- **[backend/build.gradle](../backend/build.gradle#L1-L45):**

| Lines | What It Sets | Why It Is There |
|---|---|---|
| `1–5` | Spring Boot `4.2.0` and dependency management plugin | Lets us run `bootRun`, `bootJar`, and keeps library versions compatible. |
| `7–8` | `group` and `version = '0.0.1-SNAPSHOT'` | Matches the `*-SNAPSHOT.jar` file copied inside `backend/Dockerfile`. |
| `10–14` | `JavaLanguageVersion.of(25)` | Uses Java 25 everywhere. |
| `21` | `spring-boot-starter-data-jpa` | Hibernate, JPA, and database connection pooling (HikariCP). |
| `22` | `spring-boot-starter-security` | Login filter, CORS support, and BCrypt password hashing. |
| `23` | `spring-boot-starter-validation` | Input checks like `@Valid`, `@NotBlank`, `@Min`, `@Max`, `@Email`, `@Pattern`. |
| `24` | `spring-boot-starter-webmvc` | Tomcat web server, REST controllers, JSON conversion, and file uploads. |
| `25` | `spring-boot-starter-websocket` | `/ws` connections, STOMP messaging, and `SimpleBroker`. |
| `26` | `developmentOnly 'spring-boot-devtools'` | Auto-restarts locally when you save; removed from production builds. |
| `27, 35` | `runtimeOnly` PostgreSQL and H2 drivers | Keeps our code independent from one specific database vendor. |
| `28–33` | Test libraries + JUnit Platform | Runs all `88` tests across `16` suites. |
| `38–40` | `jjwt` `0.12.6` (`api`, `impl`, `jackson`) | Creates and verifies JWT login tokens. |

---

## 4. Settings Files (`application.properties` vs `application-prod.properties`)

### Local Dev: [application.properties](../backend/src/main/resources/application.properties#L1-L71)

| Lines | Setting | Simple Meaning |
|---|---|---|
| `4` | `spring.application.name=quiz-royale` | App name shown in logs. |
| `10–13` | `jdbc:h2:mem:quiz_royale;DB_CLOSE_DELAY=-1` | Runs a temporary database in RAM so you need no install. `DB_CLOSE_DELAY=-1` stops it from wiping while the app is still running. |
| `22` | `ddl-auto=create-drop` | Creates fresh tables on start and drops them on stop. |
| `23` | `open-in-view=false` | Frees each database connection right when the service method finishes. |
| `26–27` | `show-sql=true`, `format_sql=true` | Prints SQL queries in the terminal so you can see what runs. |
| `33–35` | `server.port=8080`, max upload `5MB` | Server port and maximum CSV file size. |
| `41–42` | `DEBUG` / `TRACE` logging | Shows extra details locally. |
| `49–51` | `jwt.secret`, `jwt.expiration-ms=86400000` | Dev signing key and `24`-hour token lifetime. |
| `57–61` | `admin` / `admin123`, `enforce-strong-password=false`, `seed.questions=true` | Easy local admin login + auto-loads `1,000` starter questions. |
| `65` | `app.cors.allowed-origins` | Allows `http://localhost:5173` and `http://localhost:3000`. |
| `70–71` | `disconnect-grace-seconds=30`, `cleanup.interval-ms=900000` | `30`-second reconnect window and `15`-minute cleanup interval. |

### Production: [application-prod.properties](../backend/src/main/resources/application-prod.properties#L1-L44)

| Lines | Setting / Env Var | What Changes Online |
|---|---|---|
| `9–12` | `${DB_URL}`, `${DB_USER}`, `${DB_PASSWORD}` | Connects to real PostgreSQL instead of H2. |
| `16–19` | `ddl-auto=${JPA_DDL_AUTO:update}`, `show-sql=false` | Keeps saved data across restarts and stops printing SQL to logs. |
| `22–24` | `server.port=${PORT:8080}`, max upload `5MB` | Uses the port assigned by Render or Railway. |
| `27` | `jwt.secret=${JWT_SECRET}` | **No default value.** Server refuses to start if you forget to set it. |
| `28` | `jwt.expiration-ms=${JWT_EXPIRATION_MS:86400000}` | `24`-hour token lifetime by default. |
| `31–34` | `ADMIN_USERNAME`, `ADMIN_EMAIL`, `ADMIN_PASSWORD`, `ENFORCE_STRONG_ADMIN_PASSWORD=true` | **No default password.** Blocks weak admin passwords on startup. |
| `37` | `SEED_QUESTIONS=false` | Starts with `0` questions by default so admins can upload their own CSV (set `true` once if you want the `1,000` starter rows). |
| `40` | `CORS_ALLOWED_ORIGINS` | Your live Vercel frontend URL (no trailing `/`). |
| `43–44` | `BATTLE_DISCONNECT_GRACE_SECONDS`, `CLEANUP_INTERVAL_MS` | Defaults to `30` seconds and `15` minutes. |

---

## 5. Database URL Fixer & HTTP Login Check (`DatabaseUrlConfig` + `SecurityConfig`)

### 5.1 Fixing Cloud PostgreSQL URLs ([DatabaseUrlConfig.java](../backend/src/main/java/com/quizroyale/quiz_royale/config/DatabaseUrlConfig.java#L1-L80) & [PostgresUrlNormalizer.java](../backend/src/main/java/com/quizroyale/quiz_royale/config/PostgresUrlNormalizer.java#L1-L125))

**The problem:** Cloud databases (Neon, Render, Supabase, Railway) give you URLs like:
`postgresql://myuser:mypass@db-host.neon.tech/neondb?sslmode=require`

Java's PostgreSQL driver crashes on that format. It expects `jdbc:postgresql://db-host.neon.tech/neondb?sslmode=require`, with the username and password passed separately.

**What our code does:**
- `DatabaseUrlConfig` runs right before HikariCP connects to the database.
- It passes `DB_URL` to `PostgresUrlNormalizer.normalize(...)`:

```java
// PostgresUrlNormalizer.java (Lines 54-77)
String afterScheme = trimmed.substring(authorityStart);
int pathStart = findAuthorityEnd(afterScheme);
String authority = afterScheme.substring(0, pathStart);
String suffix = afterScheme.substring(pathStart);

int atIndex = authority.lastIndexOf('@');
if (atIndex < 0) {
    return new NormalizedJdbcUrl(JDBC_POSTGRES_PREFIX + authority + suffix, null, null);
}
String userInfo = authority.substring(0, atIndex);
String hostAndPort = authority.substring(atIndex + 1);
return new NormalizedJdbcUrl(JDBC_POSTGRES_PREFIX + hostAndPort + suffix, username, password);
```

Line-by-line:
- Removes `postgresql://` or `postgres://` and puts `jdbc:postgresql://` in front.
- Looks for the **last** `@` sign (`lastIndexOf('@')`) so passwords that contain an `@` symbol still split cleanly.
- Pulls out the username and password before `@`, and keeps the host + database path after `@`.
- Leaves non-PostgreSQL URLs (like `jdbc:h2:...`) untouched.
- Uses a small custom `%XX` decoder (`Lines 103–124`) instead of Java's `URLDecoder`, because `URLDecoder` mistakenly turns `+` signs in passwords into spaces.
- `DatabaseUrlConfig` only fills in extracted credentials when `DB_USER` / `DB_PASSWORD` were not explicitly set (`Lines 67–79`), and never logs passwords.

### 5.2 HTTP Login & Role Check ([SecurityConfig.java](../backend/src/main/java/com/quizroyale/quiz_royale/config/SecurityConfig.java#L1-L162))

```mermaid
flowchart LR
    IN["Incoming HTTP request"] --> H{"Has Bearer token?"}
    H -- "No" --> ROUTE{"Public route?"}
    H -- "Yes" --> VAL["Check token in JwtService"]
    VAL -- "Invalid or expired" --> ROUTE
    VAL -- "Valid username" --> DB["Load User from database"]
    DB -- "Found" --> CTX["Mark request as logged in with role"]
    CTX --> ROLE{"Allowed for this URL?"}
    DB -- "Not found" --> ROUTE
    ROUTE -- "Yes" --> CTRL["Run Controller"]
    ROUTE -- "No" --> E401["Return 401 JSON"]
    ROLE -- "Yes" --> CTRL
    ROLE -- "No" --> E403["Return 403 JSON"]
```

What each part of `SecurityConfig.java` does:
- **CORS (`Lines 47–60, 105–116`):** Splits `app.cors.allowed-origins` by comma and allows those frontend URLs to call our API (`OPTIONS` preflight requests run *before* login checks). Uses `setAllowedOriginPatterns` because Spring requires it when `allowCredentials(true)` is enabled.
- **No cookies/sessions (`Lines 66–71`):** Turns off CSRF, form login, HTTP Basic, and server `HttpSession` because every request sends its own `Authorization: Bearer <token>` header.
- **Clean JSON errors (`Lines 72–77, 94–103`):** Returns `{ timestamp, status, error, message }` JSON for `401` and `403` errors instead of blank pages.
- **URL rules checked top-to-bottom (`Lines 78–88`):**
  1. `/api/auth/health`, `/api/auth/register`, `/api/auth/login` -> anyone (`permitAll`).
  2. `/api/auth/logout` -> **must be logged in** *(placed above `/api/auth/**` so logout knows who is signing out)*.
  3. `/api/auth/**` -> anyone.
  4. `/ws/**` -> allowed here *(the WebSocket login check happens inside `WebSocketConfig` right after connecting)*.
  5. `/api/admin/**` -> `ADMIN` only.
  6. `/api/users/me` -> **any logged-in user** *(placed above `/api/users/**` so players can load their own profile)*.
  7. `/api/users/**` -> `ADMIN` only.
  8. Everything else -> must be logged in.
- **`JwtAuthenticationFilter` (`Lines 89, 123–161`):** Reads `Authorization: Bearer ...`, checks the token via `JwtService`, loads `User` from the database, and attaches the user + role to the current request. Created with `new JwtAuthenticationFilter()` (not `@Component`) so Spring does not run it twice.
- **`BCryptPasswordEncoder` (`Line 120`):** Shared password hasher injected into `UserService` and `DataInitializer`.

---

## 6. Creating & Checking Login Tokens (`JwtService.java`)

In [JwtService.java](../backend/src/main/java/com/quizroyale/quiz_royale/services/user/JwtService.java#L1-L89):

- **`Lines 19–37` (`getSigningKey`):** Reads `jwt.secret` (Base64 text, decoded into raw bytes so any key works safely in `.properties` and cloud env vars) and stores the signing key in `cachedSigningKey` marked `volatile` so all threads share it safely.
- **`Lines 39–51` (`generateToken`):** Builds a token containing:
  - `sub` = `username`
  - `userId` and `role`
  - `iat` = current time
  - `exp` = current time + `24` hours (`86400000ms`)
  - Signed with the secret key so edits invalidate the token.
- **`Lines 61–79` (`extractUsernameIfValid`):** Verifies the signature and expiry date. If the token is fake, broken, or expired, it catches the error and returns `null` cleanly instead of crashing with a `500` error.

---

## 7. Live WebSocket Setup & Login Check (`WebSocketConfig.java`)

[WebSocketConfig.java](../backend/src/main/java/com/quizroyale/quiz_royale/config/WebSocketConfig.java#L1-L116):

```mermaid
sequenceDiagram
    participant C as "Browser"
    participant SEC as "SecurityConfig (/ws allowed)"
    participant WS as "WebSocketConfig (checks Origin)"
    participant INT as "JwtStompAuthInterceptor"
    participant BRK as "SimpleBroker (/topic and /queue)"
    participant CTRL as "BattleWebSocketController"

    C->>SEC: "GET /ws (asks to switch to WebSocket)"
    SEC->>WS: "Checks Origin is in allowedOrigins"
    WS-->>C: "101 Switching Protocols (connection stays open)"
    C->>INT: "STOMP CONNECT + Authorization Bearer token"
    Note over INT: "Line 77 edits the live message headers, verifies token, saves User"
    INT-->>C: "CONNECTED"
    C->>INT: "SUBSCRIBE /topic/room/K7M2P9 and /user/queue/errors"
    INT->>BRK: "User is attached -> save subscription"
    C->>INT: "SEND /app/room/K7M2P9/ready {ready: true}"
    INT->>CTRL: "Runs toggleReady()"
    CTRL->>BRK: "Broadcasts READY_CHANGED to /topic/room/K7M2P9"
```

- **`registerStompEndpoints` (`Lines 47–52`):** Exposes `/ws` and checks `setAllowedOriginPatterns` so other websites cannot hijack a player's WebSocket connection.
- **`configureMessageBroker` (`Lines 54–62`):**
  - `/topic` and `/queue` -> handled in memory by `SimpleBroker` (`/topic` sends to everyone subscribed; `/queue` sends private replies).
  - `/app` -> messages sent to `/app/...` go to our `@MessageMapping` controller methods.
  - `/user` -> lets `convertAndSendToUser` route `/user/queue/...` replies to one specific logged-in user.
- **`JwtStompAuthInterceptor` (`Lines 73–115`):**

```java
// WebSocketConfig.java (Lines 76-113)
StompHeaderAccessor accessor = MessageHeaderAccessor.getAccessor(message, StompHeaderAccessor.class);
if (StompCommand.CONNECT.equals(accessor.getCommand())) {
    String token = authHeader.substring(7);
    String username = jwtService.extractUsernameIfValid(token);
    User user = userRepository.findByUsername(username).orElse(null);
    // If header, token, or user is invalid, throws MessageDeliveryException
    UsernamePasswordAuthenticationToken authToken = new UsernamePasswordAuthenticationToken(
            user, null, Collections.singletonList(new SimpleGrantedAuthority("ROLE_" + user.getRole().name()))
    );
    accessor.setUser(authToken);
} else if (StompCommand.SEND.equals(accessor.getCommand())
        || StompCommand.SUBSCRIBE.equals(accessor.getCommand())) {
    if (accessor.getUser() == null) {
        throw new MessageDeliveryException(message, "Unauthenticated STOMP session");
    }
}
```
Line-by-line:
- **Line 77:** Uses `MessageHeaderAccessor.getAccessor(...)` so we edit the real message directly (calling `StompHeaderAccessor.wrap(...)` would edit a copy and lose the logged-in user!).
- **`CONNECT`:** Checks `"Bearer "`, verifies JWT, loads `User`, and attaches that user to the WebSocket session.
- **`SEND` / `SUBSCRIBE`:** Blocks any message sent on a connection without a logged-in user.

---

## 8. The 3 Main Flows (Auth, Solo Practice, Live Battle)

### Flow A: Accounts & 4-Layer Password Check
[PasswordPolicy.java](../backend/src/main/java/com/quizroyale/quiz_royale/services/user/PasswordPolicy.java#L14-L39) requires 8–128 characters, uppercase, lowercase, a number, a special character, and no spaces. We enforce it in 4 places:
1. **Browser checklist:** Live indicators in [AuthPage.tsx](../frontend/src/pages/AuthPage.tsx#L9-L25).
2. **Request validation:** `@Pattern` in [RegisterRequest.java](../backend/src/main/java/com/quizroyale/quiz_royale/dto/user/RegisterRequest.java#L19).
3. **Service rule:** [UserService.java](../backend/src/main/java/com/quizroyale/quiz_royale/services/user/UserService.java#L35) also blocks passwords that contain the user's username (`3+` characters).
4. **Production startup check:** [DataInitializer.java](../backend/src/main/java/com/quizroyale/quiz_royale/config/DataInitializer.java#L33-L37) refuses weak `ADMIN_PASSWORD` values in production.

Registration always creates a `PLAYER` account (`RegisterRequest` has no role field). On the frontend, `AuthContext` saves the `24h` token in `localStorage['qr_jwt_token']`, deletes it automatically if expired, and clears seen-question IDs on expiry or logout.

### Flow B: Solo Practice
1. Clicking Start plays the `3 -> 2 -> 1` overlay ([MatchCountdownOverlay.tsx](../frontend/src/components/MatchCountdownOverlay.tsx)) while calling `POST /api/practice/start` with `excludeQuestionIds` from `sessionStorage`.
2. `PracticeService` deletes old `COMPLETED` sessions for that user, picks unseen questions first, copies them into `practice_questions`, sets `sessionDeadline` (`TIMED` mode), and hides `score` (`0`), `correctOption` (`null`), and `review` (`[]`).
3. Clicking `Next Question` jumps right to the next card in memory while `useSerializedStepQueue` saves `POST /api/practice/{id}/next` in the background. When the last question finishes (or time ends), answers and explanations unlock. Permanent stats stay in `user_category_stats`.

### Flow C: Live Multiplayer Battle
1. `POST /api/battle/rooms` creates a `6`-character room code (skipping lookalike characters `0`, `O`, `1`, `I`).
2. Players join with `POST /join`, open `/ws`, toggle Ready via STOMP (`/app/room/{code}/ready`, with REST fallback), and the host starts via `/start` (passing `excludeQuestionIds`). Everyone sees the `3 -> 2 -> 1` countdown.
3. Every change to a room runs inside its room lock (`lockFor(code)`) with `TransactionTemplate` saving **before** unlocking, then sends STOMP updates **after** unlocking.
4. Players move independently with `POST /next`, earn `+100` points per right answer (hidden as `0` until finish), and get a `30`-second reconnect grace window if disconnected (details in [06 — Practice & Battle Deep Dive](06-REALTIME-PRACTICE-AND-BATTLE-DEEP-DIVE.md)).

---

## 9. Startup Seeding & CSV Upload (`DataInitializer` + `QuestionImportService`)

```mermaid
flowchart LR
    UI["AdminPage.tsx (uploads .csv file)"] --> API["apiFetch (skips JSON header for FormData)"]
    API --> LIMIT["Spring upload limit: 5 MB"]
    LIMIT -- "Over 5 MB" --> E413["413 JSON error"]
    LIMIT -- "Missing file" --> E400["400 JSON error"]
    LIMIT --> CTRL["AdminQuestionController (/import)"]
    CTRL --> SVC["QuestionImportService (parses and checks duplicates)"]
    SVC --> DB["Saves valid rows in one batch"]
```

- **[DataInitializer.java](../backend/src/main/java/com/quizroyale/quiz_royale/config/DataInitializer.java#L1-L59):** Creates the `ADMIN` account only if neither the username nor email already exists (`Line 39`). Loads `1,000` starter questions from `classpath:data/questions-seed.csv` only if `app.seed.questions=true` and `questions` is empty (`Line 49`).
- **[QuestionImportService.java](../backend/src/main/java/com/quizroyale/quiz_royale/services/question/QuestionImportService.java#L1-L293):**
  - **BOM-safe header check (`Lines 70–72`):** Microsoft Excel often adds an invisible Byte Order Mark (`\uFEFF`) at the start of a CSV file, turning `questionText` into `\uFEFFquestionText` and breaking header checks. The importer strips a leading `\uFEFF` automatically.
  - **Single-query duplicate detection (`Line 60`):** Calls `findAllLowercaseQuestionTexts()` once to load all existing lowercase question texts into a `HashSet` (`seenKeys`) instead of running `1` SQL query per row (`N` queries). Every uploaded row (and duplicates inside the same CSV) is checked in memory in `O(1)` time.
  - **Quote-safe parsing (`parseCsvLine`, `Lines 255–292`):** A simple `line.split(",")` breaks text like `"Atomicity, Consistency"`. `parseCsvLine` walks one character at a time tracking whether it is inside quotes (`inQuotes`), preserves commas inside quotes, converts `""` to `"`, and flags unclosed quotes as `"Malformed CSV quotes"`.
  - **Accepts friendly category names (`Lines 213–241`):** Accepts `"C++"`, `"OS"`, `"OOP"`, `"CN"`, `"NETWORKS"`, `"SYS_DESIGN"`, `"DB"`, and `"DATABASES"`. Bad rows are listed in `invalidRows` while good rows are saved together with `saveAll` (`Lines 158–160`).

---

## 10. Clean JSON Error Replies (`GlobalExceptionHandler.java`)

[GlobalExceptionHandler.java](../backend/src/main/java/com/quizroyale/quiz_royale/config/GlobalExceptionHandler.java#L1-L89) catches errors from any REST controller and formats them consistently as `{ timestamp, status, error, message, errors? }`:

| Lines | Method | When It Runs |
|---|---|---|
| `21–29` | `handleResponseStatusException` | Errors thrown by our services (`400`, `401`, `403`, `404`, `409`, `500`). |
| `31–38` | `handleValidationErrors` | `@Valid` input errors (`400` + `"errors": { field: message }`). |
| `40–47` | `handleUnreadableJson` | Broken JSON or unknown enum word (`400`). |
| `49–53` | `handleTypeMismatch` | Wrong type in URL, like `/api/practice/abc` (`400`). |
| `55–62` | `handleMissingPart` | CSV upload missing the `"file"` field (`400`). |
| `64–72` | `handleMaxUploadSize` | CSV file larger than `5 MB` (`413`). |

*(Live WebSocket errors inside `@MessageMapping` methods are caught separately in [BattleWebSocketController.java Lines 50–59](../backend/src/main/java/com/quizroyale/quiz_royale/controllers/battle/BattleWebSocketController.java#L50-L59) and sent only to that user on `/user/queue/errors`.)*

---

## 11. Things That Will Break If You Change Them

| Setting / Code | File Line | What Breaks If You Remove It |
|---|---|---|
| `open-in-view=false` | [application.properties#L23](../backend/src/main/resources/application.properties#L23) | Slow user connections tie up free cloud database connections. |
| `DB_CLOSE_DELAY=-1` | [application.properties#L10](../backend/src/main/resources/application.properties#L10) | Local H2 wipes all tables if idle connections reach zero. |
| No default on `${JWT_SECRET}` & `${ADMIN_PASSWORD}` | [application-prod.properties#L27](../backend/src/main/resources/application-prod.properties#L27) | Production could accidentally launch with weak public defaults. |
| `/api/users/me` above `/api/users/**` | [SecurityConfig.java#L85-L86](../backend/src/main/java/com/quizroyale/quiz_royale/config/SecurityConfig.java#L85-L86) | Normal players get `403` when loading their own profile. |
| `new JwtAuthenticationFilter()` (no `@Component`) | [SecurityConfig.java#L89](../backend/src/main/java/com/quizroyale/quiz_royale/config/SecurityConfig.java#L89) | Filter runs twice on every request. |
| `/ws/**` `.permitAll()` | [SecurityConfig.java#L83](../backend/src/main/java/com/quizroyale/quiz_royale/config/SecurityConfig.java#L83) | Browsers cannot open the initial WebSocket connection at all. |
| `MessageHeaderAccessor.getAccessor(...)` | [WebSocketConfig.java#L77](../backend/src/main/java/com/quizroyale/quiz_royale/config/WebSocketConfig.java#L77) | `.wrap(...)` loses the logged-in user on later STOMP messages. |
| `TransactionTemplate` inside `synchronized(lock)` | [BattleService.java#L499-L570](../backend/src/main/java/com/quizroyale/quiz_royale/services/battle/BattleService.java#L499-L570) | Method-level `@Transactional` unlocks before saving, letting two threads read stale scores. |
