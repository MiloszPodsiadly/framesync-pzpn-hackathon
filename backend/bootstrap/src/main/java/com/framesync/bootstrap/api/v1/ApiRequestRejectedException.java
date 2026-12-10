package com.framesync.bootstrap.api.v1;

public final class ApiRequestRejectedException extends RuntimeException {
  private final String code;

  public ApiRequestRejectedException(String code, String message) {
    super(message);
    this.code = code;
  }

  public String code() {
    return code;
  }
}
