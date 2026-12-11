package com.framesync.domain;

import com.framesync.domain.Ids.TeamId;
import java.util.List;
import java.util.Objects;

/** A removable rule over the absolute round numbers of a season. */
public sealed interface RoundRestriction {
  String id();

  record Pair(TeamId first, TeamId second) {
    public Pair {
      Objects.requireNonNull(first);
      Objects.requireNonNull(second);
      if (first.equals(second)) {
        throw new IllegalArgumentException("A pair requires two different teams");
      }
    }

    public boolean contains(TeamId team) {
      return first.equals(team) || second.equals(team);
    }
  }

  record Tv(String id, TelevisionPick pick) implements RoundRestriction {}

  record SecurityPair(String id, SameRoundHomeConflict pair) implements RoundRestriction {}

  record HomeWindow(String id, TeamId team, List<Integer> rounds, boolean required)
      implements RoundRestriction {
    public HomeWindow {
      rounds = List.copyOf(rounds);
    }
  }

  record ForbiddenMatch(String id, Pair pair, List<Integer> rounds) implements RoundRestriction {
    public ForbiddenMatch {
      rounds = List.copyOf(rounds);
    }
  }

  record Separation(String id, Pair first, Pair second, int minimumGap)
      implements RoundRestriction {}

  record SecurityGroup(String id, List<TeamId> teams, int maximumHome) implements RoundRestriction {
    public SecurityGroup {
      teams = List.copyOf(teams);
    }
  }
}
