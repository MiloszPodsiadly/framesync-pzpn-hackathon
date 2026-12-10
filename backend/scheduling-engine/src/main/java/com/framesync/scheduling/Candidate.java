package com.framesync.scheduling;

import com.framesync.domain.Fixture;
import com.framesync.domain.Ids.RoundId;
import com.framesync.domain.MatchAssignment;
import com.framesync.domain.RoundWindow;
import java.util.Objects;

public record Candidate(Fixture fixture, RoundWindow roundWindow, MatchAssignment assignment) {
  public Candidate {
    Objects.requireNonNull(fixture, "fixture");
    Objects.requireNonNull(roundWindow, "roundWindow");
    Objects.requireNonNull(assignment, "assignment");
    if (!assignment.fixtureId().equals(fixture.id())
        || !assignment.roundId().equals(roundWindow.roundId())) {
      throw new IllegalArgumentException(
          "Candidate assignment must match its fixture and round window");
    }
  }

  public RoundId roundId() {
    return roundWindow.roundId();
  }
}
