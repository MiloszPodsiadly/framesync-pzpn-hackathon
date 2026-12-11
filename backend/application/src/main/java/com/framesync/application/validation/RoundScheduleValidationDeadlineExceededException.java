package com.framesync.application.validation;

/** Signals that independent validation could not finish within the caller's shared deadline. */
public final class RoundScheduleValidationDeadlineExceededException extends RuntimeException {
  private static final long serialVersionUID = 1L;

  public RoundScheduleValidationDeadlineExceededException() {
    super("End-to-end deadline expired during independent validation");
  }
}
