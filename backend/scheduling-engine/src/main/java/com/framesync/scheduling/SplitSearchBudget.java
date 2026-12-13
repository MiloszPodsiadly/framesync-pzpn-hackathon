package com.framesync.scheduling;

import com.framesync.domain.RoundOnlyProblem;
import com.framesync.domain.RoundQuality;
import com.framesync.domain.RoundRobinFormat;
import java.time.Duration;
import java.util.Objects;

/** Time allocation for the stage-two breaks-only search policies. */
final class SplitSearchBudget {
  private static final Duration MIN_CAP_ATTEMPT = Duration.ofMillis(750);

  private SplitSearchBudget() {}

  static boolean applies(
      SolverOptions options,
      RoundOnlyProblem problem,
      RoundQuality quality,
      boolean explainConflict) {
    return options.shortBreakPortfolio()
        && problem.teamIds().size() == 16
        && problem.format() == RoundRobinFormat.SINGLE
        && !problem.mirrored()
        && problem.repairContext().isEmpty()
        && RoundObjective.breaksOnly(quality)
        && !explainConflict;
  }

  static boolean appliesToMirrored(
      SolverOptions options,
      RoundOnlyProblem problem,
      RoundQuality quality,
      boolean explainConflict) {
    return options.shortBreakPortfolio()
        && problem.teamIds().size() == 24
        && problem.format() == RoundRobinFormat.DOUBLE
        && problem.mirrored()
        && problem.repairContext().isEmpty()
        && RoundObjective.breaksOnly(quality)
        && !explainConflict;
  }

  static Duration mirroredNeighborhoodBudget(Duration searchBudget, boolean hasIncumbent) {
    return hasIncumbent && searchBudget.compareTo(Duration.ofSeconds(8)) > 0
        ? Duration.ofMillis(1850)
        : Duration.ZERO;
  }

  static Duration boundedPhaseAllowance(Duration portfolioBudget) {
    Objects.requireNonNull(portfolioBudget, "portfolioBudget");
    return portfolioBudget.dividedBy(5);
  }

  static Duration continuationReserve(Duration portfolioBudget) {
    Objects.requireNonNull(portfolioBudget, "portfolioBudget");
    return portfolioBudget.multipliedBy(2).dividedBy(5);
  }

  static Duration nextBoundedPhase(
      Duration portfolioBudget,
      Duration elapsedPortfolio,
      Duration elapsedBoundedPhase,
      boolean hasIncumbent) {
    Objects.requireNonNull(portfolioBudget, "portfolioBudget");
    Objects.requireNonNull(elapsedPortfolio, "elapsedPortfolio");
    Objects.requireNonNull(elapsedBoundedPhase, "elapsedBoundedPhase");
    if (portfolioBudget.isNegative()
        || elapsedPortfolio.isNegative()
        || elapsedBoundedPhase.isNegative()) {
      throw new IllegalArgumentException("Search durations cannot be negative");
    }
    if (!hasIncumbent) {
      return Duration.ZERO;
    }

    Duration portfolioRemaining = portfolioBudget.minus(elapsedPortfolio);
    Duration capRemaining = boundedPhaseAllowance(portfolioBudget).minus(elapsedBoundedPhase);
    Duration roomBeforeContinuation =
        portfolioRemaining.minus(continuationReserve(portfolioBudget));
    if (!portfolioRemaining.isPositive()
        || !capRemaining.isPositive()
        || !roomBeforeContinuation.isPositive()) {
      return Duration.ZERO;
    }

    Duration allowance =
        min(portfolioRemaining.dividedBy(2), min(capRemaining, roomBeforeContinuation));
    return allowance.compareTo(MIN_CAP_ATTEMPT) < 0 ? Duration.ZERO : allowance;
  }

  private static Duration min(Duration first, Duration second) {
    return first.compareTo(second) <= 0 ? first : second;
  }
}
