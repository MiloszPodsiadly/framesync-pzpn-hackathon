package com.framesync.application.usecase;

import com.framesync.domain.Schedule;
import com.framesync.domain.SchedulingResult;
import com.framesync.domain.ValidationReport;
import java.util.Objects;

public record GenerateScheduleResult(
    Schedule schedule, SchedulingResult schedulingResult, ValidationReport validationReport) {
  public GenerateScheduleResult {
    Objects.requireNonNull(schedule, "schedule");
    Objects.requireNonNull(schedulingResult, "schedulingResult");
    Objects.requireNonNull(validationReport, "validationReport");
    if (!validationReport.isValid()) {
      throw new IllegalArgumentException(
          "Only validated schedules can be returned as generated results");
    }
  }
}
