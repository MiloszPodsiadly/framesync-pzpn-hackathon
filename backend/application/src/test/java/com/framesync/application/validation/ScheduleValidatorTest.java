package com.framesync.application.validation;

import static com.framesync.application.validation.ValidationRules.DOUBLE_ROUND_ROBIN_HALVES;
import static com.framesync.application.validation.ValidationRules.FIXTURE_DUPLICATE;
import static com.framesync.application.validation.ValidationRules.FIXTURE_MISSING;
import static com.framesync.application.validation.ValidationRules.ROUND_COUNT_INVALID;
import static com.framesync.application.validation.ValidationRules.ROUND_SLOT_INVALID;
import static com.framesync.application.validation.ValidationRules.TEAM_ROUND_COUNT;
import static com.framesync.application.validation.ValidationRules.TEAM_TIME_OVERLAP;
import static com.framesync.application.validation.ValidationRules.VENUE_INVALID;
import static com.framesync.application.validation.ValidationRules.VENUE_TIME_OVERLAP;
import static com.framesync.application.validation.ValidationRules.VENUE_UNAVAILABLE;
import static org.assertj.core.api.Assertions.assertThat;

import com.framesync.application.testing.ValidDemoSchedule;
import com.framesync.domain.Fixture;
import com.framesync.domain.Ids.FixtureId;
import com.framesync.domain.Ids.RoundId;
import com.framesync.domain.Ids.VenueUnavailabilityId;
import com.framesync.domain.MatchAssignment;
import com.framesync.domain.PlanningProblem;
import com.framesync.domain.RoundWindow;
import com.framesync.domain.TimeInterval;
import com.framesync.domain.ValidationReport;
import com.framesync.domain.VenueUnavailability;
import com.framesync.domain.testing.PlanningProblemTestFactory;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class ScheduleValidatorTest {
  private final ScheduleValidator validator = new ScheduleValidator();

  @Test
  void validatesTheCompleteDemoScheduleAndReportsHomeAwayMetrics() {
    PlanningProblem problem = PlanningProblemTestFactory.forEvenTeamCount(4);

    ValidationReport report = validator.validate(problem, ValidDemoSchedule.assignments(problem));

    assertThat(report.isValid()).isTrue();
    assertThat(report.violationCount()).isZero();
    assertThat(report.scheduledMatchCount()).isEqualTo(12);
    assertThat(report.teamMatchCounts().values())
        .allSatisfy(
            counts -> {
              assertThat(counts.homeMatches()).isEqualTo(3);
              assertThat(counts.awayMatches()).isEqualTo(3);
            });
  }

  @Test
  void identifiesDuplicateFixturesAndTeamRoundCounts() {
    PlanningProblem problem = PlanningProblemTestFactory.forEvenTeamCount(4);
    List<MatchAssignment> assignments = new ArrayList<>(ValidDemoSchedule.assignments(problem));
    MatchAssignment first = assignments.getFirst();
    assignments.removeFirst();
    assignments.add(first);
    assignments.add(first);

    ValidationReport report = validator.validate(problem, assignments);

    assertThat(report.violations()).extracting("ruleCode").contains(FIXTURE_DUPLICATE);
    assertThat(report.violations())
        .anySatisfy(violation -> assertThat(violation.ruleCode()).isEqualTo(TEAM_ROUND_COUNT));
    assertThat(report.scheduledMatchCount()).isEqualTo(13);
    assertThat(report.teamMatchCounts().values())
        .anySatisfy(
            counts -> assertThat(counts.homeMatches() + counts.awayMatches()).isGreaterThan(6));
  }

  @Test
  void identifiesAnOmittedFixtureAndUnknownAssignment() {
    PlanningProblem problem = PlanningProblemTestFactory.forEvenTeamCount(4);
    List<MatchAssignment> assignments = new ArrayList<>(ValidDemoSchedule.assignments(problem));
    assignments.removeFirst();
    assignments.add(
        new MatchAssignment(
            new FixtureId("fixture:unknown"),
            problem.rounds().getFirst().id(),
            problem.roundWindows().getFirst().kickoffSlots().getFirst(),
            problem.venues().getFirst().id(),
            problem.matchDuration()));

    ValidationReport report = validator.validate(problem, assignments);

    assertThat(report.violations())
        .extracting("ruleCode")
        .contains(FIXTURE_MISSING, "ASSIGNMENT_UNKNOWN");
  }

  @Test
  void identifiesAnInvalidHomeVenue() {
    PlanningProblem problem = PlanningProblemTestFactory.forEvenTeamCount(4);
    List<MatchAssignment> assignments = new ArrayList<>(ValidDemoSchedule.assignments(problem));
    MatchAssignment first = assignments.getFirst();
    assignments.set(
        0,
        new MatchAssignment(
            first.fixtureId(),
            first.roundId(),
            first.kickoff(),
            problem.venues().stream()
                .map(com.framesync.domain.Venue::id)
                .filter(venueId -> !venueId.equals(first.venueId()))
                .findFirst()
                .orElseThrow(),
            first.occupiedDuration()));

    ValidationReport report = validator.validate(problem, assignments);

    assertThat(report.violations()).extracting("ruleCode").contains(VENUE_INVALID);
  }

  @Test
  void identifiesAnIllegalSlotAndRoundAndAnInvalidRoundCount() {
    PlanningProblem problem = PlanningProblemTestFactory.forEvenTeamCount(4);
    List<MatchAssignment> assignments = new ArrayList<>(ValidDemoSchedule.assignments(problem));
    MatchAssignment first = assignments.getFirst();
    RoundId foreignRoundId = new RoundId("round:unknown");
    assignments.set(
        0,
        new MatchAssignment(
            first.fixtureId(),
            foreignRoundId,
            first.kickoff(),
            first.venueId(),
            first.occupiedDuration()));
    PlanningProblem shortSeason =
        new PlanningProblem(
            problem.competition(),
            problem.season(),
            problem.competitionSeason(),
            problem.clubs(),
            problem.teams(),
            problem.participations(),
            problem.venues(),
            problem.teamVenues(),
            problem.rounds().subList(0, 5),
            problem.roundWindows().subList(0, 5),
            problem.fixtures(),
            problem.venueUnavailabilities(),
            problem.matchDuration());

    ValidationReport report = validator.validate(shortSeason, assignments);

    assertThat(report.violations())
        .extracting("ruleCode")
        .contains(ROUND_COUNT_INVALID, ROUND_SLOT_INVALID);
    assertThat(report.violations()).extracting("ruleCode").contains("ROUND_UNKNOWN");
  }

  @Test
  void identifiesOverlappingTeamVenueAndUnavailableVenueIntervals() {
    PlanningProblem problem = PlanningProblemTestFactory.forEvenTeamCount(4);
    List<MatchAssignment> assignments = new ArrayList<>(ValidDemoSchedule.assignments(problem));
    MatchAssignment first = assignments.getFirst();
    Fixture secondFixture =
        problem.fixtures().stream()
            .filter(
                fixture ->
                    fixture
                        .homeTeamId()
                        .equals(
                            problem.fixtures().stream()
                                .filter(item -> item.id().equals(first.fixtureId()))
                                .findFirst()
                                .orElseThrow()
                                .homeTeamId()))
            .filter(fixture -> !fixture.id().equals(first.fixtureId()))
            .findFirst()
            .orElseThrow();
    MatchAssignment secondOriginal =
        assignments.stream()
            .filter(assignment -> assignment.fixtureId().equals(secondFixture.id()))
            .findFirst()
            .orElseThrow();
    MatchAssignment overlapping =
        new MatchAssignment(
            secondOriginal.fixtureId(),
            secondOriginal.roundId(),
            first.kickoff(),
            first.venueId(),
            secondOriginal.occupiedDuration());
    assignments.set(assignments.indexOf(secondOriginal), overlapping);
    PlanningProblem blockedProblem =
        withBlocks(
            problem,
            List.of(
                new VenueUnavailability(
                    new VenueUnavailabilityId("block:partial-overlap"),
                    first.venueId(),
                    new TimeInterval(
                        first.kickoff().kickoffAt().plusSeconds(30),
                        first.kickoff().kickoffAt().plus(problem.matchDuration())))));

    ValidationReport report = validator.validate(blockedProblem, assignments);

    assertThat(report.violations())
        .extracting("ruleCode")
        .contains(TEAM_TIME_OVERLAP, VENUE_TIME_OVERLAP, VENUE_UNAVAILABLE);
  }

  @Test
  void identifiesAReversedLegPlacedInTheWrongSeasonHalf() {
    PlanningProblem problem = PlanningProblemTestFactory.forEvenTeamCount(4);
    List<MatchAssignment> assignments = new ArrayList<>(ValidDemoSchedule.assignments(problem));
    Fixture firstLeg = problem.fixtures().getFirst();
    Fixture returnLeg =
        problem.fixtures().stream()
            .filter(
                fixture ->
                    fixture.homeTeamId().equals(firstLeg.awayTeamId())
                        && fixture.awayTeamId().equals(firstLeg.homeTeamId()))
            .findFirst()
            .orElseThrow();
    MatchAssignment firstAssignment = assignmentFor(assignments, firstLeg.id());
    MatchAssignment returnAssignment = assignmentFor(assignments, returnLeg.id());
    RoundWindow sameHalfWindow =
        problem.roundWindows().stream()
            .filter(window -> !window.roundId().equals(firstAssignment.roundId()))
            .filter(
                window ->
                    problem.rounds().stream()
                            .filter(round -> round.id().equals(window.roundId()))
                            .findFirst()
                            .orElseThrow()
                            .number()
                        <= problem.rounds().size() / 2)
            .findFirst()
            .orElseThrow();
    MatchAssignment misplacedReturn =
        new MatchAssignment(
            returnLeg.id(),
            sameHalfWindow.roundId(),
            sameHalfWindow.kickoffSlots().getFirst(),
            returnAssignment.venueId(),
            returnAssignment.occupiedDuration());
    assignments.set(assignments.indexOf(returnAssignment), misplacedReturn);

    ValidationReport report = validator.validate(problem, assignments);

    assertThat(report.violations()).extracting("ruleCode").contains(DOUBLE_ROUND_ROBIN_HALVES);
  }

  private static MatchAssignment assignmentFor(
      List<MatchAssignment> assignments, FixtureId fixtureId) {
    return assignments.stream()
        .filter(assignment -> assignment.fixtureId().equals(fixtureId))
        .findFirst()
        .orElseThrow();
  }

  private static PlanningProblem withBlocks(
      PlanningProblem source, List<VenueUnavailability> blocks) {
    return new PlanningProblem(
        source.competition(),
        source.season(),
        source.competitionSeason(),
        source.clubs(),
        source.teams(),
        source.participations(),
        source.venues(),
        source.teamVenues(),
        source.rounds(),
        source.roundWindows(),
        source.fixtures(),
        blocks,
        source.matchDuration());
  }
}
