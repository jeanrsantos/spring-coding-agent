package org.iaagente.iaagente.config;

import dev.langchain4j.data.segment.TextSegment;
import dev.langchain4j.memory.chat.ChatMemoryProvider;
import dev.langchain4j.memory.chat.MessageWindowChatMemory;
import dev.langchain4j.model.chat.ChatLanguageModel;
import dev.langchain4j.model.embedding.AllMiniLmL6V2EmbeddingModel;
import dev.langchain4j.model.embedding.EmbeddingModel;
import dev.langchain4j.model.openai.OpenAiChatModel;
import dev.langchain4j.service.AiServices;
import dev.langchain4j.store.embedding.EmbeddingStore;
import dev.langchain4j.store.embedding.inmemory.InMemoryEmbeddingStore;
import org.iaagente.iaagente.agent.CodeAgent;
import org.iaagente.iaagente.agent.PromptComposer;
import org.iaagente.iaagente.tools.BuildTools;
import org.iaagente.iaagente.tools.CodeNavigationTools;
import org.iaagente.iaagente.tools.FileSystemTools;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Duration;

@Configuration
public class AiConfig {

    private final LocalFileChatMemoryStore memoryStore;
    private final AgentProperties properties;
    private final MemoryWindowSizer memoryWindowSizer;

    public AiConfig(
            LocalFileChatMemoryStore memoryStore,
            AgentProperties properties,
            MemoryWindowSizer memoryWindowSizer
    ) {
        this.memoryStore = memoryStore;
        this.properties = properties;
        this.memoryWindowSizer = memoryWindowSizer;
    }

    @Bean
    public ChatLanguageModel chatLanguageModel() {
        AgentProperties.Llm llm = properties.getLlm();
        return OpenAiChatModel.builder()
                .baseUrl(llm.getBaseUrl())
                .apiKey(llm.getApiKey())
                .modelName(llm.getModelName())
                .temperature(llm.getTemperature())
                .timeout(Duration.ofSeconds(llm.getTimeoutSeconds()))
                .logRequests(llm.isLogRequests())
                .logResponses(llm.isLogResponses())
                .maxRetries(llm.getMaxRetries())
                .build();
    }

    @Bean
    public ChatMemoryProvider chatMemoryProvider() {
        return memoryId -> MessageWindowChatMemory.builder()
                .id(memoryId)
                .maxMessages(memoryWindowSizer.computeMaxMessages())
                .chatMemoryStore(memoryStore)
                .build();
    }

    @Bean
    public CodeAgent codeAgent(
            ChatLanguageModel chatLanguageModel,
            ChatMemoryProvider chatMemoryProvider,
            PromptComposer promptComposer,
            FileSystemTools fileSystemTools,
            CodeNavigationTools codeNavigationTools,
            BuildTools buildTools
    ) {
        return AiServices.builder(CodeAgent.class)
                .chatLanguageModel(chatLanguageModel)
                .chatMemoryProvider(chatMemoryProvider)
                .systemMessageProvider(memoryId -> promptComposer.composeSystemMessage())
                .tools(fileSystemTools, codeNavigationTools, buildTools)
                .build();
    }

    @Bean
    public EmbeddingModel embeddingModel() {
        return new AllMiniLmL6V2EmbeddingModel();
    }

    @Bean
    public EmbeddingStore<TextSegment> embeddingStore() {
        return new InMemoryEmbeddingStore<>();
    }
}
