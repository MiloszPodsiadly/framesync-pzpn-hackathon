package com.framesync.application.usecase;

public final class PlanningProblemNotFoundException extends RuntimeException {
  public PlanningProblemNotFoundException(String competitionSeasonId) {
    super("Planning input was not found for competition season " + competitionSeasonId);
  }
}
