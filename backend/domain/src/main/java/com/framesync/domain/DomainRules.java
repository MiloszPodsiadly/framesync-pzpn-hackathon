package com.framesync.domain;

import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;

final class DomainRules {
  private DomainRules() {}

  static String requireText(String value, String field) {
    Objects.requireNonNull(value, field);
    if (value.isBlank()) {
      throw new IllegalArgumentException(field + " must not be blank");
    }
    return value;
  }

  static <T, K> List<T> immutableUnique(List<T> values, Function<T, K> key, String field) {
    Objects.requireNonNull(values, field);
    List<T> copy = List.copyOf(values);
    Set<K> keys = new HashSet<>();
    for (T value : copy) {
      Objects.requireNonNull(value, field + " item");
      if (!keys.add(key.apply(value))) {
        throw new IllegalArgumentException(
            field + " contains duplicate identity: " + key.apply(value));
      }
    }
    return copy;
  }
}
