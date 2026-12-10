package com.framesync.bootstrap.api.v1;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;

class OpenApiContractTest {
  @Test
  void documentsEveryImplementedVersionedEndpointAndRequestLimits() throws IOException {
    Path contract = Path.of(System.getProperty("framesync.openapi.contract"));
    String openApi = Files.readString(contract);

    assertThat(openApi)
        .contains("openapi: 3.1.0")
        .contains("/api/v1/competitions:")
        .contains("/api/v1/competition-seasons:")
        .contains("/api/v1/competition-seasons/{competitionSeasonId}/planning-input:")
        .contains("/api/v1/competition-seasons/{competitionSeasonId}/schedules:")
        .contains("/api/v1/schedules/generate:")
        .contains("/api/v1/schedules/{scheduleId}:")
        .contains("maxItems: 32")
        .contains("GenerateScheduleResponse:")
        .contains("scheduleCreated: true")
        .contains("scheduleCreated: false")
        .contains("INFEASIBLE")
        .contains("UNKNOWN")
        .contains("application/problem+json")
        .contains("solverDurationMillis");
  }
}
