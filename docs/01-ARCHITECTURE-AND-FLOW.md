# 01 — Backend Architecture, Startup Lifecycle, Security, WebSockets & CSV Pipeline

> **What this guide covers:** A complete, line-by-line engineering walkthrough of `backend/` — every Gradle setting, `.properties` key, startup hook, PostgreSQL URL normalizer, Spring Security filter, JWT cryptographic helper, WebSocket/STOMP configuration, startup seed/CSV parser, and error handler — plus **Why We Used X & Why Not Alternatives** at every architectural decision. Zero analogies anywhere.

---

## Table of Contents

1. [Full System Architecture & Module Boundaries](#1-full-system-architecture--module-boundaries)
2. [6-Phase Startup Sequence (`main()` to Port `8080`)](#2-6-phase-startup-sequence-main-to-port-8080)
3. [Gradle Configuration Line-by-Line (`settings.gradle` & `build.gradle`)](#3-gradle-configuration-line-by-line-settingsgradle--buildgradle)
4. [Environment Profiles (`application.properties` vs `application-prod.properties`)](#4-environment-profiles-applicationproperties-vs-application-prodproperties)
5. [Entry Point, Cloud DB Normalization & Security Firewall](#5-entry-point-cloud-db-normalization--security-firewall)
6. [JWT Signing & Verification Line-by-Line (`JwtService.java`)](#6-jwt-signing--verification-line-by-line-jwtservicejava)
7. [Live STOMP WebSocket Door & Auth Interceptor (`WebSocketConfig.java`)](#7-live-stomp-websocket-door--auth-interceptor-websocketconfigjava)
8. [End-to-End Request Flows (Auth, Solo Practice, Live Battle)](#8-end-to-end-request-flows-auth-solo-practice-live-battle)
9. [Startup Seeding & Bulk CSV Import Pipeline (`DataInitializer` + `QuestionImportService`)](#9-startup-seeding--bulk-csv-import-pipeline-datainitializer--questionimportservice)
10. [Structured Error Formatting (`GlobalExceptionHandler.java`) & Browser Debugging](#10-structured-error-formatting-globalexceptionhandlerjava--browser-debugging)
11. [Critical Invariants Table ("What Breaks If You Remove This?")](#11-critical-invariants-table-what-breaks-if-you-remove-this)

---

## 1. Full System Architecture & Module Boundaries

```mermaid
flowchart TB
    subgraph Browser["Browser Client (React 19 + TypeScript + Vite 6 + Tailwind v4)"]
        UI["6 UI Pages + AuthContext + ThemeContext"]
        REST["services/api.ts (fetch + Authorization Bearer JWT)"]
        WSCLIENT["services/useBattleSocket.ts (@stomp/stompjs Client)"]
        UI --> REST
        UI --> WSCLIENT
    end

    subgraph Routing["Network Transport Layer"]
        P_DEV["Local Dev: Vite (:5173) /api -> :8080 and /ws -> ws://:8080"]
        P_CLOUD["Cloud Hosting: Vercel HTTPS/WSS directly to Backend Docker via VITE_API_BASE_URL"]
    end

    REST --> Routing
    WSCLIENT --> Routing

    subgraph Backend["Spring Boot 4.2 Server (Java 25 + Embedded Tomcat :8080)"]
        direction TB
        subgraph SecPipeline["HTTP Security Chain (SecurityConfig)"]
            CORS["1. CorsConfigurationSource (OPTIONS preflight)"]
            JWTF["2. JwtAuthenticationFilter (OncePerRequestFilter)"]
            AUTHZ["3. authorizeHttpRequests (/api/auth & /ws permitAll, /api/admin ADMIN)"]
            CORS --> JWTF --> AUTHZ
        end

        subgraph StompEngine["STOMP Engine (WebSocketConfig)"]
            WSEND["/ws Upgrade Endpoint (allowedOriginPatterns checked)"]
            STOMPIN["clientInboundChannel -> JwtStompAuthInterceptor (preSend)"]
            BROKER["SimpleBroker (/topic rooms and /queue user replies)"]
            WSEND --> STOMPIN
            STOMPIN --> BROKER
        end

        subgraph AppLayers["Controllers, Services & Data Access"]
            CTRL["8 Controllers (6 @RestController + 2 STOMP @Controller)"]
            SVC["6 @Service Beans + PasswordPolicy + 256 Room Locks + 4-Thread Scheduler"]
            REPO["8 Spring Data JPA Repositories"]
            CTRL --> SVC --> REPO
        end

        AUTHZ --> CTRL
        STOMPIN --> CTRL
        SVC --> BROKER
    end

    Routing --> SecPipeline
    Routing --> WSEND

    subgraph DB["Persistence Layer (HikariCP Pool + Hibernate ORM, open-in-view=false)"]
        H2["H2 In-Memory SQL (Dev & Integration Tests: create-drop)"]
        PG["PostgreSQL 16+ (Prod Profile: update / sslmode=require)"]
    end

    REPO --> DB
```

### Strict 4-Layer Responsibility Boundaries (`backend/src/main/java/com/quizroyale/quiz_royale/`)

| Folder | Layer Job | Forbidden Responsibilities (Anti-Patterns Avoided) |
|---|---|---|
| **`config/`** (`6` files) | Boots framework middleware: JDBC URL normalization, HTTP Security/CORS, WebSocket/STOMP broker & auth, startup seed, global REST JSON errors | No quiz scoring, lobby matching, or CSV row validation logic |
| **`controllers/`** (`8` files) | Validates HTTP/STOMP inputs (`@Valid`), extracts `@AuthenticationPrincipal User` or `Principal`, delegates to `@Service`, returns DTO JSON | Never calls `Repository` interfaces directly or contains SQL transaction boundaries |
| **`services/`** (`7` files) | Enforces all permissions, server deadlines (`Instant.now()`), lock ordering (`TransactionTemplate` inside striped locks), anti-spoiler DTO projection, scheduled TTL cleanup | Never leaks JPA `@Entity` objects (`password`, `correctOption`) to controllers |
| **`entities/` & `repositories/`** (`9` + `8` files) | Defines SQL tables, foreign/unique constraints, `@EntityGraph` / `JOIN FETCH` queries, and bulk cleanup deletes | Entities hold no network clients, HTTP logic, or JSON token signing |

---

## 2. 6-Phase Startup Sequence (`main()` to Port `8080`)

When you run `.\gradlew.bat bootRun` (dev) or `java -jar app.jar` (Docker), Spring Boot executes startup in deterministic sequence:

1. **JVM & Component Scan Entry:** [QuizRoyaleApplication.java](../backend/src/main/java/com/quizroyale/quiz_royale/QuizRoyaleApplication.java#L1-L15) runs `SpringApplication.run(...)`, activating auto-configuration, classpath component scanning, and `@EnableScheduling`.
2. **Environment & Property Binding:** Spring loads [application.properties](../backend/src/main/resources/application.properties). When `SPRING_PROFILES_ACTIVE=prod` is set, [application-prod.properties](../backend/src/main/resources/application-prod.properties) overrides matching keys and asserts required production secrets (`JWT_SECRET`, `ADMIN_PASSWORD`).
3. **Database URL Normalization & Pool Creation:** [DatabaseUrlConfig.java](../backend/src/main/java/com/quizroyale/quiz_royale/config/DatabaseUrlConfig.java) intercepts `DataSourceProperties` *before* HikariCP initializes, calling `PostgresUrlNormalizer.normalize(...)` to strip `postgres://` / `postgresql://` schemes and embedded `user:pass@` authority credentials safely. HikariCP then opens pooled connections and Hibernate verifies/creates all `9` tables.
4. **Bean Graph & Concurrency Pool Initialization:** Spring generates runtime SQL proxies for all `8` repository interfaces, instantiates `UserService`, `JwtService`, `QuestionService`, `QuestionImportService`, `PracticeService`, and `BattleService` (allocating `256` mutex stripes and `4` daemon timer threads on `battle-scheduler`), then wires `SecurityFilterChain`, `WebSocketConfig`, `GlobalExceptionHandler`, and all `8` controllers.
5. **Deterministic Data Seeding (`CommandLineRunner`):** [DataInitializer.java](../backend/src/main/java/com/quizroyale/quiz_royale/config/DataInitializer.java#L20-L58) validates `ADMIN_PASSWORD` strength when enforced (`prod`), inserts the starter `ADMIN` user if absent, and seeds all `1,000` curated questions from [questions-seed.csv](../backend/src/main/resources/data/questions-seed.csv) **only when `app.seed.questions=true` and the `questions` table is empty (`count() == 0`)**.
6. **HTTP + WebSocket Network Readiness:** Embedded Tomcat starts listening on port `8080` (`${PORT:8080}`), handling REST calls via Tomcat's reusable worker thread pool and watching `/ws` sockets via its non-blocking NIO `Poller`. `GET /api/auth/health` returns `200 {"status":"UP"}`.

---

## 3. Gradle Configuration Line-by-Line (`settings.gradle` & `build.gradle`)

- **[backend/settings.gradle](../backend/settings.gradle#L1):** `rootProject.name = 'quiz-royale'` defines the output archive base name (`quiz-royale-0.0.1-SNAPSHOT.jar`).
- **[backend/build.gradle](../backend/build.gradle#L1-L45):**

| Lines | Exact Configuration | Technical Purpose |
|---|---|---|
| `1–5` | `java`, `org.springframework.boot` `4.2.0`, `io.spring.dependency-management` `1.1.7` | Enables `bootRun` / `bootJar` executable fat-JAR packaging and coordinates dependency BOM versions |
| `7–8` | `group = 'com.quizroyale'`, `version = '0.0.1-SNAPSHOT'` | Maven coordinates used by `backend/Dockerfile` (`COPY --from=builder /app/build/libs/*-SNAPSHOT.jar app.jar`) |
| `10–14` | `java.toolchain { languageVersion = JavaLanguageVersion.of(25) }` | Enforces **Java 25** source/target compilation consistently across dev and Docker |
| `16–18` | `repositories { mavenCentral() }` | Downloads dependencies from Maven Central |
| `21` | `spring-boot-starter-data-jpa` | Hibernate ORM, JPA annotations, HikariCP pool, Spring Data repositories |
| `22` | `spring-boot-starter-security` | Filter chain authorization, CORS plumbing, `BCryptPasswordEncoder` |
| `23` | `spring-boot-starter-validation` | Bean validation (`@Valid`, `@NotBlank`, `@Min`, `@Max`, `@Email`, `@Pattern`) |
| `24` | `spring-boot-starter-webmvc` | Embedded Tomcat server, REST `@RestController`s, Jackson 3 JSON, multipart uploads |
| `25` | `spring-boot-starter-websocket` | `/ws` WebSocket handler, STOMP sub-protocol framing, `SimpleBroker` |
| `26` | `developmentOnly 'spring-boot-devtools'` | Hot-restarts local classes on save; automatically stripped from production JAR |
| `27, 35` | `runtimeOnly 'org.postgresql:postgresql'` & `'com.h2database:h2'` | Prevents compile-time coupling to driver-specific classes while shipping both JDBC drivers |
| `28–33` | `spring-boot-starter-*-test` + `junit-platform-launcher` | JUnit 5, Mockito, `MockMvc`, `@DataJpaTest`, and `WebSocketStompClient` |
| `38–40` | `io.jsonwebtoken:jjwt-api/impl/jackson:0.12.6` | Splits clean JWT public API from HMAC signing implementation & Jackson claim codec |
| `43–45` | `tasks.named('test') { useJUnitPlatform() }` | Enables JUnit Jupiter test runner (`91` tests across `16` suites) |

---

## 4. Environment Profiles (`application.properties` vs `application-prod.properties`)

### Local Profile: [application.properties](../backend/src/main/resources/application.properties#L1-L71)

| Lines | Exact Property | Technical Purpose |
|---|---|---|
| `4` | `spring.application.name=quiz-royale` | Sets log prefix (`[quiz-royale]`) |
| `10–13` | `spring.datasource.url=jdbc:h2:mem:quiz_royale;DB_CLOSE_DELAY=-1`, `sa`, empty password | Starts zero-setup RAM H2 database; `DB_CLOSE_DELAY=-1` keeps tables alive across idle pauses |
| `22` | `spring.jpa.hibernate.ddl-auto=create-drop` | Rebuilds clean tables on every boot and drops on exit |
| `23` | `spring.jpa.open-in-view=false` | Closes DB connections right when `@Service` returns (prevents idle pool exhaustion and hidden N+1 queries in view/JSON rendering) |
| `26–27` | `show-sql=true`, `format_sql=true` | Pretty-prints generated SQL statements locally |
| `33–35` | `server.port=8080`, `max-file-size=5MB`, `max-request-size=5MB` | Binds Tomcat port and caps CSV multipart uploads cleanly at `5 MB` |
| `41–42` | `logging.level.com.quizroyale=DEBUG`, `org.hibernate.orm.jdbc.bind=TRACE` | Logs app diagnostics and JDBC bind parameter values |
| `49–51` | `jwt.secret=...` (`48` bytes / `384`-bit decoded Base64), `jwt.expiration-ms=86400000` | Signs `24h` JWTs locally |
| `57–61` | `app.admin.username=admin`, `password=admin123`, `enforce-strong-password=false`, `app.seed.questions=true` | Relaxes local password check for quick dev sign-in and auto-seeds `1,000` starter CSV rows |
| `65` | `app.cors.allowed-origins=http://localhost:5173,http://localhost:3000` | Whitelists local dev origins for both CORS and `/ws` handshake |
| `70–71` | `battle.disconnect-grace-seconds=30`, `app.cleanup.interval-ms=900000` | Configures `30s` reconnect grace timer and `15m` background stale session/room cleanup cadence |

### Production Profile: [application-prod.properties](../backend/src/main/resources/application-prod.properties#L1-L44)

| Lines | Exact Setting & Env Var | How It Hardens Production |
|---|---|---|
| `9–12` | `${DB_URL}`, `${DB_USER}`, `${DB_PASSWORD}`, `org.postgresql.Driver` | Switches to PostgreSQL (auto-normalized by `DatabaseUrlConfig`) |
| `16–19` | `ddl-auto=${JPA_DDL_AUTO:update}`, `show-sql=false`, `open-in-view=false`, `PostgreSQLDialect` | Preserves persistent data across restarts and silences verbose SQL logs |
| `22–24` | `server.port=${PORT:8080}`, `max-file-size=5MB`, `max-request-size=5MB` | Adapts dynamically to Render/Railway injected `$PORT` |
| `27` | `jwt.secret=${JWT_SECRET}` | **No default fallback:** fails startup immediately if omitted so weak secrets can never go live |
| `28` | `jwt.expiration-ms=${JWT_EXPIRATION_MS:86400000}` | Configurable JWT lifespan (`24h` default) |
| `31–34` | `ADMIN_USERNAME`, `ADMIN_EMAIL`, `app.admin.password=${ADMIN_PASSWORD}`, `enforce-strong-password=${ENFORCE_STRONG_ADMIN_PASSWORD:true}` | **No default password:** enforces `PasswordPolicy.isStrong` on startup |
| `37` | `app.seed.questions=${SEED_QUESTIONS:false}` | **Defaults to `false`** so Cloud PostgreSQL starts clean (`0` starter rows until Admin uploads custom CSV) |
| `40` | `app.cors.allowed-origins=${CORS_ALLOWED_ORIGINS:...}` | Exact allowed frontend HTTPS origins |
| `43–44` | `BATTLE_DISCONNECT_GRACE_SECONDS:30`, `CLEANUP_INTERVAL_MS:900000` | Production reconnect window and `@Scheduled` DB sweep period |

---

## 5. Entry Point, Cloud DB Normalization & Security Firewall

### 5.1 Cloud JDBC Normalization: [DatabaseUrlConfig.java](../backend/src/main/java/com/quizroyale/quiz_royale/config/DatabaseUrlConfig.java#L1-L80) & [PostgresUrlNormalizer.java](../backend/src/main/java/com/quizroyale/quiz_royale/config/PostgresUrlNormalizer.java#L1-L125)

**Problem Solved:** Managed PostgreSQL providers (`Neon`, `Render`, `Supabase`, `Railway`) display URIs like `postgresql://user:pass@ep-host.neon.tech/neondb?sslmode=require&channel_binding=require`. Even prefixing `jdbc:` leaves `user:pass@` inside the authority section — causing `org.postgresql.Driver` to fail parsing `:password` as a numeric TCP port.

**How Our Two Classes Fix It Cleanly:**
1. **`PostgresUrlNormalizer.normalize(rawUrl)` ([Lines 32–78](../backend/src/main/java/com/quizroyale/quiz_royale/config/PostgresUrlNormalizer.java#L32-L78)):**
   ```java
   // PostgresUrlNormalizer.java (Lines 54-77)
   String afterScheme = trimmed.substring(authorityStart);
   int pathStart = findAuthorityEnd(afterScheme);
   String authority = afterScheme.substring(0, pathStart);
   String suffix = afterScheme.substring(pathStart);

   int atIndex = authority.lastIndexOf('@'); // lastIndexOf preserves '@' characters inside passwords!
   if (atIndex < 0) {
       return new NormalizedJdbcUrl(JDBC_POSTGRES_PREFIX + authority + suffix, null, null);
   }
   String userInfo = authority.substring(0, atIndex);
   String hostAndPort = authority.substring(atIndex + 1);
   // Splits user:pass on first ':', decodes %XX bytes via custom percentDecode (keeps literal '+' intact)
   return new NormalizedJdbcUrl(JDBC_POSTGRES_PREFIX + hostAndPort + suffix, username, password);
   ```
   - Ignores non-PostgreSQL strings (`jdbc:h2:...` returned untouched).
   - Recognizes `jdbc:postgresql://`, `postgresql://`, and `postgres://` case-insensitively (`Lines 42–52`).
   - **Why custom `percentDecode` instead of `java.net.URLDecoder.decode` (`Lines 103–124`)?** `URLDecoder` follows HTML form rules and corrupts literal `+` characters inside passwords into spaces. Byte-level `%XX` decoding preserves `+` intact.
2. **`DatabaseUrlConfig.dataSourceUrlNormalizingPostProcessor(Environment)` ([Lines 23–79](../backend/src/main/java/com/quizroyale/quiz_royale/config/DatabaseUrlConfig.java#L23-L79)):**
   - Uses a `static @Bean BeanPostProcessor` running **after** Spring binds `@ConfigurationProperties` onto `DataSourceProperties` and **before** HikariCP opens any database socket.
   - Replaces `properties.setUrl(normalized.jdbcUrl())` cleanly without logging passwords.
   - `shouldApplyExtractedCredential()` (`Lines 67–79`) sets extracted `username` / `password` **only** when properties are blank or still match the placeholder defaults (`"quizuser"` / `"quizpass"`) and neither `DB_USER`/`DB_PASSWORD` nor `SPRING_DATASOURCE_USERNAME`/`SPRING_DATASOURCE_PASSWORD` was explicitly supplied.

### 5.2 HTTP Security Firewall: [SecurityConfig.java](../backend/src/main/java/com/quizroyale/quiz_royale/config/SecurityConfig.java#L1-L162)

```mermaid
flowchart LR
    IN["Incoming HTTP Request"] --> H{"Authorization Header Starts With Bearer?"}
    H -- "No" --> ROUTE{"Matches permitAll() Rule?"}
    H -- "Yes" --> VAL["jwtService.extractUsernameIfValid(token)"]
    VAL -- "null (expired or tampered)" --> ROUTE
    VAL -- "username" --> DB["userRepository.findByUsername(username)"]
    DB -- "null" --> ROUTE
    DB -- "User found" --> CTX["Store User + ROLE_PLAYER/ADMIN in SecurityContextHolder"] --> ROLE{"Has Required Role?"}
    ROUTE -- "Yes" --> CTRL["Controller Method Executes"]
    ROUTE -- "No" --> E401["writeJsonError -> 401 Unauthorized JSON"]
    ROLE -- "Yes" --> CTRL
    ROLE -- "No" --> E403["writeJsonError -> 403 Forbidden JSON"]
```

**Line-by-Line Inspection (`SecurityConfig.java`):**
- **Constructor (`Lines 47–60`):** Injects `JwtService`, `UserRepository`, Jackson 3 `tools.jackson.databind.ObjectMapper`, and comma-splits `app.cors.allowed-origins` into trimmed `allowedOrigins`.
- **Stateless API Setup (`Lines 64–71`):**
  - `.cors(...)`: Evaluated *before* JWT auth so browser preflight `OPTIONS` calls succeed cleanly.
  - `.csrf(disable)`, `.formLogin(disable)`, `.httpBasic(disable)`, `.sessionManagement(SessionCreationPolicy.STATELESS)`: Disables stateful server cookies, HTML redirects, and CSRF cookies because every request sends an explicit `Authorization: Bearer` header.
- **Custom JSON Error Writers (`Lines 72–77, 94–103`):** Returns predictable `{ timestamp, status, error, message }` JSON instead of Spring's default `401`/`403` empty or HTML responses.
- **Top-to-Bottom Route Matcher Rules (`Lines 78–88`):**
  - `Line 79`: `/api/auth/health`, `/api/auth/register`, `/api/auth/login` -> `permitAll()`
  - `Line 80`: `/api/auth/logout` -> `authenticated()` *(positioned strictly **above** Line 81 `/api/auth/**` so logout cleanup runs strictly for valid logged-in tokens!)*
  - `Line 81`: `/api/auth/**` -> `permitAll()`
  - `Line 83`: `/ws/**` -> `permitAll()` *(HTTP WebSocket upgrade gate only; STOMP `CONNECT` enforces JWT inside `WebSocketConfig`)*
  - `Line 84`: `/api/admin/**` -> `hasRole("ADMIN")`
  - `Line 85`: `/api/users/me` -> `authenticated()` *(positioned strictly **above** Line 86 `/api/users/**` so regular `PLAYER` logins fetch their own profile cleanly!)*
  - `Line 86`: `/api/users/**` -> `hasRole("ADMIN")`
  - `Line 87`: `.anyRequest().authenticated()`
- **`JwtAuthenticationFilter` (`Lines 89, 123–161`):** Added via `new JwtAuthenticationFilter()` (NEVER `@Component`, avoiding double Tomcat + Security filter registration). Reads `Authorization: Bearer `, validates signature & expiry via `extractUsernameIfValid`, loads `User`, creates `UsernamePasswordAuthenticationToken` with `ROLE_PLAYER` or `ROLE_ADMIN`, and stores it into `SecurityContextHolder` (`Line 155`) for `@AuthenticationPrincipal`.
- **CORS & Password Encoding (`Lines 105–121`):** Uses `setAllowedOriginPatterns(allowedOrigins)` (`Line 108` — required over plain `setAllowedOrigins` when `allowCredentials(true)` is enabled so Spring doesn't throw startup exceptions) and registers `BCryptPasswordEncoder` (`Line 120`).

---

## 6. JWT Signing & Verification Line-by-Line (`JwtService.java`)

[JwtService.java](../backend/src/main/java/com/quizroyale/quiz_royale/services/user/JwtService.java#L1-L89):

1. **`Lines 19–26`:** Injects `jwt.secret` and `jwt.expiration-ms`, storing `volatile String cachedSecretRaw` + `volatile SecretKey cachedSigningKey`.
2. **`getSigningKey()` (`Lines 28–37`):** Decodes `secretKey` from Base64 once into an HMAC-SHA key (`Keys.hmacShaKeyFor`), caching it across threads and refreshing automatically if `secretKey` changes during unit tests. *(Why Base64? Binary cryptographic keys contain non-printable bytes that break `.properties` / Docker env strings cleanly encoded into ASCII `A–Z, a–z, 0–9, +, /, =`.)*
3. **`generateToken(User)` (`Lines 39–51`):** Sets `sub = username`, custom claims `userId` & `role`, `issuedAt = now`, `expiration = now + jwtExpirationMs` (`24h`), and `.signWith(getSigningKey())` (using `HS384` for our 48-byte dev secret).
4. **`extractUsernameIfValid` & `getClaims` (`Lines 61–79`):** Verifies the HMAC signature in one pass (`Jwts.parser().verifyWith(getSigningKey()).build().parseSignedClaims(token)`), verifies `!claims.getExpiration().before(new Date())`, and catches `JwtException | IllegalArgumentException` to return `null` cleanly instead of throwing `500` on garbage/expired headers.

---

## 7. Live STOMP WebSocket Door & Auth Interceptor (`WebSocketConfig.java`)

[WebSocketConfig.java](../backend/src/main/java/com/quizroyale/quiz_royale/config/WebSocketConfig.java#L1-L116):

```mermaid
sequenceDiagram
    participant C as Browser (@stomp/stompjs)
    participant SEC as SecurityConfig (/ws permitAll)
    participant WS as WebSocketConfig (/ws origin check)
    participant INT as JwtStompAuthInterceptor (preSend)
    participant BRK as SimpleBroker (/topic and /queue)
    participant CTRL as BattleWebSocketController

    C->>SEC: GET /ws HTTP/1.1 + Upgrade: websocket + Origin
    SEC->>WS: Passes origin whitelist (allowedOriginPatterns)
    WS-->>C: 101 Switching Protocols

    C->>INT: STOMP CONNECT + header Authorization Bearer JWT
    Note over INT: Line 77: MessageHeaderAccessor.getAccessor mutates live message - Validates JWT, loads User, sets authToken
    INT-->>C: STOMP CONNECTED (authenticated Principal bound to session)

    C->>INT: STOMP SUBSCRIBE /topic/room/K7M2P9 & /user/queue/battle
    INT->>BRK: accessor.getUser() != null -> Registers session subscriptions

    C->>INT: STOMP SEND /app/room/K7M2P9/ready {"ready":true}
    INT->>CTRL: Routes /app/... -> toggleReady(roomCode, req, principal)
    CTRL->>BRK: Sends READY_CHANGED to /topic/room/K7M2P9
```

- **`registerStompEndpoints` (`Lines 47–52`):** Exposes `/ws` and checks `setAllowedOriginPatterns(allowedOriginPatterns)` (preventing Cross-Site WebSocket Hijacking from unauthorized origins).
- **`configureMessageBroker` (`Lines 54–62`):**
  - `enableSimpleBroker("/topic", "/queue")` (`Line 57`): In-memory subscriber router for room broadcasts (`/topic/room/{code}`) and private per-user replies (`/queue/battle`, `/queue/errors`, `/queue/reply`).
  - `setApplicationDestinationPrefixes("/app")` (`Line 59`): Routes client `SEND` frames prefixed `/app/...` to `@MessageMapping` controller methods.
  - `setUserDestinationPrefix("/user")` (`Line 61`): Resolves `/user/queue/...` destinations per authenticated `Principal.getName()` via `SimpMessagingTemplate.convertAndSendToUser`.
- **`configureClientInboundChannel` & `JwtStompAuthInterceptor` (`Lines 64–115`):**
  ```java
  // WebSocketConfig.java (Lines 76-113)
  StompHeaderAccessor accessor = MessageHeaderAccessor.getAccessor(message, StompHeaderAccessor.class);
  if (StompCommand.CONNECT.equals(accessor.getCommand())) {
      String token = authHeader.substring(7);
      String username = jwtService.extractUsernameIfValid(token);
      User user = userRepository.findByUsername(username).orElse(null);
      // ...null checks throw MessageDeliveryException...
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
  - **Critical Line `77` (`MessageHeaderAccessor.getAccessor` vs `.wrap`):** Calling `StompHeaderAccessor.wrap(message)` creates a shallow **detached copy**, discarding `accessor.setUser(authToken)` when Spring dispatches subsequent frames. Calling **`MessageHeaderAccessor.getAccessor(message, StompHeaderAccessor.class)`** modifies the live mutable message header accessor directly so authentication persists across every `SEND`, `SUBSCRIBE`, and `DISCONNECT`.
  - **`CONNECT` (`Lines 82–105`):** Requires `Authorization: Bearer JWT`, validates token via `jwtService`, loads `User`, builds `UsernamePasswordAuthenticationToken`, and calls `accessor.setUser(authToken)`.
  - **`SEND` / `SUBSCRIBE` (`Lines 106–111`):** Rejects unauthenticated frames immediately (`"Unauthenticated STOMP session"`).

---

## 8. End-to-End Request Flows (Auth, Solo Practice, Live Battle)

### Flow A: 4-Layer Password Complexity & Auth Lifecycle
1. On registration (`POST /api/auth/register`), [PasswordPolicy.java](../backend/src/main/java/com/quizroyale/quiz_royale/services/user/PasswordPolicy.java#L14-L39) enforces `^(?=.*[a-z])(?=.*[A-Z])(?=.*\d)(?=.*[^A-Za-z0-9\s])\S{8,128}$` across 4 layers:
   - **Layer 1 (Client UX):** Live validation checklist in [AuthPage.tsx#L9-L25](../frontend/src/pages/AuthPage.tsx#L9-L25).
   - **Layer 2 (`@Valid` Boundary):** `@Pattern` annotation in [RegisterRequest.java#L19](../backend/src/main/java/com/quizroyale/quiz_royale/dto/user/RegisterRequest.java#L19).
   - **Layer 3 (Service Rule):** `PasswordPolicy.validateForRegistration` in [UserService.java#L35](../backend/src/main/java/com/quizroyale/quiz_royale/services/user/UserService.java#L35) rejects passwords containing the user's trimmed `username` (`>= 3` chars, case-insensitive).
   - **Layer 4 (Prod Startup Guard):** [DataInitializer.java#L33-L37](../backend/src/main/java/com/quizroyale/quiz_royale/config/DataInitializer.java#L33-L37) rejects weak `ADMIN_PASSWORD` when `enforceStrongAdminPassword=true`.
2. `UserService.register` unconditionally assigns `User.Role.PLAYER` (`RegisterRequest` contains no role field!).
3. `AuthContext` saves the returned `24h` JWT into `localStorage['qr_jwt_token']`, discards expired local tokens synchronously on page load (`isTokenExpired`), verifies active tokens with `GET /api/users/me`, and on Sign out invokes `POST /api/auth/logout` + clears browser `seenQuestionIds` in `sessionStorage` & legacy `localStorage`.

### Flow B: Solo Practice Session Lifecycle
1. Clicking Begin / Quick Drill launches a concurrent `3 -> 2 -> 1` overlay ([MatchCountdownOverlay.tsx](../frontend/src/components/MatchCountdownOverlay.tsx)) alongside `POST /api/practice/start` (passing `excludeQuestionIds` from `seenQuestions.ts`).
2. `PracticeService.startSession` deletes completed sessions owned by the caller, draws unseen questions randomly first (`QuestionService.selectQuestionsWithExclusions`) before wrapping randomly once exhausted, snapshots them into `practice_questions`, sets `sessionDeadline` (`30s–30m`, default `180s` if `TIMED`), and masks `score = 0` + `review = []` + `correctOption = null`.
3. Selecting `A–D` / `1–4` stays purely local (`0ms`); clicking **`Next Question`** jumps at `0ms` on `session.questions[]` while `useSerializedStepQueue` records `POST /api/practice/{id}/next` in the background; finishing awaits queued saves and unlocks full `review[]` & explanations (`user_category_stats` retains lifetime mastery even after session cleanup).

### Flow C: Live Multiplayer Battle Engine (`BattleService`)
1. Room codes (`6` chars avoiding lookalikes `0/O/1/I`) are generated via `SecureRandom` in REST `POST /api/battle/rooms`.
2. Guests join via `POST /join`, open `/ws`, send STOMP `CONNECT` + `SUBSCRIBE`, toggle Ready via STOMP (`/app/room/{code}/ready`, falling back to REST `/ready`), and Host starts via `/start` (with optional `excludeQuestionIds`) triggering synchronized `3 -> 2 -> 1` launch overlays on Host and Guest screens.
3. All mutating `BattleService` methods acquire `synchronized (lockFor(code))` (`256` lock stripes), execute SQL inside `TransactionTemplate`, commit DB changes *before* releasing the lock, then send STOMP frames via `publishEvents` and schedule/cancel daemon timers cleanly.
4. Players toggle choices at `0ms`, advance independently via `POST /next` queued sequentially in `useSerializedStepQueue`, earn flat `+100` pts (masked as `0` until `MATCH_COMPLETED`), and survive drops cleanly inside the `30s` multi-tab disconnect grace window (covered completely in [06-REALTIME-PRACTICE-AND-BATTLE-DEEP-DIVE.md](06-REALTIME-PRACTICE-AND-BATTLE-DEEP-DIVE.md)).

---

## 9. Startup Seeding & Bulk CSV Import Pipeline (`DataInitializer` + `QuestionImportService`)

```mermaid
flowchart LR
    UI["AdminPage.tsx FormData append file"] --> API["apiFetch skips Content-Type JSON"]
    API --> SPRING["Spring Multipart limit 5MB"]
    SPRING -- "Over 5MB" --> G413["GlobalExceptionHandler -> 413 JSON"]
    SPRING -- "Missing file part" --> G400["GlobalExceptionHandler -> 400 JSON"]
    SPRING --> CTRL["AdminQuestionController POST /api/admin/questions/import"]
    CTRL --> SVC["QuestionImportService importCsvFile -> importFromStream"]
    SVC --> DB["1 Bulk Lowercase Query + HashSet Check + saveAll"]
```

### 9.1 [DataInitializer.java](../backend/src/main/java/com/quizroyale/quiz_royale/config/DataInitializer.java#L1-L59)
- Checks `!userRepository.existsByUsername(adminUsername) && !userRepository.existsByEmail(adminEmail)` (`Line 39`) before creating the `ADMIN` account (lets you add extra admin accounts in production later by changing **both** `ADMIN_USERNAME` and `ADMIN_EMAIL` + `ADMIN_PASSWORD`).
- Reads `app.seed.questions` (`true` in dev -> loads all `1,000` curated questions from `classpath:data/questions-seed.csv` when `questionRepository.count() == 0`; `false` in prod -> empty starter bank for admin CSV uploads).

### 9.2 [QuestionImportService.java](../backend/src/main/java/com/quizroyale/quiz_royale/services/question/QuestionImportService.java#L1-L293)
- **UTF-8 BOM Stripping (`Lines 70–72`):** Strips Excel's invisible `\uFEFF` byte-order mark before header validation (`Lines 165–180`).
- **O(1) Bulk Duplicate Detection (`Line 60`):** Calls `findAllLowercaseQuestionTexts()` once into a `HashSet<String>` — validating `1,000` rows in memory in milliseconds instead of running `1,000` individual `SELECT` queries.
- **Custom State-Machine `parseCsvLine` (`Lines 255–292`) vs. `line.split(",")`:** Standard `String.split(",")` corrupts fields containing commas (`"Atomicity, Consistency"`) or escaped quotes (`""ACID""`). `parseCsvLine` walks character-by-character toggling `inQuotes` (`""` inside quotes appends a literal `"`; unquoted `,` splits fields; leaving `inQuotes == true` returns `null` for `"Malformed CSV quotes"`).
- **Category Alias Mapping (`Lines 213–241`):** Accepts `"C++"`/`"C_PLUS_PLUS"` (`CPP`), `"OS"` (`OPERATING_SYSTEMS`), `"OOP"`/`"OBJECT_ORIENTED_PROGRAMMING"` (`OOPS`), `"CN"`/`"NETWORKS"`/`"NETWORKING"` (`COMPUTER_NETWORKS`), `"SYS_DESIGN"`/`"SYSTEMS_DESIGN"` (`SYSTEM_DESIGN`), and `"DB"`/`"DATABASE"`/`"DATABASES"` (`DBMS`). Invalid rows are logged into `invalidRows` while valid rows batch-commit via `saveAll` (`Lines 158–160`).

---

## 10. Structured Error Formatting (`GlobalExceptionHandler.java`) & Browser Debugging

[GlobalExceptionHandler.java](../backend/src/main/java/com/quizroyale/quiz_royale/config/GlobalExceptionHandler.java#L1-L89) catches REST errors using `@RestControllerAdvice` so every endpoint outputs `{ timestamp, status, error, message, errors? }`:

| Lines | `@ExceptionHandler` Method | Status & Trigger |
|---|---|---|
| `21–29` | `handleResponseStatusException` | Preserves HTTP status (`400`/`401`/`403`/`404`/`409`/`500`) and reason from services |
| `31–38` | `handleValidationErrors` | Formats `@Valid` field errors (`MethodArgumentNotValidException`) into `"errors": { field: message }` |
| `40–47` | `handleUnreadableJson` | Catches invalid JSON syntax or invalid enum string (`400`) |
| `49–53` | `handleTypeMismatch` | Catches bad URL/query type such as `/api/practice/abc` (`400`) |
| `55–62` | `handleMissingPart` | Missing `"file"` field on CSV upload (`400`) |
| `64–72` | `handleMaxUploadSize` | Resolves status `413` cleanly (`HttpStatus.resolve(413)`) when uploaded CSV exceeds `5 MB` |

*(STOMP errors inside `@MessageMapping` handlers are intercepted separately by `BattleWebSocketController.@MessageExceptionHandler` at [Lines 60–69](../backend/src/main/java/com/quizroyale/quiz_royale/controllers/battle/BattleWebSocketController.java#L60-L69) and pushed privately to `/user/queue/errors`.)*

---

## 11. Critical Invariants Table ("What Breaks If You Remove This?")

| Critical Line / Setting | Exact Reference | Failure Mode If Changed Incorrectly |
|---|---|---|
| `spring.jpa.open-in-view=false` | [application.properties#L23](../backend/src/main/resources/application.properties#L23) | DB connections stay held during slow HTTP JSON writes, exhausting free cloud Postgres pools |
| `DB_CLOSE_DELAY=-1` | [application.properties#L10](../backend/src/main/resources/application.properties#L10) | H2 drops all tables automatically if open connections hit `0` between boot phases |
| No fallback on `${JWT_SECRET}` & `${ADMIN_PASSWORD}` | [application-prod.properties#L27](../backend/src/main/resources/application-prod.properties#L27) | Production deploy could accidentally boot with public default secrets |
| `/api/users/me` listed before `/api/users/**` | [SecurityConfig.java#L85-L86](../backend/src/main/java/com/quizroyale/quiz_royale/config/SecurityConfig.java#L85-L86) | Regular `PLAYER` logins get `403 Forbidden` when fetching their own session profile |
| `new JwtAuthenticationFilter()` (not `@Component`) | [SecurityConfig.java#L89](../backend/src/main/java/com/quizroyale/quiz_royale/config/SecurityConfig.java#L89) | `@Component` causes double filter registration across Tomcat + Spring Security |
| `/ws/**` `.permitAll()` + STOMP `CONNECT` check | [SecurityConfig.java#L83](../backend/src/main/java/com/quizroyale/quiz_royale/config/SecurityConfig.java#L83) | Blocking `/ws/**` in HTTP breaks browser `new WebSocket()` handshakes completely |
| `MessageHeaderAccessor.getAccessor(...)` vs `.wrap(...)` | [WebSocketConfig.java#L77](../backend/src/main/java/com/quizroyale/quiz_royale/config/WebSocketConfig.java#L77) | `.wrap(...)` drops `accessor.setUser(authToken)`, causing every `SEND` / `SUBSCRIBE` to reject |
| `TransactionTemplate` inside `synchronized (lock)` | [BattleService.java#L506-L574](../backend/src/main/java/com/quizroyale/quiz_royale/services/battle/BattleService.java#L506-L574) | Method-level `@Transactional` unlocks before SQL commits, letting racing threads read stale scores |
