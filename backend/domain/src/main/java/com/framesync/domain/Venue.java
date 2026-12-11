package com.framesync.domain;

import com.framesync.domain.Ids.VenueId;
import java.time.ZoneId;
import java.util.Objects;

public record Venue(VenueId id, String name, ZoneId timeZone) {
  public Venue {
    Objects.requireNonNull(id, "id");
    name = DomainRules.requireText(name, "name");
    Objects.requireNonNull(timeZone, "timeZone");
  }
}
