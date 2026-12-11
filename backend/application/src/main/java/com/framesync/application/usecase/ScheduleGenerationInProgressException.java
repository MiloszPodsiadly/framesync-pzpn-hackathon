package com.framesync.application.usecase;

public final class ScheduleGenerationInProgressException extends RuntimeException {
  public ScheduleGenerationInProgressException() {
    super("A schedule generation is already running for this application instance");
  }
}
