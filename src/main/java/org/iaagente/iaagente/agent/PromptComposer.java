package org.iaagente.iaagente.agent;

import org.iaagente.iaagente.config.AgentProperties;
import org.iaagente.iaagente.security.WorkspaceSandboxGuard;
import org.springframework.core.io.Resource;
import org.springframework.core.io.ResourceLoader;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.stream.Collectors;

@Component
public class PromptComposer {

    private final AgentProperties properties;
    private final WorkspaceSandboxGuard sandboxGuard;
    private final ResourceLoader resourceLoader;

    public PromptComposer(
            AgentProperties properties,
            WorkspaceSandboxGuard sandboxGuard,
            ResourceLoader resourceLoader
    ) {
        this.properties = properties;
        this.sandboxGuard = sandboxGuard;
        this.resourceLoader = resourceLoader;
    }

    public String composeSystemMessage() {
        String corePrompt = loadResource(properties.getPrompt().getCoreResource());
        String profileLocation = resolveProfileLocation(properties.getPrompt().getProfile());
        String profilePrompt = loadResource(profileLocation);

        String allowedRootsSection = sandboxGuard.getAllowedRoots().stream()
                .map(Path::toString)
                .map(path -> "- " + path)
                .collect(Collectors.joining("\n"));

        return corePrompt.trim()
                + "\n\n"
                + profilePrompt.trim()
                + "\n\n=== AUTHORIZED SANDBOX SCOPE ===\n"
                + "The only directories allowed by the execution sandbox are:\n"
                + (allowedRootsSection.isBlank() ? "- (no directories configured)" : allowedRootsSection)
                + "\nAny attempt to access paths outside these directories or sensitive files will be deterministically blocked.";
    }

    private String resolveProfileLocation(String profileName) {
        String safeProfile = (profileName == null || profileName.isBlank())
                ? "general-dev"
                : profileName.trim().replaceAll("[^a-zA-Z0-9_-]", "");

        String basePath = properties.getPrompt().getProfilesBasePath();
        if (!basePath.endsWith("/")) {
            basePath = basePath + "/";
        }
        return basePath + safeProfile + ".md";
    }

    private String loadResource(String location) {
        Resource resource = resourceLoader.getResource(location);
        if (!resource.exists()) {
            throw new IllegalStateException("Prompt resource not found: " + location);
        }
        try (var inputStream = resource.getInputStream()) {
            return new String(inputStream.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new IllegalStateException("Failed to load prompt resource: " + location, e);
        }
    }
}
