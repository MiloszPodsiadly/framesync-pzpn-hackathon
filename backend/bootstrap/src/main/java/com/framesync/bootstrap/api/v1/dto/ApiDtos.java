package com.framesync.bootstrap.api.v1.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.util.List;

public final class ApiDtos {
  private ApiDtos() {}

  public record CompetitionResponse(
      String competitionId, String code, String name, String type, String dataStatus) {}

  public record CompetitionSeasonResponse(
      String competitionSeasonId,
      String competitionId,
      String competitionCode,
      String competitionName,
      String competitionType,
      String dataStatus,
      String seasonId,
      String seasonName,
      LocalDate startsOn,
      LocalDate endsOn,
      String businessZone,
      String provenance,
      boolean demo) {}

  public record PlanningInputResponse(
      String competitionSeasonId,
      String competitionCode,
      String competitionName,
      String seasonName,
      String provenance,
      boolean demo,
      String businessZone,
      int roundCount,
      int fixtureCount,
      long matchDurationSeconds,
      List<TeamResponse> teams,
      List<VenueResponse> venues,
      List<RoundResponse> rounds) {}

  public record TeamResponse(
      String teamId, String teamName, String category, String clubId, String clubName) {}

  public record VenueResponse(String venueId, String venueName, String timeZone) {}

  public record RoundResponse(
      String roundId,
      int number,
      Instant startsAt,
      Instant endsAt,
      List<KickoffSlotResponse> kickoffSlots) {}

  public record KickoffSlotResponse(
      LocalDateTime localDateTime, String zoneId, String offset, OffsetDateTime kickoffAt) {}

  public record GenerateScheduleRequest(
      @NotBlank @Size(max = 120) String competitionSeasonId,
      @Size(max = 32) List<@Valid VenueUnavailabilityRequest> venueUnavailability) {
    public GenerateScheduleRequest {
      venueUnavailability =
          venueUnavailability == null ? List.of() : List.copyOf(venueUnavailability);
    }
  }

  public record VenueUnavailabilityRequest(
      @NotBlank @Size(max = 120) String venueId,
      @NotNull OffsetDateTime start,
      @NotNull OffsetDateTime end) {}

  public record GenerateScheduleResponse(
      boolean scheduleCreated,
      String scheduleId,
      String status,
      int candidateCount,
      long solverDurationMillis,
      int fixtureCount,
      ValidationReportResponse validationReport,
      List<String> diagnostics) {}

  public record ScheduleSummaryResponse(
      String scheduleId,
      String competitionSeasonId,
      Instant createdAt,
      String solverStatus,
      int fixtureCount,
      int candidateCount,
      long solverDurationMillis) {}

  public record ScheduleDetailsResponse(
      String scheduleId,
      String competitionSeasonId,
      Instant createdAt,
      String solverStatus,
      int fixtureCount,
      int candidateCount,
      long solverDurationMillis,
      ValidationReportResponse validationReport,
      List<AssignmentResponse> assignments) {}

  public record AssignmentResponse(
      String fixtureId,
      String roundId,
      int roundNumber,
      String homeTeamId,
      String homeTeamName,
      String homeClubName,
      String awayTeamId,
      String awayTeamName,
      String awayClubName,
      OffsetDateTime kickoffAt,
      String venueId,
      String venueName,
      long occupiedDurationSeconds) {}

  public record ValidationReportResponse(
      boolean valid,
      int violationCount,
      int scheduledMatchCount,
      List<ValidationViolationResponse> violations,
      List<TeamMetricsResponse> teamMetrics) {}

  public record ValidationViolationResponse(
      String ruleCode, String message, String fixtureId, String resourceId) {}

  public record TeamMetricsResponse(
      String teamId, String teamName, int homeMatches, int awayMatches) {}
}
