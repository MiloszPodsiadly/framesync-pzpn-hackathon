package com.framesync.scheduling;

import static org.assertj.core.api.Assertions.assertThat;

import com.framesync.application.validation.RoundQualityEvaluator;
import com.framesync.application.validation.RoundScheduleValidator;
import com.framesync.domain.Ids.TeamId;
import com.framesync.domain.RoundMatchAssignment;
import com.framesync.domain.RoundOnlyProblem;
import com.framesync.domain.RoundQuality;
import com.framesync.domain.RoundRobinFormat;
import com.framesync.domain.testing.RoundOnlyProblemTestFactory;
import com.google.ortools.Loader;
import com.google.ortools.sat.CpSolver;
import com.google.ortools.sat.CpSolverStatus;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.OptionalInt;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;

class RoundObjectiveTest {
  @Test
  void usesOnlyProvenBreakLowerBounds() {
    assertThat(RoundObjective.minimumBreakLowerBound(problem(16, RoundRobinFormat.SINGLE, false)))
        .isEqualTo(14);
    assertThat(RoundObjective.minimumBreakLowerBound(problem(24, RoundRobinFormat.DOUBLE, true)))
        .isEqualTo(66);
    assertThat(RoundObjective.minimumBreakLowerBound(problem(24, RoundRobinFormat.DOUBLE, false)))
        .isZero();
    assertThat(RoundObjective.minimumBreakLowerBound(problem(9, RoundRobinFormat.SINGLE, false)))
        .isZero();
  }

  @Test
  void countsTheSameBreaksAsTheIndependentEvaluatorForEverySmallCircleOrientation() {
    Loader.loadNativeLibraries();
    checkAllOrientations(problem(2, RoundRobinFormat.DOUBLE, true));
    checkAllOrientations(problem(4, RoundRobinFormat.SINGLE, false));
    checkAllOrientations(problem(4, RoundRobinFormat.DOUBLE, true));
    checkAllOrientations(problem(3, RoundRobinFormat.DOUBLE, true));
  }

  @Test
  void capsTheWholeMirroredSeasonIncludingItsBoundary() {
    Loader.loadNativeLibraries();
    RoundOnlyProblem problem = problem(4, RoundRobinFormat.DOUBLE, true);
    RoundModel model = new RoundModel(problem, () -> {}, null, false);
    var quality = new RoundQuality(true, false, OptionalInt.empty(), false);
    var solver = new CpSolver();
    solver.getParameters().setNumSearchWorkers(1);
    assertThat(solver.solve(model.model)).isEqualTo(CpSolverStatus.OPTIMAL);
    List<RoundMatchAssignment> schedule = model.assignments(solver::booleanValue);
    int exact = RoundQualityEvaluator.evaluate(problem, schedule, quality).breaks();
    for (var game : schedule) {
      model.model.addEquality(model.match(game), 1);
    }
    RoundObjective.add(model, problem, quality, exact);
    assertThat(solver.solve(model.model)).isEqualTo(CpSolverStatus.OPTIMAL);
    RoundObjective.add(model, problem, quality, exact - 1);
    assertThat(solver.solve(model.model)).isEqualTo(CpSolverStatus.INFEASIBLE);
  }

  private static void checkAllOrientations(RoundOnlyProblem problem) {
    var teams = problem.teamIds();
    var positions = new HashMap<TeamId, Integer>();
    for (int i = 0; i < teams.size(); i++) {
      positions.put(teams.get(i), i);
    }
    int leg = problem.roundsPerLeg();
    var circle = new CircleRounds(positions, IntStream.range(0, leg).toArray());
    List<RoundMatchAssignment> fixtures = new ArrayList<>();
    for (int i = 0; i < teams.size(); i++) {
      for (int j = i + 1; j < teams.size(); j++) {
        var first = teams.get(i);
        var second = teams.get(j);
        fixtures.add(new RoundMatchAssignment(first, second, circle.round(first, second) + 1));
      }
    }
    var validator = new RoundScheduleValidator();
    var quality = new RoundQuality(true, false, OptionalInt.empty(), false);
    for (int mask = 0; mask < 1 << fixtures.size(); mask++) {
      RoundModel model =
          new RoundModel(
              problem,
              () -> {},
              (round, first, second) -> circle.round(first, second) == round,
              false);
      List<RoundMatchAssignment> schedule = new ArrayList<>();
      for (int i = 0; i < fixtures.size(); i++) {
        var game = fixtures.get(i);
        if ((mask & (1 << i)) != 0) {
          game = reverse(game, 0);
        }
        model.model.addEquality(model.match(game), 1);
        schedule.add(game);
        if (problem.mirrored()) {
          schedule.add(reverse(game, leg));
        }
      }
      assertThat(validator.validate(problem, schedule).violations()).isEmpty();
      RoundObjective.add(model, problem, quality);
      CpSolver solver = new CpSolver();
      solver.getParameters().setNumSearchWorkers(1);
      assertThat(solver.solve(model.model)).isEqualTo(CpSolverStatus.OPTIMAL);
      assertThat(solver.objectiveValue())
          .as("breaks for %s with orientation mask %s", problem.format(), mask)
          .isEqualTo(RoundQualityEvaluator.evaluate(problem, schedule, quality).breaks());
    }
  }

  private static RoundMatchAssignment reverse(RoundMatchAssignment game, int rounds) {
    return new RoundMatchAssignment(
        game.awayTeamId(), game.homeTeamId(), game.roundNumber() + rounds);
  }

  private static RoundOnlyProblem problem(
      int teamCount, RoundRobinFormat format, boolean mirrored) {
    int roundsPerLeg = teamCount - (teamCount % 2 == 0 ? 1 : 0);
    int roundCount = roundsPerLeg * (format == RoundRobinFormat.SINGLE ? 1 : 2);
    List<Integer> rounds = IntStream.rangeClosed(1, roundCount).boxed().toList();
    return new RoundOnlyProblem(
        RoundOnlyProblemTestFactory.teams("lower-bound-", teamCount),
        rounds,
        format,
        List.of(),
        List.of(),
        roundCount,
        OptionalInt.empty(),
        teamCount % 2 != 0,
        mirrored,
        List.of());
  }
}
