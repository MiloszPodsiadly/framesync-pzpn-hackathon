package com.framesync.bootstrap.api.v1;

import com.framesync.application.port.out.CompetitionSeasonRepository.CompetitionSeasonDetails;
import com.framesync.application.validation.ScheduleValidator;
import com.framesync.bootstrap.api.v1.dto.ApiDtos.AssignmentResponse;
import com.framesync.bootstrap.api.v1.dto.ApiDtos.CompetitionResponse;
import com.framesync.bootstrap.api.v1.dto.ApiDtos.CompetitionSeasonResponse;
import com.framesync.bootstrap.api.v1.dto.ApiDtos.GenerateScheduleResponse;
import com.framesync.bootstrap.api.v1.dto.ApiDtos.KickoffSlotResponse;
import com.framesync.bootstrap.api.v1.dto.ApiDtos.PlanningInputResponse;
import com.framesync.bootstrap.api.v1.dto.ApiDtos.RoundResponse;
import com.framesync.bootstrap.api.v1.dto.ApiDtos.ScheduleDetailsResponse;
import com.framesync.bootstrap.api.v1.dto.ApiDtos.ScheduleSummaryResponse;
import com.framesync.bootstrap.api.v1.dto.ApiDtos.TeamMetricsResponse;
import com.framesync.bootstrap.api.v1.dto.ApiDtos.TeamResponse;
import com.framesync.bootstrap.api.v1.dto.ApiDtos.ValidationReportResponse;
import com.framesync.bootstrap.api.v1.dto.ApiDtos.ValidationViolationResponse;
import com.framesync.bootstrap.api.v1.dto.ApiDtos.VenueResponse;
import com.framesync.domain.Club;
import com.framesync.domain.Competition;
import com.framesync.domain.CompetitionType;
import com.framesync.domain.Fixture;
import com.framesync.domain.Ids.ClubId;
import com.framesync.domain.Ids.FixtureId;
import com.framesync.domain.Ids.RoundId;
import com.framesync.domain.Ids.TeamId;
import com.framesync.domain.Ids.VenueId;
import com.framesync.domain.KickoffSlot;
import com.framesync.domain.MatchAssignment;
import com.framesync.domain.PlanningProblem;
import com.framesync.domain.Round;
import com.framesync.domain.RoundWindow;
import com.framesync.domain.Schedule;
import com.framesync.domain.SchedulingResult;
import com.framesync.domain.Team;
import com.framesync.domain.TeamMatchCount;
import com.framesync.domain.ValidationReport;
import com.framesync.domain.Venue;
import java.time.OffsetDateTime;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;

@Component
public final class ApiResponseMapper {
  private final ScheduleValidator scheduleValidator;

  public ApiResponseMapper(ScheduleValidator scheduleValidator) {
    this.scheduleValidator = scheduleValidator;
  }

  public List<CompetitionResponse> competitions(List<Competition> competitions) {
    return competitions.stream().map(ApiResponseMapper::competition).toList();
  }

  public List<CompetitionSeasonResponse> competitionSeasons(
      List<CompetitionSeasonDetails> details) {
    return details.stream().map(ApiResponseMapper::competitionSeason).toList();
  }

  public PlanningInputResponse planningInput(PlanningProblem problem) {
    Map<ClubId, Club> clubs = new HashMap<>();
    problem.clubs().forEach(club -> clubs.put(club.id(), club));
    Map<RoundId, RoundWindow> windows = new HashMap<>();
    problem.roundWindows().forEach(window -> windows.put(window.roundId(), window));

    List<TeamResponse> teams =
        problem.teams().stream()
            .sorted(Comparator.comparing(team -> team.id().value()))
            .map(
                team -> {
                  Club club = clubs.get(team.clubId());
                  return new TeamResponse(
                      team.id().value(),
                      team.name(),
                      team.category().name(),
                      team.clubId().value(),
                      club.name());
                })
            .toList();
    List<VenueResponse> venues =
        problem.venues().stream()
            .sorted(Comparator.comparing(venue -> venue.id().value()))
            .map(ApiResponseMapper::venue)
            .toList();
    List<RoundResponse> rounds =
        problem.rounds().stream()
            .sorted(Comparator.comparingInt(Round::number))
            .map(round -> round(round, windows.get(round.id())))
            .toList();
    return new PlanningInputResponse(
        problem.competitionSeason().id().value(),
        problem.competition().code().value(),
        problem.competition().name(),
        problem.season().name(),
        problem.season().provenance().name(),
        problem.competition().type() == CompetitionType.DEMONSTRATION,
        problem.season().businessZone().getId(),
        problem.rounds().size(),
        problem.fixtures().size(),
        problem.matchDuration().toSeconds(),
        teams,
        venues,
        rounds);
  }

  public GenerateScheduleResponse generated(
      Schedule schedule,
      SchedulingResult result,
      ValidationReport validationReport,
      PlanningProblem problem) {
    return new GenerateScheduleResponse(
        true,
        schedule.id().value(),
        result.status().name(),
        result.candidateCount(),
        result.solverDuration().toMillis(),
        schedule.assignments().size(),
        validationReport(validationReport, problem),
        result.diagnostics());
  }

  public GenerateScheduleResponse noSchedule(SchedulingResult result) {
    return new GenerateScheduleResponse(
        false,
        null,
        result.status().name(),
        result.candidateCount(),
        result.solverDuration().toMillis(),
        0,
        null,
        result.diagnostics());
  }

  public List<ScheduleSummaryResponse> scheduleSummaries(List<Schedule> schedules) {
    return schedules.stream().map(ApiResponseMapper::scheduleSummary).toList();
  }

