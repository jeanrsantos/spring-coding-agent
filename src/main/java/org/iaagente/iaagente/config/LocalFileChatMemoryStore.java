package org.iaagente.iaagente.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import dev.langchain4j.data.message.ChatMessage;
import dev.langchain4j.data.message.ChatMessageDeserializer;
import dev.langchain4j.data.message.ChatMessageSerializer;
import dev.langchain4j.store.memory.chat.ChatMemoryStore;
import org.iaagente.iaagente.security.WorkspaceSandboxGuard;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

@Component
public class LocalFileChatMemoryStore implements ChatMemoryStore {

    private final WorkspaceSandboxGuard sandboxGuard;
    private final ObjectMapper objectMapper;

    public LocalFileChatMemoryStore(WorkspaceSandboxGuard sandboxGuard) {
        this.sandboxGuard = sandboxGuard;
        this.objectMapper = new ObjectMapper();
        try {
            Files.createDirectories(sandboxGuard.getMemoryRoot());
        } catch (IOException e) {
            throw new IllegalStateException("Failed to create memory directory: " + sandboxGuard.getMemoryRoot(), e);
        }
    }

    @Override
    public List<ChatMessage> getMessages(Object memoryId) {
        Path path = resolvePath(memoryId);
        if (Files.exists(path)) {
            try {
                String json = Files.readString(path);
                return ChatMessageDeserializer.messagesFromJson(json);
            } catch (Exception e) {
                System.err.println("Failed to load chat memory: " + e.getMessage());
            }
        }
        return new ArrayList<>();
    }

    @Override
    public void updateMessages(Object memoryId, List<ChatMessage> messages) {
        Path path = resolvePath(memoryId);
        try {
            Files.createDirectories(path.getParent());
            String compactJson = ChatMessageSerializer.messagesToJson(messages);
            Object jsonObject = objectMapper.readValue(compactJson, Object.class);
            String formattedJson = objectMapper.writerWithDefaultPrettyPrinter().writeValueAsString(jsonObject);
            Files.writeString(path, formattedJson);
        } catch (Exception e) {
            System.err.println("Failed to save chat memory: " + e.getMessage());
        }
    }

    @Override
    public void deleteMessages(Object memoryId) {
        Path path = resolvePath(memoryId);
        try {
            Files.deleteIfExists(path);
        } catch (Exception e) {
            System.err.println("Failed to delete chat memory: " + e.getMessage());
        }
    }

    private Path resolvePath(Object memoryId) {
        String id = memoryId == null ? null : memoryId.toString();
        return sandboxGuard.resolveMemoryFile(id);
    }
}
