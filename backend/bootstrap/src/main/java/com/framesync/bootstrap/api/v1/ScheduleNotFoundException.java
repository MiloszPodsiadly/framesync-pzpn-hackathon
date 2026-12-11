package com.framesync.bootstrap.api.v1;

public final class ScheduleNotFoundException extends RuntimeException {
  public ScheduleNotFoundException(String scheduleId) {
    super("Schedule was not found: " + scheduleId);
  }
}
