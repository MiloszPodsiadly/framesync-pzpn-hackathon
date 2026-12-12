package com.framesync.scheduling;

import com.framesync.domain.Ids.TeamId;
import com.framesync.domain.RoundOnlyProblem;
import com.framesync.domain.RoundRestriction;
import com.framesync.domain.SameRoundHomeConflict;
import com.framesync.domain.TelevisionPick;
import com.google.ortools.sat.BoolVar;
import com.google.ortools.sat.LinearExpr;
import com.google.ortools.sat.Literal;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.SplittableRandom;

/** Candidate first-leg home/away patterns for even round-robin leagues. */
final class AlternatingPatterns {
  private AlternatingPatterns() {}

  static void constrain(RoundModel compiled, int anchorParity) {
    int teams = compiled.homes[0].length;
    int rounds = teams - 1;
    int[] unrestricted = new int[teams];
    Arrays.fill(unrestricted, (1 << teams) - 1);
    constrain(
        compiled, new Candidate(template(rounds, anchorParity), unrestricted, teams - 2, null));
  }

  static void constrain(RoundModel compiled, Candidate candidate) {
    int n = candidate.patterns.length;
    BoolVar[][] position = new BoolVar[n][n];
    for (int team = 0; team < n; team++) {
      compiled.checkDeadline();
      List<Literal> possible = new ArrayList<>();
      for (int slot = 0; slot < n; slot++) {
        if ((candidate.domains[team] & (1 << slot)) != 0) {
          position[team][slot] = compiled.model.newBoolVar("");
          possible.add(position[team][slot]);
        }
      }
      compiled.model.addExactlyOne(possible);
    }
    for (int slot = 0; slot < n; slot++) {
      List<Literal> occupants = new ArrayList<>();
      for (int team = 0; team < n; team++) {
        if (position[team][slot] != null) {
          occupants.add(position[team][slot]);
        }
      }
      compiled.model.addExactlyOne(occupants);
    }
    // The full model reverses these first-leg homes in the mirrored rounds.
    for (int round = 0; round < n - 1; round++) {
      compiled.checkDeadline();
      for (int team = 0; team < n; team++) {
        var host = LinearExpr.newBuilder();
        for (int slot = 0; slot < n; slot++) {
          if (position[team][slot] != null && (candidate.patterns[slot] & (1 << round)) != 0) {
            host.add(position[team][slot]);
          }
        }
        compiled.model.addEquality(compiled.homes[round][team], host);
      }
    }
  }

  /** Swapping two suffixes preserves the number of hosts in every round. */
  static List<Candidate> nearMinimum(
      RoundOnlyProblem problem, int ceiling, Runnable checkDeadline) {
    return nearMinimum(problem, ceiling, null, checkDeadline);
  }

  static List<Candidate> nearMinimum(
      RoundOnlyProblem problem, int ceiling, Integer diversitySeed, Runnable checkDeadline) {
    int rounds = problem.roundsPerLeg();
    Profile profile = new Profile(problem);
    Set<String> seen = new HashSet<>();
    List<Candidate> candidates = new ArrayList<>();
    for (int parity = 0; parity < 2; parity++) {
      int[] source = template(rounds, parity);
      if (diversitySeed != null) {
        consider(source.clone(), problem, ceiling, profile, seen, candidates);
      }
      for (int first = 0; first < source.length; first++) {
        checkDeadline.run();
        for (int second = first + 1; second < source.length; second++) {
          for (int split = 1; split < rounds; split++) {
            int exchange = (source[first] ^ source[second]) & ~((1 << split) - 1);
            if (exchange == 0) {
              continue;
            }
            int[] changed = source.clone();
            changed[first] ^= exchange;
            changed[second] ^= exchange;
            consider(changed, problem, ceiling, profile, seen, candidates);
          }
        }
      }
      if (diversitySeed != null && rounds > 1) {
        var random = new SplittableRandom(diversitySeed + parity);
        for (int attempt = 0; attempt < 160; attempt++) {
          checkDeadline.run();
          int[] changed = source.clone();
          for (int swap = 0; swap < 2; swap++) {
            int first = random.nextInt(changed.length);
            int second = (first + 1 + random.nextInt(changed.length - 1)) % changed.length;
            int split = random.nextInt(1, rounds);
            int exchange = (changed[first] ^ changed[second]) & ~((1 << split) - 1);
            changed[first] ^= exchange;
            changed[second] ^= exchange;
          }
          consider(changed, problem, ceiling, profile, seen, candidates);
        }
      }
    }
    return candidates.stream()
        .sorted(
            Comparator.comparingInt(Candidate::breaks)
                .thenComparingInt(Candidate::choices)
                .thenComparing(Candidate::signature))
        .toList();
  }

