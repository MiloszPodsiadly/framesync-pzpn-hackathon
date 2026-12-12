package com.framesync.scheduling;

import com.framesync.domain.Ids.TeamId;
import com.framesync.domain.RoundMatchAssignment;
import com.framesync.domain.RoundOnlyProblem;
import com.framesync.domain.RoundRestriction;
import com.framesync.domain.RoundRobinFormat;
import com.framesync.domain.SameRoundHomeConflict;
import com.framesync.domain.TelevisionPick;
import com.google.ortools.sat.BoolVar;
import com.google.ortools.sat.Constraint;
import com.google.ortools.sat.CpModel;
import com.google.ortools.sat.LinearExpr;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;

/** Builds the round model with one set of directed match variables for a mirrored season. */
final class RoundModel {
  @FunctionalInterface
  interface MatchSlots {
    boolean allows(int round, TeamId first, TeamId second);
  }

  final CpModel model = new CpModel();
  private final List<TeamId> teams;
  private final Map<TeamId, Integer> index = new HashMap<>();
  private final int rounds;
  private final int leg;
  private final BoolVar[][][] matches;
  private final int omittedMatchIndex;
  private final BitSet fixedMatchIndices = new BitSet();
  final BoolVar[][] homes;
  final BoolVar[][] aways;
  final Map<String, BoolVar> ruleLiterals = new LinkedHashMap<>();
  private final boolean mirrored;
  private final Runnable checkDeadline;
  private BoolVar currentRule;

  RoundModel(
      RoundOnlyProblem problem, Runnable checkDeadline, MatchSlots allowedSlots, boolean explain) {
    this.checkDeadline = checkDeadline;
    teams = problem.teamIds().stream().sorted(Comparator.comparing(TeamId::value)).toList();
    int n = teams.size();
    for (int i = 0; i < n; i++) {
      index.put(teams.get(i), i);
    }
    rounds = problem.roundNumbers().size();
    leg = problem.roundsPerLeg();
    mirrored = problem.mirrored();
    int variableRounds = mirrored ? leg : rounds;
    matches = new BoolVar[variableRounds][n][n];
    homes = new BoolVar[rounds][n];
    aways = new BoolVar[rounds][n];
    BoolVar omitted = allowedSlots == null ? null : model.newBoolVar("");
    omittedMatchIndex = omitted == null ? -1 : omitted.getIndex();
    if (omitted != null) {
      fixMatch(omitted, false);
    }
    for (int r = 0; r < variableRounds; r++) {
      checkDeadline.run();
      for (int i = 0; i < n; i++) {
        for (int j = 0; j < n; j++) {
          if (i != j) {
            matches[r][i][j] =
                allowedSlots == null || allowedSlots.allows(r, teams.get(i), teams.get(j))
                    ? model.newBoolVar("")
                    : omitted;
          }
        }
      }
    }
    addCoverage(problem);
    addPlayedPrefix(problem);
    addTeamRounds();
    addStreaks(problem.maximumHomeAwayStreak());
    problem.televisionPicks().forEach(this::addTv);
    problem.sameRoundHomeConflicts().forEach(this::addSecurityPair);
    for (RoundRestriction rule : problem.restrictions()) {
      if (explain) {
        currentRule = model.newBoolVar("");
        ruleLiterals.put(rule.id(), currentRule);
        model.addAssumption(currentRule);
      }
      addRestriction(rule);
      currentRule = null;
    }
  }

  private void addPlayedPrefix(RoundOnlyProblem problem) {
    if (problem.repairContext().isEmpty()) {
      return;
    }
    var context = problem.repairContext().orElseThrow();
    Set<RoundMatchAssignment> previous = Set.copyOf(context.previousAssignments());
    for (int round = 1; round <= context.playedRounds(); round++) {
      checkDeadline.run();
      for (int home = 0; home < teams.size(); home++) {
        for (int away = 0; away < teams.size(); away++) {
          if (home != away) {
            var assignment = new RoundMatchAssignment(teams.get(home), teams.get(away), round);
            fixMatch(match(round - 1, home, away), previous.contains(assignment));
          }
        }
      }
    }
  }

