# FS-001 branch scope

Status: implementation through Prompt 09 is complete. Local validation was recorded on 2026-12-10; check the GitHub Actions run for this branch before treating remote CI as passed.

## Included

- A separate competition catalog for Ekstraklasa, 1. Liga, and 2. Liga, without invented season data.
- A clearly identified fictional demo competition with four teams, six rounds, and twelve fixtures.
- A Java 25 backend with independent schedule validation, OR-Tools CP-SAT generation, PostgreSQL persistence, schedule history, and a versioned REST API.
- A Polish React workspace for competition overview, planning, and schedule review.
- A local Docker Compose runtime and automated backend, frontend, API, database, solver, and browser validation.

## Excluded

- Real league rosters or schedules, a complete 54-team/918-match solve, and comprehensive federation rule coverage.
- An official PZPN integration, Extranet client, PZPN+ integration, or claims of PZPN approval or compliance.
- Production account management, authorization, distributed workers, and deployment infrastructure beyond the local Compose workspace.

All fictional fixtures are demo data. The implementation covers only the explicitly implemented FS-001 rules. Module and dependency boundaries are in [architecture.md](architecture.md).

## Validation record

| Check | Result | Evidence |
|---|---|---|
| Backend format, architecture boundaries, tests, and executable archive | PASS | Java 25 Linux container; 43 tests, 0 failures, 0 errors, 0 skipped. The documented Gradle command is `./gradlew --no-daemon spotlessCheck verifyArchitectureBoundaries test :backend:bootstrap:bootJar`. |
| Frontend install, lint, typecheck, unit tests, and production build | PASS | Node.js 24.20.0 and pnpm 12.27.0; 7 unit tests passed. Commands are listed in the [frontend instructions](../README.md#frontend-workspace). |
| Dependency audit | PASS | `pnpm audit --audit-level high`; no known frontend vulnerabilities reported. |
| Docker runtime, API persistence, and native solver | PASS | Isolated Compose validation; schedule persistence survived backend restart; native solver returned `OPTIMAL` for a feasible case and `INFEASIBLE` for a contradictory case. |
| Browser flow | PASS with conditional skips | Playwright: 3 passed and 3 viewport-conditional skips across desktop and mobile projects. |
| GitHub Actions workflow syntax | PASS | `actionlint .github/workflows/backend-validation.yml`. This validates syntax only; inspect the GitHub Actions result for each branch push separately. |
| Docker Scout image scan | BLOCKED | Docker Scout requires Docker Hub sign-in in this environment. |
| Trivy image scan | NOT RUN | Trivy was not installed in the validation environment. |

## Remaining verification

Review the GitHub Actions run created by the branch push before recording the remote CI outcome. Docker Scout and Trivy image scans were not completed locally. Flyway 13.12.2 reports that its published PostgreSQL support matrix currently stops at 18; migrations and runtime checks passed against PostgreSQL 19.0, but that upstream compatibility warning remains.
