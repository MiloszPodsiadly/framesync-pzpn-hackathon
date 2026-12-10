package com.framesync.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import org.junit.jupiter.api.Test;

class KickoffSlotTest {
  private static final ZoneId WARSAW = ZoneId.of("Europe/Warsaw");

  @Test
  void resolvesAnUnambiguousLocalTimeToAnInstant() {
    KickoffSlot slot = KickoffSlot.fromLocal(LocalDateTime.of(2027, 4, 10, 15, 0), WARSAW);

    assertThat(slot.offset()).isEqualTo(ZoneOffset.ofHours(2));
    assertThat(slot.kickoffAt()).isEqualTo("2027-04-10T13:00:00Z");
  }

  @Test
  void rejectsANonexistentLocalTimeDuringSpringTransition() {
    assertThatIllegalArgumentException()
        .isThrownBy(() -> KickoffSlot.fromLocal(LocalDateTime.of(2027, 3, 28, 2, 30), WARSAW))
        .withMessageContaining("does not exist");
  }

  @Test
  void requiresAnExplicitOffsetForAnAmbiguousLocalTime() {
    LocalDateTime repeated = LocalDateTime.of(2027, 10, 31, 2, 30);

    assertThatIllegalArgumentException()
        .isThrownBy(() -> KickoffSlot.fromLocal(repeated, WARSAW))
        .withMessageContaining("ambiguous");
    assertThat(KickoffSlot.fromLocal(repeated, WARSAW, ZoneOffset.ofHours(2)).kickoffAt())
        .isNotEqualTo(KickoffSlot.fromLocal(repeated, WARSAW, ZoneOffset.ofHours(1)).kickoffAt());
  }
}
