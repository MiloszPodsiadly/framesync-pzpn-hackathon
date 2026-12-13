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
import java.util.ArrayList;
import java.util.BitSet;
import java.util.List;
import java.util.Map;
import java.util.OptionalInt;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;

class BreakNeighborhoodTest {
  @Test
  void skipsIdenticalMasksForTheSameIncumbentAndSnapshotsMutableMasks() {
    var cursor = new DistinctBreakNeighborhoods(3);
    var first = mask(0, 1);
    assertThat(cursor.next(ignored -> first, false, () -> true).orElseThrow().rank()).isZero();
    first.rounds().set(2);
    assertThat(
            cursor
                .next(rank -> rank == 1 ? mask(0, 1) : mask(1, 2), false, () -> true)
                .orElseThrow()
                .rank())
        .isEqualTo(2);
  }

  @Test
  void keepsDifferentFreezingModesAndAllowsRetryAfterAValidatedImprovement() {
    var cursor = new DistinctBreakNeighborhoods(3);
    assertThat(cursor.next(ignored -> mask(0, 1), true, () -> true)).isPresent();
    assertThat(cursor.next(ignored -> mask(0, 1), false, () -> true)).isPresent();
    cursor.incumbentImproved();
    assertThat(cursor.next(ignored -> mask(0, 1), false, () -> true)).isPresent();
  }

  @Test
  void boundsTheNumberOfRankAttemptsAndSkipsSelectionAfterTheDeadline() {
    var calls = new AtomicInteger();
    var cursor = new DistinctBreakNeighborhoods(3);
    assertThat(
            cursor.next(
                rank -> {
                  calls.incrementAndGet();
                  return mask(0, 1);
                },
                false,
                () -> false))
        .isEmpty();
    assertThat(calls.get()).isZero();
    assertThat(cursor.next(ignored -> mask(0, 1), false, () -> true)).isPresent();
    assertThat(
            cursor.next(
                rank -> {
                  calls.incrementAndGet();
                  return mask(0, 1);
                },
                false,
                () -> true))
        .isEmpty();
    assertThat(calls.get()).isEqualTo(2);
  }

  @Test
  void mirroredSelectionCanWrapFromTheFirstRoundToTheLastRoundOfTheLeg() {
    var problem = problem();
    var teams = problem.teamIds();
    var firstLeg =
        List.of(
            new RoundMatchAssignment(teams.get(3), teams.get(0), 1),
            new RoundMatchAssignment(teams.get(1), teams.get(2), 1),
            new RoundMatchAssignment(teams.get(0), teams.get(2), 2),
            new RoundMatchAssignment(teams.get(3), teams.get(1), 2),
            new RoundMatchAssignment(teams.get(0), teams.get(1), 3),
            new RoundMatchAssignment(teams.get(2), teams.get(3), 3));
    var incumbent = new ArrayList<>(firstLeg);
    firstLeg.forEach(
        game ->
            incumbent.add(
                new RoundMatchAssignment(
                    game.awayTeamId(), game.homeTeamId(), game.roundNumber() + 3)));
    assertThat(new RoundScheduleValidator().validate(problem, incumbent).isValid()).isTrue();
    assertThat(BreakNeighborhood.around(problem, incumbent, 2, 0).rounds().stream().toArray())
        .containsExactly(0, 2);
  }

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

  private static BreakNeighborhood mask(int... selected) {
    var rounds = new BitSet();
    for (int round : selected) {
      rounds.set(round);
    }
    return new BreakNeighborhood(Map.of(), new int[0][], rounds);
  }
}
