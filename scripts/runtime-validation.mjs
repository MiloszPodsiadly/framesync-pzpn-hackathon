import assert from "node:assert/strict";
import { execFileSync } from "node:child_process";
import { mkdirSync, writeFileSync } from "node:fs";
import { dirname, resolve } from "node:path";
import { fileURLToPath } from "node:url";

const projectName = process.env.FRAMESYNC_COMPOSE_PROJECT;
const baseURL = new URL(process.env.FRAMESYNC_BASE_URL ?? "http://127.0.0.1:8080");
const readyTimeoutMs = Number(process.env.FRAMESYNC_READY_TIMEOUT_MS ?? 180_000);
const repositoryRoot = resolve(dirname(fileURLToPath(import.meta.url)), "..");

assert.match(
  projectName ?? "",
  /^framesync-fs001-p07-[a-z0-9][a-z0-9_-]*$/,
  "Set FRAMESYNC_COMPOSE_PROJECT to an isolated framesync-fs001-p07-* project name.",
);
assert(Number.isInteger(readyTimeoutMs) && readyTimeoutMs > 0, "Ready timeout must be a positive integer.");

function log(message) {
  process.stdout.write(`${message}\n`);
}

async function request(path, init = {}) {
  const response = await fetch(new URL(path, baseURL), {
    ...init,
    headers: {
      Accept: "application/json, application/problem+json",
      ...(init.body ? { "Content-Type": "application/json" } : {}),
      ...init.headers,
    },
    signal: AbortSignal.timeout(45_000),
  });
  const text = await response.text();
  let body = null;
  if (text) {
    try {
      body = JSON.parse(text);
    } catch {
      body = text;
    }
  }
  return { response, body };
}

function expectStatus(result, expected, label) {
  assert.equal(
    result.response.status,
    expected,
    `${label}: expected HTTP ${expected}, received ${result.response.status}; body=${JSON.stringify(result.body)}`,
  );
}

async function getJson(path, label) {
  const result = await request(path);
  expectStatus(result, 200, label);
  return result.body;
}

function compose(args, options = {}) {
  return execFileSync("docker", ["compose", "-p", projectName, ...args], {
    cwd: repositoryRoot,
    encoding: "utf8",
    timeout: options.timeoutMs ?? 15_000,
    stdio: options.inherit ? "inherit" : ["ignore", "pipe", "pipe"],
  });
}

function saveProjectLogs() {
  try {
    const output = execFileSync(
      "docker",
      ["compose", "-p", projectName, "logs", "--no-color", "--timestamps", "--tail", "500"],
      { cwd: repositoryRoot, encoding: "utf8", timeout: 15_000, stdio: ["ignore", "pipe", "pipe"] },
    );
    const directory = resolve(repositoryRoot, ".tools");
    mkdirSync(directory, { recursive: true });
    const file = resolve(directory, `runtime-validation-${projectName}-${Date.now()}.log`);
    writeFileSync(file, output, { encoding: "utf8", flag: "wx" });
    process.stderr.write(`Compose logs saved to ${file}\n`);
  } catch (error) {
    process.stderr.write(`Could not collect Compose logs: ${error instanceof Error ? error.message : String(error)}\n`);
  }
}

async function waitForBackendHealth() {
  const deadline = Date.now() + readyTimeoutMs;
  let lastError = "backend health endpoint did not return UP";
  while (Date.now() < deadline) {
    try {
      const output = compose(
        [
          "exec",
          "-T",
          "backend",
          "curl",
          "--fail",
          "--silent",
          "--show-error",
          "http://127.0.0.1:8080/actuator/health",
        ],
        { timeoutMs: 5_000 },
      );
      if (JSON.parse(output).status === "UP") return;
    } catch (error) {
      lastError = error instanceof Error ? error.message : String(error);
    }
    await new Promise((resolveTimer) => setTimeout(resolveTimer, 1_000));
  }
  throw new Error(`Backend did not become healthy within ${readyTimeoutMs} ms: ${lastError}`);
}

async function generate(venueUnavailability, label) {
  const result = await request("/api/v1/schedules/generate", {
    method: "POST",
    body: JSON.stringify({
      competitionSeasonId: "edition:demo-2027",
      venueUnavailability,
    }),
  });
  return { ...result, label };
}

async function getSchedule(scheduleId) {
  return getJson(`/api/v1/schedules/${encodeURIComponent(scheduleId)}`, `schedule ${scheduleId}`);
}

