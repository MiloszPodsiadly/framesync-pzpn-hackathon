package com.framesync.application.validation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.framesync.application.port.out.RoundScheduleDeadline;
import com.framesync.domain.Ids.TeamId;
import com.framesync.domain.RoundMatchAssignment;
import com.framesync.domain.RoundOnlyProblem;
import com.framesync.domain.RoundRepairContext;
import com.framesync.domain.RoundRobinFormat;
import com.framesync.domain.SameRoundHomeConflict;
import com.framesync.domain.TelevisionPick;
import com.framesync.domain.testing.RoundOnlyProblemTestFactory;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import org.junit.jupiter.api.Test;

class RoundScheduleValidatorTest {
  private final RoundScheduleValidator validator = new RoundScheduleValidator();

  @Test
  void stopsValidationWhenTheSharedDeadlineHasExpired() {
    List<TeamId> teams = RoundOnlyProblemTestFactory.teams("team-", 8);
    RoundOnlyProblem problem =
        RoundOnlyProblemTestFactory.singleRoundRobin(teams, List.of(), List.of(), 3);
    RoundScheduleDeadline expiredDeadline =
        new RoundScheduleDeadline(
            System.nanoTime() - Duration.ofSeconds(2).toNanos(),
            Duration.ofSeconds(1),
            Duration.ZERO);

    assertThatThrownBy(
            () ->
                validator.validate(
                    problem, RoundOnlyProblemTestFactory.eightTeamWitness(teams), expiredDeadline))
        .isInstanceOf(RoundScheduleValidationDeadlineExceededException.class);
  }

  @Test
  void acceptsAnIndependentlyConstructedCompleteWitness() {
    List<TeamId> teams = RoundOnlyProblemTestFactory.teams("team-", 8);
    RoundOnlyProblem problem =
        RoundOnlyProblemTestFactory.singleRoundRobin(teams, List.of(), List.of(), 3);

    RoundScheduleValidationReport report =
        validator.validate(problem, RoundOnlyProblemTestFactory.eightTeamWitness(teams));

    assertThat(report.violations()).isEmpty();
  }

  @Test
  void preservesEveryPlayedMatchWithItsOriginalOrientation() {
    List<TeamId> teams = List.of(teamId("A"), teamId("B"), teamId("C"), teamId("D"));
    List<RoundMatchAssignment> previous =
        List.of(
            new RoundMatchAssignment(teams.get(0), teams.get(1), 1),
            new RoundMatchAssignment(teams.get(2), teams.get(3), 1),
            new RoundMatchAssignment(teams.get(0), teams.get(2), 2),
            new RoundMatchAssignment(teams.get(1), teams.get(3), 2),
            new RoundMatchAssignment(teams.get(0), teams.get(3), 3),
            new RoundMatchAssignment(teams.get(1), teams.get(2), 3));
    RoundOnlyProblem problem =
        new RoundOnlyProblem(
            teams,
            List.of(1, 2, 3),
            RoundRobinFormat.SINGLE,
            List.of(),
            List.of(),
            3,
            OptionalInt.empty(),
            false,
            false,
            List.of(),
            Optional.of(new RoundRepairContext(1, previous)));

    assertThat(validator.validate(problem, previous).violations()).isEmpty();
    List<RoundMatchAssignment> changedPrefix =
        replace(previous, previous.getFirst(), reverse(previous.getFirst()));

    assertThat(validator.validate(problem, changedPrefix).violations())
        .anyMatch(violation -> violation.startsWith("PLAYED_PREFIX:"));
  }

  @Test
  void rejectsMutationsForEveryRoundOnlyRule() {
    List<TeamId> teams = RoundOnlyProblemTestFactory.teams("team-", 8);
    List<RoundMatchAssignment> witness = RoundOnlyProblemTestFactory.eightTeamWitness(teams);
    RoundOnlyProblem base =
        RoundOnlyProblemTestFactory.singleRoundRobin(teams, List.of(), List.of(), 3);

    assertViolation(base, withoutFirst(witness), "MATCH_COUNT");
    assertViolation(base, withDuplicate(witness), "ASSIGNMENT_DUPLICATE");
    assertViolation(base, withDuplicatePair(witness), "PAIR_OCCURRENCE");
    assertViolation(base, withRepeatedTeamRound(witness), "TEAM_ROUND");
    assertViolation(base, withUnknownTeam(witness), "TEAM_UNKNOWN");
    assertViolation(base, withUnknownRound(witness), "ROUND_UNKNOWN");

    RoundMatchAssignment picked = match(witness, team(teams, 2), team(teams, 1), 1);
    RoundOnlyProblem withOrientedPick =
        RoundOnlyProblemTestFactory.singleRoundRobin(
            teams,
            List.of(TelevisionPick.oriented(team(teams, 1), team(teams, 2), 1, team(teams, 2))),
            List.of(),
            3);
    assertViolation(withOrientedPick, replace(witness, picked, reverse(picked)), "TELEVISION_PICK");

    RoundOnlyProblem withHomeConflict =
        RoundOnlyProblemTestFactory.singleRoundRobin(
            teams,
            List.of(),
            List.of(new SameRoundHomeConflict(team(teams, 1), team(teams, 2))),
            3);
    assertViolation(withHomeConflict, witness, "SAME_ROUND_HOME_CONFLICT");

    RoundMatchAssignment finalThreeStreak = match(witness, team(teams, 5), team(teams, 1), 4);
    RoundOnlyProblem streakProblem =
        RoundOnlyProblemTestFactory.singleRoundRobin(teams, List.of(), List.of(), 3);
    assertViolation(
        streakProblem,
        replace(witness, finalThreeStreak, reverse(finalThreeStreak)),
        "HOME_AWAY_STREAK");
    List<RoundMatchAssignment> fourAwayAtEnd = witness;
    for (int round = 5; round <= 7; round++) {
      int roundNumber = round;
      List<RoundMatchAssignment> current = fourAwayAtEnd;
      RoundMatchAssignment homeMatch =
          current.stream()
              .filter(
                  item ->
                      item.homeTeamId().equals(team(teams, 1)) && item.roundNumber() == roundNumber)
              .findFirst()
              .orElseThrow();
      fourAwayAtEnd = replace(fourAwayAtEnd, homeMatch, reverse(homeMatch));
    }
    assertViolation(streakProblem, fourAwayAtEnd, "HOME_AWAY_STREAK");
  }

