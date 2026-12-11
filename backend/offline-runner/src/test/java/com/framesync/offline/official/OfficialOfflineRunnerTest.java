package com.framesync.offline.official;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class OfficialOfflineRunnerTest {
  @TempDir Path temporaryDirectory;

  @Test
  void exhaustedTrustedBudgetReturnsUnknownWithoutStartingTheNativeSolver() throws Exception {
    Path input = temporaryDirectory.resolve("input.json");
    Path output = temporaryDirectory.resolve("result.json");
    Files.writeString(input, "{\"teams\":[\"A\",\"B\"]}", StandardCharsets.UTF_8);
    ByteArrayOutputStream diagnostics = new ByteArrayOutputStream();
    int exitCode =
        OfficialOfflineRunner.run(
            new String[] {
              "--input", input.toString(), "--output", output.toString(), "--budget-millis", "1"
            },
            new PrintStream(diagnostics, true, StandardCharsets.UTF_8));
    assertThat(exitCode).isZero();
    assertThat(Files.readString(output, StandardCharsets.UTF_8)).contains("\"status\":\"UNKNOWN\"");
    assertThat(diagnostics.toString(StandardCharsets.UTF_8)).contains("budget_ms=1");
  }

  @Test
  void leavesAnExistingIncumbentUntouchedAndRequiresFreshOutputPath() throws Exception {
    Path input = temporaryDirectory.resolve("input.json");
    Path output = temporaryDirectory.resolve("result.json");
    String previousResult = "{\"status\":\"FEASIBLE\",\"matches\":[{\"round\":1}]}";
    Files.writeString(input, "{\"teams\":[]}", StandardCharsets.UTF_8);
    Files.writeString(output, previousResult, StandardCharsets.UTF_8);
    ByteArrayOutputStream diagnostics = new ByteArrayOutputStream();

    int exitCode =
        OfficialOfflineRunner.run(
            new String[] {"--input", input.toString(), "--output", output.toString()},
            new PrintStream(diagnostics, true, StandardCharsets.UTF_8));

    assertThat(exitCode).isEqualTo(2);
    assertThat(Files.readString(output, StandardCharsets.UTF_8)).isEqualTo(previousResult);
    assertThat(diagnostics.toString(StandardCharsets.UTF_8)).contains("choose a fresh path");
  }
}
