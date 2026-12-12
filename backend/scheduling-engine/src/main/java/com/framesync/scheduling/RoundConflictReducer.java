package com.framesync.scheduling;

import com.framesync.application.port.out.RoundScheduleDeadline;
import com.google.ortools.sat.CpSolver;
import com.google.ortools.sat.CpSolverStatus;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

final class RoundConflictReducer {
  private RoundConflictReducer() {}

  static Optional<List<String>> reduce(
      RoundModel compiled, CpSolver proof, RoundScheduleDeadline deadline, boolean minimal) {
    Set<Integer> nativeCore = new HashSet<>(proof.sufficientAssumptionsForInfeasibility());
    List<String> core = new ArrayList<>(compiled.ruleLiterals.keySet());
    if (!nativeCore.isEmpty()) {
      List<String> subset =
          core.stream()
              .filter(id -> nativeCore.contains(compiled.ruleLiterals.get(id).getIndex()))
              .toList();
      if (subset.size() == nativeCore.size()) {
        core = new ArrayList<>(subset);
      }
    }

    Set<String> feasibleAfterDropping = new HashSet<>();
    for (String id : List.copyOf(core)) {
      Duration budget = deadline.searchBudget(Duration.ofMillis(1200));
      if (budget.isZero()) {
        break;
      }
      List<String> trial = new ArrayList<>(core);
      trial.remove(id);
      compiled.model.clearAssumptions();
      for (String retained : trial) {
        compiled.model.addAssumption(compiled.ruleLiterals.get(retained));
      }
      CpSolver solver = new CpSolver();
      solver.getParameters().setNumSearchWorkers(1);
      solver.getParameters().setMaxTimeInSeconds(budget.toNanos() / 1_000_000_000.0);
      CpSolverStatus status = solver.solve(compiled.model);
      if (status == CpSolverStatus.INFEASIBLE) {
        core = trial;
      } else if (SolverStatusMapper.from(status).hasSolution()) {
        feasibleAfterDropping.add(id);
      }
    }
    if (minimal
        ? feasibleAfterDropping.containsAll(core)
        : core.size() < compiled.ruleLiterals.size()) {
      return Optional.of(List.copyOf(core));
    }
    return Optional.empty();
  }
}
