package com.framesync.scheduling;

import com.framesync.domain.Ids.TeamId;
import com.framesync.domain.RoundMatchAssignment;
import com.framesync.domain.RoundOnlyProblem;
import com.framesync.domain.RoundRestriction;
import com.framesync.domain.RoundRobinFormat;
import com.framesync.domain.SameRoundHomeConflict;
import com.framesync.domain.TelevisionPick;
import com.google.ortools.sat.BoolVar;
import com.google.ortools.sat.CpModel;
import com.google.ortools.sat.LinearExpr;
import com.google.ortools.sat.Literal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Predicate;

/**
 * Reorients complete even-league fixtures. A proof is restricted to their pair/round placements.
 */
final class FixedFixtureOrientationOptimizer {
  final CpModel model = new CpModel();
  private final List<OrientedFixture> fixtures = new ArrayList<>();
  private final Map<TeamId, Integer> teams;
  private final Literal[][] home;
  private final int[][] pairRound;
  private final int leg;
  private final int rounds;

  private FixedFixtureOrientationOptimizer(
      Map<TeamId, Integer> teams, int[][] pairRound, int leg, int rounds) {
    this.teams = teams;
    this.pairRound = pairRound;
    this.leg = leg;
    this.rounds = rounds;
    home = new Literal[rounds][teams.size()];
  }

  static Optional<FixedFixtureOrientationOptimizer> build(
      RoundOnlyProblem problem,
      List<RoundMatchAssignment> schedule,
      boolean hint,
      Integer breakCeiling,
      Runnable checkDeadline) {
    int n = problem.teamIds().size();
    int leg = problem.roundsPerLeg();
    int rounds = problem.roundNumbers().size();
    if (n % 2 != 0
        || (problem.format() != RoundRobinFormat.SINGLE && !problem.mirrored())
        || problem.repairContext().isPresent()
        || (problem.firstHalfRoundCount().isPresent()
            && problem.firstHalfRoundCount().getAsInt() != leg)
        || schedule.size() != rounds * n / 2) {
      return Optional.empty();
    }

    Map<TeamId, Integer> teams = new HashMap<>();
    for (int i = 0; i < n; i++) {
      teams.put(problem.teamIds().get(i), i);
    }
    int[][] pairRound = new int[n][n];
    boolean[][] plays = new boolean[leg][n];
    List<RoundMatchAssignment> firstLeg = new ArrayList<>(leg * n / 2);
    var unique = new HashSet<>(schedule);
    if (unique.size() != schedule.size()) {
      return Optional.empty();
    }
    for (var game : schedule) {
      checkDeadline.run();
      if (game == null) {
        return Optional.empty();
      }
      Integer a = teams.get(game.homeTeamId());
      Integer b = teams.get(game.awayTeamId());
      int round = game.roundNumber();
      if (a == null || b == null || a.equals(b) || round < 1 || round > rounds) {
        return Optional.empty();
      }
      if (round > leg) {
        continue;
      }
      if (pairRound[a][b] != 0 || plays[round - 1][a] || plays[round - 1][b]) {
        return Optional.empty();
      }
      if (problem.mirrored()
          && !unique.contains(
              new RoundMatchAssignment(game.awayTeamId(), game.homeTeamId(), round + leg))) {
        return Optional.empty();
      }
      pairRound[a][b] = pairRound[b][a] = round;
      plays[round - 1][a] = plays[round - 1][b] = true;
      firstLeg.add(game);
    }
    if (firstLeg.size() != leg * n / 2) {
      return Optional.empty();
    }

    var compiled = new FixedFixtureOrientationOptimizer(teams, pairRound, leg, rounds);
    if (!compiled.placementsValid(problem, checkDeadline)) {
      return Optional.empty();
    }
    for (var game : firstLeg) {
      checkDeadline.run();
      compiled.addFixture(game, hint);
    }
    compiled.addHardOrientationRules(problem, checkDeadline);
    compiled.addBreakObjective(problem, breakCeiling, checkDeadline);
    return Optional.of(compiled);
  }

  List<RoundMatchAssignment> assignments(Predicate<Literal> value) {
    var assignments = new ArrayList<RoundMatchAssignment>(fixtures.size() * (rounds / leg));
    for (var fixture : fixtures) {
      var game = fixture.game();
      boolean unchanged = value.test(fixture.orientation());
      TeamId host = unchanged ? game.homeTeamId() : game.awayTeamId();
      TeamId guest = unchanged ? game.awayTeamId() : game.homeTeamId();
      assignments.add(new RoundMatchAssignment(host, guest, game.roundNumber()));
      if (rounds > leg) {
        assignments.add(new RoundMatchAssignment(guest, host, game.roundNumber() + leg));
      }
    }
    return assignments;
  }

