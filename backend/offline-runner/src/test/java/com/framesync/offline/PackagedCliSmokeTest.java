package com.framesync.offline;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class PackagedCliSmokeTest {
  private final ObjectMapper objectMapper = new ObjectMapper();

  @Test
  void installedDistributionSolvesAndValidatesFeasibleLocalInput(@TempDir Path workingDirectory)
      throws Exception {
    ProcessResult process = runPackagedCli(workingDirectory, "feasible-eight-team.local.json");
    JsonNode response = objectMapper.readTree(process.stdout());

    assertThat(process.exitCode()).isZero();
    assertThat(response.path("protocolVersion").intValue()).isEqualTo(1);
    assertThat(response.path("status").asText()).isIn("OPTIMAL", "FEASIBLE");
    assertThat(response.path("assignments").size()).isEqualTo(28);
    assertThat(response.path("validation").path("valid").booleanValue()).isTrue();
    assertThat(process.stderr()).contains("serialization_ms=").contains("total_elapsed_ms=");
  }

  @Test
  void installedDistributionProvesTheLocalContradictionWithoutAssignments(
      @TempDir Path workingDirectory) throws Exception {
    ProcessResult process = runPackagedCli(workingDirectory, "infeasible-page-five.local.json");
    JsonNode response = objectMapper.readTree(process.stdout());

    assertThat(process.exitCode()).isZero();
    assertThat(response.path("status").asText()).isEqualTo("INFEASIBLE");
    assertThat(response.path("reason").asText()).isEqualTo("COMPLETE_MODEL_INFEASIBLE");
    assertThat(response.path("assignments")).isEmpty();
    assertThat(response.path("validation").isNull()).isTrue();
    assertThat(process.stderr()).contains("exit=0").contains("total_elapsed_ms=");
  }

  private static ProcessResult runPackagedCli(Path workingDirectory, String inputFile)
      throws IOException, InterruptedException {
    Path distribution = Path.of(requiredProperty("framesync.offline.distribution"));
    Path project = Path.of(requiredProperty("framesync.offline.project"));
    Path executable =
        Path.of(System.getProperty("java.home"), "bin", isWindows() ? "java.exe" : "java");
    Path classpath = distribution.resolve("lib").resolve("*");
    Path input = project.resolve("examples/offline").resolve(inputFile);
    ProcessBuilder builder =
        new ProcessBuilder(
            executable.toString(),
            "-cp",
            classpath.toString(),
            "com.framesync.offline.OfflineRunner",
            "--input",
            input.toString());
    builder.directory(workingDirectory.toFile());
    Process process = builder.start();
    if (!process.waitFor(90, TimeUnit.SECONDS)) {
      process.destroyForcibly();
      throw new AssertionError("Packaged offline CLI exceeded its local smoke-test timeout");
    }
    return new ProcessResult(
        process.exitValue(),
        new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8),
        new String(process.getErrorStream().readAllBytes(), StandardCharsets.UTF_8));
  }

  private static String requiredProperty(String name) {
    String value = System.getProperty(name);
    if (value == null || value.isBlank()) {
      throw new IllegalStateException("Missing Gradle test property: " + name);
    }
    return value;
  }

  private static boolean isWindows() {
    return System.getProperty("os.name").toLowerCase(java.util.Locale.ROOT).contains("win");
  }

  private record ProcessResult(int exitCode, String stdout, String stderr) {}
}
