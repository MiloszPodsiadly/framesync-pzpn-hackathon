# FrameSync

Football Scheduling & Optimization Platform. FS-001 includes a Java 25 backend, PostgreSQL 19 with fictional demo data, OR-Tools CP-SAT scheduling, independent validation, transactional schedule history, a versioned REST API, and a React operational frontend. Local runtime, native solver, API, database persistence, and desktop/mobile browser checks passed. Scope is in [docs/branch-scope.md](docs/branch-scope.md); module boundaries are in [docs/architecture.md](docs/architecture.md).

## Competition workspace API

Prompt 05 implements the local `/api/v1` API. The checked OpenAPI 3.1 contract is [docs/api/openapi.yaml](docs/api/openapi.yaml).

- `GET /api/v1/competitions` — three official catalog entries without season data and the separate fictional demo competition.
- `GET /api/v1/competition-seasons` — available demo season metadata.
- `GET /api/v1/competition-seasons/{id}/planning-input` — teams, venues, rounds, kickoff slots, and demo provenance.
- `POST /api/v1/schedules/generate` — run the real solver for the demo season; accepts at most 32 venue availability blocks.
- `GET /api/v1/competition-seasons/{id}/schedules` — saved schedules, newest first.
- `GET /api/v1/schedules/{id}` — saved assignments, validation report, and solver metrics.

Example generation request:

```json
{
  "competitionSeasonId": "edition:demo-2027",
  "venueUnavailability": [
    {
      "venueId": "venue:bursztyn",
      "start": "2027-01-09T14:30:00+01:00",
      "end": "2027-01-09T16:30:00+01:00"
    }
  ]
}
```

A successful solve returns `201 Created`, a `Location` header, `scheduleCreated: true`, the schedule ID, solver metrics, and an independent validation report. A resolved no-solution result returns `200 OK`, for example `{"scheduleCreated":false,"scheduleId":null,"status":"INFEASIBLE","candidateCount":0,"solverDurationMillis":4,"fixtureCount":0,"validationReport":null,"diagnostics":["A fixture has no candidate kickoff slot."]}`. `UNKNOWN` uses the same no-schedule response shape with `status: "UNKNOWN"`; it remains distinct from `INFEASIBLE`. Invalid input, missing IDs, concurrent generation, and unprocessable planning windows use Problem Details responses. These examples describe the fictional local demo and do not claim league data, PZPN integration, or compliance.

## Standalone offline round-only runner

`backend:offline-runner` builds a local JSON command-line tool for round-only schedules. It calls the same CP-SAT solver and independent validator as the application. This versioned JSON protocol is internal and local; it is not an official jury contract or a PZPN integration. The examples under `examples/offline/` use synthetic team IDs and are not league data.

Build the self-contained runtime distribution with Java 25 and Gradle 9.9.3:

```powershell
.\gradlew.bat --no-daemon :backend:offline-runner:installDist
```

The output is `backend/offline-runner/build/install/framesync-offline/`. It contains the launcher and runtime JARs, including OR-Tools native artifacts. To build inside Docker without installing Java or Gradle on the host:

```powershell
docker run --rm -v "${PWD}:/workspace" -w /workspace gradle:9.9.3-jdk25-noble gradle --no-daemon :backend:offline-runner:installDist
```

Run the distribution directly on a compatible Java 25 host in competition-budget mode:

```powershell
backend/offline-runner/build/install/framesync-offline/bin/framesync-offline.bat --competition --input examples/offline/feasible-eight-team.local.json
```

Or run it from a clean Java container with no network, Gradle cache, database, or project services:

```powershell
docker run --rm --network none `
  -v "${PWD}/backend/offline-runner/build/install/framesync-offline:/opt/runner:ro" `
  -v "${PWD}/examples/offline:/inputs:ro" `
  -w /tmp eclipse-temurin:25.0.5.1_2-jdk-noble `
  /opt/runner/bin/framesync-offline --input /inputs/feasible-eight-team.local.json
```

Pass `--input <file>` or `--input -` to read JSON from standard input. Competition mode has a trusted 60-second default; a caller may lower it with `--competition-budget-millis <1..60000>`. JSON `runBudget` fields can reduce the trusted total/search budget, but cannot extend it or remove the runner's response reserve. The default mode remains local for compatibility; `--local` makes that choice explicit and allows JSON-configured runs up to one hour.

Competition execution is capped at 16 teams, matching the current tested single/double round-robin scale. Standard output contains exactly one JSON response; timing and runtime diagnostics go to standard error. The cooperative end-to-end deadline starts when the Java CLI enters `main` and covers argument/input parsing, native initialization, model construction, search, validation and serialization. Cold JVM process startup is measured separately by the subprocess smoke test. CP-SAT's time limit is cooperative; the test also applies an external process timeout and measures from launch through complete output and process termination. The local target is at most 50 seconds, with the test killing a stuck process after 55 seconds. A future jury adapter is not present or tested; its trusted 60-second deadline must start before fetch and include submission. A resolved feasible or infeasible result exits 0; invalid input exits 2 and a runtime failure exits 1. `UNKNOWN` remains unresolved and is never reported as infeasible. See [the feasible sample](examples/offline/feasible-eight-team.local.json) and [the infeasible sample](examples/offline/infeasible-page-five.local.json).