async function listSchedules() {
  return getJson(
    "/api/v1/competition-seasons/edition:demo-2027/schedules",
    "saved schedule history",
  );
}

function assertCompleteSchedule(schedule, planning, label) {
  assert.equal(schedule.fixtureCount, planning.fixtureCount, `${label}: schedule fixture count`);
  assert.equal(schedule.assignments.length, planning.fixtureCount, `${label}: assignment count`);
  assert.equal(schedule.assignments.length, 12, `${label}: expected twelve fixtures`);
  assert.equal(new Set(schedule.assignments.map((item) => item.roundNumber)).size, planning.roundCount);
  assert.equal(planning.roundCount, 6, `${label}: expected six rounds`);
  assert.equal(schedule.validationReport.valid, true, `${label}: independent validation`);
  assert.equal(schedule.validationReport.violationCount, 0, `${label}: validation violations`);
  assert.equal(schedule.validationReport.scheduledMatchCount, 12);

  const teams = new Set(planning.teams.map((team) => team.teamId));
  assert.equal(teams.size, 4, `${label}: expected four teams`);
  for (const teamId of teams) {
    const home = schedule.assignments.filter((item) => item.homeTeamId === teamId).length;
    const away = schedule.assignments.filter((item) => item.awayTeamId === teamId).length;
    assert.equal(home, 3, `${label}: team ${teamId} home count`);
    assert.equal(away, 3, `${label}: team ${teamId} away count`);
  }

  for (const round of planning.rounds) {
    const roundMatches = schedule.assignments.filter((item) => item.roundNumber === round.number);
    assert.equal(roundMatches.length, 2, `${label}: round ${round.number} fixture count`);
    const participants = roundMatches.flatMap((item) => [item.homeTeamId, item.awayTeamId]);
    assert.equal(new Set(participants).size, teams.size, `${label}: one match per team in round ${round.number}`);
  }

  const pairDirections = new Map();
  for (const assignment of schedule.assignments) {
    const key = [assignment.homeTeamId, assignment.awayTeamId].sort().join("|");
    const directions = pairDirections.get(key) ?? new Set();
    directions.add(`${assignment.homeTeamId}>${assignment.awayTeamId}`);
    pairDirections.set(key, directions);
  }
  assert.equal(pairDirections.size, 6, `${label}: each pair must meet twice`);
  for (const directions of pairDirections.values()) {
    assert.equal(directions.size, 2, `${label}: each pair must play home and away`);
  }
}

function assertNoVenueOverlap(schedule, block) {
  const blockStart = Date.parse(block.start);
  const blockEnd = Date.parse(block.end);
  const overlapping = schedule.assignments.filter((assignment) => {
    if (assignment.venueId !== block.venueId) return false;
    const assignmentStart = Date.parse(assignment.kickoffAt);
    const assignmentEnd = assignmentStart + assignment.occupiedDurationSeconds * 1_000;
    return assignmentStart < blockEnd && blockStart < assignmentEnd;
  });
  assert.deepEqual(overlapping, [], `A fixture overlaps venue block ${block.venueId} ${block.start}–${block.end}`);
}

async function waitForApi() {
  const deadline = Date.now() + readyTimeoutMs;
  let lastError = "catalog endpoint did not return HTTP 200";
  while (Date.now() < deadline) {
    try {
      const result = await request("/api/v1/competitions");
      if (result.response.status === 200) return result.body;
      lastError = `HTTP ${result.response.status}`;
    } catch (error) {
      lastError = error instanceof Error ? error.message : String(error);
    }
    await new Promise((resolveTimer) => setTimeout(resolveTimer, 1_000));
  }
  throw new Error(`Frontend API proxy did not become ready within ${readyTimeoutMs} ms: ${lastError}`);
}

