package com.framesync.domain;

import com.framesync.domain.Ids.SeasonId;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Objects;

public record Season(
    SeasonId id,
    String name,
    LocalDate startsOn,
    LocalDate endsOn,
    ZoneId businessZone,
    DataProvenance provenance) {
  public Season {
    Objects.requireNonNull(id, "id");
    name = DomainRules.requireText(name, "name");
    Objects.requireNonNull(startsOn, "startsOn");
    Objects.requireNonNull(endsOn, "endsOn");
    Objects.requireNonNull(businessZone, "businessZone");
    Objects.requireNonNull(provenance, "provenance");
    if (endsOn.isBefore(startsOn)) {
      throw new IllegalArgumentException("Season end date must not precede its start date");
    }
  }
}