  private boolean placementsValid(RoundOnlyProblem problem, Runnable checkDeadline) {
    for (var pick : problem.televisionPicks()) {
      if (!hasPlacement(pick)) {
        return false;
      }
    }
    for (var rule : problem.restrictions()) {
      checkDeadline.run();
      boolean valid =
          switch (rule) {
            case RoundRestriction.Tv tv -> hasPlacement(tv.pick());
            case RoundRestriction.ForbiddenMatch forbidden ->
                forbidden.rounds().stream()
                    .noneMatch(r -> firstLegRound(r) == position(forbidden.pair()));
            case RoundRestriction.Separation separation -> {
              int gap = Math.abs(position(separation.first()) - position(separation.second()));
              if (rounds > leg) {
                gap = Math.min(gap, leg - gap);
              }
              yield gap >= separation.minimumGap();
            }
            case RoundRestriction.SecurityPair ignored -> true;
            case RoundRestriction.SecurityGroup ignored -> true;
            case RoundRestriction.HomeWindow ignored -> true;
          };
      if (!valid) {
        return false;
      }
    }
    return true;
  }

  private boolean hasPlacement(TelevisionPick pick) {
    return pairRound[teams.get(pick.firstTeamId())][teams.get(pick.secondTeamId())]
        == firstLegRound(pick.roundNumber());
  }

  private int position(RoundRestriction.Pair pair) {
    return pairRound[teams.get(pair.first())][teams.get(pair.second())];
  }

  private int firstLegRound(int round) {
    return (round - 1) % leg + 1;
  }

  private void addFixture(RoundMatchAssignment game, boolean hint) {
    var variable = model.newBoolVar("");
    int r = game.roundNumber() - 1;
    int a = teams.get(game.homeTeamId());
    int b = teams.get(game.awayTeamId());
    home[r][a] = variable;
    home[r][b] = variable.not();
    if (rounds > leg) {
      home[r + leg][a] = variable.not();
      home[r + leg][b] = variable;
    }
    if (hint) {
      model.addHint(variable, true);
    }
    fixtures.add(new OrientedFixture(game, variable));
  }

  private void addHardOrientationRules(RoundOnlyProblem problem, Runnable checkDeadline) {
    int maxStreak = problem.maximumHomeAwayStreak();
    if (maxStreak < rounds) {
      for (int team = 0; team < teams.size(); team++) {
        checkDeadline.run();
        for (int start = 0; start + maxStreak < rounds; start++) {
          var window = LinearExpr.newBuilder();
          for (int r = start; r <= start + maxStreak; r++) {
            window.add(home[r][team]);
          }
          model.addLinearConstraint(window, 1, maxStreak);
        }
      }
    }
    problem.televisionPicks().forEach(this::addTv);
    problem.sameRoundHomeConflicts().forEach(this::addSecurityPair);
    for (var rule : problem.restrictions()) {
      checkDeadline.run();
      switch (rule) {
        case RoundRestriction.Tv tv -> addTv(tv.pick());
        case RoundRestriction.SecurityPair pair -> addSecurityPair(pair.pair());
        case RoundRestriction.HomeWindow window -> {
          int team = teams.get(window.team());
          for (int r : window.rounds()) {
            model.addEquality(home[r - 1][team], window.required() ? 1 : 0);
          }
        }
        case RoundRestriction.SecurityGroup group -> {
          for (int r = 0; r < rounds; r++) {
            var hosts = LinearExpr.newBuilder();
            for (TeamId team : group.teams()) {
              hosts.add(home[r][teams.get(team)]);
            }
            model.addLessOrEqual(hosts, group.maximumHome());
          }
        }
        case RoundRestriction.ForbiddenMatch ignored -> {
          /* Checked against fixture placements. */
        }
        case RoundRestriction.Separation ignored -> {
          /* Checked against fixture placements. */
        }
      }
    }
  }

  private void addTv(TelevisionPick pick) {
    pick.homeTeamId()
        .ifPresent(team -> model.addEquality(home[pick.roundNumber() - 1][teams.get(team)], 1));
  }

  private void addSecurityPair(SameRoundHomeConflict pair) {
    int a = teams.get(pair.firstTeamId());
    int b = teams.get(pair.secondTeamId());
    for (int r = 0; r < leg; r++) {
      if (rounds > leg) {
        model.addBoolXor(new Literal[] {home[r][a], home[r][b]});
      } else {
        model.addAtMostOne(new Literal[] {home[r][a], home[r][b]});
      }
    }
  }

  private void addBreakObjective(
      RoundOnlyProblem problem, Integer ceiling, Runnable checkDeadline) {
    var total = LinearExpr.newBuilder();
    for (int team = 0; team < teams.size(); team++) {
      checkDeadline.run();
      for (int r = 1; r < leg; r++) {
        BoolVar breaks = model.newBoolVar("");
        model.addBoolXor(new Literal[] {home[r - 1][team], home[r][team], breaks});
        total.addTerm(breaks, rounds > leg ? 2 : 1);
      }
      if (rounds > leg) {
        BoolVar boundary = model.newBoolVar("");
        model.addBoolXor(new Literal[] {home[leg - 1][team], home[leg][team], boundary});
        total.add(boundary);
      }
    }
    model.addGreaterOrEqual(total, RoundObjective.minimumBreakLowerBound(problem));
    if (ceiling == null) {
      model.minimize(total);
    } else {
      model.addLessOrEqual(total, ceiling);
    }
  }

  private record OrientedFixture(RoundMatchAssignment game, BoolVar orientation) {}
}
