package com.framesync.scheduling;

import com.framesync.domain.RoundOnlyProblem;
import com.framesync.domain.RoundQuality;
import com.framesync.domain.RoundRobinFormat;
import com.google.ortools.sat.BoolVar;
import com.google.ortools.sat.CpModel;
import com.google.ortools.sat.LinearExpr;
import com.google.ortools.sat.Literal;

/** Reifies the requested soft rules without restricting hard feasibility. */
final class RoundObjective {
  private RoundObjective() {}

  static void add(RoundModel roundModel, RoundOnlyProblem problem, RoundQuality quality) {
    add(roundModel, problem, quality, null);
  }

  static void add(
      RoundModel roundModel, RoundOnlyProblem problem, RoundQuality quality, Integer breakCeiling) {
    CpModel model = roundModel.model;
    BoolVar[][] homes = roundModel.homes;
    BoolVar[][] aways = roundModel.aways;
    if (quality.minimizeChanges()) {
      var repair =
          problem
              .repairContext()
              .orElseThrow(() -> new IllegalArgumentException("Repair objective needs a context"));
      var retainedAssignments = LinearExpr.newBuilder();
      repair
          .previousAssignments()
          .forEach(match -> retainedAssignments.add(roundModel.match(match)));
      // Maximizing retained tuples equals minimizing previous assignments absent from the result.
      model.maximize(retainedAssignments);
      return;
    }
    if (problem.mirrored() && problem.teamIds().size() % 2 == 0 && breaksOnly(quality)) {
      addEvenBreaks(roundModel, problem, breakCeiling);
      return;
    }
    int rounds = homes.length;
    int teams = homes[0].length;
    int leg = problem.roundsPerLeg();
    int ruleWeight = teams * (rounds - 1) + 1;
    var objective = LinearExpr.newBuilder();
    var totalBreaks = LinearExpr.newBuilder();
    BoolVar boundaryFailed = failureFlag(model, quality.avoidBoundaryBreaks());
    BoolVar limitFailed = failureFlag(model, quality.teamBreakLimit().isPresent());
    BoolVar balanceFailed = failureFlag(model, quality.balanceLegHalves());
    for (BoolVar failed : new BoolVar[] {boundaryFailed, limitFailed, balanceFailed}) {
      if (failed != null) {
        objective.addTerm(failed, ruleWeight);
      }
    }

    for (int team = 0; team < teams; team++) {
      roundModel.checkDeadline();
      var teamBreaks = LinearExpr.newBuilder();
      for (int r = 1; r < rounds; r++) {
        BoolVar h0 = homes[r - 1][team];
        BoolVar h1 = homes[r][team];
        BoolVar a0 = aways[r - 1][team];
        BoolVar a1 = aways[r][team];
        BoolVar sameVenue = model.newBoolVar("");
        if (breakCeiling != null && problem.format() == RoundRobinFormat.SINGLE && teams % 2 == 0) {
          model.addBoolXor(new Literal[] {h0, h1, sameVenue});
        } else {
          model.addBoolOr(new Literal[] {h0.not(), h1.not(), sameVenue});
          model.addBoolOr(new Literal[] {a0.not(), a1.not(), sameVenue});
          model.addBoolOr(new Literal[] {h0, a0, sameVenue.not()});
          model.addBoolOr(new Literal[] {h1, a1, sameVenue.not()});
          model.addEquality(h0, h1).onlyEnforceIf(sameVenue);
        }
        teamBreaks.add(sameVenue);
        totalBreaks.add(sameVenue);
        if (boundaryFailed != null && (r == 1 || r == rounds - 1)) {
          model.addImplication(sameVenue, boundaryFailed);
        }
      }
      if (limitFailed != null) {
        model
            .addLessOrEqual(teamBreaks, quality.teamBreakLimit().getAsInt())
            .onlyEnforceIf(limitFailed.not());
      }
      if (breakCeiling != null && problem.format() == RoundRobinFormat.SINGLE && teams % 2 == 0) {
        // Even in the case where two other teams never break, all remaining teams break at least
        // once.
        model.addLessOrEqual(teamBreaks, breakCeiling - teams + 3);
      }
      if (balanceFailed != null) {
        for (int start = 0; start < rounds; start += leg) {
          enforceBalance(model, homes, aways, team, start, start + leg / 2, balanceFailed.not());
          enforceBalance(
              model, homes, aways, team, start + leg / 2, start + leg, balanceFailed.not());
        }
      }
    }

    if (quality.minimizeBreaks()) {
      int minimumBreaks = minimumBreakLowerBound(problem);
      if (minimumBreaks > 0) {
        model.addGreaterOrEqual(totalBreaks, minimumBreaks);
      }
      objective.add(totalBreaks);
    }
    if (breakCeiling == null) {
      model.minimize(objective);
    } else {
      model.addLessOrEqual(totalBreaks, breakCeiling);
    }
  }

  static boolean breaksOnly(RoundQuality quality) {
    return quality.minimizeBreaks()
        && !quality.minimizeChanges()
        && !quality.avoidBoundaryBreaks()
        && quality.teamBreakLimit().isEmpty()
        && !quality.balanceLegHalves();
  }

  static LinearExpr addEvenBreaks(
      RoundModel roundModel, RoundOnlyProblem problem, Integer ceiling) {
    CpModel model = roundModel.model;
    var homes = roundModel.homes;
    int last = problem.roundsPerLeg() - 1;
    var totalBreaks = LinearExpr.newBuilder();
    for (int team = 0; team < problem.teamIds().size(); team++) {
      roundModel.checkDeadline();
      for (int round = 0; round < last; round++) {
        BoolVar breaks = model.newBoolVar("");
        model.addBoolXor(new Literal[] {homes[round][team], homes[round + 1][team], breaks});
        totalBreaks.addTerm(breaks, problem.mirrored() ? 2 : 1);
      }
      if (problem.mirrored()) {
        // The first home/away value is reversed in the second leg.
        BoolVar boundary = model.newBoolVar("");
        model.addBoolXor(new Literal[] {homes[last][team], homes[0][team].not(), boundary});
        totalBreaks.add(boundary);
      }
    }
    LinearExpr breaks = totalBreaks.build();
    model.addGreaterOrEqual(breaks, minimumBreakLowerBound(problem));
    if (ceiling == null) {
      model.minimize(breaks);
    } else {
      model.addLessOrEqual(breaks, ceiling);
    }
    return breaks;
  }

  /** At most two teams can alternate venues throughout a leg because every pair must meet. */
  static int minimumBreakLowerBound(RoundOnlyProblem problem) {
    int teams = problem.teamIds().size();
    if (teams % 2 != 0) {
      return 0;
    }
    int perLeg = teams - 2;
    if (problem.format() == RoundRobinFormat.SINGLE) {
      return perLeg;
    }
    // The leg has an odd number of rounds. A single break makes the first and last venues
    // different, contributing a third break at the mirror boundary. Two or more first-leg
    // breaks already contribute at least four across both legs.
    return problem.mirrored() ? 3 * perLeg : 0;
  }

  private static BoolVar failureFlag(CpModel model, boolean requested) {
    return requested ? model.newBoolVar("") : null;
  }

  private static void enforceBalance(
      CpModel model,
      BoolVar[][] homes,
      BoolVar[][] aways,
      int team,
      int start,
      int end,
      Literal enforced) {
    var difference = LinearExpr.newBuilder();
    for (int r = start; r < end; r++) {
      difference.add(homes[r][team]).addTerm(aways[r][team], -1);
    }
    model.addLinearConstraint(difference, -1, 1).onlyEnforceIf(enforced);
  }
}
