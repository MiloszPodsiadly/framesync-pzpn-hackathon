import type {
  Competition,
  CompetitionSeason,
  GenerateScheduleRequest,
  GenerateScheduleResponse,
  PlanningInput,
  ProblemDetails,
  ScheduleDetails,
  ScheduleSummary,
} from "./types";

export class ApiError extends Error {
  readonly status: number;
  readonly problem: ProblemDetails | null;

  constructor(status: number, problem: ProblemDetails | null) {
    super(problem?.detail || "Nie udało się połączyć z FrameSync API.");
    this.name = "ApiError";
    this.status = status;
    this.problem = problem;
  }
}

async function requestJson<T>(path: string, init?: RequestInit): Promise<T> {
  let response: Response;
  try {
    response = await fetch(path, {
      ...init,
      headers: {
        Accept: "application/json, application/problem+json",
        ...init?.headers,
      },
    });
  } catch {
    throw new ApiError(0, null);
  }

  if (!response.ok) {
    const body: unknown = await response.json().catch(() => null);
    const problem = isProblemDetails(body) ? body : null;
    throw new ApiError(response.status, problem);
  }

  return (await response.json()) as T;
}

function isProblemDetails(value: unknown): value is ProblemDetails {
  return (
    typeof value === "object" &&
    value !== null &&
    "status" in value &&
    typeof value.status === "number"
  );
}

export function getCompetitions(): Promise<Competition[]> {
  return requestJson("/api/v1/competitions");
}

export function getCompetitionSeasons(): Promise<CompetitionSeason[]> {
  return requestJson("/api/v1/competition-seasons");
}

export function getPlanningInput(competitionSeasonId: string): Promise<PlanningInput> {
  return requestJson(
    `/api/v1/competition-seasons/${encodeURIComponent(competitionSeasonId)}/planning-input`,
  );
}

export function getSchedules(competitionSeasonId: string): Promise<ScheduleSummary[]> {
  return requestJson(
    `/api/v1/competition-seasons/${encodeURIComponent(competitionSeasonId)}/schedules`,
  );
}

export function getSchedule(scheduleId: string): Promise<ScheduleDetails> {
  return requestJson(`/api/v1/schedules/${encodeURIComponent(scheduleId)}`);
}

export function generateSchedule(
  request: GenerateScheduleRequest,
): Promise<GenerateScheduleResponse> {
  return requestJson("/api/v1/schedules/generate", {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify(request),
  });
}
