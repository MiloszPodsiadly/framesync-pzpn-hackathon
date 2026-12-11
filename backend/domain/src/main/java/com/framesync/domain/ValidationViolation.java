package com.framesync.domain;

public record ValidationViolation(
    String ruleCode, String message, String fixtureId, String resourceId) {
  public ValidationViolation {
    ruleCode = DomainRules.requireText(ruleCode, "ruleCode");
    message = DomainRules.requireText(message, "message");
  }
}
