package com.framesync.offline;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import org.junit.jupiter.api.Test;

class OfflineRunSettingsTest {
  @Test
  void competitionBudgetCannotBeExtendedOrHaveItsTrustedReserveRemovedByRequestJson() {
    OfflineRunSettings requested =
        new OfflineRunSettings(Duration.ofHours(1), Duration.ofHours(1), Duration.ofMillis(1));
    OfflineRunSettings effective =
        requested.restrictedBy(OfflineRunSettings.competitionCallerBudget(Duration.ofSeconds(60)));

    assertThat(effective.totalBudget()).isEqualTo(Duration.ofSeconds(60));
    assertThat(effective.maxSearchTime()).isEqualTo(Duration.ofSeconds(45));
    assertThat(effective.responseReserve()).isEqualTo(Duration.ofSeconds(10));
  }

  @Test
  void requestCanReduceTheTrustedBudgetWithoutRemovingResponseTime() {
    OfflineRunSettings requested =
        new OfflineRunSettings(Duration.ofSeconds(5), Duration.ofSeconds(4), Duration.ofMillis(1));
    OfflineRunSettings effective =
        requested.restrictedBy(OfflineRunSettings.competitionCallerBudget(Duration.ofSeconds(60)));

    assertThat(effective.totalBudget()).isEqualTo(Duration.ofSeconds(5));
    assertThat(effective.maxSearchTime()).isEqualTo(Duration.ofSeconds(4));
    assertThat(effective.responseReserve()).isEqualTo(Duration.ofSeconds(1));
  }
}
