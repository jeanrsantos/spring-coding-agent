package org.iaagente.iaagente.tools;

import org.iaagente.iaagente.config.AgentProperties;
import org.iaagente.iaagente.security.WorkspaceSandboxGuard;
import org.iaagente.iaagente.service.SseService;
import org.iaagente.iaagente.telemetry.ExecutionBudgetGuard;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;

class FileSystemToolsTest {

    @TempDir
    Path tempRoot;

    private Path workspace;
    private FileSystemTools fileSystemTools;

    @BeforeEach
    void setUp() throws Exception {
        workspace = tempRoot.resolve("workspace");
        Files.createDirectories(workspace.resolve("src"));
        Files.createDirectories(workspace.resolve("target"));
        Files.createDirectories(workspace.resolve("node_modules"));

        Files.writeString(workspace.resolve("src/Sample.java"), "public class Sample {\n    int value = 1;\n}\n");
        Files.writeString(workspace.resolve("target/ignored.class"), "binary");
        Files.writeString(workspace.resolve("node_modules/pkg.js"), "ignored");
        Files.writeString(workspace.resolve(".env"), "SECRET=123");

        AgentProperties properties = new AgentProperties();
        properties.getSandbox().setAllowedPaths(List.of(workspace.toString()));
        WorkspaceSandboxGuard guard = new WorkspaceSandboxGuard(properties);
        SseService sse = mock(SseService.class);
        ExecutionBudgetGuard budgetGuard = new ExecutionBudgetGuard(properties);
        budgetGuard.startExecution();

        fileSystemTools = new FileSystemTools(guard, sse, budgetGuard);
    }

    @Test
    @DisplayName("listProjectStructure lists valid files and ignores build artifacts and sensitive files")
    void shouldListProjectStructureIgnoringHeavyAndSensitiveFiles() {
        String output = fileSystemTools.listProjectStructure(workspace.toString());

        assertTrue(output.contains("src/Sample.java"), output);
        assertFalse(output.contains("target/ignored.class"), output);
        assertFalse(output.contains("node_modules/pkg.js"), output);
        assertFalse(output.contains(".env"), output);
    }

    @Test
    @DisplayName("readFile returns numbered lines and handles missing files gracefully")
    void shouldReadFileWithLineNumbers() {
        String output = fileSystemTools.readFile(workspace.resolve("src/Sample.java").toString());
        assertTrue(output.contains("   1 | public class Sample {"), output);
        assertTrue(output.contains("   2 |     int value = 1;"), output);

        String missing = fileSystemTools.readFile(workspace.resolve("src/Missing.java").toString());
        assertTrue(missing.startsWith("File not found:"), missing);
    }

    @Test
    @DisplayName("replaceCodeSnippet applies surgical edits and reports missing snippet cleanly")
    void shouldReplaceCodeSnippetAndHandleMismatch() throws Exception {
        Path sample = workspace.resolve("src/Sample.java");

        String mismatch = fileSystemTools.replaceCodeSnippet(sample.toString(), "int nonExistent = 9;", "int x = 0;");
        assertTrue(mismatch.contains("Snippet not found"), mismatch);

        String success = fileSystemTools.replaceCodeSnippet(sample.toString(), "int value = 1;", "int value = 42;");
        assertTrue(success.startsWith("Success:"), success);
        assertTrue(Files.readString(sample).contains("int value = 42;"));
    }

    @Test
    @DisplayName("createFile creates parent directories and writes content")
    void shouldCreateNestedFile() throws Exception {
        Path nested = workspace.resolve("src/sub/NewFile.java");
        String result = fileSystemTools.createFile(nested.toString(), "class NewFile {}");

        assertTrue(result.startsWith("Success:"), result);
        assertEquals("class NewFile {}", Files.readString(nested));
    }

    @Test
    @DisplayName("appendToFile preserves existing content and rejects missing files")
    void shouldAppendToExistingFileOnly() throws Exception {
        Path missing = workspace.resolve("src/DoesNotExist.txt");
        String missingResult = fileSystemTools.appendToFile(missing.toString(), "line");
        assertTrue(missingResult.startsWith("Error:"), missingResult);

        Path existing = workspace.resolve("src/Sample.java");
        String appendResult = fileSystemTools.appendToFile(existing.toString(), "// appended");
        assertTrue(appendResult.startsWith("Success:"), appendResult);

        String updated = Files.readString(existing);
        assertTrue(updated.contains("public class Sample {"));
        assertTrue(updated.contains("// appended"));
    }

    @Test
    @DisplayName("readFileRange returns only the requested line slice and enforces bounds")
    void shouldReadSpecificLineRange() {
        String slice = fileSystemTools.readFileRange(workspace.resolve("src/Sample.java").toString(), 2, 2);
        assertTrue(slice.contains("   2 |     int value = 1;"), slice);
        assertFalse(slice.contains("   1 | public class Sample {"), slice);

        String outOfBounds = fileSystemTools.readFileRange(workspace.resolve("src/Sample.java").toString(), 50, 60);
        assertTrue(outOfBounds.contains("exceeds file length"), outOfBounds);
    }
}
