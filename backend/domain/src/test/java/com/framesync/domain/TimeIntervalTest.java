package com.framesync.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import java.time.Instant;
import org.junit.jupiter.api.Test;

class TimeIntervalTest {
  private static final Instant START = Instant.parse("2027-04-10T10:00:00Z");
  private static final Instant END = Instant.parse("2027-04-10T12:00:00Z");

  @Test
  void usesHalfOpenIntervalsAtBothBoundaries() {
    TimeInterval occupied = new TimeInterval(START, END);

    assertThat(occupied.contains(START)).isTrue();
    assertThat(occupied.contains(END)).isFalse();
    assertThat(occupied.overlaps(new TimeInterval(END, END.plusSeconds(60)))).isFalse();
    assertThat(occupied.overlaps(new TimeInterval(START.minusSeconds(60), START))).isFalse();
    assertThat(occupied.overlaps(new TimeInterval(END.minusSeconds(1), END.plusSeconds(1))))
        .isTrue();
  }

  @Test
  void rejectsAnEmptyOrReversedInterval() {
    assertThatIllegalArgumentException().isThrownBy(() -> new TimeInterval(START, START));
    assertThatIllegalArgumentException().isThrownBy(() -> new TimeInterval(END, START));
  }
}
