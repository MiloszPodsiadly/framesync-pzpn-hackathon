package com.framesync.application.usecase;

import static org.assertj.core.api.Assertions.assertThat;

import com.framesync.application.port.out.RoundScheduleDeadline;
import com.framesync.application.port.out.RoundScheduleSolver;
import com.framesync.domain.Ids.TeamId;
import com.framesync.domain.RoundMatchAssignment;
import com.framesync.domain.RoundOnlyProblem;
import com.framesync.domain.RoundSchedulingReason;
import com.framesync.domain.RoundSchedulingResult;
import com.framesync.domain.RoundSolverTiming;
import com.framesync.domain.SolverStatus;
import com.framesync.domain.testing.RoundOnlyProblemTestFactory;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.Test;

class SolveRoundOnlyScheduleUseCaseTest {
  private static final RoundSolverTiming TIMING =
      new RoundSolverTiming(
          Duration.ofMillis(1), Duration.ofMillis(2), Duration.ofMillis(3), Duration.ofMillis(7));

  @Test
  void exposesAFeasibleResultOnlyAfterIndependentValidation() {
    List<TeamId> teams = RoundOnlyProblemTestFactory.teams("team-", 8);
    RoundOnlyProblem problem =
        RoundOnlyProblemTestFactory.singleRoundRobin(teams, List.of(), List.of(), 3);
    List<RoundMatchAssignment> witness = RoundOnlyProblemTestFactory.eightTeamWitness(teams);
    RoundScheduleSolver solver =
        ignored ->
            new RoundSchedulingResult(
                SolverStatus.FEASIBLE,
                RoundSchedulingReason.SOLUTION_FOUND,
                witness,
                TIMING,
                List.of("test solver result"));

    RoundScheduleExecutionResult result =
        new SolveRoundOnlyScheduleUseCase(solver).execute(problem);

    assertThat(result.schedulingResult().status()).isEqualTo(SolverStatus.FEASIBLE);
    assertThat(result.validationReport())
        .hasValueSatisfying(report -> assertThat(report.isValid()).isTrue());
    assertThat(result.totalDuration()).isGreaterThanOrEqualTo(TIMING.total());
  }

  @Test
  void replacesAnInvalidSolverScheduleWithModelInvalidAndNoExposedAssignments() {
    List<TeamId> teams = RoundOnlyProblemTestFactory.teams("team-", 8);
    RoundOnlyProblem problem =
        RoundOnlyProblemTestFactory.singleRoundRobin(teams, List.of(), List.of(), 3);
    RoundScheduleSolver solver =
        ignored ->
            new RoundSchedulingResult(
                SolverStatus.OPTIMAL,
                RoundSchedulingReason.SOLUTION_FOUND,
                List.of(new RoundMatchAssignment(teams.getFirst(), teams.get(1), 1)),
                TIMING,
                List.of("test solver result"));

    RoundScheduleExecutionResult result =
        new SolveRoundOnlyScheduleUseCase(solver).execute(problem);

    assertThat(result.schedulingResult().status()).isEqualTo(SolverStatus.MODEL_INVALID);
    assertThat(result.schedulingResult().reason())
        .isEqualTo(RoundSchedulingReason.VALIDATION_REJECTED);
    assertThat(result.schedulingResult().assignments()).isEmpty();
    assertThat(result.validationReport())
        .hasValueSatisfying(report -> assertThat(report.isValid()).isFalse());
    assertThat(result.schedulingResult().diagnostics())
        .anySatisfy(message -> assertThat(message).contains("Independent validation"));
  }

  @Test
  void leavesInfeasibleAndUnknownOutcomesUnchangedAndUnresolved() {
    List<TeamId> teams = RoundOnlyProblemTestFactory.teams("team-", 8);
    RoundOnlyProblem problem =
        RoundOnlyProblemTestFactory.singleRoundRobin(teams, List.of(), List.of(), 3);
    for (SolverStatus status : List.of(SolverStatus.INFEASIBLE, SolverStatus.UNKNOWN)) {
      RoundSchedulingReason reason =
          status == SolverStatus.INFEASIBLE
              ? RoundSchedulingReason.COMPLETE_MODEL_INFEASIBLE
              : RoundSchedulingReason.SEARCH_UNRESOLVED;
      RoundScheduleSolver solver =
          ignored ->
              new RoundSchedulingResult(
                  status, reason, List.of(), RoundSolverTiming.zero(), List.of("test status"));

      RoundScheduleExecutionResult result =
          new SolveRoundOnlyScheduleUseCase(solver).execute(problem);

      assertThat(result.schedulingResult().status()).isEqualTo(status);
      assertThat(result.validationReport()).isEmpty();
      assertThat(result.schedulingResult().assignments()).isEmpty();
    }
  }

  @Test
  void exhaustedEndToEndBudgetCannotBeReportedAsInfeasible() {
    List<TeamId> teams = RoundOnlyProblemTestFactory.teams("team-", 8);
    RoundOnlyProblem problem =
        RoundOnlyProblemTestFactory.singleRoundRobin(teams, List.of(), List.of(), 3);
    RoundScheduleSolver solver =
        ignored ->
            new RoundSchedulingResult(
                SolverStatus.INFEASIBLE,
                RoundSchedulingReason.COMPLETE_MODEL_INFEASIBLE,
                List.of(),
                TIMING,
                List.of("test solver status"));
    RoundScheduleDeadline expiredDeadline =
        new RoundScheduleDeadline(
            System.nanoTime() - Duration.ofSeconds(2).toNanos(),
            Duration.ofSeconds(1),
            Duration.ofMillis(100));

    RoundScheduleExecutionResult result =
        new SolveRoundOnlyScheduleUseCase(solver).execute(problem, expiredDeadline);

    assertThat(result.schedulingResult().status()).isEqualTo(SolverStatus.UNKNOWN);
    assertThat(result.schedulingResult().reason())
        .isEqualTo(RoundSchedulingReason.SEARCH_UNRESOLVED);
    assertThat(result.schedulingResult().assignments()).isEmpty();
  }
}
