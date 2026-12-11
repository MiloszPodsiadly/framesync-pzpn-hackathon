# FS-001 branch scope

Status: the original four-team demo through Prompt 09 remains implemented. A separate round-only planning core and local offline runner have been added as a qualification foundation. GitHub Actions CI is removed for the hackathon work period. Official qualification fixtures, the full rule catalogue, and jury protocol are not available here, so qualification is not verified.

## Included

- A separate competition catalog for Ekstraklasa, 1. Liga, and 2. Liga, without invented season data.
- A clearly identified fictional demo competition with four teams, six rounds, and twelve fixtures.
- A Java 25 backend with independent schedule validation, OR-Tools CP-SAT generation, PostgreSQL persistence, schedule history, and a versioned REST API.
- A Polish React workspace for competition overview, planning, and schedule review.
- A local Docker Compose runtime and automated backend, frontend, API, database, solver, and browser validation.
- A separate round-only single/double round-robin solver path with independent validation, plus an internal packaged JSON CLI. Synthetic examples are local solver regressions only.

## Excluded

- Real league rosters or schedules, a complete 54-team/918-match solve, and comprehensive federation rule coverage.
- An official PZPN integration, Extranet client, PZPN+ integration, or claims of PZPN approval or compliance.
- Production account management, authorization, distributed workers, and deployment infrastructure beyond the local Compose workspace.

All fictional fixtures are demo data. The implementation covers only the explicitly implemented FS-001 rules. Module and dependency boundaries are in [architecture.md](architecture.md).

The original four-team time-slot demo remains the existing business application path. The round-only solver does not make that demo or this branch officially qualified. Local feasible and infeasible cases are self-authored; they do not replace the unavailable official five qualification cases or jury response.

## Validation record

| Check | Result | Evidence |
|---|---|---|
| Backend format, architecture boundaries, tests, and executable archive | PASS | Java 25 Linux container; 43 tests, 0 failures, 0 errors, 0 skipped. The documented Gradle command is `./gradlew --no-daemon spotlessCheck verifyArchitectureBoundaries test :backend:bootstrap:bootJar`. |
| Round-only domain, application, solver, and offline-runner checks | PASS | Docker `gradle:9.9.3-jdk25-noble`; `spotlessCheck`, `verifyArchitectureBoundaries`, and all four module test tasks passed on 2026-12-11. 59 tests, 0 failures, 0 errors, 0 skipped. Both packaged local examples ran in a Java 25 container with `--network none`: feasible returned 28 valid assignments; the page-five contradiction returned `INFEASIBLE`. |
| Backend quality task list (manual Docker run) | PASS | Docker `gradle:9.9.3-jdk25-noble`; `gradle spotlessCheck verifyArchitectureBoundaries test :backend:bootstrap:bootJar --no-daemon` passed with 66 tests, 0 failures/errors/skips. Testcontainers used `TESTCONTAINERS_HOST_OVERRIDE=host.docker.internal`; elapsed build time was 2 minutes. |
| Windows host integration attempt | FAIL; unresolved host-specific result | JDK 25 `:backend:bootstrap:test` started Testcontainers PostgreSQL and applied all migrations, but two schedule API tests received Problem Details that could not be decoded as `GenerateScheduleResponse` (`scheduleCreated` was null). The same backend test suite passed in Linux Docker; no application change was made from this host-only failure. |
| Frontend install, lint, typecheck, unit tests, and production build | PASS | Node.js 24.20.0 and pnpm 12.27.0; 7 unit tests passed. Commands are listed in the [frontend instructions](../README.md#frontend-workspace). |
| Dependency audit | PASS | `pnpm audit --audit-level high`; no known frontend vulnerabilities reported. |
| Docker runtime, API persistence, and native solver | PASS | Isolated Compose validation; schedule persistence survived backend restart; native solver returned `OPTIMAL` for a feasible case and `INFEASIBLE` for a contradictory case. |
| Browser flow | PASS with conditional skips | Playwright: 3 passed and 3 viewport-conditional skips across desktop and mobile projects. |
| Docker Scout image scan | BLOCKED | Docker Scout requires Docker Hub sign-in in this environment. |
| Trivy image scan | NOT RUN | Trivy was not installed in the validation environment. |

## Remaining verification

Official qualification remains unverified until the five official fixtures and jury protocol are supplied and exercised. The Windows-host schedule API integration result remains unresolved; the Linux Docker backend task list passed. GitHub Actions is not configured during the hackathon work period. Docker Scout and Trivy image scans were not completed locally. Flyway 13.12.2 reports that its published PostgreSQL support matrix currently stops at 18; migrations and runtime checks passed against PostgreSQL 19.0, but that upstream compatibility warning remains.
