package com.framesync.scheduling;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;

import org.junit.jupiter.api.Test;

class CpSatNativeRuntimeTest {
  @Test
  void loadsNativeLibrariesAndSolvesFeasibleAndInfeasibleModels() {
    assertDoesNotThrow(CpSatNativeRuntimeCheck::verify);
  }
}
