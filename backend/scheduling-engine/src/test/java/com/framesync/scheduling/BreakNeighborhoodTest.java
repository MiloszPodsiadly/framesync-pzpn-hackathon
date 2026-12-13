package com.framesync.scheduling;

import static org.assertj.core.api.Assertions.assertThat;

import com.framesync.application.validation.RoundScheduleValidator;
import com.framesync.domain.RoundMatchAssignment;
import com.framesync.domain.RoundOnlyProblem;
import com.framesync.domain.RoundRobinFormat;
import com.framesync.domain.testing.RoundOnlyProblemTestFactory;
import com.google.ortools.Loader;
import com.google.ortools.sat.CpSolver;
import com.google.ortools.sat.CpSolverStatus;
import java.util.List;
import java.util.OptionalInt;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;

class BreakNeighborhoodTest {
  @Test
  void admitsAnAlternatingCycleExchangeAndItsMirroredReturnWithoutMovingOtherRounds() {
    Loader.loadNativeLibraries();
    var problem = problem();
    RoundModel complete = new RoundModel(problem, () -> {}, null, false);
    CpSolver solver = new CpSolver();
    solver.getParameters().setNumSearchWorkers(1);
    assertThat(solver.solve(complete.model)).isEqualTo(CpSolverStatus.OPTIMAL);
    var incumbent = complete.assignments(solver::booleanValue);
    var neighborhood = BreakNeighborhood.around(problem, incumbent, 2, 0);
    int[] movable = IntStream.range(0, 3).filter(neighborhood::movesRound).toArray();
    assertThat(movable).hasSize(2);
    RoundModel local = new RoundModel(problem, () -> {}, neighborhood, false);
    local.retainOrientationsOutside(neighborhood, incumbent);
    for (var game : incumbent) {
      int original = game.roundNumber() - 1;
      int phase = original % 3;
      int moved = phase == movable[0] ? movable[1] : phase == movable[1] ? movable[0] : phase;
      var exchanged =
          new RoundMatchAssignment(
              game.homeTeamId(), game.awayTeamId(), original - phase + moved + 1);
      local.model.addEquality(local.match(exchanged), 1);
    }

    assertThat(solver.solve(local.model)).isEqualTo(CpSolverStatus.OPTIMAL);
    assertThat(
            new RoundScheduleValidator()
                .validate(problem, local.assignments(solver::booleanValue))
                .isValid())
        .isTrue();
  }

  private static RoundOnlyProblem problem() {
    return new RoundOnlyProblem(
        RoundOnlyProblemTestFactory.teams("cycle-", 4),
        List.of(1, 2, 3, 4, 5, 6),
        RoundRobinFormat.DOUBLE,
        List.of(),
        List.of(),
        6,
        OptionalInt.empty(),
        false,
        true,
        List.of());
  }
}
