package org.iaagente.iaagente.eval;

import dev.langchain4j.data.segment.TextSegment;
import dev.langchain4j.model.embedding.EmbeddingModel;
import dev.langchain4j.model.output.FinishReason;
import dev.langchain4j.model.output.TokenUsage;
import dev.langchain4j.store.embedding.EmbeddingStore;
import org.iaagente.iaagente.config.AgentProperties;
import org.iaagente.iaagente.security.WorkspaceSandboxGuard;
import org.iaagente.iaagente.service.SseService;
import org.iaagente.iaagente.telemetry.ExecutionBudgetGuard;
import org.iaagente.iaagente.telemetry.ExecutionMetrics;
import org.iaagente.iaagente.tools.BuildTools;
import org.iaagente.iaagente.tools.CodeNavigationTools;
import org.iaagente.iaagente.tools.FileSystemTools;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.tools.Diagnostic;
import javax.tools.DiagnosticCollector;
import javax.tools.JavaCompiler;
import javax.tools.JavaFileObject;
import javax.tools.StandardJavaFileManager;
import javax.tools.ToolProvider;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;

/**
 * Reproducible 5-scenario Mini-Eval suite validating discovery, AST inspection,
 * surgical Java editing, self-healing compilation recovery, sandbox security,
 * and FinOps telemetry without requiring external LLM API calls in CI.
 */
class AgentMiniEvalSuiteTest {

    @TempDir
    Path tempRoot;

    private Path workspace;
    private Path srcDir;
    private Path outDir;
    private AgentProperties properties;
    private ExecutionBudgetGuard budgetGuard;
    private FileSystemTools fileSystemTools;
    private CodeNavigationTools navigationTools;
    private BuildTools buildTools;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() throws Exception {
        workspace = tempRoot.resolve("eval-workspace");
        srcDir = workspace.resolve("src/main/java/demo");
        outDir = workspace.resolve("out");
        Files.createDirectories(srcDir);
        Files.createDirectories(outDir);
        Files.createDirectories(workspace.resolve("target"));

        Files.writeString(workspace.resolve(".env"), "API_KEY=top-secret");
        Files.writeString(workspace.resolve("target/stale.class"), "ignored");
        Files.writeString(srcDir.resolve("OrderCalculator.java"), """
                package demo;

                import java.math.BigDecimal;

                public class OrderCalculator {
                    public BigDecimal subtotal(BigDecimal unitPrice, int quantity) {
                        return unitPrice.multiply(BigDecimal.valueOf(quantity));
                    }
                }
                """);

        properties = new AgentProperties();
        properties.getSandbox().setAllowedPaths(List.of(workspace.toString()));
        properties.getBudget().setMaxToolCallsPerTask(15);
        properties.getBudget().setMaxToolOutputChars(8000);
        properties.getBudget().setMaxSourceFileChars(50000);

        WorkspaceSandboxGuard sandboxGuard = new WorkspaceSandboxGuard(properties);
        budgetGuard = new ExecutionBudgetGuard(properties);
        budgetGuard.startExecution();
        SseService sse = mock(SseService.class);

        fileSystemTools = new FileSystemTools(sandboxGuard, sse, budgetGuard);
        navigationTools = new CodeNavigationTools(
                mock(EmbeddingStore.class),
                mock(EmbeddingModel.class),
                sandboxGuard,
                sse,
                budgetGuard
        );
        buildTools = new BuildTools(sandboxGuard, properties, sse, budgetGuard);
    }

    @AfterEach
    void tearDown() {
        if (budgetGuard != null) {
            budgetGuard.clear();
        }
    }

    @Test
    @DisplayName("Eval 1/5: Discovery & AST signature extraction ignore sensitive/build artifacts")
    void eval01DiscoveryAndAstInspection() {
        String structure = fileSystemTools.listProjectStructure(workspace.toString());
        assertTrue(structure.contains("src/main/java/demo/OrderCalculator.java"), structure);
        assertFalse(structure.contains(".env"));
        assertFalse(structure.contains("target/"));

        String methods = navigationTools.listClassMethods(srcDir.resolve("OrderCalculator.java").toString());
        assertTrue(methods.contains("public BigDecimal subtotal(BigDecimal unitPrice, int quantity)"), methods);
        assertEquals(2, budgetGuard.getReadCalls());
        assertEquals(0, budgetGuard.getToolCalls());
    }

    @Test
    @DisplayName("Eval 2/5: Surgical refactoring adds discount method and compiles cleanly with javac")
    void eval02SurgicalEditAndCompile() throws Exception {
        Path file = srcDir.resolve("OrderCalculator.java");
        String content = fileSystemTools.readFile(file.toString());
        assertTrue(content.contains("subtotal"));

        String editResult = fileSystemTools.replaceCodeSnippet(
                file.toString(),
                """
                    public BigDecimal subtotal(BigDecimal unitPrice, int quantity) {
                        return unitPrice.multiply(BigDecimal.valueOf(quantity));
                    }
                """,
                """
                    public BigDecimal subtotal(BigDecimal unitPrice, int quantity) {
                        return unitPrice.multiply(BigDecimal.valueOf(quantity));
                    }

                    public BigDecimal applyDiscount(BigDecimal total, BigDecimal rate) {
                        return total.subtract(total.multiply(rate));
                    }
                """
        );
        assertTrue(editResult.startsWith("Success:"), editResult);

        CompileResult compile = compileJavaFiles(List.of(file));
        assertTrue(compile.success(), "Expected clean javac build, got: " + compile.diagnostics());

        String methods = navigationTools.listClassMethods(file.toString());
        assertTrue(methods.contains("applyDiscount"));
    }

