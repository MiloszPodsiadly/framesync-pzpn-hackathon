package com.framesync.scheduling;

import com.framesync.domain.Fixture;
import com.framesync.domain.Ids.FixtureId;
import com.framesync.domain.Ids.RoundId;
import java.util.List;
import java.util.Map;

public record FixtureGeneration(List<Fixture> fixtures, Map<FixtureId, RoundId> roundHints) {
  public FixtureGeneration {
    List<Fixture> immutableFixtures = List.copyOf(fixtures);
    Map<FixtureId, RoundId> immutableRoundHints = Map.copyOf(roundHints);
    fixtures = immutableFixtures;
    roundHints = immutableRoundHints;
    if (immutableFixtures.size() != immutableRoundHints.size()
        || immutableFixtures.stream().map(Fixture::id).distinct().count()
            != immutableFixtures.size()
        || immutableFixtures.stream()
            .anyMatch(fixture -> !immutableRoundHints.containsKey(fixture.id()))) {
      throw new IllegalArgumentException(
          "Every unique generated fixture must have exactly one round hint");
    }
  }
}
