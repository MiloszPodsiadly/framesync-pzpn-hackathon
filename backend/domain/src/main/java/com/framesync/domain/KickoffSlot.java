package com.framesync.domain;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Objects;

public record KickoffSlot(LocalDateTime localDateTime, ZoneId zoneId, ZoneOffset offset) {
  public KickoffSlot {
    Objects.requireNonNull(localDateTime, "localDateTime");
    Objects.requireNonNull(zoneId, "zoneId");
    Objects.requireNonNull(offset, "offset");
    List<ZoneOffset> validOffsets = zoneId.getRules().getValidOffsets(localDateTime);
    if (!validOffsets.contains(offset)) {
      throw new IllegalArgumentException(
          "Offset " + offset + " is not valid for " + localDateTime + " in " + zoneId);
    }
  }

  public static KickoffSlot fromLocal(LocalDateTime localDateTime, ZoneId zoneId) {
    Objects.requireNonNull(localDateTime, "localDateTime");
    Objects.requireNonNull(zoneId, "zoneId");
    List<ZoneOffset> validOffsets = zoneId.getRules().getValidOffsets(localDateTime);
    if (validOffsets.isEmpty()) {
      throw new IllegalArgumentException(
          "Local kickoff does not exist because of a daylight-saving transition: "
              + localDateTime
              + " in "
              + zoneId);
    }
    if (validOffsets.size() > 1) {
      throw new IllegalArgumentException(
          "Local kickoff is ambiguous; provide an explicit offset: "
              + localDateTime
              + " in "
              + zoneId);
    }
    return new KickoffSlot(localDateTime, zoneId, validOffsets.getFirst());
  }

  public static KickoffSlot fromLocal(
      LocalDateTime localDateTime, ZoneId zoneId, ZoneOffset explicitOffset) {
    return new KickoffSlot(localDateTime, zoneId, explicitOffset);
  }

  public Instant kickoffAt() {
    return localDateTime.toInstant(offset);
  }
}