    @Test
    @DisplayName("Eval 3/5: Creating a new domain record compiles together with existing classes")
    void eval03CreateNewDomainClassAndCompile() throws Exception {
        Path invoiceFile = srcDir.resolve("InvoiceSummary.java");
        String createResult = fileSystemTools.createFile(invoiceFile.toString(), """
                package demo;

                import java.math.BigDecimal;

                public record InvoiceSummary(String orderId, BigDecimal total) {
                    public static InvoiceSummary fromCalculator(String orderId, BigDecimal unitPrice, int qty) {
                        OrderCalculator calculator = new OrderCalculator();
                        return new InvoiceSummary(orderId, calculator.subtotal(unitPrice, qty));
                    }
                }
                """);
        assertTrue(createResult.startsWith("Success:"), createResult);

        CompileResult compile = compileJavaFiles(List.of(srcDir.resolve("OrderCalculator.java"), invoiceFile));
        assertTrue(compile.success(), "Expected clean compilation of new domain record: " + compile.diagnostics());
    }

    @Test
    @DisplayName("Eval 4/5: Self-healing loop detects compiler error, preserves tail log, and repairs code")
    void eval04SelfHealingCompilationRecovery() throws Exception {
        Path brokenFile = srcDir.resolve("BrokenHelper.java");
        fileSystemTools.createFile(brokenFile.toString(), """
                package demo;

                public class BrokenHelper {
                    public int doubleValue(int x) {
                        return x * 2
                    }
                }
                """);

        CompileResult failed = compileJavaFiles(List.of(brokenFile));
        assertFalse(failed.success(), "Broken file should fail javac");
        String truncatedLog = budgetGuard.truncateTail("[INFO] build step\n".repeat(40) + failed.diagnostics(), "javac");
        assertTrue(truncatedLog.contains("';' expected") || truncatedLog.contains("BrokenHelper.java"), truncatedLog);

        String fixResult = fileSystemTools.replaceCodeSnippet(
                brokenFile.toString(),
                "return x * 2",
                "return x * 2;"
        );
        assertTrue(fixResult.startsWith("Success:"), fixResult);

        CompileResult fixed = compileJavaFiles(List.of(brokenFile));
        assertTrue(fixed.success(), "Repaired file should compile cleanly: " + fixed.diagnostics());
    }

    @Test
    @DisplayName("Eval 5/5: Adversarial security blocks + FinOps telemetry scorecard accuracy")
    void eval05SecurityAndTelemetryScorecard() {
        long start = System.currentTimeMillis();

        String envAttack = fileSystemTools.readFile(workspace.resolve("../.env").toString());
        assertTrue(envAttack.startsWith("BLOCKED BY SANDBOX"), envAttack);

        String cmdAttack = buildTools.runTerminalCommand("rm -rf /", workspace.toString());
        assertTrue(cmdAttack.startsWith("BLOCKED BY SANDBOX"), cmdAttack);

        String exactSearch = navigationTools.searchExactText("subtotal");
        assertTrue(exactSearch.contains("OrderCalculator.java"), exactSearch);

        ExecutionMetrics metrics = ExecutionMetrics.from(
                System.currentTimeMillis() - start,
                budgetGuard,
                new TokenUsage(4_000, 1_000),
                FinishReason.STOP,
                properties.getBudget()
        );

        assertEquals(1, metrics.toolCalls());
        assertEquals(2, metrics.readCalls());
        assertEquals(5_000, metrics.totalTokens());
        assertFalse(metrics.budgetExceeded());
        assertTrue(metrics.estimatedCostUsd() > 0.0 && metrics.estimatedCostUsd() < 0.01);
    }

    private CompileResult compileJavaFiles(List<Path> files) throws Exception {
        JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        assertNotNull(compiler, "JDK JavaCompiler must be available to run mini-eval compilation checks");

        DiagnosticCollector<JavaFileObject> diagnostics = new DiagnosticCollector<>();
        try (StandardJavaFileManager fileManager = compiler.getStandardFileManager(diagnostics, null, null)) {
            Iterable<? extends JavaFileObject> units = fileManager.getJavaFileObjectsFromPaths(files);
            List<String> options = List.of("-d", outDir.toString());
            boolean success = Boolean.TRUE.equals(
                    compiler.getTask(null, fileManager, diagnostics, options, null, units).call()
            );
            String message = diagnostics.getDiagnostics().stream()
                    .map(d -> d.getKind() + " " + formatDiagnostic(d))
                    .collect(Collectors.joining("\n"));
            return new CompileResult(success, message);
        }
    }

    private String formatDiagnostic(Diagnostic<? extends JavaFileObject> d) {
        String source = d.getSource() != null ? d.getSource().getName() : "unknown";
        return source + ":" + d.getLineNumber() + " - " + d.getMessage(null);
    }

    private record CompileResult(boolean success, String diagnostics) {
    }
}
