package com.framesync.domain;

import com.framesync.domain.Ids.RoundId;
import java.time.Instant;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

public record RoundWindow(
    RoundId roundId, Instant startsAt, Instant endsAt, List<KickoffSlot> kickoffSlots) {
  public RoundWindow {
    Objects.requireNonNull(roundId, "roundId");
    TimeInterval window = new TimeInterval(startsAt, endsAt);
    Objects.requireNonNull(kickoffSlots, "kickoffSlots");
    if (kickoffSlots.isEmpty()) {
      throw new IllegalArgumentException("A round window must include at least one kickoff slot");
    }
    kickoffSlots.forEach(slot -> Objects.requireNonNull(slot, "kickoff slot"));
    List<KickoffSlot> sortedSlots =
        kickoffSlots.stream().sorted(Comparator.comparing(KickoffSlot::kickoffAt)).toList();
    Set<Instant> instants = new HashSet<>();
    for (KickoffSlot slot : sortedSlots) {
      if (!window.contains(slot.kickoffAt())) {
        throw new IllegalArgumentException("Kickoff slot must lie inside its round window");
      }
      if (!instants.add(slot.kickoffAt())) {
        throw new IllegalArgumentException(
            "Round window cannot contain duplicate kickoff instants");
      }
    }
    kickoffSlots = List.copyOf(sortedSlots);
  }
}
