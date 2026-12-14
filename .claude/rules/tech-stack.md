# Tech stack: exact versions and APIs

Checked on 2026-12-11 against `./mvnw dependency:list`, the jars in `~/.m2`, and a throwaway `postgres:18.7` container. Use these facts instead of guessing from older versions. When `pom.xml` or `docker-compose-dev.yaml` changes, check again and update this file (see "Refreshing" at the end). Frontend versions are in `frontend.md`.

## Backend versions

| Area | Version |
|---|---|
| JDK | Java 25 (Temurin 25.0.5.1). A login shell sets `JAVA_HOME` to 21: export 25 first (Commands in `CLAUDE.md`). |
| Build | Maven 3.10.2 through `backend/mvnw` (wrapper 3.3.4). The parent `spring-boot-starter-parent` 4.2.0 manages every version below, except ArchUnit and kafka-clients, which `pom.xml` pins. |
| Spring | Boot 4.2.0, Framework 7.1.0, Security 7.2.0, Data Redis 4.2.0 |
| Web | Spring MVC on Tomcat 11.0.27 (Jakarta Servlet), Jackson 3.1.8, Hibernate Validator 9.1.6 (Jakarta Validation 3.1) |
| Database | PostgreSQL 18.7, JDBC driver 42.7.14, HikariCP 7.1.0, Flyway 12.11.0 plus `flyway-database-postgresql` |
| Tests | JUnit Jupiter 6.1.3, AssertJ 3.27.7, Mockito 5.24.0, Awaitility 4.3.0, Testcontainers 2.0.5, ArchUnit 1.5.1 |
| Other | Micrometer 1.18.0, Logback 1.6.6, SLF4J 2.0.20, JSpecify 1.0.1, Lettuce 7.8.0, kafka-clients 4.4.0 |

Redis, cache and kafka-clients are in the build. `config/cache/CacheConfig` (started by José on 2026-12-12) sets up a Redis cache manager, but no method is cached yet; nothing uses kafka-clients (see Open decisions in `CLAUDE.md`).

## What changed from older versions

Check here before writing an import or an annotation from memory.

**Spring Boot 4 is split into modules.**
- Starters are per module: `spring-boot-starter-webmvc` (not `-web`), and each starter has a `-test` partner (`spring-boot-starter-webmvc-test`, `spring-boot-starter-jdbc-test`, and so on).
- Classes moved to per-module packages:
  - `@AutoConfigureMockMvc`, `@WebMvcTest`: `org.springframework.boot.webmvc.test.autoconfigure`
  - `@JdbcTest`, `@AutoConfigureTestDatabase`: `org.springframework.boot.jdbc.test.autoconfigure`
  - `DataSourceAutoConfiguration`, `JdbcClientAutoConfiguration`: `org.springframework.boot.jdbc.autoconfigure`
  - `UserDetailsServiceAutoConfiguration`: `org.springframework.boot.security.autoconfigure`
  - `EndpointRequest`: `org.springframework.boot.security.autoconfigure.actuate.web.servlet`. `PathRequest`: `org.springframework.boot.security.autoconfigure.web.servlet`
  - `HealthIndicator`, `Health`: `org.springframework.boot.health.contributor`
  - `TestRestTemplate`: `org.springframework.boot.resttestclient`
  - Unchanged: `@SpringBootTest` and `@TestConfiguration` in `org.springframework.boot.test.context`; `@ServiceConnection` in `org.springframework.boot.testcontainers.service.connection`
- `@MockBean` and `@SpyBean` no longer exist. Use `@MockitoBean` and `@MockitoSpyBean` (`org.springframework.test.context.bean.override.mockito`).
- `spring.mvc.problemdetails.enabled` defaults to `false`.

**Spring Framework 7.1**
- Null safety uses JSpecify (`org.jspecify.annotations.Nullable`, `@NonNull`). `org.springframework.lang.Nullable` is deprecated.
- Retries need no new dependency (not `spring-retry`): `@Retryable` and `@ConcurrencyLimit` in `org.springframework.resilience.annotation`, turned on with `@EnableResilientMethods`; `RetryTemplate` and `RetryPolicy` in `org.springframework.core.retry`.
- `JdbcClient` (`org.springframework.jdbc.core.simple`): `sql(..)`, `param(name, value)`, `params(Map)`, `paramSource(record or bean)`, then `query(Class or RowMapper)` with `single()`, `optional()`, `list()`, `set()` or `stream()`; `update()` returns the row count; `update(KeyHolder, "id")`; `batch()`. `single()` throws `EmptyResultDataAccessException` when there is no row.
- MVC tests use AssertJ's `MockMvcTester` (`org.springframework.test.web.servlet.assertj`), as in `SecurityConfigTest`. `RestTestClient` (`org.springframework.test.web.servlet.client`) also exists.
- Errors: `ProblemDetail` (`org.springframework.http`), `ErrorResponseException` (`org.springframework.web`), `ResponseEntityExceptionHandler` (`org.springframework.web.servlet.mvc.method.annotation`).

