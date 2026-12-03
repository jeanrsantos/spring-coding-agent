package org.iaagente.iaagente.agent;

import org.iaagente.iaagente.config.AgentProperties;
import org.iaagente.iaagente.security.WorkspaceSandboxGuard;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.core.io.DefaultResourceLoader;

import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class PromptComposerTest {

    @TempDir
    Path tempRoot;

    @Test
    @DisplayName("composeSystemMessage combines core prompt, java-spring profile, and authorized sandbox paths")
    void shouldComposeJavaSpringSystemPrompt() {
        AgentProperties properties = new AgentProperties();
        properties.getPrompt().setProfile("java-spring");
        properties.getSandbox().setAllowedPaths(List.of(tempRoot.toString()));

        PromptComposer composer = new PromptComposer(
                properties,
                new WorkspaceSandboxGuard(properties),
                new DefaultResourceLoader()
        );

        String prompt = composer.composeSystemMessage();

        assertTrue(prompt.contains("EXPLORATION & SCOPE BOUNDARIES"));
        assertTrue(prompt.contains("TECHNICAL PROFILE: JAVA / SPRING BOOT"));
        assertTrue(prompt.contains("AUTHORIZED SANDBOX SCOPE"));
        assertTrue(prompt.contains(tempRoot.toAbsolutePath().normalize().toString()));
    }

    @Test
    @DisplayName("composeSystemMessage supports switching to general-dev profile")
    void shouldComposeGeneralDevSystemPrompt() {
        AgentProperties properties = new AgentProperties();
        properties.getPrompt().setProfile("general-dev");
        properties.getSandbox().setAllowedPaths(List.of(tempRoot.toString()));

        PromptComposer composer = new PromptComposer(
                properties,
                new WorkspaceSandboxGuard(properties),
                new DefaultResourceLoader()
        );

        String prompt = composer.composeSystemMessage();
        assertTrue(prompt.contains("TECHNICAL PROFILE: GENERAL SOFTWARE ENGINEERING"));
    }

    @Test
    @DisplayName("composeSystemMessage fails fast when configured profile does not exist")
    void shouldFailWhenProfileNotFound() {
        AgentProperties properties = new AgentProperties();
        properties.getPrompt().setProfile("non-existent-profile");
        properties.getSandbox().setAllowedPaths(List.of(tempRoot.toString()));

        PromptComposer composer = new PromptComposer(
                properties,
                new WorkspaceSandboxGuard(properties),
                new DefaultResourceLoader()
        );

        IllegalStateException ex = assertThrows(IllegalStateException.class, composer::composeSystemMessage);
        assertTrue(ex.getMessage().contains("Prompt resource not found"));
    }

    @Test
    @DisplayName("composeSystemMessage injects phase directives for PLAN, CODE, and TEST modes")
    void shouldInjectPhaseDirectivesPerMode() {
        AgentProperties properties = new AgentProperties();
        properties.getSandbox().setAllowedPaths(List.of(tempRoot.toString()));

        PromptComposer composer = new PromptComposer(
                properties,
                new WorkspaceSandboxGuard(properties),
                new DefaultResourceLoader()
        );

        assertTrue(composer.composeSystemMessage(AgentMode.PLAN).contains("ACTIVE EXECUTION MODE: PLAN (READ-ONLY)"));
        assertTrue(composer.composeSystemMessage(AgentMode.CODE).contains("ACTIVE EXECUTION MODE: CODE (IMPLEMENTATION)"));
        assertTrue(composer.composeSystemMessage(AgentMode.TEST).contains("ACTIVE EXECUTION MODE: TEST (VERIFICATION)"));
        assertEquals(AgentMode.AUTO, AgentMode.parseOrDefault(null));
        assertEquals(AgentMode.PLAN, AgentMode.parseOrDefault("plan"));
        assertThrows(IllegalArgumentException.class, () -> AgentMode.parseOrDefault("UNKNOWN_MODE"));
    }
}
