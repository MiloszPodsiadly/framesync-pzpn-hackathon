export interface Competition {
  competitionId: string;
  code: string;
  name: string;
  type: "OFFICIAL_LEAGUE" | "DEMONSTRATION" | string;
  dataStatus: string;
}

export interface CompetitionSeason {
  competitionSeasonId: string;
  competitionId: string;
  competitionCode: string;
  competitionName: string;
  competitionType: string;
  dataStatus: string;
  seasonId: string;
  seasonName: string;
  startsOn: string;
  endsOn: string;
  businessZone: string;
  provenance: string;
  demo: boolean;
}

export interface Team {
  teamId: string;
  teamName: string;
  category: string;
  clubId: string;
  clubName: string;
}

export interface Venue {
  venueId: string;
  venueName: string;
  timeZone: string;
}

export interface KickoffSlot {
  localDateTime: string;
  zoneId: string;
  offset: string;
  kickoffAt: string;
}

export interface CompetitionRound {
  roundId: string;
  number: number;
  startsAt: string;
  endsAt: string;
  kickoffSlots: KickoffSlot[];
}

export interface PlanningInput {
  competitionSeasonId: string;
  competitionCode: string;
  competitionName: string;
  seasonName: string;
  provenance: string;
  demo: boolean;
  businessZone: string;
  roundCount: number;
  fixtureCount: number;
  matchDurationSeconds: number;
  teams: Team[];
  venues: Venue[];
  rounds: CompetitionRound[];
}

export interface TeamMetric {
  teamId: string;
  teamName: string;
  homeMatches: number;
  awayMatches: number;
}

export interface ValidationViolation {
  ruleCode: string;
  message: string;
  fixtureId: string | null;
  resourceId: string | null;
}

export interface ValidationReport {
  valid: boolean;
  violationCount: number;
  scheduledMatchCount: number;
  violations: ValidationViolation[];
  teamMetrics: TeamMetric[];
}

export interface ScheduleSummary {
  scheduleId: string;
  competitionSeasonId: string;
  createdAt: string;
  solverStatus: "OPTIMAL" | "FEASIBLE" | string;
  fixtureCount: number;
  candidateCount: number;
  solverDurationMillis: number;
}

export interface Assignment {
  fixtureId: string;
  roundId: string;
  roundNumber: number;
  homeTeamId: string;
  homeTeamName: string;
  homeClubName: string;
  awayTeamId: string;
  awayTeamName: string;
  awayClubName: string;
  kickoffAt: string;
  venueId: string;
  venueName: string;
  occupiedDurationSeconds: number;
}

export interface ScheduleDetails extends ScheduleSummary {
  validationReport: ValidationReport;
  assignments: Assignment[];
}

export interface VenueUnavailability {
  venueId: string;
  start: string;
  end: string;
}

export interface GenerateScheduleRequest {
  competitionSeasonId: string;
  venueUnavailability: VenueUnavailability[];
}

export type SolverStatus = "OPTIMAL" | "FEASIBLE" | "INFEASIBLE" | "UNKNOWN";

export interface GenerateScheduleResponse {
  scheduleCreated: boolean;
  scheduleId: string | null;
  status: SolverStatus;
  candidateCount: number;
  solverDurationMillis: number;
  fixtureCount: number;
  validationReport: ValidationReport | null;
  diagnostics: string[];
}

export interface ProblemDetails {
  type?: string;
  title?: string;
  status: number;
  detail?: string;
  instance?: string;
  code?: string;
  [extension: string]: unknown;
}
