package com.framesync.scheduling;

import com.framesync.domain.SolverStatus;
import com.google.ortools.sat.CpSolverStatus;

public final class SolverStatusMapper {
  private SolverStatusMapper() {}

  public static SolverStatus from(CpSolverStatus status) {
    switch (status) {
      case OPTIMAL:
        return SolverStatus.OPTIMAL;
      case FEASIBLE:
        return SolverStatus.FEASIBLE;
      case INFEASIBLE:
        return SolverStatus.INFEASIBLE;
      case UNKNOWN:
        return SolverStatus.UNKNOWN;
      case MODEL_INVALID:
        return SolverStatus.MODEL_INVALID;
      default:
        throw new IllegalArgumentException("Unsupported OR-Tools CP-SAT status: " + status);
    }
  }
}