## Docker workspace

Runtime requirement: Docker Desktop with Linux containers (or Docker Engine with Compose). Java 25 is required only for running the Gradle backend quality gates directly on the host; Docker builds use the pinned JDK image and the checked-in Gradle wrapper.

PowerShell, from the repository root:

```powershell
if (!(Test-Path .env)) { Copy-Item .env.example .env }
docker compose up -d --build
docker compose ps
```

Linux/macOS, from the repository root:

```sh
test -f .env || cp .env.example .env
docker compose up -d --build
docker compose ps
```

Open the application at `http://127.0.0.1:8080`. Nginx serves the frontend and proxies `/api` to the backend. The backend health endpoint is only available inside the Compose network at `http://backend:8080/actuator/health`; neither backend nor PostgreSQL has a host port. PostgreSQL 19 stores data in a named persistent volume mounted at `/var/lib/postgresql`. The default `demo` profile seeds three official catalog entries without season data and a separate fictional competition. Local credentials are deliberately limited to development and are documented in `.env.example`.

To try the demo, open **Rozgrywki**, select the separate demo season, then use **Planowanie → Generuj terminarz**. Open **Terminarz** to inspect the saved result and its validation report. The API and UI make no claim of official league data, PZPN integration, or compliance.

The backend native runtime check can be run with:

```powershell
docker compose run --rm backend --verify-native-solver
```

Run the backend formatting check, unit tests, PostgreSQL migration/seed integration test, and native solver test with:

```powershell
./gradlew --no-daemon spotlessCheck verifyArchitectureBoundaries test :backend:bootstrap:bootJar
```

The PostgreSQL integration test uses Testcontainers when `FRAMESYNC_TEST_JDBC_URL` is unset. To run it against an already-running PostgreSQL 19 service without starting a nested container, set `FRAMESYNC_TEST_JDBC_URL`, `FRAMESYNC_TEST_DB_USERNAME`, and `FRAMESYNC_TEST_DB_PASSWORD`; the test creates and removes a uniquely named temporary database.

Stop services while preserving the database volume with `docker compose down`.

**Local data reset warning:** `docker compose down --volumes` permanently deletes the Compose PostgreSQL volume, including saved schedules. Run it only when you intentionally want to erase this local database. No project instructions or validation scripts remove volumes.

## Frontend workspace

The Polish-language React frontend is in `frontend/`; it uses strict TypeScript, Vite, Tailwind CSS, React Router, and TanStack Query. It reads the real `/api/v1` endpoints through the Vite `/api` proxy during local development. No remote images, fonts, or demo API responses are bundled into the application. Fictional data is identified as demo data.

Requirements: Node.js `^24.15.0 || >=26.0.0` and pnpm `12.27.0`.

```powershell
cd frontend
pnpm install --frozen-lockfile
pnpm lint
pnpm typecheck
pnpm test
pnpm build
pnpm test:e2e
pnpm audit --audit-level high
```

The frontend reads the backend API from the same-origin `/api` path; the Vite development proxy targets `http://127.0.0.1:8080`. The Docker image builds with the frozen pnpm lockfile and serves static assets from Nginx.

`pnpm test:e2e` requires the Compose stack to be running. On Linux hosts without the required browser libraries, install them with `pnpm --dir frontend exec playwright install --with-deps chromium`.

## Runtime and browser validation

The Node validation script uses only real HTTP endpoints and the real Compose backend, solver, and database. It checks the catalog, generates and reloads schedules, repeats generation, applies a venue block, verifies a contradictory venue restriction creates no schedule, checks persistence after a backend restart, and confirms API errors do not become SPA pages. Its Compose project name must begin with `framesync-fs001-p07-`, keeping its database volume separate from the normal local workspace.

PowerShell, from the repository root:

```powershell
$env:FRAMESYNC_COMPOSE_PROJECT = 'framesync-fs001-p07-local'
docker compose -p $env:FRAMESYNC_COMPOSE_PROJECT up -d --build
node scripts/runtime-validation.mjs
pnpm --dir frontend exec playwright install chromium
node scripts/run-browser-validation.mjs
docker compose -p $env:FRAMESYNC_COMPOSE_PROJECT down
```

Linux/macOS, from the repository root:

```sh
export FRAMESYNC_COMPOSE_PROJECT=framesync-fs001-p07-local
docker compose -p "$FRAMESYNC_COMPOSE_PROJECT" up -d --build
node scripts/runtime-validation.mjs
pnpm --dir frontend exec playwright install chromium
node scripts/run-browser-validation.mjs
docker compose -p "$FRAMESYNC_COMPOSE_PROJECT" down
```

The browser suite uses Chromium at 1440 px and 390 px, talks to the real API, and writes an HTML report plus screenshots/traces on failure. The wrapper prints the test exit code and saves project-scoped Compose logs under `.tools` if the browser run fails. The final `down` stops only the isolated test project and preserves its test volume.
