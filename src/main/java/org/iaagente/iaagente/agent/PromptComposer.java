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
        return composeSystemMessage(AgentMode.AUTO);
    }

    public String composeSystemMessage(AgentMode mode) {
        AgentMode effectiveMode = mode == null ? AgentMode.AUTO : mode;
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
                + phaseDirective(effectiveMode)
                + "\n\n=== AUTHORIZED SANDBOX SCOPE ===\n"
                + "The only directories allowed by the execution sandbox are:\n"
                + (allowedRootsSection.isBlank() ? "- (no directories configured)" : allowedRootsSection)
                + "\nAny attempt to access paths outside these directories or sensitive files will be deterministically blocked.";
    }

    private String phaseDirective(AgentMode mode) {
        return switch (mode) {
            case PLAN, PIPELINE -> "\n\n=== ACTIVE EXECUTION MODE: STAGE 1 — PLAN (READ-ONLY) ===\n"
                    + "- You are running in strict READ-ONLY planning mode; write, build, and shell tools are disabled.\n"
                    + "- Inspect only the production files in `src/main/` needed to understand the request (skip `src/test/` files during planning) and produce a concise, actionable implementation plan listing exact target files, changes, and 'Recommended maxToolCalls: N'.";
            case CODE -> "\n\n=== ACTIVE EXECUTION MODE: STAGE 2 — CODE (IMPLEMENTATION) ===\n"
                    + "- Focus strictly on implementing the production source code changes described in the approved plan and verifying compilation via `runMavenCompile`.\n"
                    + "- Do NOT write unit/integration tests in this phase; tests will run automatically in Stage 3 (TEST).\n"
                    + "- Return a concise list of all created/modified files and key class/method signatures for Stage 3.";
            case TEST -> "\n\n=== ACTIVE EXECUTION MODE: STAGE 3 — TEST (VERIFICATION) ===\n"
                    + "- Focus strictly on writing or updating unit/integration tests for the files implemented in Stage 2 and validating them with `runMavenTests`.\n"
                    + "- Avoid modifying production code unless a genuine bug is exposed by a failing test.";
            case AUTO, PIPELINE_RUN -> "";
        };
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
