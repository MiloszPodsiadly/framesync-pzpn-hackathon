package com.framesync.application.validation;

import static com.framesync.application.validation.ValidationRules.ASSIGNMENTS_MISSING;
import static com.framesync.application.validation.ValidationRules.ASSIGNMENT_UNKNOWN;
import static com.framesync.application.validation.ValidationRules.DOUBLE_ROUND_ROBIN_HALVES;
import static com.framesync.application.validation.ValidationRules.FIXTURE_DUPLICATE;
import static com.framesync.application.validation.ValidationRules.FIXTURE_MISSING;
import static com.framesync.application.validation.ValidationRules.FIXTURE_PAIR_DUPLICATE;
import static com.framesync.application.validation.ValidationRules.FIXTURE_SET_INCOMPLETE;
import static com.framesync.application.validation.ValidationRules.MATCH_DURATION_INVALID;
import static com.framesync.application.validation.ValidationRules.PARTICIPATION_INVALID;
import static com.framesync.application.validation.ValidationRules.ROUND_COUNT_INVALID;
import static com.framesync.application.validation.ValidationRules.ROUND_SLOT_INVALID;
import static com.framesync.application.validation.ValidationRules.ROUND_UNKNOWN;
import static com.framesync.application.validation.ValidationRules.TEAM_ROUND_COUNT;
import static com.framesync.application.validation.ValidationRules.TEAM_TIME_OVERLAP;
import static com.framesync.application.validation.ValidationRules.VENUE_INVALID;
import static com.framesync.application.validation.ValidationRules.VENUE_TIME_OVERLAP;
import static com.framesync.application.validation.ValidationRules.VENUE_UNAVAILABLE;

import com.framesync.domain.Fixture;
import com.framesync.domain.Ids.FixtureId;
import com.framesync.domain.Ids.RoundId;
import com.framesync.domain.Ids.TeamId;
import com.framesync.domain.Ids.VenueId;
import com.framesync.domain.MatchAssignment;
import com.framesync.domain.PlanningProblem;
import com.framesync.domain.Round;
import com.framesync.domain.RoundWindow;
import com.framesync.domain.TeamMatchCount;
import com.framesync.domain.TimeInterval;
import com.framesync.domain.ValidationReport;
import com.framesync.domain.ValidationViolation;
import com.framesync.domain.VenueRole;
import com.framesync.domain.VenueUnavailability;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

