package org.iaagente.iaagente.telemetry;

public record AgentActivityEvent(
        String type,
        String action,
        String target,
        String path,
        int addedLines,
        int removedLines,
        Integer exitCode,
        String output
) {
    public static AgentActivityEvent fileEvent(
            String type,
            String action,
            String target,
            String path,
            int addedLines,
            int removedLines
    ) {
        return new AgentActivityEvent(type, action, target, path, addedLines, removedLines, null, null);
    }

    public static AgentActivityEvent commandEvent(
            String type,
            String target,
            String path,
            int exitCode,
            String output
    ) {
        return new AgentActivityEvent(type, "Ran", target, path, 0, 0, exitCode, output);
    }

    public static AgentActivityEvent infoEvent(String type, String action, String target, String path) {
        return new AgentActivityEvent(type, action, target, path, 0, 0, null, null);
    }
}
