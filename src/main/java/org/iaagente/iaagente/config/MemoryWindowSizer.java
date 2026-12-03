package org.iaagente.iaagente.config;

import org.iaagente.iaagente.security.WorkspaceSandboxGuard;
import org.springframework.stereotype.Component;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.stream.Stream;

/**
 * Dynamically sizes the sliding chat-memory window based on the number of valid
 * source/config files in the authorized workspace, bounded by [min, max].
 */
@Component
public class MemoryWindowSizer {

    private final AgentProperties properties;
    private final WorkspaceSandboxGuard sandboxGuard;

    public MemoryWindowSizer(AgentProperties properties, WorkspaceSandboxGuard sandboxGuard) {
        this.properties = properties;
        this.sandboxGuard = sandboxGuard;
    }

    public int computeMaxMessages() {
        AgentProperties.Llm llm = properties.getLlm();
        int maxCap = Math.max(10, llm.getMaxMemoryMessages());
        if (!llm.isDynamicMemoryWindow()) {
            return maxCap;
        }

        int minFloor = Math.min(Math.max(10, llm.getMinMemoryMessages()), maxCap);
        int headroom = Math.max(0, llm.getMemoryHeadroomMessages());
        int fileCount = countWorkspaceFiles(maxCap);
        int sized = Math.max(minFloor, Math.min(maxCap, fileCount + headroom));

        System.out.println("[MEMORY] Dynamic window sized to " + sized
                + " messages (workspace files: " + fileCount + ", range: " + minFloor + "-" + maxCap + ")");
        return sized;
    }

    int countWorkspaceFiles(int limit) {
        int count = 0;
        for (Path root : sandboxGuard.getAllowedRoots()) {
            if (!Files.exists(root) || !Files.isDirectory(root)) {
                continue;
            }
            try (Stream<Path> stream = Files.walk(root)) {
                long found = stream.filter(Files::isRegularFile)
                        .filter(path -> !sandboxGuard.shouldIgnore(root.relativize(path)))
                        .limit(limit - count + 1L)
                        .count();
                count += (int) found;
                if (count > limit) {
                    return count;
                }
            } catch (Exception ignored) {
            }
        }
        return count;
    }
}
