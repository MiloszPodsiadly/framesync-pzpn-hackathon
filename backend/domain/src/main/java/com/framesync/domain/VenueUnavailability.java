package com.framesync.domain;

import com.framesync.domain.Ids.VenueId;
import com.framesync.domain.Ids.VenueUnavailabilityId;
import java.util.Objects;

public record VenueUnavailability(
    VenueUnavailabilityId id, VenueId venueId, TimeInterval interval) {
  public VenueUnavailability {
    Objects.requireNonNull(id, "id");
    Objects.requireNonNull(venueId, "venueId");
    Objects.requireNonNull(interval, "interval");
  }
}