  private void addCoverage(RoundOnlyProblem problem) {
    boolean reverseGames = problem.format() == RoundRobinFormat.DOUBLE && !mirrored;
    for (int i = 0; i < teams.size(); i++) {
      checkDeadline.run();
      for (int j = i + 1; j < teams.size(); j++) {
        if (reverseGames) {
          var first = LinearExpr.newBuilder();
          var second = LinearExpr.newBuilder();
          for (int r = 0; r < rounds; r++) {
            first.add(match(r, i, j));
            second.add(match(r, j, i));
          }
          model.addEquality(first, 1);
          model.addEquality(second, 1);
          if (problem.firstHalfRoundCount().isPresent()) {
            model.addEquality(occurrences(i, j, 0, problem.firstHalfRoundCount().getAsInt()), 1);
          }
        } else {
          model.addEquality(occurrences(i, j, 0, matches.length), 1);
        }
      }
    }
  }

  private LinearExpr occurrences(int i, int j, int start, int end) {
    var expression = LinearExpr.newBuilder();
    for (int r = start; r < end; r++) {
      expression.add(match(r, i, j)).add(match(r, j, i));
    }
    return expression.build();
  }

  private void addTeamRounds() {
    int n = teams.size();
    int byesPerRound = n % 2;
    BoolVar[][] byes = new BoolVar[matches.length][n];
    for (int r = 0; r < rounds; r++) {
      checkDeadline.run();
      if (mirrored && r >= leg) {
        homes[r] = aways[r - leg];
        aways[r] = homes[r - leg];
        continue;
      }
      for (int i = 0; i < n; i++) {
        homes[r][i] = model.newBoolVar("");
        aways[r][i] = model.newBoolVar("");
        var homeGames = LinearExpr.newBuilder();
        var awayGames = LinearExpr.newBuilder();
        for (int j = 0; j < n; j++) {
          if (i != j) {
            homeGames.add(match(r, i, j));
            awayGames.add(match(r, j, i));
          }
        }
        model.addEquality(homeGames, homes[r][i]);
        model.addEquality(awayGames, aways[r][i]);
        var participation = LinearExpr.newBuilder().add(homes[r][i]).add(aways[r][i]);
        if (byesPerRound == 1) {
          byes[r][i] = model.newBoolVar("");
          participation.add(byes[r][i]);
        }
        model.addEquality(participation, 1);
      }
      if (byesPerRound == 1) {
        model.addEquality(LinearExpr.sum(byes[r]), 1);
      }
    }
    if (byesPerRound == 1) {
      for (int start = 0; start < matches.length; start += leg) {
        for (int team = 0; team < n; team++) {
          var byeCount = LinearExpr.newBuilder();
          for (int r = start; r < start + leg; r++) {
            byeCount.add(byes[r][team]);
          }
          model.addEquality(byeCount, 1);
        }
      }
    }
  }

  private void addStreaks(int maximum) {
    if (maximum >= rounds) {
      return;
    }
    for (int team = 0; team < teams.size(); team++) {
      checkDeadline.run();
      for (int start = 0; start < rounds - maximum; start++) {
        var home = LinearExpr.newBuilder();
        var away = LinearExpr.newBuilder();
        for (int offset = 0; offset <= maximum; offset++) {
          home.add(homes[start + offset][team]);
          away.add(aways[start + offset][team]);
        }
        model.addLessOrEqual(home, maximum);
        model.addLessOrEqual(away, maximum);
      }
    }
  }

  private void addTv(TelevisionPick pick) {
    int r = pick.roundNumber() - 1;
    TeamId first = pick.firstTeamId();
    TeamId second = pick.secondTeamId();
    if (pick.homeTeamId().isPresent()) {
      TeamId host = pick.homeTeamId().get();
      fixMatch(match(r, index.get(host), index.get(host.equals(first) ? second : first)), true);
    } else {
      guard(model.addEquality(occurrences(index.get(first), index.get(second), r, r + 1), 1));
    }
  }

  private void addSecurityPair(SameRoundHomeConflict pair) {
    int i = index.get(pair.firstTeamId());
    int j = index.get(pair.secondTeamId());
    for (int r = 0; r < rounds; r++) {
      guard(model.addLessOrEqual(LinearExpr.sum(new BoolVar[] {homes[r][i], homes[r][j]}), 1));
    }
  }

