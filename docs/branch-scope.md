# FrameSync branch scope

Status: the original four-team demo through Prompt 09 remains implemented. The competition CLI supports 2–25 teams, byes, mirrored legs, and the seven removable hard rules. Live qualification and scoring remain unverified. GitHub Actions CI is removed for the hackathon work period.

## Included

- A separate competition catalog for Ekstraklasa, 1. Liga, and 2. Liga, without invented season data.
- A clearly identified fictional demo competition with four teams, six rounds, and twelve fixtures.
- A Java 25 backend with independent schedule validation, OR-Tools CP-SAT generation, PostgreSQL persistence, schedule history, and a versioned REST API.
- A Polish React workspace for competition overview, planning, and schedule review.
- A local Docker Compose runtime and automated backend, frontend, API, database, solver, and browser validation.
- A separate round-only single/double round-robin solver path with independent validation, plus an internal packaged JSON CLI. Synthetic examples are local solver regressions only.
- A separate official PZPN file-protocol adapter and local harness for the supplied public test package. The package and expected files stay in ignored `.datasets/`; live API submission is not part of this checkpoint.

## Excluded

- Real league rosters or schedules, a complete 54-team/918-match solve, and comprehensive federation rule coverage.
- An official PZPN integration, Extranet client, PZPN+ integration, or claims of PZPN approval or compliance.
- Production account management, authorization, distributed workers, and deployment infrastructure beyond the local Compose workspace.

All fictional fixtures are demo data. The demo and FS-001 planning path cover only the explicitly implemented FS-001 rules. Module and dependency boundaries are in [architecture.md](architecture.md).

The original four-team time-slot demo remains the existing business application path. The round-only solver does not make that demo or this branch officially qualified. Local synthetic cases are regressions only. Passing the public base package locally does not establish a live API flag, final score, PZPN integration, or compliance.

## Validation record

| Check | Result | Evidence |
|---|---|---|
| Backend format, architecture boundaries, tests, and executable archive | PASS | Java 25 Linux container; 43 tests, 0 failures, 0 errors, 0 skipped. The documented Gradle command is `./gradlew --no-daemon spotlessCheck verifyArchitectureBoundaries test :backend:bootstrap:bootJar`. |
| Round-only domain, application, solver, and offline-runner checks | PASS | Docker `gradle:9.9.3-jdk25-noble`; `spotlessCheck`, `verifyArchitectureBoundaries`, and all four module test tasks passed on 2026-12-11. 59 tests, 0 failures, 0 errors, 0 skipped. Both packaged local examples ran in a Java 25 container with `--network none`: feasible returned 28 valid assignments; the page-five contradiction returned `INFEASIBLE`. |
| FS-002 Prompt 01 official local base gate | PASS | Five entries discovered from `.datasets/pzpn2026/tests/index.json` passed the unchanged official validator; 3 feasible and 2 proven infeasible. Root `solve.sh` also passed a relabeled team/rule ID and shuffled-order probe with solver cwd `/tmp`. Cold process wall time was 2.864-3.054 s; stdout was empty. Condition scores on the three feasible base cases were K5/K6 `0/0`, K5/K7 `0.1429/0`, and K8 `0`; soft optimization remains open. `verifyArchitectureBoundaries :backend:offline-runner:test :backend:offline-runner:installDist --offline` passed in Linux Docker after mounting `.tools/gradle-home`. |
| FS-002 Prompt 02 jury client | BLOCKED for live Gate B; PASS for mocks | `python scripts/competition/test_jury_client.py`: 7 tests passed, including raw JSON submission, rate limit, delayed request cancellation, ambiguous POST no-replay, solver timeout, incumbent-before-kill handling, and official feasible-result validation. `python scripts/competition/jury.py qualify --dry-run` made no network request. No live endpoint was called because `PZPN_API_KEY` is absent from the execution environment. |
| FS-002 Prompt 03 hard model and scale | PASS | In networkless Linux Docker with 2 CPUs, 1 GiB RAM and 128 PIDs, `python3 scripts/run-pzpn-public-tests.py --suite hard --large-timeout-seconds 60 --large-target-seconds 60 --relabel-probe` passed 25/25 public cases in 0.90–1.17 s including startup. `python3 scripts/competition/scale-tests.py` passed 48/48 size/leg combinations, 12 exhaustive small-league comparisons, and four constrained 24/25-team cases plus four contradictions. The constrained feasible cases took 1.09–1.22 s. Peak container memory for the combined run was 305.3 MiB. The 60-second target for 24/25 teams is provisional. |
| Backend quality task list (manual Docker run) | PASS | Docker `gradle:9.9.3-jdk25-noble`; `gradle spotlessCheck verifyArchitectureBoundaries test :backend:bootstrap:bootJar --no-daemon` passed with 66 tests, 0 failures/errors/skips. Testcontainers used `TESTCONTAINERS_HOST_OVERRIDE=host.docker.internal`; elapsed build time was 2 minutes. |
| Windows host integration attempt | FAIL; unresolved host-specific result | JDK 25 `:backend:bootstrap:test` started Testcontainers PostgreSQL and applied all migrations, but two schedule API tests received Problem Details that could not be decoded as `GenerateScheduleResponse` (`scheduleCreated` was null). The same backend test suite passed in Linux Docker; no application change was made from this host-only failure. |
| Frontend install, lint, typecheck, unit tests, and production build | PASS | Node.js 24.20.0 and pnpm 12.27.0; 7 unit tests passed. Commands are listed in the [frontend instructions](../README.md#frontend-workspace). |
| Dependency audit | PASS | `pnpm audit --audit-level high`; no known frontend vulnerabilities reported. |
| Docker runtime, API persistence, and native solver | PASS | Isolated Compose validation; schedule persistence survived backend restart; native solver returned `OPTIMAL` for a feasible case and `INFEASIBLE` for a contradictory case. |
| Browser flow | PASS with conditional skips | Playwright: 3 passed and 3 viewport-conditional skips across desktop and mobile projects. |
| Docker Scout image scan | BLOCKED | Docker Scout requires Docker Hub sign-in in this environment. |
| Trivy image scan | NOT RUN | Trivy was not installed in the validation environment. |

## Remaining verification

Live API qualification and scoreboard status remain unverified; run `python scripts/competition/jury.py qualify` from the TeamMi terminal after the local build is ready. The Windows-host schedule API integration result remains unresolved; the Linux Docker backend task list passed. GitHub Actions is not configured during the hackathon work period. Docker Scout and Trivy image scans were not completed locally. Flyway 13.12.2 reports that its published PostgreSQL support matrix currently stops at 18; migrations and runtime checks passed against PostgreSQL 19.0, but that upstream compatibility warning remains.