  @Test
  void rejectsMalformedConstraintReferencesAndDuplicateIdsAtInputConstruction() {
    List<TeamId> teams = RoundOnlyProblemTestFactory.teams("team-", 8);

    assertThatThrownBy(
            () ->
                RoundOnlyProblemTestFactory.singleRoundRobin(
                    teams,
                    List.of(TelevisionPick.unoriented(new TeamId("unknown"), teams.getFirst(), 1)),
                    List.of(),
                    3))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("unknown team");
    assertThatThrownBy(
            () ->
                RoundOnlyProblemTestFactory.singleRoundRobin(
                    teams,
                    List.of(TelevisionPick.unoriented(teams.getFirst(), teams.get(1), 8)),
                    List.of(),
                    3))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("unknown round");
    assertThatThrownBy(
            () ->
                RoundOnlyProblemTestFactory.singleRoundRobin(
                    List.of(teams.getFirst(), teams.getFirst(), teams.get(2), teams.get(3)),
                    List.of(),
                    List.of(),
                    3))
        .isInstanceOf(IllegalArgumentException.class);
  }

  private void assertViolation(
      RoundOnlyProblem problem, List<RoundMatchAssignment> assignments, String code) {
    assertThat(validator.validate(problem, assignments).violations())
        .anySatisfy(violation -> assertThat(violation).startsWith(code + ":"));
  }

  private static List<RoundMatchAssignment> withoutFirst(List<RoundMatchAssignment> source) {
    return source.subList(1, source.size());
  }

  private static List<RoundMatchAssignment> withDuplicate(List<RoundMatchAssignment> source) {
    List<RoundMatchAssignment> changed = new ArrayList<>(source);
    changed.add(source.getFirst());
    return List.copyOf(changed);
  }

  private static List<RoundMatchAssignment> withDuplicatePair(List<RoundMatchAssignment> source) {
    List<RoundMatchAssignment> changed = new ArrayList<>(source);
    RoundMatchAssignment firstRoundMatch =
        source.stream().filter(item -> item.roundNumber() == 1).findFirst().orElseThrow();
    RoundMatchAssignment anotherPair =
        source.stream().filter(item -> item.roundNumber() == 3).findFirst().orElseThrow();
    changed.set(
        changed.indexOf(firstRoundMatch),
        new RoundMatchAssignment(anotherPair.homeTeamId(), anotherPair.awayTeamId(), 1));
    return List.copyOf(changed);
  }

  private static List<RoundMatchAssignment> withRepeatedTeamRound(
      List<RoundMatchAssignment> source) {
    RoundMatchAssignment first =
        source.stream().filter(item -> item.roundNumber() == 1).findFirst().orElseThrow();
    return replace(
        source, first, new RoundMatchAssignment(first.homeTeamId(), first.awayTeamId(), 2));
  }

  private static List<RoundMatchAssignment> withUnknownTeam(List<RoundMatchAssignment> source) {
    RoundMatchAssignment first = source.getFirst();
    return replace(
        source,
        first,
        new RoundMatchAssignment(new TeamId("unknown"), first.awayTeamId(), first.roundNumber()));
  }

  private static List<RoundMatchAssignment> withUnknownRound(List<RoundMatchAssignment> source) {
    RoundMatchAssignment first = source.getFirst();
    return replace(
        source, first, new RoundMatchAssignment(first.homeTeamId(), first.awayTeamId(), 8));
  }

  private static List<RoundMatchAssignment> replace(
      List<RoundMatchAssignment> source,
      RoundMatchAssignment existing,
      RoundMatchAssignment replacement) {
    List<RoundMatchAssignment> changed = new ArrayList<>(source);
    changed.set(changed.indexOf(existing), replacement);
    return List.copyOf(changed);
  }

  private static RoundMatchAssignment match(
      List<RoundMatchAssignment> assignments, TeamId home, TeamId away, int round) {
    return assignments.stream()
        .filter(
            item ->
                item.homeTeamId().equals(home)
                    && item.awayTeamId().equals(away)
                    && item.roundNumber() == round)
        .findFirst()
        .orElseThrow();
  }

  private static RoundMatchAssignment reverse(RoundMatchAssignment source) {
    return new RoundMatchAssignment(source.awayTeamId(), source.homeTeamId(), source.roundNumber());
  }

  private static TeamId team(List<TeamId> teams, int number) {
    return RoundOnlyProblemTestFactory.teamNumber(teams, number);
  }

  private static TeamId teamId(String value) {
    return new TeamId("team-" + value);
  }
}