  private void addRestriction(RoundRestriction restriction) {
    checkDeadline.run();
    switch (restriction) {
      case RoundRestriction.Tv tv -> addTv(tv.pick());
      case RoundRestriction.SecurityPair pair -> addSecurityPair(pair.pair());
      case RoundRestriction.HomeWindow window -> {
        int i = index.get(window.team());
        for (int r : window.rounds()) {
          guard(model.addEquality(homes[r - 1][i], window.required() ? 1 : 0));
        }
      }
      case RoundRestriction.ForbiddenMatch forbidden -> {
        int i = index.get(forbidden.pair().first());
        int j = index.get(forbidden.pair().second());
        for (int r : forbidden.rounds()) {
          guard(model.addEquality(occurrences(i, j, r - 1, r), 0));
        }
      }
      case RoundRestriction.Separation separation -> {
        int i = index.get(separation.first().first());
        int j = index.get(separation.first().second());
        int k = index.get(separation.second().first());
        int l = index.get(separation.second().second());
        for (int r = 0; r < rounds; r++) {
          checkDeadline.run();
          for (int u = 0; u < rounds; u++) {
            if (Math.abs(r - u) < separation.minimumGap()) {
              guard(
                  model.addLessOrEqual(
                      LinearExpr.sum(
                          new BoolVar[] {
                            match(r, i, j), match(r, j, i), match(u, k, l), match(u, l, k)
                          }),
                      1));
            }
          }
        }
      }
      case RoundRestriction.SecurityGroup group -> {
        for (int r = 0; r < rounds; r++) {
          var home = LinearExpr.newBuilder();
          for (TeamId team : group.teams()) {
            home.add(homes[r][index.get(team)]);
          }
          guard(model.addLessOrEqual(home, group.maximumHome()));
        }
      }
    }
  }

  private void guard(Constraint constraint) {
    if (currentRule != null) {
      constraint.onlyEnforceIf(currentRule);
    }
  }

  private void fixMatch(BoolVar variable, boolean value) {
    guard(model.addEquality(variable, value ? 1 : 0));
    if (currentRule == null) {
      fixedMatchIndices.set(variable.getIndex());
    }
  }

  private BoolVar match(int round, int home, int away) {
    return mirrored && round >= leg ? matches[round - leg][away][home] : matches[round][home][away];
  }

  BoolVar match(RoundMatchAssignment assignment) {
    return match(
        assignment.roundNumber() - 1,
        index.get(assignment.homeTeamId()),
        index.get(assignment.awayTeamId()));
  }

  List<RoundMatchAssignment> assignments(Predicate<BoolVar> selected) {
    List<RoundMatchAssignment> result = new ArrayList<>();
    for (int r = 0; r < rounds; r++) {
      for (int i = 0; i < teams.size(); i++) {
        for (int j = 0; j < teams.size(); j++) {
          if (i != j && selected.test(match(r, i, j))) {
            result.add(new RoundMatchAssignment(teams.get(i), teams.get(j), r + 1));
          }
        }
      }
    }
    return result;
  }

  void hint(List<RoundMatchAssignment> schedule) {
    if (schedule.isEmpty()) {
      return;
    }
    BitSet selected = new BitSet();
    boolean partial = false;
    for (RoundMatchAssignment game : schedule) {
      int variableIndex = match(game).getIndex();
      if (variableIndex == omittedMatchIndex) {
        partial = true;
      } else {
        selected.set(variableIndex);
      }
    }
    // When the incumbent uses other rounds, only its compatible games are informative.
    BitSet visited = (BitSet) fixedMatchIndices.clone();
    for (BoolVar[][] round : matches) {
      checkDeadline.run();
      for (BoolVar[] opponents : round) {
        for (BoolVar variable : opponents) {
          if (variable == null) {
            continue;
          }
          int variableIndex = variable.getIndex();
          boolean played = selected.get(variableIndex);
          if (!visited.get(variableIndex) && (played || !partial)) {
            model.addHint(variable, played);
            visited.set(variableIndex);
          }
        }
      }
    }
  }

  void constrainRepairNeighborhood(
      RoundOnlyProblem problem, Set<RoundMatchAssignment> movableAssignments) {
    var context =
        problem
            .repairContext()
            .orElseThrow(() -> new IllegalArgumentException("Repair neighborhood needs a context"));
    for (RoundMatchAssignment previous : context.previousAssignments()) {
      checkDeadline.run();
      if (previous.roundNumber() > context.playedRounds()
          && !movableAssignments.contains(previous)) {
        fixMatch(match(previous), true);
      }
    }
  }

  void retainOrientationsOutside(BreakNeighborhood neighborhood, List<RoundMatchAssignment> games) {
    for (var game : games) {
      if (game.roundNumber() <= leg && !neighborhood.movesRound(game.roundNumber() - 1)) {
        fixMatch(match(game), true);
      }
    }
  }

  void checkDeadline() {
    checkDeadline.run();
  }
}