  private static void consider(
      int[] changed,
      RoundOnlyProblem problem,
      int ceiling,
      Profile profile,
      Set<String> seen,
      List<Candidate> candidates) {
    Arrays.sort(changed);
    if (!distinct(changed)) {
      return;
    }
    String signature = Arrays.toString(changed);
    if (!seen.add(signature)) {
      return;
    }
    int rounds = problem.roundsPerLeg();
    int breaks = totalBreaks(changed, rounds, problem.mirrored());
    if (breaks <= ceiling) {
      int[] domains = profile.domains(changed, rounds, problem.maximumHomeAwayStreak());
      if (domains != null && hasDistinctAssignment(domains)) {
        candidates.add(new Candidate(changed, domains, breaks, signature));
      }
    }
  }

  private static int[] template(int rounds, int anchorParity) {
    int[] hosts = new int[rounds + 1];
    for (int r = 0; r < rounds; r++) {
      hosts[r % 2 == anchorParity ? r : rounds] |= 1 << r;
      for (int offset = 1; offset <= rounds / 2; offset++) {
        int signedOffset = offset % 2 == 1 ? offset : -offset;
        hosts[Math.floorMod(r + signedOffset, rounds)] |= 1 << r;
      }
    }
    return hosts;
  }

  private static boolean distinct(int[] sorted) {
    for (int slot = 1; slot < sorted.length; slot++) {
      if (sorted[slot] == sorted[slot - 1]) {
        return false;
      }
    }
    return true;
  }

  private static int totalBreaks(int[] masks, int rounds, boolean mirrored) {
    int transitions = (1 << (rounds - 1)) - 1;
    return Arrays.stream(masks)
        .map(
            mask -> {
              int firstLeg = rounds - 1 - Integer.bitCount((mask ^ (mask >>> 1)) & transitions);
              int boundary = (mask ^ (mask >>> (rounds - 1))) & 1;
              return mirrored ? 2 * firstLeg + boundary : firstLeg;
            })
        .sum();
  }

  private static boolean hasDistinctAssignment(int[] domains) {
    int[] assigned = new int[domains.length];
    Arrays.fill(assigned, -1);
    for (int team = 0; team < domains.length; team++) {
      if (!augment(team, domains, assigned, new boolean[domains.length])) {
        return false;
      }
    }
    return true;
  }

  private static boolean augment(int team, int[] domains, int[] assigned, boolean[] visited) {
    for (int mask = domains[team]; mask != 0; mask &= mask - 1) {
      int slot = Integer.numberOfTrailingZeros(mask);
      if (visited[slot]) {
        continue;
      }
      visited[slot] = true;
      if (assigned[slot] < 0 || augment(assigned[slot], domains, assigned, visited)) {
        assigned[slot] = team;
        return true;
      }
    }
    return false;
  }

  private record PairRule(int first, int second, int matchBit) {
    boolean accepts(int a, int b) {
      return matchBit == 0 ? (a & b) == 0 : ((a ^ b) & matchBit) == matchBit;
    }
  }

  private static final class Profile {
    private final Map<TeamId, Integer> index = new HashMap<>();
    private final int[] mustHost;
    private final int[] cannotHost;
    private final List<PairRule> pairs = new ArrayList<>();
    private final int leg;
    private final boolean mirrored;