  public ScheduleDetailsResponse scheduleDetails(Schedule schedule, PlanningProblem problem) {
    Map<FixtureId, Fixture> fixtures = new HashMap<>();
    problem.fixtures().forEach(fixture -> fixtures.put(fixture.id(), fixture));
    Map<TeamId, Team> teams = new HashMap<>();
    problem.teams().forEach(team -> teams.put(team.id(), team));
    Map<ClubId, Club> clubs = new HashMap<>();
    problem.clubs().forEach(club -> clubs.put(club.id(), club));
    Map<VenueId, Venue> venues = new HashMap<>();
    problem.venues().forEach(venue -> venues.put(venue.id(), venue));
    Map<RoundId, Round> rounds = new HashMap<>();
    problem.rounds().forEach(round -> rounds.put(round.id(), round));

    List<AssignmentResponse> assignments =
        schedule.assignments().stream()
            .sorted(
                Comparator.comparingInt(
                        (MatchAssignment assignment) -> rounds.get(assignment.roundId()).number())
                    .thenComparing(assignment -> assignment.kickoff().kickoffAt())
                    .thenComparing(assignment -> assignment.fixtureId().value()))
            .map(
                assignment -> {
                  Fixture fixture = fixtures.get(assignment.fixtureId());
                  Team home = teams.get(fixture.homeTeamId());
                  Team away = teams.get(fixture.awayTeamId());
                  return new AssignmentResponse(
                      fixture.id().value(),
                      assignment.roundId().value(),
                      rounds.get(assignment.roundId()).number(),
                      home.id().value(),
                      home.name(),
                      clubs.get(home.clubId()).name(),
                      away.id().value(),
                      away.name(),
                      clubs.get(away.clubId()).name(),
                      offsetDateTime(assignment.kickoff()),
                      assignment.venueId().value(),
                      venues.get(assignment.venueId()).name(),
                      assignment.occupiedDuration().toSeconds());
                })
            .toList();
    ValidationReport report = scheduleValidator.validate(problem, schedule.assignments());
    return new ScheduleDetailsResponse(
        schedule.id().value(),
        schedule.competitionSeasonId().value(),
        schedule.createdAt(),
        schedule.solverStatus().name(),
        schedule.assignments().size(),
        schedule.candidateCount(),
        schedule.solverDuration().toMillis(),
        validationReport(report, problem),
        assignments);
  }

  private static CompetitionResponse competition(Competition competition) {
    return new CompetitionResponse(
        competition.id().value(),
        competition.code().value(),
        competition.name(),
        competition.type().name(),
        competition.dataStatus().name());
  }

  private static CompetitionSeasonResponse competitionSeason(CompetitionSeasonDetails details) {
    return new CompetitionSeasonResponse(
        details.competitionSeason().id().value(),
        details.competition().id().value(),
        details.competition().code().value(),
        details.competition().name(),
        details.competition().type().name(),
        details.competition().dataStatus().name(),
        details.season().id().value(),
        details.season().name(),
        details.season().startsOn(),
        details.season().endsOn(),
        details.season().businessZone().getId(),
        details.season().provenance().name(),
        details.competition().type() == CompetitionType.DEMONSTRATION);
  }

  private static VenueResponse venue(Venue venue) {
    return new VenueResponse(venue.id().value(), venue.name(), venue.timeZone().getId());
  }

  private static RoundResponse round(Round round, RoundWindow window) {
    List<KickoffSlotResponse> slots =
        window.kickoffSlots().stream().map(ApiResponseMapper::kickoffSlot).toList();
    return new RoundResponse(
        round.id().value(), round.number(), window.startsAt(), window.endsAt(), slots);
  }

  private static KickoffSlotResponse kickoffSlot(KickoffSlot slot) {
    return new KickoffSlotResponse(
        slot.localDateTime(),
        slot.zoneId().getId(),
        slot.offset().toString(),
        offsetDateTime(slot));
  }

  private static OffsetDateTime offsetDateTime(KickoffSlot slot) {
    return OffsetDateTime.ofInstant(slot.kickoffAt(), slot.offset());
  }

  private static ScheduleSummaryResponse scheduleSummary(Schedule schedule) {
    return new ScheduleSummaryResponse(
        schedule.id().value(),
        schedule.competitionSeasonId().value(),
        schedule.createdAt(),
        schedule.solverStatus().name(),
        schedule.assignments().size(),
        schedule.candidateCount(),
        schedule.solverDuration().toMillis());
  }

  private static ValidationReportResponse validationReport(
      ValidationReport report, PlanningProblem problem) {
    Map<TeamId, Team> teams = new HashMap<>();
    if (problem != null) {
      problem.teams().forEach(team -> teams.put(team.id(), team));
    }
    List<TeamMetricsResponse> metrics =
        report.teamMatchCounts().values().stream()
            .map(count -> teamMetrics(count, teams.get(count.teamId())))
            .toList();
    List<ValidationViolationResponse> violations =
        report.violations().stream()
            .map(
                violation ->
                    new ValidationViolationResponse(
                        violation.ruleCode(),
                        violation.message(),
                        violation.fixtureId(),
                        violation.resourceId()))
            .toList();
    return new ValidationReportResponse(
        report.isValid(),
        report.violationCount(),
        report.scheduledMatchCount(),
        violations,
        metrics);
  }

  private static TeamMetricsResponse teamMetrics(TeamMatchCount count, Team team) {
    return new TeamMetricsResponse(
        count.teamId().value(),
        team == null ? count.teamId().value() : team.name(),
        count.homeMatches(),
        count.awayMatches());
  }
}
