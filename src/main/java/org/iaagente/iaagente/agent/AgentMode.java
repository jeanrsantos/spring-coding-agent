package org.iaagente.iaagente.agent;

import java.util.Locale;

public enum AgentMode {
    AUTO,
    PLAN,
    CODE,
    TEST;

    public static AgentMode parseOrDefault(String rawMode) {
        if (rawMode == null || rawMode.isBlank()) {
            return AUTO;
        }
        try {
            return AgentMode.valueOf(rawMode.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException(
                    "Invalid mode '" + rawMode + "'. Allowed values: AUTO, PLAN, CODE, TEST."
            );
        }
    }
}
