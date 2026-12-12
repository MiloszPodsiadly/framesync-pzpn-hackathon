package com.framesync.offline.official;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.List;
import java.util.Map;
import java.util.OptionalInt;

/** Typed representation of the published PZPN input fields used by the offline adapter. */
public record OfficialCompetitionRequest(
    List<String> teams,
    int legs,
    boolean allowByes,
    int maxStreak,
    OptionalInt maxBreaksPerTeam,
    List<OfficialTelevisionPick> televisionPicks,
    List<OfficialTelevisionPick> newTelevisionPicks,
    List<OfficialSecurityPair> securityPairs,
    List<OfficialTeamRounds> homeForbidden,
    List<OfficialTeamRounds> homeRequired,
    List<OfficialPairRounds> forbiddenMatches,
    List<OfficialSeparatedMatches> separatedMatches,
    List<OfficialSecurityGroup> securityGroups,
    List<OfficialPair> topMatches,
    List<String> scored,
    String mode,
    Integer playedRounds,
    List<OfficialPreviousMatch> previousSchedule,
    Map<String, JsonNode> resourceFields,
    List<String> problems,
    List<String> warnings) {

  public OfficialCompetitionRequest {
    teams = List.copyOf(teams);
    televisionPicks = List.copyOf(televisionPicks);
    newTelevisionPicks = List.copyOf(newTelevisionPicks);
    securityPairs = List.copyOf(securityPairs);
    homeForbidden = List.copyOf(homeForbidden);
    homeRequired = List.copyOf(homeRequired);
    forbiddenMatches = List.copyOf(forbiddenMatches);
    separatedMatches = List.copyOf(separatedMatches);
    securityGroups = List.copyOf(securityGroups);
    topMatches = List.copyOf(topMatches);
    scored = List.copyOf(scored);
    previousSchedule = List.copyOf(previousSchedule);
    resourceFields = Map.copyOf(resourceFields);
    problems = List.copyOf(problems);
    warnings = List.copyOf(warnings);
  }

  public boolean isValid() {
    return problems.isEmpty();
  }

  public record OfficialPair(String first, String second) {}

  public record OfficialTelevisionPick(String id, int round, OfficialPair teams, String home) {}

  public record OfficialPreviousMatch(int round, String home, String away) {}

  public record OfficialSecurityPair(String id, OfficialPair teams) {}

  public record OfficialTeamRounds(String id, String team, List<Integer> rounds) {
    public OfficialTeamRounds {
      rounds = List.copyOf(rounds);
    }
  }

  public record OfficialPairRounds(String id, OfficialPair teams, List<Integer> rounds) {
    public OfficialPairRounds {
      rounds = List.copyOf(rounds);
    }
  }

  public record OfficialSeparatedMatches(
      String id, OfficialPair firstMatch, OfficialPair secondMatch, int minimumGap) {}

  public record OfficialSecurityGroup(String id, List<String> teams, int maximumHome) {
    public OfficialSecurityGroup {
      teams = List.copyOf(teams);
    }
  }
}
