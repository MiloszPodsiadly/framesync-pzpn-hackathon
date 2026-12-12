# FrameSync architecture and verified baseline

Status: FS-001 implementation contract, established 2026-12-09.

## Runtime shape

One Spring Boot backend, one PostgreSQL database, and a React SPA served by Nginx. Nginx is the browser entry point and proxies `/api` to the backend. The backend performs synchronous, bounded demo planning with OR-Tools CP-SAT, independently validates a complete result, then persists it transactionally.

## Module boundaries

```text
backend/domain                 no internal module dependencies; no Spring, SQL, JSON, or OR-Tools
backend/application            -> domain
backend/scheduling-engine      -> domain + application solver port; no Spring or JDBC
backend/infrastructure         -> domain + application repository ports; JDBC/Flyway adapters
backend/bootstrap              -> remaining backend modules; Spring MVC, configuration, HTTP DTOs
backend/offline-runner         -> application + scheduling-engine; internal JSON CLI, no Spring/JDBC
frontend                       React + TypeScript strict; typed REST client, no scheduling truth in UI
```

The validator recomputes schedule invariants from the planning problem and assignments; it does not depend on solver status, candidate generation, or the CP-SAT model. SQL rows and HTTP DTOs are separate from domain types. The scheduling engine accepts the immutable application solver port input and returns typed status, assignments, candidate count, measured CP-SAT duration, and diagnostics. Round hints from the circle-method generator are solver hints only; CP-SAT may assign fixtures to other rounds.

`application.port.in.GenerateSchedule` is the synchronous entry port. Its use case reads the repeatable-read planning snapshot, releases that database transaction before calling the solver, independently validates the complete result, then asks the schedule repository to persist it. The repository transaction covers the schedule header and all assignments. Schedule history is append-only for successful runs; a database identity order selects the latest schedule deterministically. One JVM-wide guard permits one active generation per backend instance, and requests can add at most 32 venue-unavailability intervals. The solver's configured duration remains bounded at ten seconds for the demo.

`RoundOnlyProblem` is a separate immutable domain input for competitions planned only by round. It has no venue, kickoff, club, or persistence requirements. `RoundScheduleSolver` is the shared application port implemented by the CP-SAT engine; the standalone CLI and any application adapter use `SolveRoundOnlyScheduleUseCase`, which independently validates every successful result before returning it. The CLI's Jackson parser and output adapter live in `backend/offline-runner`, outside the domain. Its Gradle Application distribution packages runtime JARs, including OR-Tools native artifacts, without merging JNI libraries.

## Version baseline checked against official sources

Versions below are the implementation baseline. Builds, integration tests, and native runtime behavior were checked on 2026-12-10; Flyway's PostgreSQL 19 support note remains an upstream compatibility caveat.

| Component | Selected version | Verification |
|---|---:|---|
| Java toolchain | Eclipse Temurin JDK 25.0.5.1+2; Java 25 | Current Temurin JDK 25 build found in Adoptium Marketplace. |
| Gradle wrapper | 9.9.3 | Gradle release recommends 9.9.3; its compatibility matrix supports running Gradle on Java 25 from 9.1.0 onward. |
| Java formatter | Spotless 8.10.4 + google-java-format 1.36.1 | Selected after 1.37.0 failed under Spotless/JDK 25; the 1.36.1 run completed successfully. |
| Spring Boot | 4.2.0 | Official requirements list Java 17–27 and Gradle 8.14+ or 9.x. |
| OR-Tools Java | 9.15.6755 | Stable release and Maven artifact available; Gradle resolves the locked `ortools-linux-x86-64` runtime artifact, and native loading passed in the final Linux image. |
| PostgreSQL image | `postgres:19.0-bookworm` | PostgreSQL 19.0 was released on 2026-11-19; the Docker Official Image tag is available. |
| Flyway | 13.12.2 | Latest engine release found at the check date. The official PostgreSQL database support page lists versions through 18, not 19. The initial migration succeeded on PostgreSQL 19.0 on 2026-12-10; Flyway still emits its newer-than-verified warning. |
| PostgreSQL JDBC | 42.7.15 | Current pgJDBC release; includes fixes for issues affecting versions through 42.7.14. |
| Testcontainers | 2.0.5 | Current stable release found at the check date. Use its 2.x artifact coordinates and APIs. |
| Node.js | 24.20.0 | Version used for the frontend stage and pinned in the Docker build image; the package range also accepts Node.js 26+. |
| pnpm | 12.27.0 | Exact frontend package-manager pin; pnpm 12.27.0 release notes are dated 2026-12-04. |
| Backend build image | `eclipse-temurin:25.0.5.1_2-jdk-noble` | Exact official Docker Hub tag; build uses the checked Gradle wrapper and its published distribution checksum. |
| Backend runtime image | `eclipse-temurin:25.0.5.1_2-jre-noble` | Exact official Docker Hub tag available; glibc-based runtime candidate for OR-Tools JNI. |
| Frontend build image | `node:24.20.0-bookworm-slim` | Exact Docker Official Image tag; used to build the SPA with the locked pnpm toolchain. |
| Frontend runtime image | `nginx:1.30.9-alpine3.24` | Exact Docker Official Image tag; serves static assets and proxies `/api` to the private backend service. |
| Playwright | 1.65.2 | Exact `@playwright/test` dependency; Chromium desktop and mobile viewport projects are defined in the frontend suite. |

Spring Boot's dependency management supplies compatible versions for managed libraries. Direct dependencies are locked per Gradle module; frontend packages and the pnpm lockfile are pinned exactly.

## Dependency directions

```text
domain <- application <- scheduling-engine
   ^          ^
   +----------+---------- infrastructure
                         ^
                    bootstrap
offline-runner -> application + scheduling-engine
```

`domain` stays framework-free. `application` owns inbound/outbound use case and repository/solver ports. `scheduling-engine` implements the solver port and accepts immutable planning input. `infrastructure` implements repository ports using Spring JDBC and Flyway. `bootstrap` wires adapters and exposes versioned REST endpoints.

The offline runner is an independent adapter over `application` and `scheduling-engine`; it does not depend on Spring Boot, bootstrap, infrastructure, PostgreSQL, or Compose. It keeps its versioned internal JSON protocol and adds a separate PZPN file-protocol adapter outside the domain. The file adapter is not a live API integration or a claim of PZPN approval or compliance.

## PostgreSQL compatibility note

Flyway's published verification matrix currently lists PostgreSQL through version 18. Migrations V1-V5, seed integration, and live runtime checks passed against the actual `postgres:19.0-bookworm` image on 2026-12-10. Flyway still emits its newer-than-verified warning; keep testing future migrations against PostgreSQL 19 and report a concrete failure before considering an alternative.
