package org.iaagente.iaagente.tools;

import com.github.javaparser.StaticJavaParser;
import com.github.javaparser.ast.CompilationUnit;
import com.github.javaparser.ast.body.MethodDeclaration;
import dev.langchain4j.agent.tool.P;
import dev.langchain4j.agent.tool.Tool;
import dev.langchain4j.data.segment.TextSegment;
import dev.langchain4j.model.embedding.EmbeddingModel;
import dev.langchain4j.store.embedding.EmbeddingMatch;
import dev.langchain4j.store.embedding.EmbeddingStore;
import org.iaagente.iaagente.security.WorkspaceSandboxGuard;
import org.iaagente.iaagente.service.SseService;
import org.iaagente.iaagente.telemetry.AgentActivityEvent;
import org.iaagente.iaagente.telemetry.ExecutionBudgetGuard;
import org.springframework.stereotype.Component;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.Stream;

@Component
public class CodeNavigationTools {

    private static final String SEARCHABLE_EXTENSIONS_REGEX = ".*\\.(html|css|js|jsx|ts|tsx|java|xml|yml|yaml|properties|md|json)$";

    private final EmbeddingStore<TextSegment> embeddingStore;
    private final EmbeddingModel embeddingModel;
    private final WorkspaceSandboxGuard sandboxGuard;
    private final SseService sse;
    private final ExecutionBudgetGuard budgetGuard;

    public CodeNavigationTools(
            EmbeddingStore<TextSegment> embeddingStore,
            EmbeddingModel embeddingModel,
            WorkspaceSandboxGuard sandboxGuard,
            SseService sse,
            ExecutionBudgetGuard budgetGuard
    ) {
        this.embeddingStore = embeddingStore;
        this.embeddingModel = embeddingModel;
        this.sandboxGuard = sandboxGuard;
        this.sse = sse;
        this.budgetGuard = budgetGuard;
    }

    @Tool("Searches code snippets semantically based on intent or business rule using local RAG embeddings.")
    public String searchCodeByIntent(@P("Semantic description of what you are looking for") String intent) {
        try {
            budgetGuard.recordToolCallOrThrow("searchCodeByIntent");
            var embedding = embeddingModel.embed(intent).content();
            List<EmbeddingMatch<TextSegment>> matches = embeddingStore.findRelevant(embedding, 3, 0.7);

            if (matches.isEmpty()) {
                return "No relevant code snippets found.";
            }

            StringBuilder sb = new StringBuilder("Relevant snippets:\n");
            for (var match : matches) {
                sb.append("Score: ").append(String.format("%.3f", match.score())).append("\n")
                        .append(match.embedded().text()).append("\n---\n");
            }
            return budgetGuard.truncateOutput(sb.toString(), "searchCodeByIntent");
        } catch (ExecutionBudgetGuard.BudgetExceededException e) {
            sse.log("FinOps circuit breaker: " + e.getMessage());
            return "BUDGET LIMIT REACHED: " + e.getMessage();
        } catch (Exception e) {
            return "Semantic search error: " + e.getMessage();
        }
    }

    @Tool("Searches for an exact text string across authorized sandbox files when semantic search is not enough.")
    public String searchExactText(@P("Exact text to search for") String query) {
        try {
            budgetGuard.recordToolCallOrThrow("searchExactText");
        } catch (ExecutionBudgetGuard.BudgetExceededException e) {
            sse.log("FinOps circuit breaker: " + e.getMessage());
            return "BUDGET LIMIT REACHED: " + e.getMessage();
        }

        if (query == null || query.isBlank()) {
            return "Error: provide a non-empty query string.";
        }

        sse.log("Searching exact text in sandbox: '" + query + "'...");
        StringBuilder result = new StringBuilder();

        for (Path rootPath : sandboxGuard.getAllowedRoots()) {
            if (!Files.exists(rootPath) || !Files.isDirectory(rootPath)) {
                continue;
            }
            try (Stream<Path> stream = Files.walk(rootPath)) {
                stream.filter(Files::isRegularFile)
                        .filter(p -> !sandboxGuard.shouldIgnore(rootPath.relativize(p)))
                        .filter(p -> p.toString().matches(SEARCHABLE_EXTENSIONS_REGEX))
                        .forEach(p -> {
                            try {
                                if (Files.readString(p).contains(query)) {
                                    result.append("Found in: ").append(p).append("\n");
                                }
                            } catch (Exception ignored) {
                            }
                        });
            } catch (Exception ignored) {
            }
        }

        return result.length() > 0
                ? budgetGuard.truncateOutput(result.toString(), "searchExactText")
                : "Text not found in authorized directories.";
    }

    @Tool("Parses a Java file's AST inside the sandbox and returns only its method signatures.")
    public String listClassMethods(@P("Path to the Java source file") String filePath) {
        try {
            budgetGuard.recordToolCallOrThrow("listClassMethods");
            Path path = sandboxGuard.validatePath(filePath);
            if (!Files.exists(path) || !Files.isRegularFile(path)) {
                return "File not found: " + path;
            }
            CompilationUnit cu = StaticJavaParser.parse(path);
            List<String> methods = cu.findAll(MethodDeclaration.class).stream()
                    .map(MethodDeclaration::getDeclarationAsString)
                    .collect(Collectors.toList());
            if (methods.isEmpty()) {
                return "The class contains no explicit methods.";
            }
            String result = "Methods found in " + path + ":\n" + String.join("\n", methods);
            sse.emitEvent(AgentActivityEvent.infoEvent("SEARCH", "Inspected AST", path.getFileName().toString(), path.toString()));
            return budgetGuard.truncateOutput(result, "listClassMethods");
        } catch (ExecutionBudgetGuard.BudgetExceededException e) {
            sse.log("FinOps circuit breaker: " + e.getMessage());
            return "BUDGET LIMIT REACHED: " + e.getMessage();
        } catch (SecurityException e) {
            sse.log("Sandbox blocked AST analysis: " + e.getMessage());
            return "BLOCKED BY SANDBOX: " + e.getMessage();
        } catch (Exception e) {
            return "Failed to parse Java AST: " + e.getMessage();
        }
    }
}
