package com.framesync.scheduling;

import static org.assertj.core.api.Assertions.assertThat;

import com.framesync.application.validation.RoundScheduleValidator;
import com.framesync.domain.Ids.TeamId;
import com.framesync.domain.RoundMatchAssignment;
import com.framesync.domain.RoundOnlyProblem;
import com.framesync.domain.RoundRobinFormat;
import com.framesync.domain.testing.RoundOnlyProblemTestFactory;
import com.google.ortools.Loader;
import com.google.ortools.sat.CpSolver;
import com.google.ortools.sat.CpSolverStatus;
import java.util.List;
import java.util.Map;
import java.util.OptionalInt;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class RoundModelHintTest {
  private static final List<TeamId> TEAMS = RoundOnlyProblemTestFactory.teams("hint-", 4);
  private static final Map<TeamId, Integer> POSITIONS =
      Map.of(TEAMS.get(0), 0, TEAMS.get(1), 1, TEAMS.get(2), 2, TEAMS.get(3), 3);
  private static final CircleRounds ORIGINAL = new CircleRounds(POSITIONS, new int[] {2, 1, 0});
  private static final CircleRounds OTHER = new CircleRounds(POSITIONS, new int[] {2, 0, 1});

  @BeforeAll
  static void loadNativeLibraries() {
    Loader.loadNativeLibraries();
  }

  @Test
  void hintsOnlyRepresentableAssignmentsInADifferentCircle() {
    RoundOnlyProblem problem = problem(false);
    List<RoundMatchAssignment> incumbent = solve(problem, ORIGINAL);
    RoundModel target = circleModel(problem, OTHER);
    int omitted = target.match(game(0, 1, 1)).getIndex();

    target.hint(incumbent);

    assertValidHint(target);
    var hint = target.model.model().getSolutionHint();
    assertThat(hint.getVarsList()).hasSize(2).doesNotContain(omitted);
    assertThat(hint.getValuesList()).containsOnly(1L);
    assertThat(new CpSolver().solve(target.model)).isEqualTo(CpSolverStatus.OPTIMAL);
  }

  @Test
  void hintsTheSameCircleWithoutIncludingItsOmittedVariable() {
    RoundOnlyProblem problem = problem(false);
    RoundModel target = circleModel(problem, ORIGINAL);
    int omitted = target.match(game(0, 1, 2)).getIndex();

    target.hint(solve(problem, ORIGINAL));

    assertValidHint(target);
    assertThat(target.model.model().getSolutionHint().getVarsList())
        .hasSize(12)
        .doesNotContain(omitted);
  }

  @Test
  void reversesMirrorLegHintsIntoTheOriginalVariableIndices() {
    RoundOnlyProblem problem = problem(true);
    List<RoundMatchAssignment> incumbent = solve(problem, ORIGINAL);
    RoundModel full = new RoundModel(problem, () -> {}, null, false);
    full.hint(incumbent);
    assertValidHint(full);
    var wholeSeasonHint = full.model.model().getSolutionHint();
    assertThat(wholeSeasonHint.getVarsList()).hasSize(36);
    assertThat(wholeSeasonHint.getValuesList().stream().filter(value -> value == 1L)).hasSize(6);

    full.model.clearHints();
    full.hint(incumbent.stream().filter(game -> game.roundNumber() > 3).toList());
    assertThat(full.model.model().getSolutionHint()).isEqualTo(wholeSeasonHint);
  }

  @Test
  void leavesTheModelUnhintedWithoutAnIncumbent() {
    RoundModel target = circleModel(problem(false), ORIGINAL);

    target.hint(List.of());

    assertThat(target.model.validate()).isEmpty();
    assertThat(target.model.model().hasSolutionHint()).isFalse();
  }

  private static void assertValidHint(RoundModel target) {
    assertThat(target.model.validate()).isEmpty();
    assertThat(target.model.model().getSolutionHint().getVarsList()).doesNotHaveDuplicates();
  }

  private static List<RoundMatchAssignment> solve(RoundOnlyProblem problem, CircleRounds circle) {
    RoundModel source = circleModel(problem, circle);
    CpSolver solver = new CpSolver();
    assertThat(solver.solve(source.model)).isEqualTo(CpSolverStatus.OPTIMAL);
    List<RoundMatchAssignment> schedule = source.assignments(solver::booleanValue);
    assertThat(new RoundScheduleValidator().validate(problem, schedule).isValid()).isTrue();
    return schedule;
  }

  private static RoundModel circleModel(RoundOnlyProblem problem, CircleRounds circle) {
    return new RoundModel(
        problem, () -> {}, (round, first, second) -> circle.round(first, second) == round, false);
  }

  private static RoundMatchAssignment game(int home, int away, int round) {
    return new RoundMatchAssignment(TEAMS.get(home), TEAMS.get(away), round);
  }

  private static RoundOnlyProblem problem(boolean mirrored) {
    return new RoundOnlyProblem(
        TEAMS,
        mirrored ? List.of(1, 2, 3, 4, 5, 6) : List.of(1, 2, 3),
        mirrored ? RoundRobinFormat.DOUBLE : RoundRobinFormat.SINGLE,
        List.of(),
        List.of(),
        6,
        OptionalInt.empty(),
        false,
        mirrored,
        List.of());
  }
}
