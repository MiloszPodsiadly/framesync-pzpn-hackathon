package com.framesync.offline;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import org.junit.jupiter.api.Test;

class OfflineRunnerArgumentsTest {
  @Test
  void defaultsToLocalModeToPreserveTheExistingJsonCli() {
    OfflineRunnerArguments arguments = OfflineRunnerArguments.parse(new String[] {"--input", "-"});

    assertThat(arguments.competitionMode()).isFalse();
    assertThat(arguments.input()).isEqualTo("-");
  }

  @Test
  void acceptsATrustedCompetitionBudgetSeparateFromTheInputFile() {
    OfflineRunnerArguments arguments =
        OfflineRunnerArguments.parse(
            new String[] {
              "--competition", "--competition-budget-millis", "2500", "--input", "case.json"
            });

    assertThat(arguments.competitionMode()).isTrue();
    assertThat(arguments.callerBudget()).isEqualTo(Duration.ofMillis(2500));
    assertThat(arguments.input()).isEqualTo("case.json");
  }

  @Test
  void rejectsCompetitionBudgetOverridesOutsideTheTrustedRange() {
    assertThatThrownBy(
            () ->
                OfflineRunnerArguments.parse(
                    new String[] {"--competition", "--competition-budget-millis", "60001"}))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("between 1 and 60000");
    assertThatThrownBy(
            () ->
                OfflineRunnerArguments.parse(new String[] {"--competition-budget-millis", "2500"}))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("requires --competition");
  }

  @Test
  void rejectsConflictingExecutionModes() {
    assertThatThrownBy(
            () -> OfflineRunnerArguments.parse(new String[] {"--local", "--competition"}))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("Choose either");
  }
}
