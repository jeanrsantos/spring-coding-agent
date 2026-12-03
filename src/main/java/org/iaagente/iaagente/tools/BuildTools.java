package org.iaagente.iaagente.tools;

import dev.langchain4j.agent.tool.P;
import dev.langchain4j.agent.tool.Tool;
import org.iaagente.iaagente.config.AgentProperties;
import org.iaagente.iaagente.security.WorkspaceSandboxGuard;
import org.iaagente.iaagente.service.SseService;
import org.iaagente.iaagente.telemetry.ExecutionBudgetGuard;
import org.springframework.stereotype.Component;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.TimeUnit;

@Component
public class BuildTools {

    private static final List<String> BLOCKED_COMMAND_FRAGMENTS = List.of(
            "taskkill",
            "shutdown",
            "reboot",
            "rm -rf /",
            "del /f /s /q",
            "format ",
            "mkfs",
            "chmod 777 /",
            "curl ",
            "wget "
    );

    private final WorkspaceSandboxGuard sandboxGuard;
    private final AgentProperties properties;
    private final SseService sse;
    private final ExecutionBudgetGuard budgetGuard;

    public BuildTools(
            WorkspaceSandboxGuard sandboxGuard,
            AgentProperties properties,
            SseService sse,
            ExecutionBudgetGuard budgetGuard
    ) {
        this.sandboxGuard = sandboxGuard;
        this.properties = properties;
        this.sse = sse;
        this.budgetGuard = budgetGuard;
    }

    @Tool("Runs Maven clean compile in the target directory inside the sandbox to validate code. Returns Maven logs on failure.")
    public String runMavenCompile(
            @P("Root directory of the Maven project (optional; defaults to primary sandbox root)") String directory
    ) {
        Path targetDir;
        try {
            budgetGuard.recordToolCallOrThrow("runMavenCompile");
            targetDir = (directory == null || directory.isBlank())
                    ? sandboxGuard.validateExistingDirectory(sandboxGuard.getDefaultWorkspaceRoot().toString())
                    : sandboxGuard.validateExistingDirectory(directory);
        } catch (ExecutionBudgetGuard.BudgetExceededException e) {
            sse.log("FinOps circuit breaker: " + e.getMessage());
            return "BUDGET LIMIT REACHED: " + e.getMessage();
        } catch (SecurityException e) {
            sse.log("Sandbox blocked Maven build: " + e.getMessage());
            return "BLOCKED BY SANDBOX: " + e.getMessage();
        }

        sse.log("Compiling project in: " + targetDir);
        try {
            boolean isWindows = System.getProperty("os.name").toLowerCase(Locale.ROOT).startsWith("windows");
            String mavenCmd = resolveMavenCommand(targetDir, isWindows);

            ProcessBuilder builder = new ProcessBuilder();
            builder.command(isWindows ? "cmd.exe" : "sh", isWindows ? "/c" : "-c", mavenCmd + " clean compile");
            builder.directory(targetDir.toFile());
            builder.environment().put("JAVA_HOME", System.getProperty("java.home"));
            builder.redirectErrorStream(true);

            Process process = builder.start();
            StringBuilder output = new StringBuilder();

            Thread readerThread = new Thread(() -> {
                try (BufferedReader reader = new BufferedReader(new InputStreamReader(process.getInputStream()))) {
                    String line;
                    while ((line = reader.readLine()) != null) {
                        output.append(line).append("\n");
                    }
                } catch (Exception ignored) {
                }
            });
            readerThread.start();

            int timeoutSeconds = properties.getSandbox().getCommandTimeoutSeconds();
            boolean finished = process.waitFor(timeoutSeconds, TimeUnit.SECONDS);
            readerThread.join(2000);

            if (!finished) {
                process.destroyForcibly();
                sse.log("Maven compilation timed out.");
                return "Compilation exceeded the " + timeoutSeconds + "s timeout and was aborted.";
            }

            int exitCode = process.exitValue();
            if (exitCode == 0) {
                sse.log("Compilation succeeded with zero errors.");
                return "Success: Code compiled cleanly in " + targetDir;
            }

            sse.log("Compilation failed. Returning Maven logs to agent...");
            return budgetGuard.truncateTail("COMPILATION FAILED. Maven logs:\n\n" + output, "runMavenCompile");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return "Compilation interrupted.";
        } catch (Exception e) {
            sse.log("Failed to run compilation: " + e.getMessage());
            return "Internal error running compilation: " + e.getMessage();
        }
    }

