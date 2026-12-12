package com.framesync.scheduling;

import static org.assertj.core.api.Assertions.assertThat;

import com.framesync.domain.RoundOnlyProblem;
import com.framesync.domain.RoundRobinFormat;
import com.framesync.domain.TelevisionPick;
import com.framesync.domain.testing.RoundOnlyProblemTestFactory;
import com.google.ortools.Loader;
import java.time.Duration;
import java.util.List;
import java.util.OptionalInt;
import org.junit.jupiter.api.Test;

class CircleRoundsTest {
  @Test
  void fitsPairRoundConstraintsFromBothLegsToOneFactorization() {
    Loader.loadNativeLibraries();
    var teams = RoundOnlyProblemTestFactory.teams("circle-", 4);
    var picks =
        List.of(
            TelevisionPick.unoriented(teams.get(0), teams.get(2), 1),
            TelevisionPick.unoriented(teams.get(1), teams.get(3), 4),
            TelevisionPick.unoriented(teams.get(2), teams.get(3), 2),
            TelevisionPick.unoriented(teams.get(1), teams.get(2), 6));
    var problem =
        new RoundOnlyProblem(
            teams,
            List.of(1, 2, 3, 4, 5, 6),
            RoundRobinFormat.DOUBLE,
            picks,
            List.of(),
            3,
            OptionalInt.empty(),
            false,
            true,
            List.of());

    var fitted = CircleRounds.fitTelevision(problem, 2027, Duration.ofSeconds(2), () -> {});

    assertThat(fitted).isPresent();
    for (var pick : picks) {
      assertThat(fitted.orElseThrow().round(pick.firstTeamId(), pick.secondTeamId()))
          .isEqualTo((pick.roundNumber() - 1) % problem.roundsPerLeg());
    }
  }
}
