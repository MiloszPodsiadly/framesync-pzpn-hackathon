package com.framesync.application.usecase;

import com.framesync.domain.SchedulingResult;
import com.framesync.domain.ValidationReport;
import java.util.Objects;

public final class ScheduleValidationRejectedException extends RuntimeException {
  private final SchedulingResult schedulingResult;
  private final ValidationReport validationReport;

  public ScheduleValidationRejectedException(
      SchedulingResult schedulingResult, ValidationReport validationReport) {
    super("Schedule was not saved because independent validation found violations");
    this.schedulingResult = Objects.requireNonNull(schedulingResult, "schedulingResult");
    this.validationReport = Objects.requireNonNull(validationReport, "validationReport");
  }

  public SchedulingResult schedulingResult() {
    return schedulingResult;
  }

  public ValidationReport validationReport() {
    return validationReport;
  }
}
