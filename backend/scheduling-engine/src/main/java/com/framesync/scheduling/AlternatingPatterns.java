package com.framesync.scheduling;

import com.google.ortools.sat.BoolVar;
import com.google.ortools.sat.LinearExpr;

/** Optionally fixes the set of venue patterns to those of a minimum-break circle schedule. */
final class AlternatingPatterns {
  private AlternatingPatterns() {}

  static void constrain(RoundModel compiled, int anchorParity) {
    int rounds = compiled.homes.length;
    int teams = rounds + 1;
    boolean[][] hosts = template(rounds, teams, anchorParity);
    BoolVar[][] position = new BoolVar[teams][teams];
    for (int team = 0; team < teams; team++) {
      for (int slot = 0; slot < teams; slot++) {
        position[team][slot] = compiled.model.newBoolVar("");
      }
      compiled.model.addExactlyOne(position[team]);
    }
    for (int slot = 0; slot < teams; slot++) {
      BoolVar[] occupants = new BoolVar[teams];
      for (int team = 0; team < teams; team++) {
        occupants[team] = position[team][slot];
      }
      compiled.model.addExactlyOne(occupants);
    }
    for (int r = 0; r < rounds; r++) {
      for (int team = 0; team < teams; team++) {
        var host = LinearExpr.newBuilder();
        for (int slot = 0; slot < teams; slot++) {
          if (hosts[r][slot]) {
            host.add(position[team][slot]);
          }
        }
        compiled.model.addEquality(compiled.homes[r][team], host);
      }
    }
  }

  private static boolean[][] template(int rounds, int teams, int anchorParity) {
    boolean[][] hosts = new boolean[rounds][teams];
    for (int r = 0; r < rounds; r++) {
      hosts[r][r % 2 == anchorParity ? r : rounds] = true;
      for (int offset = 1; offset <= rounds / 2; offset++) {
        int signedOffset = offset % 2 == 1 ? offset : -offset;
        hosts[r][Math.floorMod(r + signedOffset, rounds)] = true;
      }
    }
    return hosts;
  }
}
