package com.framesync.scheduling;

import static org.assertj.core.api.Assertions.assertThat;

import com.framesync.domain.Fixture;
import com.framesync.domain.Ids.VenueUnavailabilityId;
import com.framesync.domain.MatchAssignment;
import com.framesync.domain.PlanningProblem;
import com.framesync.domain.SchedulingResult;
import com.framesync.domain.SolverStatus;
import com.framesync.domain.TeamVenue;
import com.framesync.domain.TimeInterval;
import com.framesync.domain.VenueRole;
import com.framesync.domain.VenueUnavailability;
import com.framesync.domain.testing.PlanningProblemTestFactory;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class CpSatScheduleSolverTest {
  private static final SolverOptions OPTIONS = new SolverOptions(Duration.ofSeconds(5), 1, 2027);

  @BeforeAll
  static void loadNativeLibraries() {
    com.google.ortools.Loader.loadNativeLibraries();
  }

  @Test
  void solvesACompleteFourTeamScheduleWithTheRealCpSatEngine() {
    PlanningProblem problem = PlanningProblemTestFactory.forEvenTeamCount(4);

    SchedulingResult result = new CpSatScheduleSolver(OPTIONS).solve(problem);

    assertThat(result.status()).isIn(SolverStatus.OPTIMAL, SolverStatus.FEASIBLE);
    assertThat(result.assignments()).hasSize(12);
    assertThat(result.candidateCount()).isEqualTo(12 * 6 * 2);
    assertThat(result.solverDuration()).isPositive();
    assertThat(result.diagnostics())
        .anySatisfy(message -> assertThat(message).contains("Feasibility model"));
    assertOneMatchPerTeamAndRound(problem, result.assignments());
    assertPairLegsAreSplitAcrossSeasonHalves(problem, result.assignments());
    assertNoTeamOrVenueOverlaps(problem, result.assignments());
  }

  @Test
  void solvesAFourTeamSixRoundProblemWithTwelveFixtures() {
    PlanningProblem problem = PlanningProblemTestFactory.forEvenTeamCount(4);

    SchedulingResult result = new CpSatScheduleSolver(OPTIONS).solve(problem);

    assertThat(result.status()).isIn(SolverStatus.OPTIMAL, SolverStatus.FEASIBLE);
    assertThat(result.assignments()).hasSize(12);
    assertThat(problem.rounds()).hasSize(6);
    assertThat(problem.teams()).hasSize(4);
  }

  @Test
  void aVenueBlockRemovesTheMatchingOccupiedSlotFromTheRealSolve() {
    PlanningProblem base = PlanningProblemTestFactory.forEvenTeamCount(4);
    var fixture = base.fixtures().getFirst();
    var venueId = nominalVenue(base, fixture);
    var blockedSlot = base.roundWindows().getFirst().kickoffSlots().getFirst();
    PlanningProblem blocked =
        withBlocks(
            base,
            List.of(
                new VenueUnavailability(
                    new VenueUnavailabilityId("block:selected-slot"),
                    venueId,
                    new TimeInterval(
                        blockedSlot.kickoffAt().plusSeconds(30),
                        blockedSlot.kickoffAt().plus(base.matchDuration())))));

    SchedulingResult result = new CpSatScheduleSolver(OPTIONS).solve(blocked);

    assertThat(result.status()).isIn(SolverStatus.OPTIMAL, SolverStatus.FEASIBLE);
    MatchAssignment target =
        result.assignments().stream()
            .filter(assignment -> assignment.fixtureId().equals(fixture.id()))
            .findFirst()
            .orElseThrow();
    assertThat(target.kickoff().kickoffAt()).isNotEqualTo(blockedSlot.kickoffAt());
  }

  @Test
  void enforcesVenueNoOverlapWhenEveryTeamSharesOneStadium() {
    PlanningProblem base = PlanningProblemTestFactory.forEvenTeamCount(4);
    var sharedVenue = base.venues().getFirst().id();
    List<TeamVenue> teamVenues =
        base.teamVenues().stream()
            .map(
                teamVenue ->
                    new TeamVenue(
                        teamVenue.id(),
                        teamVenue.competitionSeasonId(),
                        teamVenue.teamId(),
                        sharedVenue,
                        VenueRole.NOMINAL_HOME))
            .toList();
    PlanningProblem sharedVenueProblem = withTeamVenues(base, teamVenues);

    SchedulingResult result = new CpSatScheduleSolver(OPTIONS).solve(sharedVenueProblem);

    assertThat(result.status()).isIn(SolverStatus.OPTIMAL, SolverStatus.FEASIBLE);
    assertThat(result.assignments()).hasSize(12);
    List<MatchAssignment> venueAssignments = result.assignments();
    for (int first = 0; first < venueAssignments.size(); first++) {
      for (int second = first + 1; second < venueAssignments.size(); second++) {
        assertThat(
                venueAssignments
                    .get(first)
                    .occupiedInterval()
                    .overlaps(venueAssignments.get(second).occupiedInterval()))
            .isFalse();
      }
    }
  }

  @Test
  void canMoveAFixtureAwayFromItsCircleMethodRoundHint() {
    PlanningProblem base = PlanningProblemTestFactory.forEvenTeamCount(4);
    FixtureGeneration hints =
        new FixtureGenerator()
            .generate(
                base.competitionSeason().id(),
                base.teams().stream().map(com.framesync.domain.Team::id).toList(),
                base.rounds());
    Fixture targetFixture =
        hints.fixtures().stream()
            .filter(
                fixture ->
                    base.rounds().stream()
                            .filter(
                                round -> round.id().equals(hints.roundHints().get(fixture.id())))
                            .findFirst()
                            .orElseThrow()
                            .number()
                        <= base.rounds().size() / 2)
            .findFirst()
            .orElseThrow();
    var hintedRound = hints.roundHints().get(targetFixture.id());
    var targetVenue = nominalVenue(base, targetFixture);
    var targetWindow =
        base.roundWindows().stream()
            .filter(window -> window.roundId().equals(hintedRound))
            .findFirst()
            .orElseThrow();
    List<VenueUnavailability> blocks =
        targetWindow.kickoffSlots().stream()
            .map(
                slot ->
                    new VenueUnavailability(
                        new VenueUnavailabilityId("hint-block:" + slot.kickoffAt()),
                        targetVenue,
                        new TimeInterval(
                            slot.kickoffAt(), slot.kickoffAt().plus(base.matchDuration()))))
            .toList();

    SchedulingResult result = new CpSatScheduleSolver(OPTIONS).solve(withBlocks(base, blocks));

    assertThat(result.status()).isIn(SolverStatus.OPTIMAL, SolverStatus.FEASIBLE);
    MatchAssignment assignment =
        result.assignments().stream()
            .filter(item -> item.fixtureId().equals(targetFixture.id()))
            .findFirst()
            .orElseThrow();
    assertThat(assignment.roundId()).isNotEqualTo(hintedRound);
  }

  @Test
  void reportsAnInfeasibleInputWhenAFixtureHasNoCandidateSlot() {
    PlanningProblem base = PlanningProblemTestFactory.forEvenTeamCount(4);
    List<VenueUnavailability> blocks =
        base.teamVenues().stream()
            .filter(teamVenue -> teamVenue.role() == VenueRole.NOMINAL_HOME)
            .flatMap(
                teamVenue ->
                    base.roundWindows().stream()
                        .flatMap(
                            window ->
                                window.kickoffSlots().stream()
                                    .map(
                                        slot ->
                                            new VenueUnavailability(
                                                new VenueUnavailabilityId(
                                                    "all-blocked:"
                                                        + teamVenue.teamId()
                                                        + ":"
                                                        + slot.kickoffAt()),
                                                teamVenue.venueId(),
                                                new TimeInterval(
                                                    slot.kickoffAt(),
                                                    slot.kickoffAt().plus(base.matchDuration()))))))
            .toList();

    SchedulingResult result = new CpSatScheduleSolver(OPTIONS).solve(withBlocks(base, blocks));

    assertThat(result.status()).isEqualTo(SolverStatus.INFEASIBLE);
    assertThat(result.assignments()).isEmpty();
    assertThat(result.diagnostics())
        .hasSize(12)
        .allSatisfy(message -> assertThat(message).contains("No kickoff slot"));
  }

  @Test
  void marksIncompleteDirectedFixtureDataAsModelInvalid() {
    PlanningProblem base = PlanningProblemTestFactory.forEvenTeamCount(4);
    List<Fixture> incompleteFixtures = new ArrayList<>(base.fixtures());
    incompleteFixtures.removeFirst();
    PlanningProblem incomplete =
        new PlanningProblem(
            base.competition(),
            base.season(),
            base.competitionSeason(),
            base.clubs(),
            base.teams(),
            base.participations(),
            base.venues(),
            base.teamVenues(),
            base.rounds(),
            base.roundWindows(),
            incompleteFixtures,
            base.venueUnavailabilities(),
            base.matchDuration());

    SchedulingResult result = new CpSatScheduleSolver(OPTIONS).solve(incomplete);

    assertThat(result.status()).isEqualTo(SolverStatus.MODEL_INVALID);
    assertThat(result.assignments()).isEmpty();
    assertThat(result.diagnostics()).singleElement().asString().contains("directed fixtures");
  }

  private static void assertOneMatchPerTeamAndRound(
      PlanningProblem problem, List<MatchAssignment> assignments) {
    for (var round : problem.rounds()) {
      List<MatchAssignment> roundAssignments =
          assignments.stream()
              .filter(assignment -> assignment.roundId().equals(round.id()))
              .toList();
      assertThat(roundAssignments).hasSize(problem.teams().size() / 2);
      for (var team : problem.teams()) {
        assertThat(
                roundAssignments.stream()
                    .filter(
                        assignment -> {
                          Fixture fixture =
                              problem.fixtures().stream()
                                  .filter(item -> item.id().equals(assignment.fixtureId()))
                                  .findFirst()
                                  .orElseThrow();
                          return fixture.homeTeamId().equals(team.id())
                              || fixture.awayTeamId().equals(team.id());
                        })
                    .count())
            .isEqualTo(1);
      }
    }
  }

  private static void assertPairLegsAreSplitAcrossSeasonHalves(
      PlanningProblem problem, List<MatchAssignment> assignments) {
    int half = problem.rounds().size() / 2;
    Map<com.framesync.domain.Ids.RoundId, Integer> roundNumbers = new java.util.HashMap<>();
    problem.rounds().forEach(round -> roundNumbers.put(round.id(), round.number()));
    Map<UnorderedPair, List<Fixture>> fixturePairs = new java.util.HashMap<>();
    problem
        .fixtures()
        .forEach(
            fixture ->
                fixturePairs
                    .computeIfAbsent(
                        UnorderedPair.of(fixture.homeTeamId(), fixture.awayTeamId()),
                        ignored -> new ArrayList<>())
                    .add(fixture));
    for (List<Fixture> pairFixtures : fixturePairs.values()) {
      assertThat(pairFixtures).hasSize(2);
      List<Integer> assignedHalves =
          pairFixtures.stream()
              .map(
                  fixture -> {
                    MatchAssignment assignment =
                        assignments.stream()
                            .filter(item -> item.fixtureId().equals(fixture.id()))
                            .findFirst()
                            .orElseThrow();
                    return roundNumbers.get(assignment.roundId()) <= half ? 0 : 1;
                  })
              .sorted()
              .toList();
      assertThat(assignedHalves).containsExactly(0, 1);
    }
  }

  private static void assertNoTeamOrVenueOverlaps(
      PlanningProblem problem, List<MatchAssignment> assignments) {
    Map<com.framesync.domain.Ids.FixtureId, Fixture> fixtures = new java.util.HashMap<>();
    problem.fixtures().forEach(fixture -> fixtures.put(fixture.id(), fixture));
    for (int first = 0; first < assignments.size(); first++) {
      MatchAssignment firstAssignment = assignments.get(first);
      Fixture firstFixture = fixtures.get(firstAssignment.fixtureId());
      for (int second = first + 1; second < assignments.size(); second++) {
        MatchAssignment secondAssignment = assignments.get(second);
        Fixture secondFixture = fixtures.get(secondAssignment.fixtureId());
        boolean sharesTeam =
            firstFixture.homeTeamId().equals(secondFixture.homeTeamId())
                || firstFixture.homeTeamId().equals(secondFixture.awayTeamId())
                || firstFixture.awayTeamId().equals(secondFixture.homeTeamId())
                || firstFixture.awayTeamId().equals(secondFixture.awayTeamId());
        boolean sharesVenue = firstAssignment.venueId().equals(secondAssignment.venueId());
        if (sharesTeam || sharesVenue) {
          assertThat(
                  firstAssignment.occupiedInterval().overlaps(secondAssignment.occupiedInterval()))
              .isFalse();
        }
      }
    }
  }

  private static com.framesync.domain.Ids.VenueId nominalVenue(
      PlanningProblem problem, Fixture fixture) {
    return problem.teamVenues().stream()
        .filter(
            teamVenue ->
                teamVenue.teamId().equals(fixture.homeTeamId())
                    && teamVenue.role() == VenueRole.NOMINAL_HOME)
        .findFirst()
        .orElseThrow()
        .venueId();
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

  private static PlanningProblem withTeamVenues(
      PlanningProblem source, List<TeamVenue> teamVenues) {
    return new PlanningProblem(
        source.competition(),
        source.season(),
        source.competitionSeason(),
        source.clubs(),
        source.teams(),
        source.participations(),
        source.venues(),
        teamVenues,
        source.rounds(),
        source.roundWindows(),
        source.fixtures(),
        source.venueUnavailabilities(),
        source.matchDuration());
  }

  private record UnorderedPair(
      com.framesync.domain.Ids.TeamId first, com.framesync.domain.Ids.TeamId second) {
    private static UnorderedPair of(
        com.framesync.domain.Ids.TeamId left, com.framesync.domain.Ids.TeamId right) {
      return left.value().compareTo(right.value()) <= 0
          ? new UnorderedPair(left, right)
          : new UnorderedPair(right, left);
    }
  }
}
