package org.iaagente.iaagente.tools;

import dev.langchain4j.agent.tool.P;
import dev.langchain4j.agent.tool.Tool;
import org.iaagente.iaagente.security.WorkspaceSandboxGuard;
import org.iaagente.iaagente.service.SseService;
import org.springframework.stereotype.Component;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.Stream;

@Component
public class FileSystemTools {

    private final WorkspaceSandboxGuard sandboxGuard;
    private final SseService sse;

    public FileSystemTools(WorkspaceSandboxGuard sandboxGuard, SseService sse) {
        this.sandboxGuard = sandboxGuard;
        this.sse = sse;
    }

    @Tool("Lists all files in an authorized directory to understand the project structure, automatically ignoring build artifacts and sensitive files.")
    public String listProjectStructure(@P("Absolute or relative path to the target directory") String directory) {
        try {
            Path rootPath = sandboxGuard.validateExistingDirectory(directory);
            try (Stream<Path> stream = Files.walk(rootPath)) {
                String structure = stream.filter(Files::isRegularFile)
                        .filter(path -> !sandboxGuard.shouldIgnore(rootPath.relativize(path)))
                        .map(path -> rootPath.relativize(path).toString().replace("\\", "/"))
                        .sorted()
                        .collect(Collectors.joining("\n"));
                return structure.isEmpty() ? "No valid files found." : structure;
            }
        } catch (SecurityException e) {
            sse.log("Sandbox blocked directory listing: " + e.getMessage());
            return "BLOCKED BY SANDBOX: " + e.getMessage();
        } catch (Exception e) {
            return "Failed to list files: " + e.getMessage();
        }
    }

    @Tool("Reads the full source code of a file inside the sandbox, returning numbered lines.")
    public String readFile(@P("File path") String filePath) {
        try {
            Path path = sandboxGuard.validatePath(filePath);
            if (!Files.exists(path) || !Files.isRegularFile(path)) {
                return "File not found: " + path;
            }
            List<String> lines = Files.readAllLines(path);
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < lines.size(); i++) {
                sb.append(String.format("%4d | %s\n", i + 1, lines.get(i)));
            }
            return sb.toString();
        } catch (SecurityException e) {
            sse.log("Sandbox blocked file read: " + e.getMessage());
            return "BLOCKED BY SANDBOX: " + e.getMessage();
        } catch (Exception e) {
            return "Failed to read file: " + e.getMessage();
        }
    }

    @Tool("Replaces a specific snippet of code inside an existing file within the sandbox.")
    public String replaceCodeSnippet(
            @P("File path") String filePath,
            @P("Exact existing snippet to replace") String oldSnippet,
            @P("New replacement snippet") String newSnippet
    ) {
        try {
            Path path = sandboxGuard.validatePath(filePath);

            if (!Files.exists(path)) {
                String errorLog = String.format("File not found: %s", path);
                sse.log(errorLog);
                return errorLog;
            }

            String content = Files.readString(path).replace("\r\n", "\n");
            String normalizedOld = oldSnippet.replace("\r\n", "\n");

            if (!content.contains(normalizedOld)) {
                sse.log(String.format("Snippet not found in: %s. Requesting re-read...", path));
                return String.format(
                        "ERROR: Snippet not found in '%s'. Call 'readFile' on '%s' to inspect the exact lines before retrying.",
                        path, path
                );
            }

            Files.writeString(path, content.replace(normalizedOld, newSnippet));
            sse.log(String.format("Applied edit successfully to: %s", path));
            return String.format("Success: Snippet replaced in '%s'.", path);
        } catch (SecurityException e) {
            sse.log("Sandbox blocked file edit: " + e.getMessage());
            return "BLOCKED BY SANDBOX: " + e.getMessage();
        } catch (Exception e) {
            String errorMsg = String.format("Failed to update file '%s': %s", filePath, e.getMessage());
            sse.log(errorMsg);
            return errorMsg;
        }
    }

    @Tool("Creates a new file inside the sandbox. Do not use for editing existing files.")
    public String createFile(
            @P("File path") String filePath,
            @P("File content") String content
    ) {
        try {
            Path path = sandboxGuard.validatePath(filePath);
            sse.log("Creating new file: " + path);

            if (path.getParent() != null) {
                Files.createDirectories(path.getParent());
            }

            Files.writeString(path, content);
            sse.log("File created successfully: " + path);
            return "Success: File created at " + path;
        } catch (SecurityException e) {
            sse.log("Sandbox blocked file creation: " + e.getMessage());
            return "BLOCKED BY SANDBOX: " + e.getMessage();
        } catch (Exception e) {
            sse.log("Failed to create file: " + e.getMessage());
            return "Error creating file: " + e.getMessage();
        }
    }

    @Tool("Appends content to the end of an existing file inside the sandbox without overwriting prior content.")
    public String appendToFile(
            @P("File path") String filePath,
            @P("Content to append") String additionalContent
    ) {
        try {
            Path path = sandboxGuard.validatePath(filePath);
            sse.log("Appending content to file: " + path);

            if (!Files.exists(path)) {
                return "Error: File does not exist. Use 'createFile' to create it first.";
            }

            Files.writeString(path, "\n" + additionalContent + "\n", StandardOpenOption.APPEND);
            return "Success: Content safely appended to " + path;
        } catch (SecurityException e) {
            sse.log("Sandbox blocked file append: " + e.getMessage());
            return "BLOCKED BY SANDBOX: " + e.getMessage();
        } catch (Exception e) {
            return "Error appending to file: " + e.getMessage();
        }
    }
}
