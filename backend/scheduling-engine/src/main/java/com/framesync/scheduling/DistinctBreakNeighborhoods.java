package com.framesync.scheduling;

import java.util.BitSet;
import java.util.HashSet;
import java.util.Optional;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.function.IntFunction;

/** Tracks the restricted models already selected for the current mirrored incumbent. */
final class DistinctBreakNeighborhoods {
  private final int rankLimit;
  private final Set<Key> selected = new HashSet<>();
  private int nextRank;

  DistinctBreakNeighborhoods(int rankLimit) {
    this.rankLimit = rankLimit;
  }

  Optional<Selection> next(
      IntFunction<BreakNeighborhood> atRank,
      boolean freezeOrientations,
      BooleanSupplier timeAvailable) {
    while (nextRank < rankLimit && timeAvailable.getAsBoolean()) {
      int rank = nextRank++;
      BreakNeighborhood neighborhood = atRank.apply(rank);
      if (selected.add(new Key(neighborhood.rounds(), freezeOrientations))) {
        return Optional.of(new Selection(neighborhood, rank));
      }
    }
    return Optional.empty();
  }

  void incumbentImproved() {
    selected.clear();
  }

  record Selection(BreakNeighborhood neighborhood, int rank) {}

  private record Key(BitSet rounds, boolean freezeOrientations) {
    private Key {
      rounds = (BitSet) rounds.clone();
    }
  }
}