async function main() {
  await waitForBackendHealth();
  const competitions = await waitForApi();
  const official = competitions.filter((item) => item.type === "OFFICIAL_LEAGUE");
  assert.equal(official.length, 3, "catalog contains three official leagues");
  assert(official.every((item) => item.dataStatus === "NO_SEASON_DATA"));
  assert(competitions.some((item) => item.type === "DEMONSTRATION"));
  log("PASS catalog health and demo separation");

  const seasons = await getJson("/api/v1/competition-seasons", "competition seasons");
  const demoSeason = seasons.find((item) => item.competitionSeasonId === "edition:demo-2027");
  assert(demoSeason?.demo === true, "demo season is returned by the real API");
  const planning = await getJson(
    "/api/v1/competition-seasons/edition:demo-2027/planning-input",
    "demo planning input",
  );
  assert.equal(planning.teams.length, 4);
  assert.equal(planning.venues.length, 4);
  assert.equal(planning.roundCount, 6);
  assert.equal(planning.fixtureCount, 12);
  log("PASS season and real planning input");

  const missing = await request("/api/v1/competition-seasons/edition:missing/planning-input");
  expectStatus(missing, 404, "unknown API resource");
  assert.match(missing.response.headers.get("content-type") ?? "", /json/i);
  assert.equal(missing.body.status, 404, "API error remains an API response, not the SPA document");
  log("PASS API errors bypass SPA fallback");

  const initial = await generate([], "initial schedule");
  expectStatus(initial, 201, initial.label);
  assert.equal(initial.body.scheduleCreated, true);
  assert(initial.body.scheduleId);
  assert(initial.response.headers.get("location"));
  const firstSchedule = await getSchedule(initial.body.scheduleId);
  assertCompleteSchedule(firstSchedule, planning, "initial schedule");
  log(`PASS real generation and saved GET (${firstSchedule.assignments.length} fixtures, ${planning.roundCount} rounds)`);

  const repeated = await generate([], "repeated schedule");
  expectStatus(repeated, 201, repeated.label);
  assert.equal(repeated.body.scheduleCreated, true);
  assert.notEqual(repeated.body.scheduleId, initial.body.scheduleId);
  const repeatedSchedule = await getSchedule(repeated.body.scheduleId);
  assertCompleteSchedule(repeatedSchedule, planning, "repeated schedule");
  const fixtureIds = (schedule) => schedule.assignments.map((item) => item.fixtureId).sort();
  assert.deepEqual(fixtureIds(repeatedSchedule), fixtureIds(firstSchedule));
  log("PASS repeat generation creates a separate schedule with stable fixture IDs");

  const blockSource = repeatedSchedule.assignments[0];
  assert(blockSource, "repeated schedule has an assignment to block");
  const block = {
    venueId: blockSource.venueId,
    start: blockSource.kickoffAt,
    end: new Date(
      Date.parse(blockSource.kickoffAt) + blockSource.occupiedDurationSeconds * 1_000,
    ).toISOString(),
  };
  const blocked = await generate([block], "venue-block schedule");
  expectStatus(blocked, 201, blocked.label);
  assert.equal(blocked.body.scheduleCreated, true);
  const blockedSchedule = await getSchedule(blocked.body.scheduleId);
  assertCompleteSchedule(blockedSchedule, planning, "venue-block schedule");
  assert.deepEqual(fixtureIds(blockedSchedule), fixtureIds(firstSchedule));
  assertNoVenueOverlap(blockedSchedule, block);
  log("PASS real venue restriction removes overlapping occupancy");

  const beforeInfeasible = await listSchedules();
  const venueBlocks = planning.rounds.flatMap((round) =>
    round.kickoffSlots.map((slot) => ({
      venueId: block.venueId,
      start: slot.kickoffAt,
      end: new Date(Date.parse(slot.kickoffAt) + planning.matchDurationSeconds * 1_000).toISOString(),
    })),
  );
  assert(venueBlocks.length <= 32, "contradictory scenario stays within the API request limit");
  const infeasible = await generate(venueBlocks, "fully blocked venue");
  expectStatus(infeasible, 200, infeasible.label);
  assert.equal(infeasible.body.scheduleCreated, false);
  assert.equal(infeasible.body.scheduleId, null);
  assert.equal(infeasible.body.status, "INFEASIBLE");
  const afterInfeasible = await listSchedules();
  assert.deepEqual(
    afterInfeasible.map((item) => item.scheduleId).sort(),
    beforeInfeasible.map((item) => item.scheduleId).sort(),
    "infeasible generation does not create or replace a saved schedule",
  );
  log("PASS contradictory venue blocks do not change saved history");

  compose(["restart", "backend"], { timeoutMs: 60_000, inherit: true });
  await waitForBackendHealth();
  await waitForApi();
  const afterRestart = await getSchedule(blocked.body.scheduleId);
  assertCompleteSchedule(afterRestart, planning, "schedule after backend restart");
  log("PASS saved result remains available after backend restart");
}

main().catch((error) => {
  process.stderr.write(`FAIL ${error instanceof Error ? error.stack ?? error.message : String(error)}\n`);
  saveProjectLogs();
  process.exitCode = 1;
});
