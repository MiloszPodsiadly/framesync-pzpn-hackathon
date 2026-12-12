package com.framesync.scheduling;

import static org.assertj.core.api.Assertions.assertThat;

import com.framesync.domain.Ids.TeamId;
import com.framesync.domain.RoundMatchAssignment;
import com.framesync.domain.RoundOnlyProblem;
import com.framesync.domain.RoundQuality;
import com.framesync.domain.RoundRepairContext;
import com.framesync.domain.RoundRobinFormat;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import org.junit.jupiter.api.Test;

class SplitSearchBudgetTest {
  private static final RoundQuality BREAKS_ONLY =
      new RoundQuality(true, false, OptionalInt.empty(), false);
  private static final SolverOptions STAGE_TWO =
      new SolverOptions(Duration.ofSeconds(20), 2, 2027, true);

  @Test
  void enablesOnlyForTheSixteenTeamStageTwoSingleLegBreaksOnlyCase() {
    assertThat(
            SplitSearchBudget.applies(
                STAGE_TWO, problem(16, RoundRobinFormat.SINGLE), BREAKS_ONLY, false))
        .isTrue();
    assertThat(
            SplitSearchBudget.applies(
                new SolverOptions(Duration.ofSeconds(20), 2, 2027),
                problem(16, RoundRobinFormat.SINGLE),
                BREAKS_ONLY,
                false))
        .isFalse();
    assertThat(
            SplitSearchBudget.applies(
                STAGE_TWO, problem(20, RoundRobinFormat.SINGLE), BREAKS_ONLY, false))
        .isFalse();
    assertThat(
            SplitSearchBudget.applies(
                STAGE_TWO, problem(24, RoundRobinFormat.SINGLE), BREAKS_ONLY, false))
        .isFalse();
    assertThat(
            SplitSearchBudget.applies(
                STAGE_TWO, problem(24, RoundRobinFormat.DOUBLE, true), BREAKS_ONLY, false))
        .isFalse();
  }

  @Test
  void keepsOtherObjectivesAndRepairOrConflictExplanationOnTheirExistingPaths() {
    assertThat(
            SplitSearchBudget.applies(
                STAGE_TWO, problem(8, RoundRobinFormat.SINGLE), BREAKS_ONLY, false))
        .isFalse();
    assertThat(
            SplitSearchBudget.applies(
                STAGE_TWO, problem(16, RoundRobinFormat.SINGLE), RoundQuality.none(), false))
        .isFalse();
    assertThat(
            SplitSearchBudget.applies(
                STAGE_TWO, problem(16, RoundRobinFormat.DOUBLE, true), BREAKS_ONLY, false))
        .isFalse();
    assertThat(
            SplitSearchBudget.applies(
                STAGE_TWO, problem(16, RoundRobinFormat.SINGLE), BREAKS_ONLY, true))
        .isFalse();
    assertThat(
            SplitSearchBudget.applies(
                STAGE_TWO, problem(16, RoundRobinFormat.SINGLE, false, true), BREAKS_ONLY, false))
        .isFalse();
    assertThat(
            SplitSearchBudget.applies(
                STAGE_TWO,
                problem(15, RoundRobinFormat.SINGLE, false, false, true),
                BREAKS_ONLY,
                false))
        .isFalse();
  }

  @Test
  void enablesMirroredPolicyOnlyForTwentyFourTeamStageTwoBreaksOptimization() {
    var mirrored = problem(24, RoundRobinFormat.DOUBLE, true);
    assertThat(SplitSearchBudget.appliesToMirrored(STAGE_TWO, mirrored, BREAKS_ONLY, false))
        .isTrue();
    assertThat(SplitSearchBudget.appliesToMirrored(STAGE_TWO, mirrored, BREAKS_ONLY, true))
        .isFalse();
    assertThat(SplitSearchBudget.appliesToMirrored(STAGE_TWO, mirrored, RoundQuality.none(), false))
        .isFalse();
    assertThat(
            SplitSearchBudget.appliesToMirrored(
                new SolverOptions(Duration.ofSeconds(20), 2, 2027), mirrored, BREAKS_ONLY, false))
        .isFalse();
    for (var excluded :
        List.of(
            problem(20, RoundRobinFormat.SINGLE),
            problem(24, RoundRobinFormat.SINGLE),
            problem(24, RoundRobinFormat.DOUBLE),
            problem(20, RoundRobinFormat.DOUBLE, true),
            problem(23, RoundRobinFormat.DOUBLE, true, false, true),
            problem(24, RoundRobinFormat.DOUBLE, true, true))) {
      assertThat(SplitSearchBudget.appliesToMirrored(STAGE_TWO, excluded, BREAKS_ONLY, false))
          .as(
              "%s teams, %s, mirrored=%s",
              excluded.teamIds().size(), excluded.format(), excluded.mirrored())
          .isFalse();
    }
  }