public final class ScheduleValidator {
  public ValidationReport validate(PlanningProblem problem, List<MatchAssignment> assignments) {
    if (problem == null) {
      throw new IllegalArgumentException("Planning problem is required for schedule validation");
    }
    List<ValidationViolation> violations = new ArrayList<>();
    List<MatchAssignment> providedAssignments = assignments == null ? List.of() : assignments;
    if (assignments == null) {
      violations.add(violation(ASSIGNMENTS_MISSING, "Assignment list is missing", null, null));
    }

    Map<FixtureId, Fixture> fixturesById = new LinkedHashMap<>();
    Set<TeamPair> expectedPairs = new HashSet<>();
    for (Fixture fixture : problem.fixtures()) {
      fixturesById.put(fixture.id(), fixture);
      expectedPairs.add(new TeamPair(fixture.homeTeamId(), fixture.awayTeamId()));
    }
    Set<TeamId> teamIds = new HashSet<>();
    problem.teams().forEach(team -> teamIds.add(team.id()));
    Set<TeamId> participatingTeams = new HashSet<>();
    problem
        .participations()
        .forEach(participation -> participatingTeams.add(participation.teamId()));

    long expectedFixtureCount = (long) teamIds.size() * Math.max(0, teamIds.size() - 1);
    if (problem.fixtures().size() != expectedFixtureCount
        || expectedPairs.size() != expectedFixtureCount) {
      violations.add(
          violation(
              FIXTURE_SET_INCOMPLETE,
              "Planning input does not define every directed home/away pair exactly once",
              null,
              problem.competitionSeason().id().value()));
    }
    for (TeamId home : teamIds.stream().sorted(Comparator.comparing(TeamId::value)).toList()) {
      for (TeamId away : teamIds.stream().sorted(Comparator.comparing(TeamId::value)).toList()) {
        if (!home.equals(away) && !expectedPairs.contains(new TeamPair(home, away))) {
          violations.add(
              violation(
                  FIXTURE_SET_INCOMPLETE,
                  "Planning input is missing directed fixture "
                      + home.value()
                      + " hosts "
                      + away.value(),
                  null,
                  home.value() + "->" + away.value()));
        }
      }
    }

    int expectedRounds = teamIds.isEmpty() ? 0 : 2 * (teamIds.size() - 1);
    if (problem.rounds().size() != expectedRounds) {
      violations.add(
          violation(
              ROUND_COUNT_INVALID,
              "Expected "
                  + expectedRounds
                  + " rounds but planning input contains "
                  + problem.rounds().size(),
              null,
              problem.competitionSeason().id().value()));
    }
    Map<RoundId, Round> roundsById = new HashMap<>();
    Map<RoundId, RoundWindow> windowsByRound = new HashMap<>();
    problem.rounds().forEach(round -> roundsById.put(round.id(), round));
    problem.roundWindows().forEach(window -> windowsByRound.put(window.roundId(), window));

    Map<TeamId, VenueId> nominalVenueByTeam = new HashMap<>();
    problem.teamVenues().stream()
        .filter(teamVenue -> teamVenue.role() == VenueRole.NOMINAL_HOME)
        .forEach(teamVenue -> nominalVenueByTeam.put(teamVenue.teamId(), teamVenue.venueId()));
    Set<VenueId> venues = new HashSet<>();
    problem.venues().forEach(venue -> venues.add(venue.id()));

    Map<FixtureId, Integer> fixtureCounts = new HashMap<>();
    Map<TeamPair, Integer> pairCounts = new HashMap<>();
    Map<TeamRound, Integer> teamRoundCounts = new HashMap<>();
    Map<TeamId, MutableTeamMatchCount> teamMetrics = new HashMap<>();
    teamIds.forEach(team -> teamMetrics.put(team, new MutableTeamMatchCount()));
    List<ValidatedAssignment> validAssignments = new ArrayList<>();
    int scheduledCount = 0;

    for (MatchAssignment assignment : providedAssignments) {
      if (assignment == null) {
        violations.add(violation(ASSIGNMENT_UNKNOWN, "Assignment entry is null", null, null));
        continue;
      }
      scheduledCount++;
      Fixture fixture = fixturesById.get(assignment.fixtureId());
      if (fixture == null) {
        violations.add(
            violation(
                ASSIGNMENT_UNKNOWN,
                "Assignment references a fixture outside this competition season",
                assignment.fixtureId().value(),
                problem.competitionSeason().id().value()));
        continue;
      }
      int fixtureCount = fixtureCounts.merge(fixture.id(), 1, Integer::sum);
      if (fixtureCount > 1) {
        violations.add(
            violation(
                FIXTURE_DUPLICATE,
                "Fixture is assigned more than once",
                fixture.id().value(),
                null));
      }
      TeamPair pair = new TeamPair(fixture.homeTeamId(), fixture.awayTeamId());
      if (pairCounts.merge(pair, 1, Integer::sum) > 1) {
        violations.add(
            violation(
                FIXTURE_PAIR_DUPLICATE,
                "Directed home/away pair is assigned more than once",
                fixture.id().value(),
                pair.home().value() + "->" + pair.away().value()));
      }

      if (!fixture.competitionSeasonId().equals(problem.competitionSeason().id())
          || !participatingTeams.contains(fixture.homeTeamId())
          || !participatingTeams.contains(fixture.awayTeamId())) {
        violations.add(
            violation(
                PARTICIPATION_INVALID,
                "Fixture teams are not participants in the planning competition season",
                fixture.id().value(),
                problem.competitionSeason().id().value()));
      }

      Round round = roundsById.get(assignment.roundId());
      if (round == null || !round.competitionSeasonId().equals(problem.competitionSeason().id())) {
        violations.add(
            violation(
                ROUND_UNKNOWN,
                "Assignment references a round outside this competition season",
                fixture.id().value(),
                assignment.roundId().value()));
      } else {
        teamRoundCounts.merge(new TeamRound(fixture.homeTeamId(), round.id()), 1, Integer::sum);
        teamRoundCounts.merge(new TeamRound(fixture.awayTeamId(), round.id()), 1, Integer::sum);
        addMetric(teamMetrics, fixture.homeTeamId(), true);
        addMetric(teamMetrics, fixture.awayTeamId(), false);
      }

      RoundWindow window = windowsByRound.get(assignment.roundId());
      if (window == null
          || !window.kickoffSlots().contains(assignment.kickoff())
          || !window.roundId().equals(assignment.roundId())
          || !windowContainsKickoff(window, assignment)) {
        violations.add(
            violation(
                ROUND_SLOT_INVALID,
                "Kickoff does not use a configured slot inside the assigned round window",
                fixture.id().value(),
                assignment.roundId().value()));
      }

      VenueId expectedVenue = nominalVenueByTeam.get(fixture.homeTeamId());
      if (!venues.contains(assignment.venueId())
          || expectedVenue == null
          || !expectedVenue.equals(assignment.venueId())) {
        violations.add(
            violation(
                VENUE_INVALID,
                "Assignment must use the home team's configured nominal venue",
                fixture.id().value(),
                assignment.venueId().value()));
      }

      if (!assignment.occupiedDuration().equals(problem.matchDuration())) {
        violations.add(
            violation(
                MATCH_DURATION_INVALID,
                "Assignment occupied duration differs from the planning configuration",
                fixture.id().value(),
                assignment.venueId().value()));
      }

      TimeInterval occupied = assignment.occupiedInterval();
      validAssignments.add(new ValidatedAssignment(fixture, assignment, occupied));
      for (VenueUnavailability unavailable : problem.venueUnavailabilities()) {
        if (unavailable.venueId().equals(assignment.venueId())
            && unavailable.interval().overlaps(occupied)) {
          violations.add(
              violation(
                  VENUE_UNAVAILABLE,
                  "Match occupancy overlaps a venue unavailability interval",
                  fixture.id().value(),
                  unavailable.id().value()));
        }
      }
    }

    for (Fixture fixture : problem.fixtures()) {
      if (fixtureCounts.getOrDefault(fixture.id(), 0) == 0) {
        violations.add(
            violation(
                FIXTURE_MISSING,
                "Fixture is missing from the schedule",
                fixture.id().value(),
                null));
      }
    }

    for (TeamId teamId : teamIds.stream().sorted(Comparator.comparing(TeamId::value)).toList()) {
      for (Round round :
          problem.rounds().stream().sorted(Comparator.comparingInt(Round::number)).toList()) {
        int count = teamRoundCounts.getOrDefault(new TeamRound(teamId, round.id()), 0);
        if (count != 1) {
          violations.add(
              violation(
                  TEAM_ROUND_COUNT,
                  "Team must play exactly once in round " + round.number() + "; found " + count,
                  null,
                  teamId.value() + "@" + round.id().value()));
        }
      }
    }

    validateSeasonHalves(problem, validAssignments, violations);
    validateResourceOverlaps(validAssignments, violations);
    Map<TeamId, TeamMatchCount> metrics = new HashMap<>();
    teamMetrics.forEach(
        (teamId, counts) ->
            metrics.put(teamId, new TeamMatchCount(teamId, counts.home(), counts.away())));
    return new ValidationReport(violations, scheduledCount, metrics);
  }

