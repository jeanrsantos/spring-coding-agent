package org.iaagente.iaagente.security;

import org.iaagente.iaagente.config.AgentProperties;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

@Component
public class WorkspaceSandboxGuard {

    private static final Pattern SESSION_ID_PATTERN = Pattern.compile("^[a-zA-Z0-9_-]{1,64}$");
    private static final Set<String> SENSITIVE_EXTENSIONS = Set.of(".pem", ".key", ".p12", ".jks", ".pfx");

    private final List<Path> allowedRoots;
    private final Set<String> blockedNamesLower;
    private final Set<String> ignoredDirs;
    private final Path memoryRoot;

    public WorkspaceSandboxGuard(AgentProperties properties) {
        AgentProperties.Sandbox sandbox = properties.getSandbox();

        this.allowedRoots = sandbox.getAllowedPaths().stream()
                .filter(path -> path != null && !path.isBlank())
                .map(path -> Paths.get(path.trim()).toAbsolutePath().normalize())
                .distinct()
                .collect(Collectors.toUnmodifiableList());

        this.blockedNamesLower = sandbox.getBlockedNames().stream()
                .filter(name -> name != null && !name.isBlank())
                .map(name -> name.trim().toLowerCase(Locale.ROOT))
                .collect(Collectors.toUnmodifiableSet());

        this.ignoredDirs = Set.copyOf(sandbox.getIgnoredDirs());
        this.memoryRoot = Paths.get(sandbox.getMemoryDir()).toAbsolutePath().normalize();
    }

    public List<Path> getAllowedRoots() {
        return allowedRoots;
    }

    public Path getDefaultWorkspaceRoot() {
        if (allowedRoots.isEmpty()) {
            throw new SecurityException("No authorized directory configured in agent.sandbox.allowed-paths.");
        }
        return allowedRoots.get(0);
    }

    public Path validatePath(String rawPath) {
        if (rawPath == null || rawPath.isBlank()) {
            throw new SecurityException("Invalid path: path must not be blank.");
        }

        Path candidate = Paths.get(rawPath.trim()).toAbsolutePath().normalize();
        assertWithinAllowedRoots(candidate);
        assertNotSensitive(candidate);

        if (Files.exists(candidate)) {
            try {
                Path realPath = candidate.toRealPath();
                assertRealPathWithinAllowedRoots(realPath);
                assertNotSensitive(realPath);
            } catch (IOException e) {
                throw new SecurityException("Failed to resolve canonical path: " + e.getMessage(), e);
            }
        }

        return candidate;
    }

    public Path validateExistingDirectory(String rawPath) {
        Path validated = validatePath(rawPath);
        if (!Files.exists(validated) || !Files.isDirectory(validated)) {
            throw new SecurityException("Directory not found or invalid inside sandbox: " + validated);
        }
        return validated;
    }

    public String validateSessionId(String sessionId) {
        if (sessionId == null || !SESSION_ID_PATTERN.matcher(sessionId).matches()) {
            throw new IllegalArgumentException(
                    "Invalid sessionId. Use only alphanumeric characters, '_' or '-' (1 to 64 characters)."
            );
        }
        return sessionId;
    }

    public Path resolveMemoryFile(String sessionId) {
        String safeSessionId = validateSessionId(sessionId);
        Path resolved = memoryRoot.resolve(safeSessionId + ".json").toAbsolutePath().normalize();
        if (!resolved.startsWith(memoryRoot)) {
            throw new SecurityException("Access denied outside memory directory.");
        }
        return resolved;
    }

    public Path getMemoryRoot() {
        return memoryRoot;
    }

    public boolean shouldIgnore(Path relativePath) {
        for (int i = 0; i < relativePath.getNameCount(); i++) {
            String segment = relativePath.getName(i).toString();
            if (ignoredDirs.contains(segment) || isSensitiveSegment(segment)) {
                return true;
            }
        }
        return false;
    }

    private void assertWithinAllowedRoots(Path candidate) {
        boolean allowed = allowedRoots.stream().anyMatch(candidate::startsWith);
        if (!allowed) {
            throw new SecurityException(
                    "Sandbox access denied: path '" + candidate + "' is outside authorized directories."
            );
        }
    }

    private void assertRealPathWithinAllowedRoots(Path realCandidate) {
        boolean allowed = allowedRoots.stream().anyMatch(root -> {
            try {
                Path normalizedRoot = Files.exists(root) ? root.toRealPath() : root;
                return realCandidate.startsWith(normalizedRoot);
            } catch (IOException e) {
                return realCandidate.startsWith(root);
            }
        });
        if (!allowed) {
            throw new SecurityException(
                    "Sandbox access denied (resolved real path/symlink outside scope): '" + realCandidate + "'."
            );
        }
    }

    private void assertNotSensitive(Path path) {
        for (int i = 0; i < path.getNameCount(); i++) {
            String segment = path.getName(i).toString();
            if (isSensitiveSegment(segment)) {
                throw new SecurityException(
                        "Sandbox access denied: sensitive file or directory blocked ('" + segment + "')."
                );
            }
        }
    }

    private boolean isSensitiveSegment(String segment) {
        String lower = segment.toLowerCase(Locale.ROOT);
        if (blockedNamesLower.contains(lower)) {
            return true;
        }
        if (lower.startsWith(".env.")) {
            return true;
        }
        for (String ext : SENSITIVE_EXTENSIONS) {
            if (lower.endsWith(ext)) {
                return true;
            }
        }
        return false;
    }
}
