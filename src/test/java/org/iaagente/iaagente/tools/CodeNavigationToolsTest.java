package org.iaagente.iaagente.tools;

import dev.langchain4j.data.embedding.Embedding;
import dev.langchain4j.data.segment.TextSegment;
import dev.langchain4j.model.embedding.EmbeddingModel;
import dev.langchain4j.model.output.Response;
import dev.langchain4j.store.embedding.EmbeddingMatch;
import dev.langchain4j.store.embedding.EmbeddingStore;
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
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class CodeNavigationToolsTest {

    @TempDir
    Path tempRoot;

    private Path workspace;
    private EmbeddingStore<TextSegment> embeddingStore;
    private EmbeddingModel embeddingModel;
    private CodeNavigationTools navigationTools;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() throws Exception {
        workspace = tempRoot.resolve("workspace");
        Files.createDirectories(workspace.resolve("src"));
        Files.createDirectories(workspace.resolve("target"));

        Files.writeString(workspace.resolve("src/OrderService.java"), """
                package demo;
                public class OrderService {
                    public String createOrder(String sku, int quantity) {
                        return sku + ":" + quantity;
                    }
                    private void validate(String sku) {}
                }
                """);
        Files.writeString(workspace.resolve("src/EmptyClass.java"), "package demo; public class EmptyClass {}");
        Files.writeString(workspace.resolve("target/OrderService.java"), "createOrder inside target");
        Files.writeString(workspace.resolve(".env"), "createOrder=secret");

        AgentProperties properties = new AgentProperties();
        properties.getSandbox().setAllowedPaths(List.of(workspace.toString()));
        WorkspaceSandboxGuard guard = new WorkspaceSandboxGuard(properties);

        embeddingStore = mock(EmbeddingStore.class);
        embeddingModel = mock(EmbeddingModel.class);
        SseService sse = mock(SseService.class);
        ExecutionBudgetGuard budgetGuard = new ExecutionBudgetGuard(properties);
        budgetGuard.startExecution();

        navigationTools = new CodeNavigationTools(embeddingStore, embeddingModel, guard, sse, budgetGuard);
    }

    @Test
    @DisplayName("listClassMethods parses Java AST and returns method signatures")
    void shouldListMethodSignaturesViaAst() {
        String output = navigationTools.listClassMethods(workspace.resolve("src/OrderService.java").toString());

        assertTrue(output.contains("public String createOrder(String sku, int quantity)"), output);
        assertTrue(output.contains("private void validate(String sku)"), output);

        String empty = navigationTools.listClassMethods(workspace.resolve("src/EmptyClass.java").toString());
        assertTrue(empty.contains("no explicit methods"), empty);
    }

    @Test
    @DisplayName("listClassMethods blocks Java files outside sandbox")
    void shouldBlockAstOutsideSandbox() throws Exception {
        Path outside = tempRoot.resolve("Outside.java");
        Files.writeString(outside, "public class Outside { void secret() {} }");

        String output = navigationTools.listClassMethods(outside.toString());
        assertTrue(output.startsWith("BLOCKED BY SANDBOX"), output);
    }

    @Test
    @DisplayName("searchExactText finds matches inside workspace and ignores target and .env")
    void shouldSearchExactTextSafely() {
        String result = navigationTools.searchExactText("createOrder");

        assertTrue(result.contains("OrderService.java"), result);
        assertFalse(result.contains("target"), result);
        assertFalse(result.contains(".env"), result);

        assertTrue(navigationTools.searchExactText("   ").startsWith("Error:"));
        assertTrue(navigationTools.searchExactText("nonExistentTokenXYZ").contains("not found"));
    }

    @Test
    @DisplayName("searchCodeByIntent returns formatted RAG matches and handles empty results")
    @SuppressWarnings("deprecation")
    void shouldSearchCodeByIntentUsingEmbeddings() {
        Embedding fakeEmbedding = Embedding.from(new float[]{0.1f, 0.2f});
        when(embeddingModel.embed("create order")).thenReturn(Response.from(fakeEmbedding));

        EmbeddingMatch<TextSegment> match = new EmbeddingMatch<>(
                0.912, "id-1", fakeEmbedding, TextSegment.from("public String createOrder(String sku, int quantity)")
        );
        when(embeddingStore.findRelevant(eq(fakeEmbedding), eq(3), eq(0.7))).thenReturn(List.of(match));

        String output = navigationTools.searchCodeByIntent("create order");
        assertTrue(output.contains("Relevant snippets:"), output);
        assertTrue(output.contains("createOrder"), output);

        when(embeddingStore.findRelevant(eq(fakeEmbedding), eq(3), eq(0.7))).thenReturn(List.of());
        String emptyOutput = navigationTools.searchCodeByIntent("create order");
        assertTrue(emptyOutput.contains("No relevant code snippets found"), emptyOutput);
    }
}
