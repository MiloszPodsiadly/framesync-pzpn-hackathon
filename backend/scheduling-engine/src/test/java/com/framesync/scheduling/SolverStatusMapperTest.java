package com.framesync.scheduling;

import static org.assertj.core.api.Assertions.assertThat;

import com.framesync.domain.SolverStatus;
import com.google.ortools.sat.CpSolverStatus;
import org.junit.jupiter.api.Test;

class SolverStatusMapperTest {
  @Test
  void mapsEveryCpSatOutcomeWithoutTreatingUnknownAsInfeasible() {
    assertThat(SolverStatusMapper.from(CpSolverStatus.OPTIMAL)).isEqualTo(SolverStatus.OPTIMAL);
    assertThat(SolverStatusMapper.from(CpSolverStatus.FEASIBLE)).isEqualTo(SolverStatus.FEASIBLE);
    assertThat(SolverStatusMapper.from(CpSolverStatus.INFEASIBLE))
        .isEqualTo(SolverStatus.INFEASIBLE);
    assertThat(SolverStatusMapper.from(CpSolverStatus.UNKNOWN)).isEqualTo(SolverStatus.UNKNOWN);
    assertThat(SolverStatusMapper.from(CpSolverStatus.MODEL_INVALID))
        .isEqualTo(SolverStatus.MODEL_INVALID);
    assertThat(SolverStatusMapper.from(CpSolverStatus.UNKNOWN).hasSolution()).isFalse();
    assertThat(SolverStatusMapper.from(CpSolverStatus.INFEASIBLE).hasSolution()).isFalse();
  }
}
