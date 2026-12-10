package com.framesync.domain;

import java.time.Duration;
import java.time.Instant;
import java.util.Objects;

public record TimeInterval(Instant startsAt, Instant endsAt) {
  public TimeInterval {
    Objects.requireNonNull(startsAt, "startsAt");
    Objects.requireNonNull(endsAt, "endsAt");
    if (!startsAt.isBefore(endsAt)) {
      throw new IllegalArgumentException("Time interval must have positive duration");
    }
  }

  public boolean overlaps(TimeInterval other) {
    Objects.requireNonNull(other, "other");
    return startsAt.isBefore(other.endsAt) && other.startsAt.isBefore(endsAt);
  }

  public boolean contains(Instant instant) {
    Objects.requireNonNull(instant, "instant");
    return !instant.isBefore(startsAt) && instant.isBefore(endsAt);
  }

  public Duration duration() {
    return Duration.between(startsAt, endsAt);
  }
}
