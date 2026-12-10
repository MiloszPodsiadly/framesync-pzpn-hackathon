package com.framesync.domain;

import com.framesync.domain.Ids.FixtureId;
import com.framesync.domain.Ids.RoundId;
import com.framesync.domain.Ids.VenueId;
import java.time.Duration;
import java.util.Objects;

public record MatchAssignment(
    FixtureId fixtureId,
    RoundId roundId,
    KickoffSlot kickoff,
    VenueId venueId,
    Duration occupiedDuration) {
  public MatchAssignment {
    Objects.requireNonNull(fixtureId, "fixtureId");
    Objects.requireNonNull(roundId, "roundId");
    Objects.requireNonNull(kickoff, "kickoff");
    Objects.requireNonNull(venueId, "venueId");
    Objects.requireNonNull(occupiedDuration, "occupiedDuration");
    if (occupiedDuration.isZero() || occupiedDuration.isNegative()) {
      throw new IllegalArgumentException("Occupied duration must be positive");
    }
  }

  public TimeInterval occupiedInterval() {
    return new TimeInterval(kickoff.kickoffAt(), kickoff.kickoffAt().plus(occupiedDuration));
  }
}
