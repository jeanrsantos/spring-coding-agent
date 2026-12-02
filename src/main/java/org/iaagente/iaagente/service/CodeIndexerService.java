package org.iaagente.iaagente.service;

import dev.langchain4j.data.document.Document;
import dev.langchain4j.data.document.Metadata;
import dev.langchain4j.data.document.splitter.DocumentSplitters;
import dev.langchain4j.data.segment.TextSegment;
import dev.langchain4j.model.embedding.EmbeddingModel;
import dev.langchain4j.store.embedding.EmbeddingStore;
import dev.langchain4j.store.embedding.EmbeddingStoreIngestor;
import jakarta.annotation.PostConstruct;
import org.iaagente.iaagente.security.WorkspaceSandboxGuard;
import org.springframework.stereotype.Service;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

@Service
public class CodeIndexerService {

    private final EmbeddingStore<TextSegment> embeddingStore;
    private final EmbeddingModel embeddingModel;
    private final WorkspaceSandboxGuard sandboxGuard;

    public CodeIndexerService(
            EmbeddingStore<TextSegment> embeddingStore,
            EmbeddingModel embeddingModel,
            WorkspaceSandboxGuard sandboxGuard
    ) {
        this.embeddingStore = embeddingStore;
        this.embeddingModel = embeddingModel;
        this.sandboxGuard = sandboxGuard;
    }

    @PostConstruct
    public void indexProject() {
        List<Document> documents = new ArrayList<>();

        for (Path root : sandboxGuard.getAllowedRoots()) {
            if (!Files.exists(root) || !Files.isDirectory(root)) {
                System.out.println("Configured indexing directory not found (skipped): " + root);
                continue;
            }

            try (Stream<Path> stream = Files.walk(root)) {
                stream.filter(Files::isRegularFile)
                        .filter(path -> !sandboxGuard.shouldIgnore(root.relativize(path)))
                        .filter(path -> path.toString().endsWith(".java"))
                        .forEach(path -> {
                            try {
                                String content = Files.readString(path);
                                if (!content.isBlank()) {
                                    Metadata metadata = Metadata.from("file_path", path.toString());
                                    documents.add(Document.from(content, metadata));
                                }
                            } catch (Exception ignored) {
                            }
                        });
            } catch (Exception e) {
                System.err.println("Error walking directory for indexing '" + root + "': " + e.getMessage());
            }
        }

        if (documents.isEmpty()) {
            System.out.println("No .java files found in authorized directories for local RAG indexing.");
            return;
        }

        EmbeddingStoreIngestor ingestor = EmbeddingStoreIngestor.builder()
                .documentSplitter(DocumentSplitters.recursive(500, 50))
                .embeddingModel(embeddingModel)
                .embeddingStore(embeddingStore)
                .build();

        ingestor.ingest(documents);
        System.out.println("Indexing complete: " + documents.size() + " Java file(s) indexed into local RAG.");
    }
}
