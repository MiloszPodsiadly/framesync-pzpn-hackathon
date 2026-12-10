package com.framesync.scheduling;

import com.google.ortools.Loader;
import com.google.ortools.sat.BoolVar;
import com.google.ortools.sat.CpModel;
import com.google.ortools.sat.CpSolver;
import com.google.ortools.sat.CpSolverStatus;
import com.google.ortools.sat.LinearExpr;

/** Verifies that the OR-Tools Java API and native solver work in the current runtime. */
public final class CpSatNativeRuntimeCheck {
  private CpSatNativeRuntimeCheck() {}

  public static void verify() {
    try {
      Loader.loadNativeLibraries();
      verifyFeasibleModel();
      verifyInfeasibleModel();
    } catch (LinkageError | RuntimeException exception) {
      throw new IllegalStateException(
          "OR-Tools native solver initialization or verification failed.", exception);
    }
  }

  private static void verifyFeasibleModel() {
    CpModel model = new CpModel();
    BoolVar x = model.newBoolVar("x");
    BoolVar y = model.newBoolVar("y");
    model.addEquality(LinearExpr.sum(new BoolVar[] {x, y}), 1);
    model.maximize(x);

    CpSolver solver = new CpSolver();
    solver.getParameters().setNumSearchWorkers(1);
    CpSolverStatus status = solver.solve(model);
    if (status != CpSolverStatus.OPTIMAL || !solver.booleanValue(x) || solver.booleanValue(y)) {
      throw new IllegalStateException(
          "Expected feasible model OPTIMAL with x=1,y=0; got status="
              + status
              + ", x="
              + (status == CpSolverStatus.OPTIMAL ? solver.booleanValue(x) : "unavailable")
              + ", y="
              + (status == CpSolverStatus.OPTIMAL ? solver.booleanValue(y) : "unavailable"));
    }
  }

  private static void verifyInfeasibleModel() {
    CpModel model = new CpModel();
    BoolVar value = model.newBoolVar("value");
    model.addEquality(value, 0);
    model.addEquality(value, 1);

    CpSolver solver = new CpSolver();
    solver.getParameters().setNumSearchWorkers(1);
    CpSolverStatus status = solver.solve(model);
    if (status != CpSolverStatus.INFEASIBLE) {
      throw new IllegalStateException(
          "Expected contradictory model to be INFEASIBLE; got " + status);
    }
  }

  public static void main(String[] args) {
    verify();
    System.out.println(
        "OR-TOOLS-NATIVE-VERIFIED PASS feasible=OPTIMAL x=1 y=0 infeasible=INFEASIBLE");
  }
}
