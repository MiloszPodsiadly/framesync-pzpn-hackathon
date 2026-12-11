package com.framesync.application.usecase;

import com.framesync.application.port.out.RoundScheduleDeadline;
import com.framesync.application.port.out.RoundScheduleSolver;
import com.framesync.application.validation.RoundScheduleValidationDeadlineExceededException;
import com.framesync.application.validation.RoundScheduleValidationReport;
import com.framesync.application.validation.RoundScheduleValidator;
import com.framesync.domain.RoundOnlyProblem;
import com.framesync.domain.RoundSchedulingReason;
import com.framesync.domain.RoundSchedulingResult;
import com.framesync.domain.SolverStatus;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/** Solves and independently validates a round-only result before exposing it to an adapter. */
public final class SolveRoundOnlyScheduleUseCase {
  private final RoundScheduleSolver solver;
  private final RoundScheduleValidator validator;

  public SolveRoundOnlyScheduleUseCase(RoundScheduleSolver solver) {
    this(solver, new RoundScheduleValidator());
  }

  SolveRoundOnlyScheduleUseCase(RoundScheduleSolver solver, RoundScheduleValidator validator) {
    this.solver = solver;
    this.validator = validator;
  }

  public RoundScheduleExecutionResult execute(RoundOnlyProblem problem) {
    return execute(
        problem, RoundScheduleDeadline.start(Duration.ofSeconds(60), Duration.ofSeconds(10)));
  }

  public RoundScheduleExecutionResult execute(
      RoundOnlyProblem problem, RoundScheduleDeadline deadline) {
    RoundSchedulingResult result = solver.solve(problem, deadline);
    if (deadline.isExpired()) {
      result = unresolved(result, "End-to-end deadline expired before validation or response");
    }
    if (!result.status().hasSolution()) {
      return new RoundScheduleExecutionResult(result, Optional.empty(), Duration.ZERO);
    }

    long validationStartedAt = System.nanoTime();
    RoundScheduleValidationReport report;
    try {
      report = validator.validate(problem, result.assignments(), deadline);
    } catch (RoundScheduleValidationDeadlineExceededException exception) {
      Duration validationDuration =
          Duration.ofNanos(Math.max(0, System.nanoTime() - validationStartedAt));
      return new RoundScheduleExecutionResult(
          unresolved(result, exception.getMessage()), Optional.empty(), validationDuration);
    }
    Duration validationDuration =
        Duration.ofNanos(Math.max(0, System.nanoTime() - validationStartedAt));
    if (deadline.isExpired()) {
      return new RoundScheduleExecutionResult(
          unresolved(result, "End-to-end deadline expired during independent validation"),
          Optional.empty(),
          validationDuration);
    }
    if (report.isValid()) {
      return new RoundScheduleExecutionResult(result, Optional.of(report), validationDuration);
    }

    List<String> diagnostics = new ArrayList<>(result.diagnostics());
    diagnostics.add("Independent validation rejected the solver result");
    diagnostics.addAll(report.violations());
    RoundSchedulingResult rejectedResult =
        new RoundSchedulingResult(
            SolverStatus.MODEL_INVALID,
            RoundSchedulingReason.VALIDATION_REJECTED,
            List.of(),
            result.timing(),
            diagnostics);
    return new RoundScheduleExecutionResult(
        rejectedResult, Optional.of(report), validationDuration);
  }

  private static RoundSchedulingResult unresolved(
      RoundSchedulingResult source, String deadlineDiagnostic) {
    List<String> diagnostics = new ArrayList<>(source.diagnostics());
    diagnostics.add(deadlineDiagnostic);
    return new RoundSchedulingResult(
        SolverStatus.UNKNOWN,
        RoundSchedulingReason.SEARCH_UNRESOLVED,
        List.of(),
        source.timing(),
        diagnostics);
  }
}
