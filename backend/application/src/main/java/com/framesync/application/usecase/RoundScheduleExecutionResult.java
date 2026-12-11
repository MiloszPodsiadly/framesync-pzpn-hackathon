package com.framesync.application.usecase;

import com.framesync.application.validation.RoundScheduleValidationReport;
import com.framesync.domain.RoundSchedulingReason;
import com.framesync.domain.RoundSchedulingResult;
import java.time.Duration;
import java.util.Objects;
import java.util.Optional;

/** An application result whose assignments have passed independent validation. */
public record RoundScheduleExecutionResult(
    RoundSchedulingResult schedulingResult,
    Optional<RoundScheduleValidationReport> validationReport,
    Duration validationDuration) {
  public RoundScheduleExecutionResult {
    Objects.requireNonNull(schedulingResult, "schedulingResult");
    Objects.requireNonNull(validationReport, "validationReport");
    Objects.requireNonNull(validationDuration, "validationDuration");
    if (validationDuration.isNegative()) {
      throw new IllegalArgumentException("Validation duration cannot be negative");
    }
    if (schedulingResult.status().hasSolution()
        && (validationReport.isEmpty() || !validationReport.get().isValid())) {
      throw new IllegalArgumentException("A successful application result must be validated");
    }
    if (schedulingResult.reason() == RoundSchedulingReason.VALIDATION_REJECTED
        && (validationReport.isEmpty() || validationReport.get().isValid())) {
      throw new IllegalArgumentException(
          "A rejected result must include its validation violations");
    }
    if (validationReport.isPresent()
        && !validationReport.get().isValid()
        && schedulingResult.reason() != RoundSchedulingReason.VALIDATION_REJECTED) {
      throw new IllegalArgumentException(
          "Invalid assignments must be marked as validation rejected");
    }
  }

  public Duration totalDuration() {
    return schedulingResult.timing().total().plus(validationDuration);
  }
}
