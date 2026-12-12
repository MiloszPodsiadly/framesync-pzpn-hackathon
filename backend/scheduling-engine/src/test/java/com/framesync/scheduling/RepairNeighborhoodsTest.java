package com.framesync.scheduling;

import static org.assertj.core.api.Assertions.assertThat;

import com.framesync.domain.Ids.TeamId;
import com.framesync.domain.RoundMatchAssignment;
import com.framesync.domain.RoundOnlyProblem;
import com.framesync.domain.RoundRepairContext;
import com.framesync.domain.RoundRestriction;
import com.framesync.domain.RoundRobinFormat;
import com.framesync.domain.TelevisionPick;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import org.junit.jupiter.api.Test;

class RepairNeighborhoodsTest {
  @Test
  void startsAtConflictingAssignmentsAndExpandsToAffectedRounds() {
    TeamId a = new TeamId("A");
    TeamId b = new TeamId("B");
    TeamId c = new TeamId("C");
    TeamId d = new TeamId("D");
    List<RoundMatchAssignment> previous =
        List.of(
            new RoundMatchAssignment(a, b, 1),
            new RoundMatchAssignment(c, d, 1),
            new RoundMatchAssignment(a, c, 2),
            new RoundMatchAssignment(b, d, 2),
            new RoundMatchAssignment(a, d, 3),
            new RoundMatchAssignment(b, c, 3));
    RoundOnlyProblem problem =
        new RoundOnlyProblem(
            List.of(a, b, c, d),
            List.of(1, 2, 3),
            RoundRobinFormat.SINGLE,
            List.of(),
            List.of(),
            3,
            OptionalInt.empty(),
            false,
            false,
            List.of(
                new RoundRestriction.Tv("new-tv", TelevisionPick.oriented(b, c, 2, b)),
                new RoundRestriction.HomeWindow("closure", a, List.of(2), false)),
            Optional.of(new RoundRepairContext(1, previous)));

    List<java.util.Set<RoundMatchAssignment>> candidates = RepairNeighborhoods.candidates(problem);

    assertThat(candidates).hasSizeGreaterThan(1);
    assertThat(candidates.getFirst())
        .contains(new RoundMatchAssignment(a, c, 2), new RoundMatchAssignment(b, c, 3));
    assertThat(candidates.get(1))
        .containsAll(
            List.of(
                new RoundMatchAssignment(a, c, 2),
                new RoundMatchAssignment(b, d, 2),
                new RoundMatchAssignment(a, d, 3),
                new RoundMatchAssignment(b, c, 3)));
  }
}