    @Tool("Runs a controlled terminal command inside an authorized sandbox directory with a configurable timeout.")
    public String runTerminalCommand(
            @P("Command to execute, e.g., mvn test-compile or npm install") String command,
            @P("Authorized directory where the command will run") String directory
    ) {
        try {
            budgetGuard.recordToolCallOrThrow("runTerminalCommand");
        } catch (ExecutionBudgetGuard.BudgetExceededException e) {
            sse.log("FinOps circuit breaker: " + e.getMessage());
            return "BUDGET LIMIT REACHED: " + e.getMessage();
        }

        if (command == null || command.isBlank()) {
            return "Error: command must not be blank.";
        }

        String commandLower = command.toLowerCase(Locale.ROOT);
        for (String blocked : BLOCKED_COMMAND_FRAGMENTS) {
            if (commandLower.contains(blocked)) {
                sse.log("Command blocked by security policy: " + blocked.trim());
                return "BLOCKED BY SANDBOX: command contains disallowed instruction ('" + blocked.trim() + "').";
            }
        }

        Path targetDir;
        try {
            targetDir = sandboxGuard.validateExistingDirectory(directory);
        } catch (SecurityException e) {
            sse.log("Sandbox blocked terminal command: " + e.getMessage());
            return "BLOCKED BY SANDBOX: " + e.getMessage();
        }

        String sanitizedCommand = command.replace(" 2>&1", "").trim();
        if (sanitizedCommand.contains("npm run build")) {
            sanitizedCommand = sanitizedCommand.replace("npm run build", "npx next build");
        }

        sse.log("Running terminal command: " + sanitizedCommand);

        try {
            boolean isWindows = System.getProperty("os.name").toLowerCase(Locale.ROOT).startsWith("windows");
            ProcessBuilder builder = new ProcessBuilder();
            builder.command(isWindows ? "cmd.exe" : "sh", isWindows ? "/c" : "-c", sanitizedCommand);
            builder.directory(targetDir.toFile());
            builder.environment().put("CI", "true");
            builder.environment().put("NEXT_TELEMETRY_DISABLED", "1");
            builder.redirectErrorStream(true);

            Process process = builder.start();
            LinkedList<String> recentLines = new LinkedList<>();

            Thread readerThread = new Thread(() -> {
                try (BufferedReader reader = new BufferedReader(new InputStreamReader(process.getInputStream()))) {
                    String line;
                    while ((line = reader.readLine()) != null) {
                        synchronized (recentLines) {
                            recentLines.add(line);
                            if (recentLines.size() > 30) {
                                recentLines.removeFirst();
                            }
                        }
                    }
                } catch (Exception ignored) {
                }
            });
            readerThread.start();

            int timeoutSeconds = properties.getSandbox().getCommandTimeoutSeconds();
            boolean finished = process.waitFor(timeoutSeconds, TimeUnit.SECONDS);
            readerThread.join(2000);

            if (!finished) {
                process.destroyForcibly();
                sse.log("Timeout: process terminated.");
                return "Command exceeded the " + timeoutSeconds + "s timeout and was aborted.";
            }

            int exitCode = process.exitValue();
            if (exitCode == 0) {
                sse.log("Command completed successfully.");
            } else {
                sse.log("Command exited with error (code " + exitCode + ").");
            }

            String logSummary;
            synchronized (recentLines) {
                logSummary = String.join("\n", recentLines);
            }
            return budgetGuard.truncateTail(
                    "Command finished (exit code " + exitCode + "). Last output lines:\n" + logSummary,
                    "runTerminalCommand"
            );
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return "Process interrupted by system.";
        } catch (Exception e) {
            String errorMsg = "Error executing command: " + e.getMessage();
            sse.log(errorMsg);
            return errorMsg;
        }
    }

    private String resolveMavenCommand(Path targetDir, boolean isWindows) {
        if (isWindows && Files.exists(targetDir.resolve("mvnw.cmd"))) {
            return "mvnw.cmd";
        }
        if (!isWindows && Files.exists(targetDir.resolve("mvnw"))) {
            return "./mvnw";
        }
        return "mvn";
    }
}
