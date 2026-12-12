package com.framesync.scheduling;

import static org.assertj.core.api.Assertions.assertThat;

import com.framesync.application.port.out.RoundScheduleDeadline;
import com.framesync.application.validation.RoundQualityEvaluator;
import com.framesync.application.validation.RoundScheduleValidationReport;
import com.framesync.application.validation.RoundScheduleValidator;
import com.framesync.domain.Ids.TeamId;
import com.framesync.domain.RoundMatchAssignment;
import com.framesync.domain.RoundOnlyProblem;
import com.framesync.domain.RoundQuality;
import com.framesync.domain.RoundRestriction;
import com.framesync.domain.RoundRobinFormat;
import com.framesync.domain.RoundSchedulingReason;
import com.framesync.domain.RoundSchedulingResult;
import com.framesync.domain.SameRoundHomeConflict;
import com.framesync.domain.SolverStatus;
import com.framesync.domain.TelevisionPick;
import com.framesync.domain.testing.RoundOnlyProblemTestFactory;
import com.google.ortools.sat.CpSolverStatus;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.OptionalInt;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class CpSatRoundScheduleSolverTest {
  private static final SolverOptions OPTIONS = new SolverOptions(Duration.ofSeconds(20), 1, 2027);

  @BeforeAll
  static void loadNativeLibraries() {
    com.google.ortools.Loader.loadNativeLibraries();
  }

  @Test
  void solvesAndIndependentlyValidatesEightTeamSingleRoundRobin() {
    RoundOnlyProblem problem = eightTeamProblem();

    RoundSchedulingResult result = new CpSatRoundScheduleSolver(OPTIONS).solve(problem);

    assertThat(result.status()).isIn(SolverStatus.OPTIMAL, SolverStatus.FEASIBLE);
    assertThat(result.reason()).isEqualTo(RoundSchedulingReason.SOLUTION_FOUND);
    assertThat(result.assignments()).hasSize(28);
    assertThat(result.assignments().stream().map(item -> item.roundNumber()).distinct())
        .containsExactlyInAnyOrder(1, 2, 3, 4, 5, 6, 7);
    RoundScheduleValidationReport report =
        new RoundScheduleValidator().validate(problem, result.assignments());
    assertThat(report.violations()).isEmpty();
    assertThat(result.timing().total()).isPositive();
    assertThat(result.timing().total())
        .isGreaterThanOrEqualTo(result.timing().nativeInitialization())
        .isGreaterThanOrEqualTo(result.timing().modelBuild())
        .isGreaterThanOrEqualTo(result.timing().search());
  }

  @Test
  void smokeTestsSixteenTeamSingleRoundRobin() {
    List<TeamId> teams = teams(16);
    RoundOnlyProblem problem =
        new RoundOnlyProblem(
            teams,
            sequence(15),
            RoundRobinFormat.SINGLE,
            List.of(),
            List.of(),
            3,
            OptionalInt.empty());

    RoundSchedulingResult result = new CpSatRoundScheduleSolver(OPTIONS).solve(problem);

    assertThat(result.status()).isIn(SolverStatus.OPTIMAL, SolverStatus.FEASIBLE);
    assertThat(result.assignments()).hasSize(120);
    assertThat(new RoundScheduleValidator().validate(problem, result.assignments()).violations())
        .isEmpty();
  }

  @Test
  void solvesConfiguredFourTeamDoubleRoundRobin() {
    RoundOnlyProblem problem =
        new RoundOnlyProblem(
            teams(4),
            sequence(6),
            RoundRobinFormat.DOUBLE,
            List.of(),
            List.of(),
            3,
            OptionalInt.of(3));

    RoundSchedulingResult result = new CpSatRoundScheduleSolver(OPTIONS).solve(problem);

    assertThat(result.status()).isIn(SolverStatus.OPTIMAL, SolverStatus.FEASIBLE);
    assertThat(result.assignments()).hasSize(12);
    assertThat(new RoundScheduleValidator().validate(problem, result.assignments()).violations())
        .isEmpty();
  }

  @Test
  void minimizesBreaksAcrossBothMirroredLegsIncludingTheirBoundary() {
    List<TeamId> teams = teams(4);
    RoundOnlyProblem problem =
        new RoundOnlyProblem(
            teams,
            sequence(6),
            RoundRobinFormat.DOUBLE,
            List.of(TelevisionPick.oriented(teams.get(0), teams.get(3), 4, teams.get(3))),
            List.of(),
            3,
            OptionalInt.empty(),
            false,
            true,
            List.of(
                new RoundRestriction.HomeWindow("return-home", teams.get(0), List.of(6), true)));
    RoundQuality quality = new RoundQuality(true, false, OptionalInt.empty(), false);

    var outcome =
        new CpSatRoundScheduleSolver(OPTIONS)
            .solveCompetition(
                problem,
                new RoundScheduleDeadline(System.nanoTime(), Duration.ofSeconds(10), Duration.ZERO),
                quality,
                false,
                false,
                ignored -> {},
                () -> {},
                ignored -> {});

    assertThat(outcome.schedule().status()).isIn(SolverStatus.OPTIMAL, SolverStatus.FEASIBLE);
    var assignments = outcome.schedule().assignments();
    assertThat(new RoundScheduleValidator().validate(problem, assignments).isValid()).isTrue();
    for (var game : assignments) {
      if (game.roundNumber() <= 3) {
        assertThat(assignments)
            .contains(
                new RoundMatchAssignment(
                    game.awayTeamId(), game.homeTeamId(), game.roundNumber() + 3));
      }
    }
    int total = 0;
    int seam = 0;
    for (var team : teams) {
      boolean[] home = new boolean[6];
      for (var game : assignments) {
        if (game.homeTeamId().equals(team)) {
          home[game.roundNumber() - 1] = true;
        }
      }
      for (int round = 1; round < home.length; round++) {
        if (home[round - 1] == home[round]) {
          total++;
          if (round == 3) {
            seam++;
          }
        }
      }
    }
    assertThat(seam).isEqualTo(2);
    assertThat(total).isEqualTo(6);
    assertThat(RoundQualityEvaluator.evaluate(problem, assignments, quality).breaks())
        .isEqualTo(total);
  }

  @Test
  void publishesOnlyStrictlyImprovingValidMirroredSchedules() {
    List<TeamId> teams = teams(4);
    TeamId a = teams.get(0);
    TeamId b = teams.get(1);
    TeamId c = teams.get(2);
    TeamId d = teams.get(3);
    var quality = new RoundQuality(true, false, OptionalInt.empty(), false);
    var problem =
        new RoundOnlyProblem(
            teams,
            sequence(6),
            RoundRobinFormat.DOUBLE,
            List.of(),
            List.of(),
            3,
            OptionalInt.empty(),
            false,
            true,
            List.of());
    var firstLeg =
        List.of(
            new RoundMatchAssignment(a, d, 1),
            new RoundMatchAssignment(b, c, 1),
            new RoundMatchAssignment(a, c, 2),
            new RoundMatchAssignment(d, b, 2),
            new RoundMatchAssignment(b, a, 3),
            new RoundMatchAssignment(c, d, 3));
    var better = mirroredSeason(firstLeg);
    var differentOrientation = new ArrayList<>(firstLeg);
    differentOrientation.set(3, new RoundMatchAssignment(b, d, 2));
    var worse = mirroredSeason(differentOrientation);
    var publications = new ArrayList<List<RoundMatchAssignment>>();
    var incumbent =
        new CpSatRoundScheduleSolver.Incumbent(problem, quality, publications::add, ignored -> {});

    incumbent.offer(worse);
    incumbent.offer(firstLeg);
    incumbent.offer(better);
    incumbent.offer(worse);
    incumbent.offer(better);

    assertThat(publications).containsExactly(worse, better);
    assertThat(RoundQualityEvaluator.evaluate(problem, worse, quality).breaks()).isEqualTo(14);
    assertThat(incumbent.score.breaks()).isEqualTo(6);
    assertThat(incumbent.matches).isEqualTo(better);
  }

  private static List<RoundMatchAssignment> mirroredSeason(List<RoundMatchAssignment> firstLeg) {
    var season = new ArrayList<>(firstLeg);
    for (var game : firstLeg) {
      season.add(
          new RoundMatchAssignment(game.awayTeamId(), game.homeTeamId(), game.roundNumber() + 3));
    }
    return season;
  }

  @Test
  void solvesThreeFeasibleEightTeamCasesFromIndependentWitnesses() {
    List<TeamId> first = teams(8);
    assertFeasibleWitnessCase(
        first,
        List.of(
            TelevisionPick.oriented(
                RoundOnlyProblemTestFactory.teamNumber(first, 1),
                RoundOnlyProblemTestFactory.teamNumber(first, 2),
                1,
                RoundOnlyProblemTestFactory.teamNumber(first, 2))),
        List.of(
            new SameRoundHomeConflict(
                RoundOnlyProblemTestFactory.teamNumber(first, 1),
                RoundOnlyProblemTestFactory.teamNumber(first, 5))));

    List<TeamId> second = new ArrayList<>(RoundOnlyProblemTestFactory.teams("league-b/club-", 8));
    Collections.reverse(second);
    assertFeasibleWitnessCase(
        second,
        List.of(
            TelevisionPick.unoriented(
                RoundOnlyProblemTestFactory.teamNumber(second, 1),
                RoundOnlyProblemTestFactory.teamNumber(second, 3),
                2)),
        List.of(
            new SameRoundHomeConflict(
                RoundOnlyProblemTestFactory.teamNumber(second, 2),
                RoundOnlyProblemTestFactory.teamNumber(second, 3))));

    List<TeamId> third = new ArrayList<>(RoundOnlyProblemTestFactory.teams("opaque-λ-", 8));
    Collections.rotate(third, 3);
    assertFeasibleWitnessCase(
        third,
        List.of(
            TelevisionPick.oriented(
                RoundOnlyProblemTestFactory.teamNumber(third, 1),
                RoundOnlyProblemTestFactory.teamNumber(third, 8),
                7,
                RoundOnlyProblemTestFactory.teamNumber(third, 1))),
        List.of(
            new SameRoundHomeConflict(
                RoundOnlyProblemTestFactory.teamNumber(third, 4),
                RoundOnlyProblemTestFactory.teamNumber(third, 8))));
  }

  @Test
  void provesThePageFiveForcedRemainingPairContradictionInfeasible() {
    List<TeamId> teams = teams(8);
    RoundOnlyProblem problem =
        new RoundOnlyProblem(
            teams,
            sequence(7),
            RoundRobinFormat.SINGLE,
            List.of(
                TelevisionPick.unoriented(team(teams, 1), team(teams, 2), 1),
                TelevisionPick.unoriented(team(teams, 3), team(teams, 4), 1),
                TelevisionPick.unoriented(team(teams, 5), team(teams, 6), 1),
                TelevisionPick.unoriented(team(teams, 7), team(teams, 8), 5)),
            List.of(),
            3,
            OptionalInt.empty());

    assertInfeasible(problem);
  }

  @Test
  void provesTwoDifferentOpponentsForOneTeamInOneRoundInfeasible() {
    List<TeamId> teams = teams(8);
    RoundOnlyProblem problem =
        RoundOnlyProblemTestFactory.singleRoundRobin(
            teams,
            List.of(
                TelevisionPick.unoriented(team(teams, 1), team(teams, 2), 1),
                TelevisionPick.unoriented(team(teams, 1), team(teams, 3), 1)),
            List.of(),
            3);

    assertInfeasible(problem);
  }

  @Test
  void provesAForcedSimultaneousHomeConflictInfeasible() {
    List<TeamId> teams = teams(8);
    RoundOnlyProblem problem =
        RoundOnlyProblemTestFactory.singleRoundRobin(
            teams,
            List.of(
                TelevisionPick.oriented(team(teams, 1), team(teams, 2), 1, team(teams, 1)),
                TelevisionPick.oriented(team(teams, 3), team(teams, 4), 1, team(teams, 3))),
            List.of(new SameRoundHomeConflict(team(teams, 1), team(teams, 3))),
            3);

    assertInfeasible(problem);
  }

  @Test
  void provesFourForcedConsecutiveHomeMatchesInfeasible() {
    List<TeamId> teams = teams(8);
    RoundOnlyProblem problem =
        RoundOnlyProblemTestFactory.singleRoundRobin(
            teams,
            List.of(
                TelevisionPick.oriented(team(teams, 1), team(teams, 2), 1, team(teams, 1)),
                TelevisionPick.oriented(team(teams, 1), team(teams, 3), 2, team(teams, 1)),
                TelevisionPick.oriented(team(teams, 1), team(teams, 4), 3, team(teams, 1)),
                TelevisionPick.oriented(team(teams, 1), team(teams, 5), 4, team(teams, 1))),
            List.of(),
            3);

    assertInfeasible(problem);
  }

  @Test
  void provesFourForcedConsecutiveAwayMatchesInfeasible() {
    List<TeamId> teams = teams(8);
    RoundOnlyProblem problem =
        RoundOnlyProblemTestFactory.singleRoundRobin(
            teams,
            List.of(
                TelevisionPick.oriented(team(teams, 1), team(teams, 2), 1, team(teams, 2)),
                TelevisionPick.oriented(team(teams, 1), team(teams, 3), 2, team(teams, 3)),
                TelevisionPick.oriented(team(teams, 1), team(teams, 4), 3, team(teams, 4)),
                TelevisionPick.oriented(team(teams, 1), team(teams, 5), 4, team(teams, 5))),
            List.of(),
            3);

    assertInfeasible(problem);
  }

  @Test
  void acceptsLegalThreeMatchHomeStreakEndingInTheFinalRound() {
    List<TeamId> teams = teams(8);
    List<TelevisionPick> picks =
        List.of(
            TelevisionPick.oriented(team(teams, 1), team(teams, 5), 4, team(teams, 5)),
            TelevisionPick.oriented(team(teams, 1), team(teams, 6), 5, team(teams, 1)),
            TelevisionPick.oriented(team(teams, 1), team(teams, 7), 6, team(teams, 1)),
            TelevisionPick.oriented(team(teams, 1), team(teams, 8), 7, team(teams, 1)));
    RoundOnlyProblem problem =
        RoundOnlyProblemTestFactory.singleRoundRobin(teams, picks, List.of(), 3);
    List<RoundMatchAssignment> witness = RoundOnlyProblemTestFactory.eightTeamWitness(teams);
    assertThat(new RoundScheduleValidator().validate(problem, witness).isValid()).isTrue();

    RoundSchedulingResult result = new CpSatRoundScheduleSolver(OPTIONS).solve(problem);

    assertThat(result.status()).isIn(SolverStatus.OPTIMAL, SolverStatus.FEASIBLE);
    assertThat(new RoundScheduleValidator().validate(problem, result.assignments()).isValid())
        .isTrue();
    assertThat(result.assignments())
        .filteredOn(assignment -> assignment.homeTeamId().equals(team(teams, 1)))
        .extracting(RoundMatchAssignment::roundNumber)
        .contains(5, 6, 7);
  }

  @Test
  void returnsUnknownWhenTheResponseReserveLeavesNoSearchBudget() {
    RoundOnlyProblem problem = eightTeamProblem();
    RoundScheduleDeadline deadline =
        new RoundScheduleDeadline(
            System.nanoTime(), Duration.ofHours(1), Duration.ofHours(1).minusNanos(1));

    RoundSchedulingResult result = new CpSatRoundScheduleSolver(OPTIONS).solve(problem, deadline);

    assertThat(result.status()).isEqualTo(SolverStatus.UNKNOWN);
    assertThat(result.reason()).isEqualTo(RoundSchedulingReason.SEARCH_UNRESOLVED);
    assertThat(result.assignments()).isEmpty();
    assertThat(result.diagnostics())
        .anySatisfy(message -> assertThat(message).contains("response reserve"));
  }

  @Test
  void onlyAnInfeasibleImmediateImprovementCapProvesTheIncumbentOptimal() {
    int incumbentBreaks = 30;

    assertThat(
            CpSatRoundScheduleSolver.capProvesCurrentIncumbentOptimal(
                CpSolverStatus.UNKNOWN, incumbentBreaks - 2, incumbentBreaks))
        .isFalse();
    assertThat(
            CpSatRoundScheduleSolver.capProvesCurrentIncumbentOptimal(
                CpSolverStatus.INFEASIBLE, incumbentBreaks - 4, incumbentBreaks))
        .isFalse();
    assertThat(
            CpSatRoundScheduleSolver.capProvesCurrentIncumbentOptimal(
                CpSolverStatus.INFEASIBLE, incumbentBreaks - 2, incumbentBreaks))
        .isTrue();
  }

  @Test
  void retainsAValidatedIncumbentWhenContinuationIsUnknownOrDeadlineIsReached() {
    List<TeamId> teams = teams(8);
    RoundOnlyProblem problem =
        new RoundOnlyProblem(
            teams,
            sequence(7),
            RoundRobinFormat.SINGLE,
            List.of(),
            List.of(),
            3,
            OptionalInt.empty());
    List<RoundMatchAssignment> witness = RoundOnlyProblemTestFactory.eightTeamWitness(teams);
    List<List<RoundMatchAssignment>> publications = new ArrayList<>();
    var incumbent =
        new CpSatRoundScheduleSolver.Incumbent(
            problem, RoundQuality.none(), publications::add, ignored -> {});
    incumbent.offer(witness);

    RoundSchedulingResult unknown =
        CpSatRoundScheduleSolver.incumbentOrUnresolved(
            incumbent,
            System.nanoTime(),
            Duration.ZERO,
            Duration.ZERO,
            Duration.ZERO,
            "capped continuation returned UNKNOWN");
    RoundSchedulingResult deadlineReached =
        CpSatRoundScheduleSolver.incumbentOrUnresolved(
            incumbent,
            System.nanoTime(),
            Duration.ZERO,
            Duration.ZERO,
            Duration.ZERO,
            "deadline expired after incumbent publication");

    assertThat(publications).containsExactly(witness);
    assertThat(unknown.status()).isEqualTo(SolverStatus.FEASIBLE);
    assertThat(unknown.assignments()).containsExactlyElementsOf(witness);
    assertThat(deadlineReached.status()).isEqualTo(SolverStatus.FEASIBLE);
    assertThat(deadlineReached.assignments()).containsExactlyElementsOf(witness);
  }

  @Test
  void keepsUnorientedTelevisionPickAsAHomeAwayDecision() {
    RoundOnlyProblem problem =
        new RoundOnlyProblem(
            teams(8),
            sequence(7),
            RoundRobinFormat.SINGLE,
            List.of(TelevisionPick.unoriented(new TeamId("team/1"), new TeamId("team/2"), 1)),
            List.of(),
            3,
            OptionalInt.empty());

    RoundSchedulingResult result = new CpSatRoundScheduleSolver(OPTIONS).solve(problem);

    assertThat(result.status()).isIn(SolverStatus.OPTIMAL, SolverStatus.FEASIBLE);
    assertThat(new RoundScheduleValidator().validate(problem, result.assignments()).isValid())
        .isTrue();
  }

  private static RoundOnlyProblem eightTeamProblem() {
    List<TeamId> teams = teams(8);
    return new RoundOnlyProblem(
        teams,
        List.of(7, 6, 5, 4, 3, 2, 1),
        RoundRobinFormat.SINGLE,
        List.of(TelevisionPick.unoriented(teams.get(0), teams.get(1), 1)),
        List.of(new SameRoundHomeConflict(teams.get(2), teams.get(3))),
        3,
        OptionalInt.empty());
  }

  private static void assertFeasibleWitnessCase(
      List<TeamId> teams, List<TelevisionPick> picks, List<SameRoundHomeConflict> conflicts) {
    List<RoundMatchAssignment> witness = RoundOnlyProblemTestFactory.eightTeamWitness(teams);
    RoundOnlyProblem problem =
        RoundOnlyProblemTestFactory.singleRoundRobin(teams, picks, conflicts, 3);
    RoundScheduleValidator validator = new RoundScheduleValidator();
    assertThat(validator.validate(problem, witness).isValid()).isTrue();

    RoundSchedulingResult result = new CpSatRoundScheduleSolver(OPTIONS).solve(problem);

    assertThat(result.status()).isIn(SolverStatus.OPTIMAL, SolverStatus.FEASIBLE);
    assertThat(validator.validate(problem, result.assignments()).violations()).isEmpty();
  }

  private static void assertInfeasible(RoundOnlyProblem problem) {
    RoundSchedulingResult result = new CpSatRoundScheduleSolver(OPTIONS).solve(problem);

    assertThat(result.status()).isEqualTo(SolverStatus.INFEASIBLE);
    assertThat(result.reason()).isEqualTo(RoundSchedulingReason.COMPLETE_MODEL_INFEASIBLE);
    assertThat(result.assignments()).isEmpty();
  }

  private static TeamId team(List<TeamId> teams, int number) {
    return RoundOnlyProblemTestFactory.teamNumber(teams, number);
  }

  private static List<TeamId> teams(int count) {
    List<TeamId> teams = new ArrayList<>();
    for (int index = 1; index <= count; index++) {
      teams.add(new TeamId("team/" + index));
    }
    return List.copyOf(teams);
  }

  private static List<Integer> sequence(int count) {
    List<Integer> rounds = new ArrayList<>();
    for (int number = 1; number <= count; number++) {
      rounds.add(number);
    }
    return List.copyOf(rounds);
  }
}