  private static boolean windowContainsKickoff(RoundWindow window, MatchAssignment assignment) {
    try {
      return new TimeInterval(window.startsAt(), window.endsAt())
          .contains(assignment.kickoff().kickoffAt());
    } catch (IllegalArgumentException ignored) {
      return false;
    }
  }

  private static void validateSeasonHalves(
      PlanningProblem problem,
      List<ValidatedAssignment> assignments,
      List<ValidationViolation> violations) {
    int halfRoundCount = problem.rounds().size() / 2;
    Map<RoundId, Integer> roundNumbers = new HashMap<>();
    problem.rounds().forEach(round -> roundNumbers.put(round.id(), round.number()));
    Map<UnorderedPair, List<ValidatedAssignment>> pairs = new HashMap<>();
    for (ValidatedAssignment assignment : assignments) {
      pairs
          .computeIfAbsent(
              UnorderedPair.of(
                  assignment.fixture().homeTeamId(), assignment.fixture().awayTeamId()),
              ignored -> new ArrayList<>())
          .add(assignment);
    }
    for (Map.Entry<UnorderedPair, List<ValidatedAssignment>> entry : pairs.entrySet()) {
      List<ValidatedAssignment> firstHalf = new ArrayList<>();
      List<ValidatedAssignment> secondHalf = new ArrayList<>();
      for (ValidatedAssignment assignment : entry.getValue()) {
        Integer roundNumber = roundNumbers.get(assignment.assignment().roundId());
        if (roundNumber == null) {
          continue;
        }
        (roundNumber <= halfRoundCount ? firstHalf : secondHalf).add(assignment);
      }
      boolean correct =
          firstHalf.size() == 1
              && secondHalf.size() == 1
              && firstHalf
                  .getFirst()
                  .fixture()
                  .homeTeamId()
                  .equals(secondHalf.getFirst().fixture().awayTeamId())
              && firstHalf
                  .getFirst()
                  .fixture()
                  .awayTeamId()
                  .equals(secondHalf.getFirst().fixture().homeTeamId());
      if (!correct) {
        violations.add(
            violation(
                DOUBLE_ROUND_ROBIN_HALVES,
                "Each unordered pair must meet once in each season half with reversed home/away roles",
                null,
                entry.getKey().first().value() + "<->" + entry.getKey().second().value()));
      }
    }
  }

