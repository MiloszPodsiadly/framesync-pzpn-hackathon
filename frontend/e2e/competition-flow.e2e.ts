import { expect, test } from "@playwright/test";
import type { Page } from "@playwright/test";
import type {
  GenerateScheduleResponse,
  PlanningInput,
  ScheduleDetails,
} from "../src/shared/api/types";

const seasonId = "edition:demo-2027";

async function submitGeneration(page: Page): Promise<{ scheduleId: string }> {
  const responsePromise = page.waitForResponse(
    (response) =>
      response.url().endsWith("/api/v1/schedules/generate") &&
      response.request().method() === "POST",
  );
  await page.getByRole("button", { name: "Generuj terminarz" }).click();
  const response = await responsePromise;
  expect(response.status()).toBe(201);
  const result = (await response.json()) as GenerateScheduleResponse;
  expect(result.scheduleCreated).toBe(true);
  expect(result.fixtureCount).toBe(12);
  if (!result.validationReport) throw new Error("Generation returned no validation report.");
  expect(result.validationReport.valid).toBe(true);
  expect(result.validationReport.violationCount).toBe(0);
  if (!result.scheduleId) throw new Error("Generation returned no saved schedule ID.");
  return { scheduleId: result.scheduleId };
}

async function loadPlanningInput(page: Page): Promise<PlanningInput> {
  const response = await page.request.get(
    `/api/v1/competition-seasons/${encodeURIComponent(seasonId)}/planning-input`,
  );
  expect(response.ok()).toBe(true);
  return (await response.json()) as PlanningInput;
}

async function loadSavedSchedule(
  page: Page,
  scheduleId: string,
) {
  const response = await page.request.get(`/api/v1/schedules/${encodeURIComponent(scheduleId)}`);
  expect(response.ok()).toBe(true);
  const schedule = (await response.json()) as ScheduleDetails;
  expect(schedule.assignments).toHaveLength(12);
  expect(new Set(schedule.assignments.map((item) => item.roundNumber)).size).toBe(6);
  expect(schedule.validationReport.valid).toBe(true);
  expect(schedule.validationReport.violationCount).toBe(0);
  return schedule;
}

test("desktop real generation remains readable after reload", async ({ page }, testInfo) => {
  test.skip(testInfo.project.name !== "desktop-chromium", "Desktop viewport flow");

  await page.goto("/planning");
  await expect(page.getByRole("heading", { name: "Nowy terminarz" })).toBeVisible();
  const generated = await submitGeneration(page);
  await expect(page.getByRole("heading", { name: "Terminarz zapisany" })).toBeVisible();

  await page.getByRole("link", { name: "Otwórz terminarz" }).click();
  await expect(page.getByRole("heading", { name: "Terminarz rozgrywek" })).toBeVisible();
  await expect(page.getByRole("heading", { name: "Wynik poprawny" })).toBeVisible();
  await expect(page.getByRole("table").getByRole("row")).toHaveCount(13);
  await loadSavedSchedule(page, generated.scheduleId);

  await page.reload();
  await expect(page.getByRole("heading", { name: "Terminarz rozgrywek" })).toBeVisible();
  await expect(page.getByRole("table").getByRole("row")).toHaveCount(13);
  await loadSavedSchedule(page, generated.scheduleId);
});

test("desktop venue block is sent to the real solver", async ({ page }, testInfo) => {
  test.skip(testInfo.project.name !== "desktop-chromium", "Desktop venue-block flow");

  const input = await loadPlanningInput(page);
  const venue = input.venues[0];
  const firstRound = input.rounds[0];
  const slot = firstRound?.kickoffSlots[0];
  if (!venue || !firstRound || !slot) {
    throw new Error("The demo season has no venue or kickoff slot for the block test.");
  }

  await page.goto("/planning");
  await page.getByLabel("Stadion").selectOption(venue.venueId);
  await page.getByLabel("Termin do zablokowania").selectOption(`${firstRound.roundId}|${slot.kickoffAt}`);
  await page.getByRole("button", { name: "Dodaj blokadę" }).click();
  await expect(page.getByText("1 / 32")).toBeVisible();

  const generated = await submitGeneration(page);
  await expect(page.getByRole("heading", { name: "Terminarz zapisany" })).toBeVisible();
  const schedule = await loadSavedSchedule(page, generated.scheduleId);
  const blockedStart = Date.parse(slot.kickoffAt);
  const blockedEnd = blockedStart + input.matchDurationSeconds * 1000;
  const overlap = schedule.assignments.some((assignment) => {
    const assignmentStart = Date.parse(assignment.kickoffAt);
    const assignmentEnd = assignmentStart + assignment.occupiedDurationSeconds * 1000;
    return assignment.venueId === venue.venueId &&
      assignmentStart < blockedEnd &&
      blockedStart < assignmentEnd;
  });
  expect(overlap).toBe(false);
});

test("mobile schedule uses cards without page overflow", async ({ page }, testInfo) => {
  test.skip(testInfo.project.name !== "mobile-chromium", "Mobile viewport flow");

  await page.goto("/planning");
  const generated = await submitGeneration(page);
  await page.getByRole("link", { name: "Otwórz terminarz" }).click();
  await expect(page.getByRole("heading", { name: "Terminarz rozgrywek" })).toBeVisible();
  await expect(page.getByRole("article")).toHaveCount(12);
  await expect.poll(() => page.evaluate(() => document.documentElement.scrollWidth <= document.documentElement.clientWidth)).toBe(true);
  await loadSavedSchedule(page, generated.scheduleId);

  await page.reload();
  await expect(page.getByRole("heading", { name: "Terminarz rozgrywek" })).toBeVisible();
  await expect(page.getByRole("article")).toHaveCount(12);
  await expect.poll(() => page.evaluate(() => document.documentElement.scrollWidth <= document.documentElement.clientWidth)).toBe(true);
});
