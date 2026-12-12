package com.framesync.scheduling;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import org.junit.jupiter.api.Test;

class BreakRepairProgressTest {
  @Test
  void protectsTheRestartAndSkipsRepairWithoutAnIncumbent() {
    Duration search = Duration.ofMillis(12_600);
    assertThat(BreakRepairProgress.localBudget(search, Duration.ofSeconds(9), true))
        .isEqualTo(Duration.ofMillis(3200));
    assertThat(BreakRepairProgress.localBudget(search, Duration.ofSeconds(7), true))
        .isEqualTo(Duration.ofMillis(1960));
    assertThat(BreakRepairProgress.localBudget(search, Duration.ofSeconds(9), false)).isZero();
    assertThat(BreakRepairProgress.localBudget(search, Duration.ofMillis(5200), true)).isZero();
  }

  @Test
  void continuesAfterThreeSuccessfulNarrowAttempts() {
    var progress = new BreakRepairProgress();
    for (int attempt = 0; attempt < 3; attempt++) {
      assertThat(progress.firstAttempt()).isEqualTo(attempt == 0);
      assertThat(progress.teamFocused()).isEqualTo(attempt % 2 == 1);
      assertThat(progress.width()).isEqualTo(4);
      progress.record(true);
    }
    assertThat(progress.nextSlice(Duration.ofMillis(600))).isEqualTo(Duration.ofMillis(400));
  }

  @Test
  void widensOnMissesAndRevertsToNarrowRepairAfterImprovement() {
    var progress = new BreakRepairProgress();
    progress.record(false);
    assertThat(progress.width()).isEqualTo(6);
    progress.record(false);
    assertThat(progress.width()).isEqualTo(8);
    progress.record(true);
    assertThat(progress.width()).isEqualTo(4);
  }

  @Test
  void stopsOnStagnationOrInsufficientTime() {
    var progress = new BreakRepairProgress();
    assertThat(progress.nextSlice(Duration.ofMillis(190))).isEqualTo(Duration.ofMillis(190));
    assertThat(progress.nextSlice(Duration.ofMillis(179))).isZero();
    for (int attempt = 0; attempt < 3; attempt++) {
      progress.record(false);
    }
    assertThat(progress.nextSlice(Duration.ofSeconds(2))).isZero();
  }

  @Test
  void capsAttemptsEvenWhenEveryAttemptImproves() {
    var progress = new BreakRepairProgress();
    for (int attempt = 0; attempt < 14; attempt++) {
      assertThat(progress.nextSlice(Duration.ofSeconds(2))).isPositive();
      progress.record(true);
    }
    assertThat(progress.nextSlice(Duration.ofSeconds(2))).isZero();
  }
}
