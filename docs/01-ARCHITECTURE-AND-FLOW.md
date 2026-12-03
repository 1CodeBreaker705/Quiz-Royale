# 01 — How the Backend Starts, Checks Logins, Seeds Questions & Handles CSV Uploads

> **What this guide covers:** Every configuration file, startup step, login/permission filter, JWT token helper, live WebSocket door, starter data seed, CSV upload pipeline, and error formatter inside `backend/` — explained in simple, everyday language with zero unexplained terms.

---

## Table of Contents
1. [Full System Map & How Folders Divide Work](#1-full-system-map--how-folders-divide-work)
2. [What Happens When You Run the Server (`main()` to Port `8080`)](#2-what-happens-when-you-run-the-server-main-to-port-8080)
3. [Gradle Settings Line-by-Line (`settings.gradle` & `build.gradle`)](#3-gradle-settings-line-by-line-settingsgradle--buildgradle)
4. [Dev vs. Production Settings (`application.properties` & `application-prod.properties`)](#4-dev-vs-production-settings-applicationproperties--application-prodproperties)
5. [App Entry Point & Security Firewall (`QuizRoyaleApplication` & `SecurityConfig`)](#5-app-entry-point--security-firewall-quizroyaleapplication--securityconfig)
6. [How Login Tokens Work (`JwtService.java`)](#6-how-login-tokens-work-jwtservicejava)
7. [How Live WebSocket Connections & Login Work (`WebSocketConfig.java`)](#7-how-live-websocket-connections--login-work-websocketconfigjava)
8. [Step-by-Step App Flows (Login, Solo Practice & Live Battle)](#8-step-by-step-app-flows-login-solo-practice--live-battle)
9. [Startup Database Seeding & Admin CSV Upload Pipeline](#9-startup-database-seeding--admin-csv-upload-pipeline)
10. [How Errors Become Clean JSON (`GlobalExceptionHandler.java`)](#10-how-errors-become-clean-json-globalexceptionhandlerjava)
11. ["What Breaks If You Remove This?" — Quick Safety Guide](#11-what-breaks-if-you-remove-this--quick-safety-guide)

---

## 1. Full System Map & How Folders Divide Work

```mermaid
flowchart TB
    subgraph Browser["Browser Client (React 19 + TypeScript + Vite 6 + Tailwind v4)"]
        UI["6 UI Pages + AuthContext + ThemeContext"]
        REST["services/api.ts (fetch + Bearer JWT)"]
        WSCLIENT["services/useBattleSocket.ts (@stomp/stompjs)"]
        UI --> REST
        UI --> WSCLIENT
    end

    subgraph Proxy["Routing Layer (Depends on Environment)"]
        P_DEV["Local Dev: Vite :5173<br/>/api -> :8080 | /ws (ws:true) -> :8080"]
        P_CLOUD["Cloud (Vercel -> Backend Docker): Direct HTTPS/WSS<br/>VITE_API_BASE_URL + CORS_ALLOWED_ORIGINS"]
    end

    REST --> Proxy
    WSCLIENT --> Proxy

    subgraph Backend["Spring Boot 4.2 Server (Java 25 + Embedded Tomcat :8080)"]
        direction TB
        subgraph SecPipeline["HTTP Security Checks (SecurityConfig)"]
            CORS["1. CorsFilter"]
            JWTF["2. JwtAuthenticationFilter<br/>(OncePerRequestFilter)"]
            AUTHZ["3. authorizeHttpRequests<br/>(/api/auth & /ws permitAll, /api/admin ADMIN)"]
            CORS --> JWTF --> AUTHZ
        end

        subgraph StompEngine["Live Message Engine (WebSocketConfig)"]
            WSEND["/ws Door (Origin Checked)"]
            STOMPIN["clientInboundChannel + JwtStompAuthInterceptor<br/>(Checks JWT on CONNECT, enforces user on SEND/SUB)"]
            BROKER["SimpleBroker (/topic rooms, /queue private)"]
            USERDEST["/user Private Delivery"]
            WSEND --> STOMPIN
            STOMPIN --> BROKER
            STOMPIN --> USERDEST
        end

        subgraph AppLayers["MVC & Business Logic"]
            CTRL["8 Controllers (6 REST + 2 STOMP)<br/>@Valid Rule Checks + @RestControllerAdvice"]
            SVC["6 Spring Services + PasswordPolicy<br/>(User, Jwt, Question, Import, Practice, Battle)<br/>BattleService: 256 Per-Room Locks + 4-Thread Scheduler + TransactionTemplate"]
            REPO["8 Spring Data JPA Repositories"]
            CTRL --> SVC --> REPO
        end

        AUTHZ --> CTRL
        STOMPIN --> CTRL
        SVC --> BROKER
        SVC --> USERDEST
    end

    Proxy --> SecPipeline
    Proxy --> WSEND

    subgraph DB["Database Layer (HikariCP + Hibernate, open-in-view=false)"]
        H2[("H2 In-Memory<br/>(Dev & Tests: create-drop)")]
        PG[("PostgreSQL 16<br/>(Prod Profile: update)")]
    end

    REPO --> DB
```

### How Backend Folders Divide Responsibility
Each folder in `backend/src/main/java/com/quizroyale/quiz_royale/` has one clear job:
1. **`config/`**: Startup setup only (PostgreSQL JDBC URL normalization, URL firewall rules, cross-domain permission `CORS`, live `/ws` WebSockets, starter data seeding, clean error JSON formatting). No quiz rules live here.
2. **`controllers/`**: Entry doors for HTTP and WebSockets. Reads JSON into `@Valid` `record` shapes, gets the logged-in user (`@AuthenticationPrincipal User` or STOMP `Principal`), calls `@Service`, and returns JSON. Controllers never talk directly to SQL.
3. **`services/`**: All real rules live here — saving safely in SQL transactions (`@Transactional` or `TransactionTemplate`), checking permissions, checking server deadlines, awarding scores (`+1` practice / `+100` battle), and locking battle rooms. Converts DB rows into safe `record` shapes before returning.
4. **`repositories/` & `entities/`**: SQL table definitions and database searches (`User`, `Question`, `PracticeSession`, `PracticeQuestion`, `UserCategoryStats`, `BattleRoom`, `BattleParticipant`, `BattleQuestion`, `BattleAnswer`).

---

## 2. What Happens When You Run the Server (`main()` to Port `8080`)

When you run `.\gradlew.bat bootRun` (or `java -jar app.jar` in Docker), Java runs these six steps in order:

1. **Java starts `main()`:** [QuizRoyaleApplication.java](../backend/src/main/java/com/quizroyale/quiz_royale/QuizRoyaleApplication.java) calls `SpringApplication.run(...)`.
2. **Load Settings:** Spring reads [application.properties](../backend/src/main/resources/application.properties). If `SPRING_PROFILES_ACTIVE=prod` is turned on, [application-prod.properties](../backend/src/main/resources/application-prod.properties) overrides matching settings (switching to PostgreSQL, turning off SQL terminal logs, and requiring real production passwords).
3. **Prepare Database Tables:** [DatabaseUrlConfig.java](../backend/src/main/java/com/quizroyale/quiz_royale/config/DatabaseUrlConfig.java) (using `PostgresUrlNormalizer`) automatically converts `postgres://`, `postgresql://`, or `jdbc:postgresql://user:pass@...` URLs into valid PostgreSQL JDBC syntax if pasted from Neon/Render. HikariCP then opens the database connection pool (`H2` RAM locally; `PostgreSQL` in prod), and Hibernate ensures all 9 `@Entity` SQL tables exist (`create-drop` creates fresh tables every local restart; `update` adds missing columns in prod without erasing data).
4. **Create App Objects in Order (Bottom-Up):**
   - Spring generates working SQL code for all 8 repository interfaces.
   - Builds `JwtService`, `QuestionService`, `QuestionImportService`, `UserService`, `PracticeService`, and `BattleService` (which prepares its `256` room lock objects and starts a `4`-thread background **daemon** timer pool named `battle-scheduler` — scheduled `ScheduledFuture` timers wait in RAM holding `0` threads until a deadline fires, and daemon threads exit cleanly on shutdown; see [00 § 3.5](00-BEGINNER-SPRINGBOOT-AND-WEBSOCKETS.md#35-why-java-needs-room-locks-thread-pools--daemon-threads-synchronized-concurrenthashmap-setdaemontrue-volatile)).
   - Builds `PasswordEncoder` (`BCrypt`), `CorsConfigurationSource`, `SecurityFilterChain`, `WebSocketConfig`, `GlobalExceptionHandler`, and all 8 controllers.
5. **Seed Starter Admin & Local Test Questions:** [DataInitializer.java](../backend/src/main/java/com/quizroyale/quiz_royale/config/DataInitializer.java) creates the configured `ADMIN` user(s) (if missing) and imports all `1,000` curated CS questions (`112` in DSA + `111` each in the other 8 subjects, evenly balanced `37E/37M/37H` with `38E` in DSA and `250` each of `A/B/C/D`) from [questions-seed.csv](../backend/src/main/resources/data/questions-seed.csv) **only when `app.seed.questions=true`** (enabled locally, `false` in production by default) and the `questions` table has `0` rows.
6. **Ready for Traffic:** Built-in Tomcat starts listening on port `8080` (`${PORT:8080}` in prod) with a reusable pool of HTTP worker threads (`10–200` by default) plus an NIO `Poller` watching open WebSocket `/ws` connections without holding idle threads. Opening `GET /api/auth/health` replies `200 {"status":"UP"}`.

---

## 3. Gradle Settings Line-by-Line (`settings.gradle` & `build.gradle`)

- **[backend/settings.gradle](../backend/settings.gradle) (`Line 1`):** `rootProject.name = 'quiz-royale'` names the compiled output file.
- **[backend/build.gradle](../backend/build.gradle) (`Lines 1–45`):**

| Lines | Setting | Why It Is Needed |
|---|---|---|
| `1–5` | `plugins` (`java`, `org.springframework.boot` `4.2.0`, `io.spring.dependency-management` `1.1.7`) | Adds `bootRun` / `bootJar` tasks and automatically keeps sub-library versions matching cleanly |
| `7–8` | `group = 'com.quizroyale'`, `version = '0.0.1-SNAPSHOT'` | Controls the final JAR filename (`quiz-royale-0.0.1-SNAPSHOT.jar`), copied by `backend/Dockerfile` (`COPY --from=builder /app/build/libs/*-SNAPSHOT.jar app.jar`) |
| `10–14` | `java.toolchain { languageVersion = JavaLanguageVersion.of(25) }` | Ensures Gradle compiles for **Java 25** cleanly on any laptop or server |
| `16–18` | `repositories { mavenCentral() }` | Tells Gradle where to download open-source Java packages |
| `21` | `implementation 'org.springframework.boot:spring-boot-starter-data-jpa'` | Installs Hibernate, Spring Data JPA, and HikariCP DB pooling |
| `22` | `implementation 'org.springframework.boot:spring-boot-starter-security'` | Installs login protection filters, role checks, and `BCrypt` password scrambling |
| `23` | `implementation 'org.springframework.boot:spring-boot-starter-validation'` | Enables `@Valid` field validation rules (`@NotBlank`, `@Min`, `@Email`, etc.) |
| `24` | `implementation 'org.springframework.boot:spring-boot-starter-webmvc'` | Installs Tomcat web server, REST routes (`@RestController`), Jackson 3 JSON, and file upload support |
| `25` | `implementation 'org.springframework.boot:spring-boot-starter-websocket'` | Installs `/ws` WebSockets, STOMP channel routing, and server push messaging |
| `26` | `developmentOnly 'spring-boot-devtools'` | Auto-restarts your backend locally when editing Java files; left out of production JARs |
| `27, 35` | `runtimeOnly 'org.postgresql:postgresql'` & `'com.h2database:h2'` | Bundles both DB drivers so local runs use H2 in memory and prod runs use PostgreSQL without editing Java code |
| `28–33` | `testImplementation 'spring-boot-starter-*-test'` + `junit-platform-launcher` | Installs JUnit 5, Mockito, `MockMvc`, `@DataJpaTest`, and `WebSocketStompClient` for running tests |
| `38–40` | `io.jsonwebtoken:jjwt-api/impl/jackson:0.12.6` | Gives `JwtService` the `jjwt` functions to build and check JWT login tokens |
| `43–45` | `tasks.named('test') { useJUnitPlatform() }` | Enables JUnit 5 so `.\gradlew.bat clean test` runs all `91` tests across `16` suites |

---

## 4. Dev vs. Production Settings (`application.properties` & `application-prod.properties`)

### 4.1 Local Settings: [application.properties](../backend/src/main/resources/application.properties) (`Lines 1–71`)

| Lines | Setting & Exact Value | Plain Reason |
|---|---|---|
| `4` | `spring.application.name=quiz-royale` | Sets the app name shown in server console logs (`[quiz-royale]`) |
| `10` | `spring.datasource.url=jdbc:h2:mem:quiz_royale;DB_CLOSE_DELAY=-1` | Starts an in-memory H2 SQL DB with zero setup. `;DB_CLOSE_DELAY=-1` keeps tables alive in RAM even during brief pauses between requests |
| `11–13` | `driver-class-name=org.h2.Driver`, `username=sa`, `password=` | Default H2 login used locally |
| `22` | `spring.jpa.hibernate.ddl-auto=create-drop` | Builds clean empty tables on start and drops them on stop — fresh clean state every dev restart |
| `23` | `spring.jpa.open-in-view=false` | **Important:** Closes the DB connection right after `@Service` finishes instead of keeping it open while sending JSON over HTTP. Prevents slow network users from hogging DB connections and catches hidden lazy-loading bugs early |
| `26–27` | `show-sql=true`, `format_sql=true` | Prints every SQL query nicely in your terminal so you can see what Hibernate does |
| `33–35` | `server.port=8080`, `spring.servlet.multipart.max-file-size=5MB`, `max-request-size=5MB` | Opens Tomcat on `8080` and caps CSV uploads at `5 MB` |
| `41–42` | `logging.level.com.quizroyale=DEBUG`, `org.hibernate.orm.jdbc.bind=TRACE` | Shows helpful debug messages and SQL `?` parameter values while developing locally |
| `49–51` | `jwt.secret=...` (Base64 secret), `jwt.expiration-ms=86400000` | Server signing password (`48` bytes = `384` bits `>= 256` bits minimum) and `24h` token lifespan (`24 * 60 * 60 * 1000`) |
| `57–61` | `app.admin.username=admin`, `email=admin@quizroyale.com`, `password=admin123`, `enforce-strong-password=false`, `app.seed.questions=true` | Local-only default admin credentials (strength check relaxed locally) and `true` flag so H2 auto-loads `1,000` starter test questions |
| `65` | `app.cors.allowed-origins=http://localhost:5173,http://localhost:3000` | Website addresses allowed to call both REST APIs and `/ws` WebSockets |
| `70–71` | `battle.disconnect-grace-seconds=30`, `app.cleanup.interval-ms=900000` | Waits `30s` if a player drops Wi-Fi before removing them, and sweeps expired/abandoned sessions & battle rooms every `15m` (`900000ms`) |

### 4.2 Production Settings: [application-prod.properties](../backend/src/main/resources/application-prod.properties) (`Lines 1–44`)
Turned on whenever `SPRING_PROFILES_ACTIVE=prod` (or `-Dspring.profiles.active=prod`):

| Lines | Setting | What It Changes Safely for Live Hosting |
|---|---|---|
| `9–12` | `DB_URL`, `DB_USER`, `DB_PASSWORD`, `org.postgresql.Driver` | Switches to real **PostgreSQL** (`Neon`, `Supabase`, or your hosting dashboard fills these env vars; `DatabaseUrlConfig` auto-normalizes `postgres://`, `postgresql://`, or `jdbc:postgresql://user:pass@...` URLs cleanly) |
| `16–19` | `ddl-auto=${JPA_DDL_AUTO:update}`, `show-sql=false`, `open-in-view=false`, `PostgreSQLDialect` | Keeps saved user accounts, stats, and questions safe across restarts (`update` never drops tables!), and hides noisy terminal SQL |
| `22–24` | `server.port=${PORT:8080}`, `max-file-size=5MB`, `max-request-size=5MB` | Uses cloud provider's `PORT` and keeps the `5 MB` CSV limit |
| `27` | `jwt.secret=${JWT_SECRET}` | **Has NO default value on purpose!** Refuses to start if you forget `JWT_SECRET` so a public site never accidentally boots with a weak public key |
| `28` | `jwt.expiration-ms=${JWT_EXPIRATION_MS:86400000}` | Configurable JWT lifespan (`24h` default) |
| `31–34` | `ADMIN_USERNAME` (`admin`), `ADMIN_EMAIL`, `app.admin.password=${ADMIN_PASSWORD}`, `app.admin.enforce-strong-password=true` | **`ADMIN_PASSWORD` has NO default value!** Also enforces strong password complexity (`PasswordPolicy`) so weak admin passwords refuse to boot online |
| `37` | `app.seed.questions=${SEED_QUESTIONS:false}` | **Disabled in production by default (`false`)** so Cloud PostgreSQL starts empty and you upload your own questions using Admin Bank's CSV Template |
| `40` | `app.cors.allowed-origins=${CORS_ALLOWED_ORIGINS:...}` | Must match your live frontend HTTPS URL (`https://<app>.vercel.app`) |
| `43–44` | `BATTLE_DISCONNECT_GRACE_SECONDS:30`, `CLEANUP_INTERVAL_MS:900000` | Offline reconnect grace window (seconds) and background stale-room/session cleanup cadence (ms) |

---

## 5. App Entry Point & Security Firewall (`QuizRoyaleApplication` & `SecurityConfig`)

### 5.1 [QuizRoyaleApplication.java](../backend/src/main/java/com/quizroyale/quiz_royale/QuizRoyaleApplication.java) (`Lines 1–15`)
- Holds `@SpringBootApplication` (`Line 7`), `@EnableScheduling` (`Line 8` — runs scheduled cleanup of expired Practice & Battle DB rows), and `SpringApplication.run(QuizRoyaleApplication.class, args)` (`Line 12`), kicking off component scanning and server boot.

### 5.2 [SecurityConfig.java](../backend/src/main/java/com/quizroyale/quiz_royale/config/SecurityConfig.java) (`Lines 1–162`) — Explained Part by Part

#### Fields & Constructor (`Lines 42–60`)
- Takes `JwtService`, `UserRepository`, Jackson 3 `tools.jackson.databind.ObjectMapper` *(remember: Spring Boot 4.2 uses `tools.jackson...`, not older `com.fasterxml.jackson...`)*, and `@Value("${app.cors.allowed-origins:...}") String allowedOriginsRaw`.
- Splits `allowedOriginsRaw` on commas, trims spaces, removes blanks, and saves a read-only `List<String> allowedOrigins`.

#### Security Firewall Rules (`securityFilterChain`, `Lines 62–92`)
1. **`.cors(cors -> cors.configurationSource(corsConfigurationSource()))` (`Line 65`):** Runs browser `CORS` permission checks **first** so Chrome's `OPTIONS` check passes before checking JWT tokens!
2. **`.csrf(csrf -> csrf.disable())`, `.formLogin(disable)`, `.httpBasic(disable)` (`Lines 66–68`):** Turned off because our React app logs in via `Authorization: Bearer <token>` headers rather than browser cookies or Spring's built-in HTML login page.
3. **`.sessionManagement(SessionCreationPolicy.STATELESS)` (`Lines 69–71`):** Tells Spring never to save login sessions (`HttpSession`) in server memory. Every request brings its own token.
4. **`.exceptionHandling(...)` (`Lines 72–77`) + `writeJsonError(...)` (`Lines 94–103`):**
   - When missing or expired token (`401`): sends `{ timestamp, status: 401, error: "Unauthorized", message: "Authentication required or token expired" }`.
   - When a `PLAYER` tries an `ADMIN` URL (`403`): sends `{ timestamp, status: 403, error: "Forbidden", message: "Access denied: insufficient permissions" }`.
5. **`.authorizeHttpRequests(...)` (`Lines 78–88`, checked top-to-bottom!):**
   - `"/api/auth/health"`, `"/api/auth/register"`, `"/api/auth/login"` (`Line 79`) → `.permitAll()`
   - `"/api/auth/logout"` (`Line 80`) → `.authenticated()` *(must sit above Line 81 so logout cleanup requires a valid JWT!)*
   - `"/ws/**"` (`Line 83`) → `.permitAll()` *(HTTP WebSocket door only; STOMP `CONNECT` enforces JWT inside `WebSocketConfig`)*
   - `"/api/admin/**"` (`Line 84`) → `.hasRole("ADMIN")` *(requires `ROLE_ADMIN`)*
   - `"/api/users/me"` (`Line 85`) → `.authenticated()` *(**must** sit above Line 86 so regular `PLAYER` accounts can fetch their own profile instead of getting blocked by `/api/users/**`!)*
   - `"/api/users/**"` (`Line 86`) → `.hasRole("ADMIN")`
   - `.anyRequest().authenticated()` (`Line 87`)
6. **`.addFilterBefore(new JwtAuthenticationFilter(), UsernamePasswordAuthenticationFilter.class)` (`Line 89`):** Inserts our token-checking filter into the security pipeline. *(Created with `new` instead of `@Component` so Tomcat doesn't register it a second time outside Spring Security and check every token twice!)*

#### Cross-Domain Permission (`corsConfigurationSource`, `Lines 105–116`) & Password Scrambler (`Lines 118–121`)
- `config.setAllowedOriginPatterns(allowedOrigins)` (`Line 108` — using `AllowedOriginPatterns` prevents a Spring startup crash when `allowCredentials(true)` is also set!).
- Allows methods `GET, POST, PUT, PATCH, DELETE, OPTIONS` and headers `Authorization, Content-Type`, with `allowCredentials(true)`.
- `passwordEncoder()` (`Lines 118–121`): creates `BCryptPasswordEncoder`.

#### What `JwtAuthenticationFilter` Does (`Lines 123–161`)
Extends `OncePerRequestFilter` (runs once per request):
1. **Lines `132–137`:** Looks for `"Authorization"` header. If empty or doesn't start with `"Bearer "`, lets the request keep going without setting a user (`permitAll` routes like login still succeed; protected routes hit `401` later).
2. **Lines `139–140`:** Cuts off `"Bearer "` (`substring(7)`) and calls `jwtService.extractUsernameIfValid(token)`.
3. **Lines `142–157`:** If a valid username came back and no user is attached to this request yet (`SecurityContextHolder.getContext().getAuthentication() == null`):
   - Looks up `User` in SQL (`userRepository.findByUsername(username).orElse(null)`). If deleted/missing, safely leaves unauthenticated.
   - Wraps `user` (our `Principal`) + `SimpleGrantedAuthority("ROLE_" + user.getRole().name())` into `UsernamePasswordAuthenticationToken`.
   - Saves IP/session details (`WebAuthenticationDetailsSource`) and puts it in `SecurityContextHolder` (`Line 155`).
4. **Line `159`:** Continues to the Controller, where `@AuthenticationPrincipal User` receives that `User` automatically!

```mermaid
flowchart LR
    IN["HTTP Request"] --> H{"Authorization:<br/>Bearer ... ?"}
    H -- No --> ROUTE{"Route matches<br/>permitAll() ?"}
    H -- Yes --> VAL{"jwtService<br/>.extractUsernameIfValid()"}
    VAL -- "null (expired/bad)" --> ROUTE
    VAL -- username --> DB["userRepository.findByUsername()"]
    DB -- null --> ROUTE
    DB -- User found --> CTX["Attach User + ROLE_PLAYER/ADMIN<br/>to current request"] --> ROLE{"Role allowed<br/>on route?"}
    ROUTE -- Yes --> CTRL["Controller runs"]
    ROUTE -- No --> E401["writeJsonError -> 401"]
    ROLE -- Yes --> CTRL
    ROLE -- No --> E403["writeJsonError -> 403"]
```

### 5.3 Startup PostgreSQL URL Normalization ([DatabaseUrlConfig.java](../backend/src/main/java/com/quizroyale/quiz_royale/config/DatabaseUrlConfig.java) `Lines 1–80` & [PostgresUrlNormalizer.java](../backend/src/main/java/com/quizroyale/quiz_royale/config/PostgresUrlNormalizer.java) `Lines 1–125`)

Managed PostgreSQL hosts such as **Neon**, **Render**, **Supabase**, and **Railway** display connection strings like `postgresql://user:pass@ep-host.neon.tech/neondb?sslmode=require&channel_binding=require`. Even if you only add `jdbc:` in front (`jdbc:postgresql://user:pass@...`), `org.postgresql.Driver` (pgjdbc) parses authority `:password` as a TCP port number (`Integer.parseInt`) and rejects the URL (`Driver org.postgresql.Driver claims to not accept jdbcUrl`).

Quiz Royale prevents this boot crash automatically in two small startup classes:

1. **`PostgresUrlNormalizer.normalize(rawUrl)` ([PostgresUrlNormalizer.java#L28-L72](../backend/src/main/java/com/quizroyale/quiz_royale/config/PostgresUrlNormalizer.java#L28-L72)):**
   - Returns non-PostgreSQL URLs (such as local dev `jdbc:h2:mem:quiz_royale;DB_CLOSE_DELAY=-1`) completely unchanged with `null` extracted credentials.
   - Recognizes `postgres://`, `postgresql://`, and `jdbc:postgresql://` (case-insensitive), splits off the authority (`host[:port]` and optional `user:password@`), and strips `user:password@` using `authority.lastIndexOf('@')` to produce clean `jdbc:postgresql://host[:port]/db[?params]`.
   - Decodes `%XX` UTF-8 escapes via custom `percentDecode()` (`Lines 97–123`) instead of `java.net.URLDecoder` because `URLDecoder` turns literal `+` characters inside passwords into spaces.
2. **`DatabaseUrlConfig.dataSourceUrlNormalizingPostProcessor(Environment)` ([DatabaseUrlConfig.java#L21-L79](../backend/src/main/java/com/quizroyale/quiz_royale/config/DatabaseUrlConfig.java#L21-L79)):**
   - Registers a `static @Bean BeanPostProcessor` whose `postProcessBeforeInitialization` runs **after** Spring binds `@ConfigurationProperties` onto `org.springframework.boot.jdbc.autoconfigure.DataSourceProperties` and **before** HikariCP creates the connection pool.
   - Updates `properties.setUrl(normalized.jdbcUrl())` (logging zero credentials).
   - Calls `shouldApplyExtractedCredential()` (`Lines 67–78`) so embedded URL credentials populate `username` / `password` **only** when they are blank or still hold `application-prod.properties` fallback defaults (`"quizuser"` / `"quizpass"`) and neither `DB_USER`/`DB_PASSWORD` nor `SPRING_DATASOURCE_USERNAME`/`SPRING_DATASOURCE_PASSWORD` was explicitly configured. Explicitly setting `DB_USER` / `DB_PASSWORD` in your environment always takes priority.
   - Note on `?channel_binding=require`: pgjdbc `42.7.14`'s `PGPropertyUtil.translatePGServiceToPGProperty` translates `channel_binding` to `PGProperty.CHANNEL_BINDING` (`channelBinding`) cleanly once `user:pass@` is removed.

---

## 6. How Login Tokens Work (`JwtService.java`)

[JwtService.java](../backend/src/main/java/com/quizroyale/quiz_royale/services/user/JwtService.java) (`Lines 1–89`):

- **Settings (`Lines 19–23`):** Reads `jwt.secret` (binary key bytes converted into **Base64** printable text `A–Z, a–z, 0–9, +, /, =` so `.properties` and env vars store them cleanly) and `jwt.expiration-ms` (`86400000` ms = `24h`).
- **Remembering the Signing Key (`getSigningKey`, `Lines 25–37`):**
  ```java
  private volatile String cachedSecretRaw;
  private volatile SecretKey cachedSigningKey;
  ```
  - Converting Base64 text into a cryptographic key on every single API call wastes CPU. So `getSigningKey()` converts it once, saves it inside `cachedSigningKey` (using `volatile` so every CPU worker thread immediately reads the updated key from shared RAM instead of a stale CPU core cache), and checks `!Objects.equals(cachedSecretRaw, secretKey)` so tests overriding the secret still refresh cleanly.
- **`generateToken(User user)` (`Lines 39–51`):** Creates a signed token string storing:
  - `subject`: `user.getUsername()`
  - custom data: `"userId" -> user.getId()`, `"role" -> user.getRole().name()`
  - `issuedAt`: current time, `expiration`: `now + jwtExpirationMs`
  - `.signWith(getSigningKey())` (creates a tamper-proof **HMAC** cryptographic stamp by mixing `header.payload` with `jwt.secret` — e.g. `HS384` for our 48-byte key — so any edited `role` claim fails validation cleanly).
- **One-Step Check (`extractUsernameIfValid`, `Lines 61–71`):** Reads and verifies signature + expiration (`getClaims`, `Lines 73–79`), confirms `!claims.getExpiration().before(new Date())`, and returns the username — catching any `JwtException | IllegalArgumentException` and returning `null` if altered, expired, or invalid.

---

## 7. How Live WebSocket Connections & Login Work (`WebSocketConfig.java`)

[WebSocketConfig.java](../backend/src/main/java/com/quizroyale/quiz_royale/config/WebSocketConfig.java) (`Lines 1–116`):

```mermaid
sequenceDiagram
    participant C as Browser (@stomp/stompjs)
    participant SEC as SecurityConfig (/ws permitAll)
    participant WS as WebSocketConfig Endpoint (/ws)
    participant INT as JwtStompAuthInterceptor (preSend)
    participant BRK as SimpleBroker (/topic & /queue)
    participant CTRL as BattleWebSocketController

    C->>SEC: GET /ws (Upgrade: websocket)
    SEC->>WS: Origin checked against allowedOriginPatterns
    WS-->>C: HTTP 101 Switching Protocols

    C->>INT: STOMP CONNECT + header "Authorization: Bearer <JWT>"
    Note over INT: Line 77: MessageHeaderAccessor.getAccessor(...)<br/>Verifies JWT -> loads User -> accessor.setUser(authToken)
    INT-->>C: STOMP CONNECTED (user pinned to socket!)

    C->>INT: STOMP SUBSCRIBE /topic/room/K7M2P9 & /user/queue/battle
    INT->>BRK: accessor.getUser() != null -> Subscription added

    C->>INT: STOMP SEND /app/room/K7M2P9/answer
    INT->>CTRL: Routes /app/... -> submitAnswer(roomCode, req, principal)
    CTRL->>BRK: Private ack -> convertAndSendToUser(user, /queue/battle)<br/>Broadcast progress -> convertAndSend(/topic/room/K7M2P9)
```

### Line-by-Line Explanation
- **Constructor (`Lines 34–45`):** Parses `app.cors.allowed-origins` into an array `allowedOriginPatterns`.
- **`registerStompEndpoints` (`Lines 48–52`):** Opens `/ws` and checks `.setAllowedOriginPatterns(allowedOriginPatterns)` so unknown third-party websites cannot connect WebSockets from a signed-in user's tab.
- **`configureMessageBroker` (`Lines 55–62`):**
  - `enableSimpleBroker("/topic", "/queue")` (`Line 57`): Built-in memory router pushing messages to `/topic/...` (room broadcasts) and `/queue/...` (private replies).
  - `setApplicationDestinationPrefixes("/app")` (`Line 59`): Routes client `SEND` messages beginning with `/app` into `@MessageMapping` Java methods.
  - `setUserDestinationPrefix("/user")` (`Line 61`): Powers `SimpMessagingTemplate.convertAndSendToUser(username, "/queue/battle", ack)` so only that single player gets their points reply.
  - *(Single-server note: `SimpleBroker` runs inside 1 backend server without needing Redis/RabbitMQ; scaling across multiple backend servers later would plug in `enableStompBrokerRelay` + shared room state.)*
- **`configureClientInboundChannel` (`Lines 65–67`):** Installs `JwtStompAuthInterceptor` (a `ChannelInterceptor` gatekeeper that inspects every browser STOMP frame *before* Spring routes it to any room or controller).
- **`JwtStompAuthInterceptor.preSend` (`Lines 73–115`):**
  - **Line `77` (`MessageHeaderAccessor.getAccessor(message, StompHeaderAccessor.class)`):** **Key trick** — `getAccessor(...)` edits the real incoming message headers directly instead of making a temporary copy like `.wrap(...)` would. That ensures `accessor.setUser(authToken)` stays attached to the connection for all later messages!
  - **Lines `82–105` (`CONNECT`):** Reads STOMP header `Authorization: Bearer <token>`, verifies JWT (`jwtService.extractUsernameIfValid(token)`), loads `User`, builds `UsernamePasswordAuthenticationToken(user, null, [ROLE_...])` (standard Java's **`Principal`** user badge), and saves `accessor.setUser(authToken)`. Because our `User` implements `Principal`, later `@MessageMapping` methods receive `Principal` and know the verified player's `username`. Missing/invalid tokens throw `MessageDeliveryException` and close the connection immediately.
  - **Lines `106–111` (`SEND` / `SUBSCRIBE`):** Blocks any frame where `accessor.getUser() == null` (`"Unauthenticated STOMP session"`).

---

## 8. Step-by-Step App Flows (Login, Solo Practice & Live Battle)

### Flow A: Registration, 4-Layer Password Enforcement & Login
1. User submits `/auth` form -> sends `POST /api/auth/register` or `/login` (`SecurityConfig` allows `/api/auth/**` publicly).
2. **4-Layer Password Complexity Guard (`PasswordPolicy`):**
   - **Regex breakdown (`^(?=.*[a-z])(?=.*[A-Z])(?=.*\d)(?=.*[^A-Za-z0-9\s])\S{8,128}$`):** Lookaheads verify at least one lowercase letter (`(?=.*[a-z])`), one uppercase letter (`(?=.*[A-Z])`), one digit (`(?=.*\d)`), and one non-alphanumeric symbol (`(?=.*[^A-Za-z0-9\s])`), while `\S{8,128}` guarantees `8–128` characters with zero whitespace.
   - **Layer 1 (Browser live UX):** [AuthPage.tsx#L9-L25](../frontend/src/pages/AuthPage.tsx#L9-L25) shows real-time checkmarks as the player types before submitting.
   - **Layer 2 (`@Valid` JSON boundary):** `RegisterRequest` validates `@NotBlank @Pattern(regexp = PasswordPolicy.STRONG_PASSWORD_REGEX)`.
   - **Layer 3 (Service domain rule):** `PasswordPolicy.validateForRegistration` (`UserService.java Line 35`) also rejects any password containing the user's trimmed `username` (when `username.length() >= 3`, case-insensitive).
   - **Layer 4 (Production startup guard):** [DataInitializer.java#L33-L37](../backend/src/main/java/com/quizroyale/quiz_royale/config/DataInitializer.java#L33-L37) checks `PasswordPolicy.isStrong(adminPassword)` when `app.admin.enforce-strong-password=true` (`prod` profile), refusing to boot if a weak `ADMIN_PASSWORD` was configured.
3. `@Valid` also checks email format and username `3–50` chars. Any validation failure returns HTTP `400` with per-field `errors` JSON via `GlobalExceptionHandler`.
4. `UserService` trims `username` (keeping case as typed) and lowercases `email`, checks if email or username already exists (`409 Conflict`), scrambles password with `BCryptPasswordEncoder` (register) or compares via `passwordEncoder.matches(...)` (login -> `401` on mismatch; optional `expectedRole` tab mismatch -> `403`), generates a `24h` JWT, and returns `AuthResponse`.
5. React's `AuthContext` saves `token` in `localStorage['qr_jwt_token']`. On browser refresh, `AuthContext` drops expired local tokens (`>24h`) immediately (`isTokenExpired`) and verifies active tokens with `GET /api/users/me` (`401` signs out cleanly). Clicking Sign out calls `POST /api/auth/logout` (cleaning Practice/finished Battle DB rows) and clears browser `seenQuestions` IDs (which are stored in tab-scoped `sessionStorage` so closing the tab clears them automatically too).

### Flow B: Solo Practice Session
1. Clicking Begin / Quick Drill starts a `3 -> 2 -> 1` launch countdown ([MatchCountdownOverlay.tsx](../frontend/src/components/MatchCountdownOverlay.tsx)) in parallel with `POST /api/practice/start` (passing JWT plus client-tracked `excludeQuestionIds` from `seenQuestions.ts`). `JwtAuthenticationFilter` loads `User` so `@AuthenticationPrincipal User` receives the caller.
2. `PracticeService.startSession` (`@Transactional`) clears any prior `COMPLETED` sessions owned by that user, checks enough matching questions exist (`400` if too few), selects unseen questions randomly first (`QuestionService.selectQuestionsWithExclusions`) before wrapping randomly once exhausted, copies chosen questions into `practice_questions` snapshot rows (no FK to `questions`), sets one whole-session `sessionDeadline` if `TIMED` (`30s`–`30m`, default `180s`), and returns `PracticeSessionResponse` with `score: 0`, `review: []`, `correctOption: null`, `explanation: null`, and spoiler-free `questions[]` (`questionId` included for client seen-tracking). `PracticeSessionRepository.findById` uses `@EntityGraph(attributePaths = {"user", "questions"})` to fetch session, owner, and questions in one SQL query.
3. React updates the continuous `mm:ss` countdown every `250ms` via `new Date(sessionDeadline).getTime() - Date.now()`. During active practice, picking `A–D` / `1–4` toggles your local choice freely (`0ms`, zero auto-lock or spoiler reveal); pressing `Enter` or clicking **`Next Question`** locks that question locally and jumps immediately (`0ms`) onto `questions[]` while `useSerializedStepQueue` records `POST /api/practice/{sessionId}/next` (`{"selectedOption": "..."}`) sequentially in the background (**`Finish & View Review`** waits for queued saves before unlocking review).
4. Once you finish the final question (or when `Instant.now().isAfter(sessionDeadline)` expires and `getSession` / `nextQuestion` runs), `PracticeService` marks any remaining unanswered questions `timedOut = true` and flips `status = COMPLETED`, unlocking your final score, accuracy %, right/wrong/time-expired badges, and full `review[]` explanations! *(When the user later starts another session, clicks Logout, or hits the background `@Scheduled` TTL sweep, those finished rows clean out automatically while `user_category_stats` preserves lifetime totals. Full trace in [06-REALTIME-PRACTICE-AND-BATTLE-DEEP-DIVE.md § Part 1](06-REALTIME-PRACTICE-AND-BATTLE-DEEP-DIVE.md#part-1--how-solo-practice-works-in-real-time).)*

### Flow C: Live Multiplayer Battle Engine (`BattleService`)
1. **Lobby Setup (REST):** Host calls `POST /api/battle/rooms` (generates a 6-character code avoiding lookalikes `0/O/1/I`, creates `BattleParticipant` with `host=true, ready=true`). Guests join via `POST /api/battle/rooms/{code}/join`.
2. **Connecting WebSockets & Recovering State:** Players connect `/ws`, send STOMP `CONNECT` (`Authorization: Bearer <jwt>`), listen to `/topic/room/{code}`, `/user/queue/battle`, and `/user/queue/errors`, and automatically call `battleApi.joinRoom(code)` whenever `wsStatus === 'connected'` so any missed screen updates restore right away.
3. **Host Start & Safe Room Locking:**
   - Guests toggle Ready (`/app/room/{code}/ready`); Host clicks Start (`/app/room/{code}/start` with optional `{ excludeQuestionIds }`).
   - Every room edit grabs `synchronized (lockFor(code))` (one of `256` per-room lock objects via `Math.floorMod(code.hashCode(), 256)`), runs SQL inside `TransactionTemplate` so DB commits *before* releasing the lock, and only *then* sends STOMP broadcasts (`publishEvents`) and sets timers so nobody reacts to unsaved DB rows.
4. **Local Toggling, 1-Step Self-Paced `Next` & Whole-Battle Timer:**
   - Selecting `A–D` / `1–4` stays purely local in React with **zero auto-locking** and **zero per-click network sends**, so players can switch choices freely at `0ms`.
   - Clicking **`Next Question`** / **`Finish Battle`** (or pressing `Enter`) locks that question locally and moves the UI immediately (`0ms` on non-final questions) onto spoiler-free `questions[]` while `useSerializedStepQueue` calls `POST /api/battle/rooms/{code}/next` (`{"selectedOption": "..."}` via `BattleNextRequest`) sequentially in the background — recording + locking the pick and advancing only the caller (`BattleWebSocketController.submitAnswer` at `/app/room/{code}/answer`, without `@Valid`, remains supported for legacy 2-step callers). When starting, `BattleService.startMatch` likewise passes optional `excludeQuestionIds` to `QuestionService.selectQuestionsWithExclusions` so unseen questions appear first before wrapping randomly once exhausted.
   - Right answers earn flat **`100`** pts (`0` on wrong), but live `score`, `correctAnswers`, right answers, and explanations remain **hidden** until `MATCH_COMPLETED` so nobody gets mid-battle spoilers.
   - Players **never auto-advance** on option click and cannot go back once `Next` locks a question — each player moves at their own pace (up to `50` questions).
   - Meanwhile, one continuous battle timer (`durationSeconds`: `30s`, `1m`, `3m`, `5m`, `10m`, or `30m`) keeps ticking on the server (`matchDeadline`). If time hits `0`, `ScheduledExecutorService` runs `completeMatchByTimeout` to finalize and rank every player immediately (`score DESC`, `totalResponseTimeMs ASC`, `joinedAt ASC`) regardless of whether they finished all questions or got stuck on Question 1 (or if all **connected** players click `Next` past their last question early, the match completes right away!). Once finished, clicking **Back to Hub** / **Leave** (or `@Scheduled` TTL sweep) deletes finished rooms + answers once all connected viewers exit so PostgreSQL never accumulates old match copies.
5. **Multiple Tabs & 30s Reconnect Window:** `SessionConnectedEvent` and `SessionDisconnectEvent` keep track of each user's open WebSocket tab IDs (`userActiveSessions`). Only closing a player's **last** open tab starts the `30s` grace timer. *(Full walkthrough + 2-player & 4-player examples in [06-REALTIME-PRACTICE-AND-BATTLE-DEEP-DIVE.md](06-REALTIME-PRACTICE-AND-BATTLE-DEEP-DIVE.md).)*

---

## 9. Startup Database Seeding & Admin CSV Upload Pipeline

Both **automatic startup seeding** and **admin bulk CSV uploads** run through the exact same reader, checker, and duplicate filter inside [QuestionImportService.java](../backend/src/main/java/com/quizroyale/quiz_royale/services/question/QuestionImportService.java). Sharing one pipeline ensures seeded questions and admin CSV uploads follow identical rules.

### 9.1 Startup Database Seeding ([DataInitializer.java](../backend/src/main/java/com/quizroyale/quiz_royale/config/DataInitializer.java) `Lines 1–59`)

`DataInitializer` registers a `@Bean CommandLineRunner` that Spring Boot executes automatically right after Tomcat, database pools, repositories, services, and security filters finish starting:

1. **How `ADMIN` Accounts Are Created via Environment Variables (`Lines 33–48`):**
   - **Why public `/api/auth/register` never creates an Admin:** `RegisterRequest` intentionally contains only `(username, email, password)` with no `role` field, and `UserService.register` unconditionally assigns `User.Role.PLAYER`. Nobody can inspect browser requests and promote themselves to `ADMIN` on sign-up.
   - **Where Admins come from (`DataInitializer`):** Right after Tomcat and JPA repositories start, `DataInitializer` reads `@Value("${app.admin.username}")`, `app.admin.email`, `app.admin.password`, and `app.admin.enforce-strong-password` (`admin123` / `false` locally; in `prod`, `ADMIN_PASSWORD` has **no fallback default** and `PasswordPolicy.isStrong(adminPassword)` refuses to boot if a weak admin password is configured).
   - **Only creates if missing — AND lets you add more Admins anytime (`Line 31`):** It runs `if (!userRepository.existsByUsername(adminUsername) && !userRepository.existsByEmail(adminEmail))`. Checking both with `&&` ensures restarts never crash on duplicate `username` or `email` constraints and never overwrite existing Admin credentials. **Need a second Admin account later in production?** Change **both** `ADMIN_USERNAME` AND `ADMIN_EMAIL` (plus `ADMIN_PASSWORD`) in Render/Railway and redeploy — a brand-new `ADMIN` row is inserted in PostgreSQL while keeping previous Admins intact! *(Make sure `ADMIN_EMAIL` is unique too, otherwise `!existsByEmail` skips creation safely.)*
   - **Saving & using `ADMIN`:** If missing, it scrambles the password with `BCryptPasswordEncoder` (including a random per-user `salt`) and saves a `User` row with `User.Role.ADMIN`. When you sign in via the normal login form (`POST /api/auth/login`), `JwtService` embeds `"role": "ADMIN"` in your token so the React `Navbar` shows **Admin Bank** and Spring Security unlocks `/api/admin/**` endpoints (regular `PLAYER` tokens get `403 Forbidden`).
2. **Local-Only CSV Starter Seed (`Lines 28, 41–48`):**
   - Reads `@Value("${app.seed.questions:true}") boolean seedQuestions` and checks `if (seedQuestions && questionRepository.count() == 0)`.
   - **Local Dev (`application.properties` has `app.seed.questions=true`):** Since H2 (`ddl-auto=create-drop`) starts empty on every local restart, `DataInitializer` loads all `1,000` curated CS questions from `classpath:data/questions-seed.csv` (`112` DSA + `111` each across the other `8` categories: `JAVA, PYTHON, CPP, OOPS, DBMS, OPERATING_SYSTEMS, COMPUTER_NETWORKS, SYSTEM_DESIGN`) into `questionImportService.importFromStream(stream)` for instant testing.
   - **Production (`application-prod.properties` has `app.seed.questions=${SEED_QUESTIONS:false}`):** Defaults to **`false`** so live Cloud PostgreSQL starts clean (`0` questions), letting you sign in as `ADMIN`, download the CSV Template from **Admin Bank**, and upload your own custom questions! *(You can still turn `SEED_QUESTIONS=true` on temporarily if you ever want the starter bank online.)*

### 9.2 Admin Bulk CSV Upload Pipeline (Browser to Database)

```mermaid
flowchart LR
    UI["AdminPage.tsx<br/>FormData append 'file'"] --> API["apiFetch<T>()<br/>Skips Content-Type JSON"]
    API --> SPRING["Spring Multipart<br/>max-file-size = 5MB"]
    SPRING -- "> 5MB at Spring" --> G413["GlobalExceptionHandler -> 413"]
    SPRING -- "Missing part 'file'" --> G400["GlobalExceptionHandler -> 400"]
    SPRING --> CTRL["AdminQuestionController<br/>POST /api/admin/questions/import"]
    CTRL --> SVC["QuestionImportService<br/>importCsvFile() -> importFromStream()"]
    SVC --> DB[("PostgreSQL / H2<br/>1 bulk duplicate check + saveAll()")]
```

1. **Browser Upload ([AdminPage.tsx#L159-L174](../frontend/src/pages/AdminPage.tsx#L159-L174) & [services/api.ts#L58-L60,L109-L113](../frontend/src/services/api.ts#L109-L113)):**
   - Admin downloads `quiz-royale-template.csv` (**Download CSV Template**, covering all `9` backend categories) or picks a `.csv` file (`<input type="file" accept=".csv,text/csv">`).
   - `questionApi.importCsv(file)` wraps it in `new FormData(); form.append('file', file);`.
   - `apiFetch` checks `options.body instanceof FormData` and deliberately **leaves out `Content-Type: application/json`** so Chrome attaches `multipart/form-data; boundary=----...` automatically alongside `Authorization: Bearer <jwt>`.
2. **Size Caps (`5 MB`):**
   - Spring Boot ([application.properties#L34-L35](../backend/src/main/resources/application.properties#L34-L35) & [application-prod.properties#L23-L24](../backend/src/main/resources/application-prod.properties#L23-L24): `max-file-size=5MB`, `max-request-size=5MB`) caps upload size at `5 MB`.
   - Files over `5 MB` return HTTP `413` (`GlobalExceptionHandler.handleMaxUploadSize`, `"Uploaded CSV file exceeds maximum allowed size (5 MB)"`). Missing `"file"` field returns `400`.
3. **Header, Invisible Excel Marker & Quote/Comma CSV Reader ([QuestionImportService.java#L41-L283](../backend/src/main/java/com/quizroyale/quiz_royale/services/question/QuestionImportService.java#L41-L283)):**
   - **Empty file check (`Line 43`):** Rejects null or 0-byte uploads (`400 BAD_REQUEST`).
   - **Stripping Excel's invisible marker (`Lines 70–72`):** Excel CSV exports often prepend an invisible `\uFEFF` character (`UTF-8 BOM`) before `"questionText"` on line 1. Removing it keeps the header check from failing unexpectedly.
   - **Exact 9-column header check (`Lines 30–33, 75, 165–180`):** Must match `questionText,optionA,optionB,optionC,optionD,correctOption,explanation,category,difficulty` (case-insensitive). A wrong header stops right away with `400 BAD_REQUEST`.
   - **One-query duplicate lookup (`Line 60`):** Loads all existing question texts lowercase once (`questionRepository.findAllLowercaseQuestionTexts()`) into a Java `HashSet<String> seenKeys`. Checking duplicates against DB rows AND earlier lines of the same CSV upload takes instant hash lookups instead of firing hundreds of slow DB queries.
   - **Character-by-character CSV line reader `parseCsvLine` (`Lines 246–283`):** Normal `.split(",")` would split `"Atomicity, Consistency"` into two broken columns! So `parseCsvLine` walks character by character tracking `inQuotes` (`true`/`false`): commas inside `"..."` stay normal text, `""ACID""` turns into `"ACID"`, and any line ending with an unclosed quote (`inQuotes == true`) returns `null` -> logged as `"Malformed CSV quotes"`.
4. **Row Validation, Whitespace Cleanup & Keep-Good-Rows Saving (`Lines 80–162`):**
   - Skips blank lines (`Lines 81–83`).
   - Collapses extra spaces/tabs inside `questionText` via `normalizeText()` (`trim().replaceAll("\\s+", " ")`, `Line 243`).
   - Checks no blank fields, max `500` chars per option (`optionA`..`optionD`), valid `OptionChoice` (`A`–`D`), valid `Category` (`parseCategory` `Lines 213–241` converts spaces/hyphens to underscores and accepts aliases `"C++"`/`"C_PLUS_PLUS"` -> `CPP`, `"OS"` -> `OPERATING_SYSTEMS`, `"OOP"`/`"OBJECT_ORIENTED_PROGRAMMING"` -> `OOPS`, `"CN"`/`"NETWORKS"`/`"NETWORKING"` -> `COMPUTER_NETWORKS`, `"SYS_DESIGN"`/`"SYSTEMS_DESIGN"` -> `SYSTEM_DESIGN`, and `"DB"`/`"DATABASE"`/`"DATABASES"` -> `DBMS`), and valid `Difficulty` (`EASY`, `MEDIUM`, `HARD`).
   - **Keep Good Rows, Report Bad Rows:** Invalid rows go into `invalidRows` (`RowIssue(rowNumber, detail)`), duplicates go into `skippedDuplicates`, and valid rows go into `validQuestions` and save cleanly via `questionRepository.saveAll(validQuestions)` (`Lines 158–160`). Admins see exact line numbers and counts in `CsvImportResponse`.

---

## 10. How Errors Become Clean JSON (`GlobalExceptionHandler.java`)

[GlobalExceptionHandler.java](../backend/src/main/java/com/quizroyale/quiz_royale/config/GlobalExceptionHandler.java) (`Lines 1–89`) catches errors across all REST controllers so every HTTP error follows one predictable JSON layout `{ timestamp, status, error, message, errors? }`:

| Component & Handler (`Lines`) | What Error It Catches | JSON Response Sent Back |
|---|---|---|
| `SecurityConfig.writeJsonError` (`92–101`) | Missing/bad JWT (`401`) or forbidden role (`403`) caught at firewall level | `{ timestamp, status, error, message }` |
| `GlobalExceptionHandler.handleResponseStatusException` (`21–29`) | Expected app rules (`ResponseStatusException` thrown by services) | Matching `400`/`401`/`403`/`404`/`409`/`500` JSON |
| `GlobalExceptionHandler.handleValidationErrors` (`31–38`) | `@Valid` form/JSON rule failures (`MethodArgumentNotValidException`) | `400` + `"Validation failed"` + `errors: { field: message }` |
| `GlobalExceptionHandler.handleUnreadableJson` (`40–47`) | Broken JSON syntax or unknown enum string (`HttpMessageNotReadableException`) | `400` `"Invalid request body or unrecognized enum value"` |
| `GlobalExceptionHandler.handleTypeMismatch` (`49–53`) | Wrong path/query type (e.g., `/api/practice/abc`) | `400` naming the bad parameter & value |
| `GlobalExceptionHandler.handleMissingPart` (`55–62`) | CSV upload missing multipart field `"file"` | `400` `"Missing required upload part 'file'"` |
| `GlobalExceptionHandler.handleMaxUploadSize` (`64–72`) | Uploaded CSV over `5 MB` limit (`MaxUploadSizeExceededException`) | `413` `"Uploaded CSV file exceeds maximum allowed size (5 MB)"` |
| `BattleWebSocketController.handleStatusError` (`53–62`) | `ResponseStatusException` inside STOMP `@MessageMapping` handlers | Private STOMP frame sent to `/user/queue/errors` (`{ status, message, timestamp }`) |

### 10.1 Chrome DevTools Debugging Playbook (Extra Info)

1. **Inspecting live STOMP WebSocket messages:** Open Chrome DevTools → **Network** → filter by **WS** → refresh or enter `/battle/:roomCode` → click the `/ws` entry → open the **Messages** tab. You will see exact text frames (`CONNECT`, `SUBSCRIBE`, `SEND`, `MESSAGE`, and `\n` `10s` heartbeats).
2. **Reading JWT claims safely in Browser Console:** Run `JSON.parse(atob(localStorage.getItem('qr_jwt_token').split('.')[1]))` to inspect `sub` (`username`), `role` (`PLAYER` or `ADMIN`), `iat`, and `exp` timestamps locally *(reminder: Base64 payload is readable by anyone, while the HMAC signature proves nobody forged it)*.
3. **Telling `401`, `403`, CORS, and STOMP failures apart quickly:**
   - **Console CORS error before response:** Backend `CORS_ALLOWED_ORIGINS` is missing the exact Vercel `https://...` origin (no trailing `/`), or backend server is asleep/offline.
   - **HTTP `401` on `/api/**`:** Missing or expired `Authorization: Bearer <jwt>` (`JwtAuthenticationFilter` / `SecurityConfig`).
   - **HTTP `403` on `/api/admin/**` or `/api/auth/login`:** Account lacks `ROLE_ADMIN`, or user signed in on the wrong portal tab (`PLAYER` vs. `ADMIN`).
   - **STOMP error frame or closed `/ws` right after opening:** `WebSocketConfig` rejected `allowedOriginPatterns` during HTTP `Upgrade`, or `JwtStompAuthInterceptor` rejected missing/expired JWT in STOMP `CONNECT` headers.

---

## 11. "What Breaks If You Remove This?" — Quick Safety Guide

| Important Rule or Setting | File & Line | What Would Break Immediately If Removed |
|---|---|---|
| `spring.jpa.open-in-view=false` | [application.properties L23](../backend/src/main/resources/application.properties#L23) | DB connections stay tied up while sending slow JSON downloads, and controllers can accidentally trigger extra hidden SQL queries |
| `DB_CLOSE_DELAY=-1` | [application.properties L10](../backend/src/main/resources/application.properties#L10) | In-memory H2 can delete all tables if active DB connections briefly drop to zero during boot |
| No default on `${JWT_SECRET}` & `${ADMIN_PASSWORD}` | [application-prod.properties L27, L33](../backend/src/main/resources/application-prod.properties#L27) | A misconfigured production deploy could boot silently with guessable default secrets |
| `/api/users/me` listed **before** `/api/users/**` | [SecurityConfig.java L83–84](../backend/src/main/java/com/quizroyale/quiz_royale/config/SecurityConfig.java#L83-L84) | Regular `PLAYER` users match `/api/users/**` (`hasRole("ADMIN")`) and get blocked (`403`) refreshing the page! |
| `new JwtAuthenticationFilter()` (not `@Component`) | [SecurityConfig.java L87, L121](../backend/src/main/java/com/quizroyale/quiz_royale/config/SecurityConfig.java#L87) | Putting `@Component` on `OncePerRequestFilter` auto-registers it globally AND in Security, running JWT checks twice per call |
| `/ws/**` `.permitAll()` + STOMP `CONNECT` JWT check | [SecurityConfig.java L81](../backend/src/main/java/com/quizroyale/quiz_royale/config/SecurityConfig.java#L81), [WebSocketConfig.java L82–105](../backend/src/main/java/com/quizroyale/quiz_royale/config/WebSocketConfig.java#L82-L105) | Putting `/ws/**` behind HTTP `Authorization` breaks browser `new WebSocket()` handshakes completely |
| `MessageHeaderAccessor.getAccessor(...)` vs `.wrap(...)` | [WebSocketConfig.java L77](../backend/src/main/java/com/quizroyale/quiz_royale/config/WebSocketConfig.java#L77) | `wrap()` edits a detached copy instead of the real message; `accessor.setUser(authToken)` gets lost and STOMP `SEND`/`SUBSCRIBE` fails! |
| `TransactionTemplate` **inside** `synchronized (lock)` | [BattleService.java](../backend/src/main/java/com/quizroyale/quiz_royale/services/battle/BattleService.java#L482-L580) | Putting `@Transactional` on `submitAnswer` would unlock the room **before** SQL saves changes — racing threads would read stale answers or scores |
