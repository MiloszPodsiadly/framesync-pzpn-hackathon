package com.framesync.offline;

import java.time.Duration;

/** Trusted process arguments; request JSON never selects or extends competition mode. */
record OfflineRunnerArguments(boolean competitionMode, Duration callerBudget, String input) {
  private static final Duration DEFAULT_COMPETITION_BUDGET = Duration.ofSeconds(60);

  static OfflineRunnerArguments parse(String[] args) {
    boolean competitionMode = false;
    boolean localMode = false;
    Duration callerBudget = DEFAULT_COMPETITION_BUDGET;
    boolean callerBudgetSupplied = false;
    String input = "-";
    boolean inputSupplied = false;

    for (int index = 0; index < args.length; index++) {
      switch (args[index]) {
        case "--competition" -> competitionMode = true;
        case "--local" -> localMode = true;
        case "--competition-budget-millis" -> {
          if (++index >= args.length) {
            throw new IllegalArgumentException("--competition-budget-millis requires a value");
          }
          long millis;
          try {
            millis = Long.parseLong(args[index]);
          } catch (NumberFormatException exception) {
            throw new IllegalArgumentException(
                "--competition-budget-millis must be an integer", exception);
          }
          if (millis < 1 || millis > 60_000) {
            throw new IllegalArgumentException(
                "--competition-budget-millis must be between 1 and 60000");
          }
          callerBudget = Duration.ofMillis(millis);
          callerBudgetSupplied = true;
        }
        case "--input" -> {
          if (++index >= args.length || inputSupplied) {
            throw new IllegalArgumentException("Usage: framesync-offline [--input <file|->]");
          }
          input = args[index];
          inputSupplied = true;
        }
        default ->
            throw new IllegalArgumentException(
                "Usage: framesync-offline [--local|--competition] "
                    + "[--competition-budget-millis <1..60000>] [--input <file|->]");
      }
    }

    if (competitionMode && localMode) {
      throw new IllegalArgumentException("Choose either --local or --competition");
    }
    if (callerBudgetSupplied && !competitionMode) {
      throw new IllegalArgumentException("--competition-budget-millis requires --competition");
    }
    return new OfflineRunnerArguments(competitionMode, callerBudget, input);
  }
}