    Profile(RoundOnlyProblem problem) {
      leg = problem.roundsPerLeg();
      mirrored = problem.mirrored();
      List<TeamId> teams =
          problem.teamIds().stream().sorted(Comparator.comparing(TeamId::value)).toList();
      mustHost = new int[teams.size()];
      cannotHost = new int[teams.size()];
      for (int i = 0; i < teams.size(); i++) {
        index.put(teams.get(i), i);
      }
      problem.televisionPicks().forEach(this::addTv);
      problem.sameRoundHomeConflicts().forEach(this::addPair);
      for (RoundRestriction restriction : problem.restrictions()) {
        switch (restriction) {
          case RoundRestriction.Tv tv -> addTv(tv.pick());
          case RoundRestriction.SecurityPair pair -> addPair(pair.pair());
          case RoundRestriction.HomeWindow window -> {
            for (int r : window.rounds()) {
              requireVenue(index.get(window.team()), r, window.required());
            }
          }
          default -> {
            // The complete fixture model also checks rules that require fixture placement.
          }
        }
      }
    }

    private void addTv(TelevisionPick pick) {
      int i = index.get(pick.firstTeamId());
      int j = index.get(pick.secondTeamId());
      int bit = 1 << ((pick.roundNumber() - 1) % leg);
      if (pick.homeTeamId().isPresent()) {
        int home = index.get(pick.homeTeamId().get());
        requireVenue(home, pick.roundNumber(), true);
        requireVenue(home == i ? j : i, pick.roundNumber(), false);
      } else {
        pairs.add(new PairRule(i, j, bit));
      }
    }

    private void addPair(SameRoundHomeConflict pair) {
      // In a mirrored season the pair can be neither two hosts nor two visitors.
      int oppositeVenues = mirrored ? (1 << leg) - 1 : 0;
      pairs.add(
          new PairRule(
              index.get(pair.firstTeamId()), index.get(pair.secondTeamId()), oppositeVenues));
    }

    private void requireVenue(int team, int round, boolean home) {
      boolean firstLegHome = mirrored && round > leg ? !home : home;
      int[] required = firstLegHome ? mustHost : cannotHost;
      required[team] |= 1 << ((round - 1) % leg);
    }

    int[] domains(int[] patterns, int rounds, int maximumStreak) {
      int n = patterns.length;
      int[] domains = new int[n];
      for (int slot = 0; slot < n; slot++) {
        int pattern = patterns[slot];
        if (!streakAllowed(pattern, rounds, maximumStreak, mirrored)) {
          return null;
        }
        for (int team = 0; team < n; team++) {
          if (allows(team, pattern)) {
            domains[team] |= 1 << slot;
          }
        }
      }
      boolean changed;
      do {
        changed = false;
        for (PairRule pair : pairs) {
          int first = compatible(domains[pair.first], domains[pair.second], patterns, pair);
          int second = compatible(domains[pair.second], first, patterns, pair);
          changed |= first != domains[pair.first] || second != domains[pair.second];
          domains[pair.first] = first;
          domains[pair.second] = second;
        }
        for (int mask : domains) {
          if (mask == 0) {
            return null;
          }
        }
      } while (changed);
      return domains;
    }

    boolean allows(int team, int pattern) {
      return (pattern & mustHost[team]) == mustHost[team] && (pattern & cannotHost[team]) == 0;
    }

    private static int compatible(int from, int to, int[] patterns, PairRule pair) {
      int supported = 0;
      for (int candidates = from; candidates != 0; candidates &= candidates - 1) {
        int slot = Integer.numberOfTrailingZeros(candidates);
        for (int options = to & ~(1 << slot); options != 0; options &= options - 1) {
          int other = Integer.numberOfTrailingZeros(options);
          if (pair.accepts(patterns[slot], patterns[other])) {
            supported |= 1 << slot;
            break;
          }
        }
      }
      return supported;
    }

    private static boolean streakAllowed(int pattern, int rounds, int maximum, boolean mirrored) {
      int streak = 1;
      for (int r = 1; r < rounds; r++) {
        streak = (((pattern >>> r) ^ (pattern >>> (r - 1))) & 1) == 0 ? streak + 1 : 1;
        if (streak > maximum) {
          return false;
        }
      }
      if (mirrored && ((pattern ^ (pattern >>> (rounds - 1))) & 1) != 0) {
        int firstRun = 1;
        while (firstRun < rounds && ((pattern ^ (pattern >>> firstRun)) & 1) == 0) {
          firstRun++;
        }
        return streak + firstRun <= maximum;
      }
      return true;
    }
  }

  record Candidate(int[] patterns, int[] domains, int breaks, String signature) {
    int choices() {
      return Arrays.stream(domains).map(Integer::bitCount).sum();
    }
  }
}
