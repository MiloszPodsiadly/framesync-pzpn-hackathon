package com.framesync.domain;

public enum SolverStatus {
  OPTIMAL(true),
  FEASIBLE(true),
  INFEASIBLE(false),
  UNKNOWN(false),
  MODEL_INVALID(false);

  private final boolean hasSolution;

  SolverStatus(boolean hasSolution) {
    this.hasSolution = hasSolution;
  }

  public boolean hasSolution() {
    return hasSolution;
  }
}
