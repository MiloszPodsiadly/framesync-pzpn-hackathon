package com.framesync.scheduling;

import static org.assertj.core.api.Assertions.assertThat;

import com.framesync.domain.RoundOnlyProblem;
import com.framesync.domain.RoundRobinFormat;
import com.framesync.domain.testing.RoundOnlyProblemTestFactory;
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
        .isEqualTo(44);
    assertThat(RoundObjective.minimumBreakLowerBound(problem(24, RoundRobinFormat.DOUBLE, false)))
        .isZero();
    assertThat(RoundObjective.minimumBreakLowerBound(problem(9, RoundRobinFormat.SINGLE, false)))
        .isZero();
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
        3,
        OptionalInt.empty(),
        teamCount % 2 != 0,
        mirrored,
        List.of());
  }
}
