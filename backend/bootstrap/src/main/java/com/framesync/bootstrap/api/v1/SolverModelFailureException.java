package com.framesync.bootstrap.api.v1;

public final class SolverModelFailureException extends RuntimeException {
  public SolverModelFailureException() {
    super("The scheduling engine could not produce a valid model result");
  }
}