  @Test
  void mirroredAllowanceRequiresAnIncumbentAndTimeForFullSearch() {
    assertThat(SplitSearchBudget.mirroredNeighborhoodBudget(Duration.ofSeconds(15), true))
        .isEqualTo(Duration.ofMillis(1850));
    assertThat(SplitSearchBudget.mirroredNeighborhoodBudget(Duration.ofSeconds(15), false))
        .isZero();
    assertThat(SplitSearchBudget.mirroredNeighborhoodBudget(Duration.ofSeconds(8), true)).isZero();
    assertThat(SplitSearchBudget.mirroredNeighborhoodBudget(Duration.ZERO, true)).isZero();
  }

  @Test
  void limitsCappedSearchToTwentyPercentAndProtectsFortyPercentForRestart() {
    Duration portfolio = Duration.ofSeconds(20);

    assertThat(SplitSearchBudget.boundedPhaseAllowance(portfolio)).isEqualTo(Duration.ofSeconds(4));
    assertThat(SplitSearchBudget.continuationReserve(portfolio)).isEqualTo(Duration.ofSeconds(8));
    assertThat(
            SplitSearchBudget.nextBoundedPhase(
                portfolio, Duration.ofSeconds(5), Duration.ZERO, true))
        .isEqualTo(Duration.ofSeconds(4));
    assertThat(
            SplitSearchBudget.nextBoundedPhase(
                portfolio, Duration.ofSeconds(9), Duration.ofSeconds(4), true))
        .isZero();
  }

  @Test
  void skipsCapsWithoutIncumbentAfterStagnationAndWhenRestartReserveIsReached() {
    Duration portfolio = Duration.ofSeconds(20);

    assertThat(
            SplitSearchBudget.nextBoundedPhase(
                portfolio, Duration.ofSeconds(5), Duration.ZERO, false))
        .isZero();
    assertThat(
            SplitSearchBudget.nextBoundedPhase(
                portfolio, Duration.ofSeconds(5), Duration.ofMillis(3500), true))
        .isZero();
    assertThat(
            SplitSearchBudget.nextBoundedPhase(
                portfolio, Duration.ofSeconds(12), Duration.ZERO, true))
        .isZero();
  }

  @Test
  void skipsCappedAttemptWhenTheRemainingSliceIsTooShort() {
    assertThat(
            SplitSearchBudget.nextBoundedPhase(
                Duration.ofMillis(2500), Duration.ofSeconds(1), Duration.ZERO, true))
        .isZero();
  }

  private static RoundOnlyProblem problem(int teamCount, RoundRobinFormat format) {
    return problem(teamCount, format, false, false, false);
  }

  private static RoundOnlyProblem problem(
      int teamCount, RoundRobinFormat format, boolean mirrored) {
    return problem(teamCount, format, mirrored, false, false);
  }

  private static RoundOnlyProblem problem(
      int teamCount, RoundRobinFormat format, boolean mirrored, boolean repair) {
    return problem(teamCount, format, mirrored, repair, false);
  }

  private static RoundOnlyProblem problem(
      int teamCount, RoundRobinFormat format, boolean mirrored, boolean repair, boolean allowByes) {
    List<TeamId> teams =
        java.util.stream.IntStream.rangeClosed(1, teamCount)
            .mapToObj(index -> new TeamId("team/" + index))
            .toList();
    int roundsPerLeg = teamCount - (teamCount % 2 == 0 ? 1 : 0);
    int roundCount = (format == RoundRobinFormat.SINGLE ? 1 : 2) * roundsPerLeg;
    List<Integer> rounds = java.util.stream.IntStream.rangeClosed(1, roundCount).boxed().toList();
    Optional<RoundRepairContext> repairContext =
        repair
            ? Optional.of(
                new RoundRepairContext(
                    1, List.of(new RoundMatchAssignment(teams.getFirst(), teams.get(1), 1))))
            : Optional.empty();
    return new RoundOnlyProblem(
        teams,
        rounds,
        format,
        List.of(),
        List.of(),
        3,
        OptionalInt.empty(),
        allowByes,
        mirrored,
        List.of(),
        repairContext);
  }
}
