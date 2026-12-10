package com.framesync.scheduling;

import com.framesync.domain.Ids.FixtureId;
import java.util.List;
import java.util.Map;

public record CandidateGeneration(List<Candidate> candidates, Map<FixtureId, String> emptyDomains) {
  public CandidateGeneration {
    candidates = List.copyOf(candidates);
    emptyDomains = Map.copyOf(emptyDomains);
  }
}