**Spring Security 7.2**
- Lambda DSL only: `csrf(..)`, `cors(..)`, `authorizeHttpRequests(..)` and the rest take a `Customizer`. The no-argument versions and `and()` are gone.
- `HttpSecurity.build()` declares no checked exception, so a `SecurityFilterChain` bean method needs no `throws Exception`.

**Jackson 3**
- Packages are `tools.jackson.*` (`tools.jackson.databind.json.JsonMapper`, `tools.jackson.databind.ObjectMapper`). The annotations stay in `com.fasterxml.jackson.annotation.*` (jackson-annotations 2.21).
- `tools.jackson.core.JacksonException` extends `RuntimeException`: there is no checked `JsonProcessingException` to catch.

**Testcontainers 2**
- Artifact names start with `testcontainers-` (`testcontainers-postgresql`, `testcontainers-junit-jupiter`).
- Use `org.testcontainers.postgresql.PostgreSQLContainer` (not generic). `org.testcontainers.containers.PostgreSQLContainer` is deprecated.
- There is no Redis module in the build: Redis is a `GenericContainer` with `@ServiceConnection(name = "redis")` (see `TestcontainersConfiguration`).

**JUnit 6** keeps the JUnit 5 packages (`org.junit.jupiter.api`).

**PostgreSQL 18** (tested on `postgres:18.7`)
- `uuidv7()` is built in, with no extension. `V1__create_core_tables.sql` uses it.
- `RETURNING` can read `old` and `new` values: `UPDATE ... WHERE id = :id AND status = 'AUTHORIZED' RETURNING old.status, new.status`.

**Flyway 12** needs the `flyway-database-postgresql` module (already in the build). `spring.flyway.clean-disabled` defaults to `true`.

## How the project is wired

- Profiles: see "Done" in `CLAUDE.md`.
- Docker Compose support (`spring-boot-docker-compose`): reads `../docker-compose-dev.yaml`, runs `docker compose up` (skipped if the services already run) and `docker compose stop` when the app stops. It is skipped in tests (`spring.docker.compose.skip.in-tests` defaults to `true`). Tests get their databases from `TestcontainersConfiguration`, which each `@SpringBootTest` class imports with `@Import`.
- Configuration classes, under `gateway`:
  - `config/ClockConfig`: the `Clock` bean (`Clock.systemUTC()`).
  - `config/security/SecurityConfig`: two `SecurityFilterChain`s; CORS for `/api/v1/**` from `env.frontend.allowed-origins`.
  - `config/i18n/`: resolves `Accept-Language` to `en` or `es`; messages in `messages.properties` and `messages_es.properties` (UTF-8).
  - `config/GlobalExceptionHandler`: `@RestControllerAdvice` that maps `exception/ApiException` subclasses to `ErrorResponse`.
- Migrations: `backend/src/main/resources/db/migration/`, with `spring.flyway.validate-migration-naming: true`.

## Local services (`docker-compose-dev.yaml`)

| Service | Image | Port | Notes |
|---|---|---|---|
| postgres | `postgres:18.7` | 127.0.0.1:5432 | database `gateway`, user and password `root` (development only) |
| redis | `redis:7` | 6379 | |
| kafka | `apache/kafka:4.4.0` | 9092 | no configuration yet |
| backend | built from `backend/Dockerfile` (`eclipse-temurin:25-jdk` builds the jar, `25-jre` runs it) | 127.0.0.1:8080 | reaches the others by name (`postgres`, `redis`) |
| frontend | built from `frontend/Dockerfile` (`node:24-alpine`, packages installed in the image, runs Vite) | 127.0.0.1:5173 | `frontend/src` and `frontend/public` are mounted read-only; `BACKEND_URL` tells Vite where `/api` goes |

The backend serves on port 8080. The Vite dev server (5173) forwards `/api` to `BACKEND_URL`, or to `http://localhost:8080` when it isn't set.

`make start` runs everything in containers. `./mvnw spring-boot:run` starts only postgres, redis and kafka, the list in `spring.docker.compose.start.arguments` (`application-dev.yaml`): a new infrastructure service has to be added there too. With the backend container and the Mac's backend both running there is no error: `localhost:8080` reaches the Mac and `127.0.0.1:8080` the container (tested with curl, 2026-12-14). Changes in `frontend/src` and `frontend/public` reload by themselves. Anything else (backend code, `package.json`, `index.html`, `vite.config.ts`) needs `make start` again, which rebuilds the image and replaces the container only if something changed. The jar has no `spring-boot-docker-compose`, so the container doesn't try to start compose. Checked 2026-12-14: both ways of running answer 200 on `/actuator/health`.

## Refreshing

- Backend: `cd backend && ./mvnw -o -q dependency:list -DincludeScope=test -DoutputFile=<file>` (with JDK 25), then read `<file>`.
- A class's package: `unzip -l <jar> | grep <ClassName>` on the jar in `~/.m2`.
- Frontend: in `frontend/`, `node -p "require('./node_modules/<package>/package.json').version"`.
