package com.framesync.application.validation;

import static org.assertj.core.api.Assertions.assertThat;

import com.framesync.domain.Ids.TeamId;
import com.framesync.domain.RoundMatchAssignment;
import com.framesync.domain.RoundRepairContext;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class RoundRepairEvaluatorTest {
  @Test
  void countsHostRoundAndCombinedChangesAsOneMissingOldAssignmentEach() {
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
    RoundRepairContext context = new RoundRepairContext(1, previous);
    List<RoundMatchAssignment> hostOnly = new ArrayList<>(previous);
    hostOnly.remove(new RoundMatchAssignment(b, d, 2));
    hostOnly.add(new RoundMatchAssignment(d, b, 2));
    List<RoundMatchAssignment> roundOnly = new ArrayList<>(previous);
    roundOnly.remove(new RoundMatchAssignment(b, d, 2));
    roundOnly.add(new RoundMatchAssignment(b, d, 4));
    List<RoundMatchAssignment> bothChanged = new ArrayList<>(previous);
    bothChanged.remove(new RoundMatchAssignment(b, d, 2));
    bothChanged.add(new RoundMatchAssignment(d, b, 3));

    assertThat(RoundRepairEvaluator.changedMatches(context, hostOnly)).isEqualTo(1);
    assertThat(RoundRepairEvaluator.changedMatches(context, roundOnly)).isEqualTo(1);
    assertThat(RoundRepairEvaluator.changedMatches(context, bothChanged)).isEqualTo(1);
  }
}
