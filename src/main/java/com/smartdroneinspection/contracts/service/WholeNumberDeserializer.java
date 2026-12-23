package com.smartdroneinspection.contracts.service;

import tools.jackson.core.JsonParser;
import tools.jackson.core.JsonToken;
import tools.jackson.databind.DeserializationContext;
import tools.jackson.databind.ValueDeserializer;

/** Prevent JSON floating-point amounts from being silently truncated to whole VND. */
public final class WholeNumberDeserializer extends ValueDeserializer<Long> {
  @Override
  public Long getAbsentValue(DeserializationContext context) {
    return 0L;
  }

  @Override
  public Long deserialize(JsonParser input, DeserializationContext context) {
    if (!input.hasToken(JsonToken.VALUE_NUMBER_INT))
      return context.reportInputMismatch(Long.class, "Expected a whole number");
    return input.getLongValue();
  }
}
