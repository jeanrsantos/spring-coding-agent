package org.iaagente.iaagente.tools;

import dev.langchain4j.agent.tool.P;
import dev.langchain4j.agent.tool.Tool;
import org.iaagente.iaagente.config.AgentProperties;
import org.iaagente.iaagente.security.WorkspaceSandboxGuard;
import org.iaagente.iaagente.service.SseService;
import org.iaagente.iaagente.telemetry.AgentActivityEvent;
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
            if (isWindows) {
                builder.command("cmd.exe", "/c", "chcp 65001 >nul && " + mavenCmd + " clean compile");
            } else {
                builder.command("sh", "-c", mavenCmd + " clean compile");
            }
            builder.directory(targetDir.toFile());
            injectJavaEnvironment(builder);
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
            String previewOut = budgetGuard.truncateTail(output.toString(), "runMavenCompile");
            sse.emitEvent(AgentActivityEvent.commandEvent(
                    "BUILD", "mvn clean compile (" + targetDir.getFileName() + ")", targetDir.toString(), exitCode, previewOut
            ));
            if (exitCode == 0) {
                sse.log("Compilation succeeded with zero errors.");
                return "Success: Code compiled cleanly in " + targetDir;
            }

            sse.log("Compilation failed. Returning Maven logs to agent...");
            return "COMPILATION FAILED. Maven logs:\n\n" + previewOut;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return "Compilation interrupted.";
        } catch (Exception e) {
            sse.log("Failed to run compilation: " + e.getMessage());
            return "Internal error running compilation: " + e.getMessage();
        }
    }

    @Tool("Runs Maven unit/integration tests inside the sandbox with optional -Dtest filter (replaces raw shell 'mvn test | tail').")
    public String runMavenTests(
            @P("Root directory of the Maven project (optional; defaults to primary sandbox root)") String directory,
            @P("Optional Maven -Dtest filter (e.g., ProductServiceTest or empty for all tests)") String testFilter
    ) {
        Path targetDir;
        try {
            budgetGuard.recordToolCallOrThrow("runMavenTests");
            targetDir = (directory == null || directory.isBlank())
                    ? sandboxGuard.validateExistingDirectory(sandboxGuard.getDefaultWorkspaceRoot().toString())
                    : sandboxGuard.validateExistingDirectory(directory);
        } catch (ExecutionBudgetGuard.BudgetExceededException e) {
            sse.log("FinOps circuit breaker: " + e.getMessage());
            return "BUDGET LIMIT REACHED: " + e.getMessage();
        } catch (SecurityException e) {
            sse.log("Sandbox blocked Maven tests: " + e.getMessage());
            return "BLOCKED BY SANDBOX: " + e.getMessage();
        }

        String filterArg = "";
        if (testFilter != null && !testFilter.isBlank()) {
            String trimmed = testFilter.trim();
            if (!trimmed.matches("^[a-zA-Z0-9_.*#,-]+$")) {
                return "BLOCKED BY SANDBOX: invalid testFilter '" + trimmed + "'.";
            }
            filterArg = " -Dtest=" + trimmed;
        }

        sse.log("Running Maven tests in: " + targetDir + (filterArg.isEmpty() ? "" : " (" + filterArg.trim() + ")"));
        try {
            boolean isWindows = System.getProperty("os.name").toLowerCase(Locale.ROOT).startsWith("windows");
            String mavenCmd = resolveMavenCommand(targetDir, isWindows);
            String fullCmd = mavenCmd + " -B" + filterArg + " test";

            ProcessBuilder builder = new ProcessBuilder();
            if (isWindows) {
                builder.command("cmd.exe", "/c", "chcp 65001 >nul && " + fullCmd);
            } else {
                builder.command("sh", "-c", fullCmd);
            }
            builder.directory(targetDir.toFile());
            injectJavaEnvironment(builder);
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
                sse.log("Maven test execution timed out.");
                return "Test execution exceeded the " + timeoutSeconds + "s timeout and was aborted.";
            }

            int exitCode = process.exitValue();
            String tailOutput = budgetGuard.truncateTail(output.toString(), "runMavenTests");
            String label = "mvn test" + (filterArg.isEmpty() ? "" : filterArg);
            sse.emitEvent(AgentActivityEvent.commandEvent("BUILD", label, targetDir.toString(), exitCode, tailOutput));

            if (exitCode == 0) {
                sse.log("Maven tests passed successfully.");
                return "Success: Maven tests passed.\n\n" + tailOutput;
            }
            sse.log("Maven tests failed. Returning diagnostic tail to agent...");
            return "TESTS FAILED. Maven test logs:\n\n" + tailOutput;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return "Test execution interrupted.";
        } catch (Exception e) {
            sse.log("Failed to run Maven tests: " + e.getMessage());
            return "Internal error running Maven tests: " + e.getMessage();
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
        boolean isWindows = System.getProperty("os.name").toLowerCase(Locale.ROOT).startsWith("windows");
        sanitizedCommand = rewriteMavenInvocation(sanitizedCommand, targetDir, isWindows);

        sse.log("Running terminal command: " + sanitizedCommand);

        try {
            ProcessBuilder builder = new ProcessBuilder();
            if (isWindows) {
                builder.command("cmd.exe", "/c", "chcp 65001 >nul && " + sanitizedCommand);
            } else {
                builder.command("sh", "-c", sanitizedCommand);
            }
            builder.directory(targetDir.toFile());
            injectJavaEnvironment(builder);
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
            String shortCmd = command.length() > 72 ? command.substring(0, 72) + "..." : command;
            sse.emitEvent(AgentActivityEvent.commandEvent(
                    "COMMAND", shortCmd, targetDir.toString(), exitCode, logSummary
            ));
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

    private String rewriteMavenInvocation(String command, Path targetDir, boolean isWindows) {
        String trimmed = command.trim();
        if (trimmed.equals("mvn") || trimmed.startsWith("mvn ")) {
            String rest = trimmed.length() > 3 ? trimmed.substring(3) : "";
            return resolveMavenCommand(targetDir, isWindows) + rest;
        }
        if (trimmed.equals("./mvnw") || trimmed.startsWith("./mvnw ")) {
            String rest = trimmed.length() > 6 ? trimmed.substring(6) : "";
            return resolveMavenCommand(targetDir, isWindows) + rest;
        }
        if (trimmed.equals("mvnw.cmd") || trimmed.startsWith("mvnw.cmd ")) {
            String rest = trimmed.length() > 8 ? trimmed.substring(8) : "";
            return resolveMavenCommand(targetDir, isWindows) + rest;
        }
        return command;
    }

    private String resolveMavenCommand(Path targetDir, boolean isWindows) {
        String wrapperName = isWindows ? "mvnw.cmd" : "mvnw";
        if (Files.exists(targetDir.resolve(wrapperName))) {
            return isWindows ? "mvnw.cmd" : "./mvnw";
        }
        Path hostWrapper = Path.of(wrapperName).toAbsolutePath().normalize();
        if (Files.exists(hostWrapper)) {
            return "\"" + hostWrapper + "\"";
        }
        return "mvn";
    }

    private void injectJavaEnvironment(ProcessBuilder builder) {
        String javaHome = System.getProperty("java.home");
        if (javaHome == null || javaHome.isBlank()) {
            return;
        }
        builder.environment().put("JAVA_HOME", javaHome);
        String javaBin = Path.of(javaHome, "bin").toString();
        String pathSeparator = System.getProperty("path.separator");

        String pathKey = builder.environment().keySet().stream()
                .filter(k -> k.equalsIgnoreCase("PATH"))
                .findFirst()
                .orElse("PATH");
        String existingPath = builder.environment().getOrDefault(pathKey, "");
        if (!existingPath.contains(javaBin)) {
            builder.environment().put(pathKey, javaBin + pathSeparator + existingPath);
        }
    }
}