  private static void validateResourceOverlaps(
      List<ValidatedAssignment> assignments, List<ValidationViolation> violations) {
    List<ValidatedAssignment> ordered =
        assignments.stream()
            .sorted(
                Comparator.comparing((ValidatedAssignment item) -> item.interval().startsAt())
                    .thenComparing(item -> item.fixture().id().value()))
            .toList();
    for (int firstIndex = 0; firstIndex < ordered.size(); firstIndex++) {
      ValidatedAssignment first = ordered.get(firstIndex);
      for (int secondIndex = firstIndex + 1; secondIndex < ordered.size(); secondIndex++) {
        ValidatedAssignment second = ordered.get(secondIndex);
        if (!first.interval().overlaps(second.interval())) {
          if (!second.interval().startsAt().isBefore(first.interval().endsAt())) {
            break;
          }
          continue;
        }
        boolean sharesTeam =
            first.fixture().homeTeamId().equals(second.fixture().homeTeamId())
                || first.fixture().homeTeamId().equals(second.fixture().awayTeamId())
                || first.fixture().awayTeamId().equals(second.fixture().homeTeamId())
                || first.fixture().awayTeamId().equals(second.fixture().awayTeamId());
        if (sharesTeam) {
          violations.add(
              violation(
                  TEAM_TIME_OVERLAP,
                  "A team is assigned overlapping match occupancy intervals",
                  second.fixture().id().value(),
                  sharedTeamId(first.fixture(), second.fixture()).value()));
        }
        if (first.assignment().venueId().equals(second.assignment().venueId())) {
          violations.add(
              violation(
                  VENUE_TIME_OVERLAP,
                  "A venue is assigned overlapping match occupancy intervals",
                  second.fixture().id().value(),
                  first.assignment().venueId().value()));
        }
      }
    }
  }

  private static TeamId sharedTeamId(Fixture first, Fixture second) {
    if (first.homeTeamId().equals(second.homeTeamId())
        || first.homeTeamId().equals(second.awayTeamId())) {
      return first.homeTeamId();
    }
    return first.awayTeamId();
  }

  private static void addMetric(
      Map<TeamId, MutableTeamMatchCount> metrics, TeamId teamId, boolean home) {
    MutableTeamMatchCount count = metrics.get(teamId);
    if (count != null) {
      if (home) {
        count.incrementHome();
      } else {
        count.incrementAway();
      }
    }
  }

  private static ValidationViolation violation(
      String code, String message, String fixtureId, String resourceId) {
    return new ValidationViolation(code, message, fixtureId, resourceId);
  }

  private record TeamPair(TeamId home, TeamId away) {}

  private record UnorderedPair(TeamId first, TeamId second) {
    private static UnorderedPair of(TeamId left, TeamId right) {
      return left.value().compareTo(right.value()) <= 0
          ? new UnorderedPair(left, right)
          : new UnorderedPair(right, left);
    }
  }

  private record TeamRound(TeamId teamId, RoundId roundId) {}

  private record ValidatedAssignment(
      Fixture fixture, MatchAssignment assignment, TimeInterval interval) {}

  private static final class MutableTeamMatchCount {
    private int home;
    private int away;

    private void incrementHome() {
      home++;
    }

    private void incrementAway() {
      away++;
    }

    private int home() {
      return home;
    }

    private int away() {
      return away;
    }
  }
}
