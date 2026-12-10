package com.framesync.application.usecase;

import com.framesync.domain.SchedulingResult;
import java.util.Objects;

public final class ScheduleGenerationRejectedException extends RuntimeException {
  private final SchedulingResult schedulingResult;

  public ScheduleGenerationRejectedException(SchedulingResult schedulingResult) {
    super("Schedule was not saved because solver status was " + schedulingResult.status());
    this.schedulingResult = Objects.requireNonNull(schedulingResult, "schedulingResult");
  }

  public SchedulingResult schedulingResult() {
    return schedulingResult;
  }
}
