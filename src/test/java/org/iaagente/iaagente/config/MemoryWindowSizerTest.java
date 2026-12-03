package org.iaagente.iaagente.config;

import org.iaagente.iaagente.security.WorkspaceSandboxGuard;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class MemoryWindowSizerTest {

    @TempDir
    Path tempRoot;

    @Test
    @DisplayName("scales memory window dynamically between min floor, medium workspace, and max ceiling")
    void shouldSizeMemoryWindowDynamically() throws Exception {
        Path workspace = tempRoot.resolve("ws");
        Files.createDirectories(workspace.resolve("src"));
        Files.createDirectories(workspace.resolve("target"));
        // Ignored artifacts must not inflate the window
        for (int i = 0; i < 20; i++) {
            Files.writeString(workspace.resolve("target/ignored" + i + ".class"), "x");
        }
        for (int i = 0; i < 3; i++) {
            Files.writeString(workspace.resolve("src/File" + i + ".java"), "class File" + i + " {}");
        }

        AgentProperties properties = new AgentProperties();
        properties.getSandbox().setAllowedPaths(List.of(workspace.toString()));
        properties.getLlm().setDynamicMemoryWindow(true);
        properties.getLlm().setMinMemoryMessages(40);
        properties.getLlm().setMaxMemoryMessages(90);
        properties.getLlm().setMemoryHeadroomMessages(35);

        MemoryWindowSizer sizer = new MemoryWindowSizer(properties, new WorkspaceSandboxGuard(properties));

        // 3 files + 35 = 38 -> clamped to min floor 40
        assertEquals(40, sizer.computeMaxMessages());

        // Add 22 more files (25 total) -> 25 + 35 = 60
        for (int i = 3; i < 25; i++) {
            Files.writeString(workspace.resolve("src/File" + i + ".java"), "class File" + i + " {}");
        }
        assertEquals(60, sizer.computeMaxMessages());

        // Add 80 more files (105 total) -> clamped to max ceiling 90
        for (int i = 25; i < 105; i++) {
            Files.writeString(workspace.resolve("src/File" + i + ".java"), "class File" + i + " {}");
        }
        assertEquals(90, sizer.computeMaxMessages());
    }

    @Test
    @DisplayName("uses static maxMemoryMessages when dynamicMemoryWindow is disabled")
    void shouldRespectStaticWindowWhenDisabled() {
        AgentProperties properties = new AgentProperties();
        properties.getSandbox().setAllowedPaths(List.of(tempRoot.toString()));
        properties.getLlm().setDynamicMemoryWindow(false);
        properties.getLlm().setMaxMemoryMessages(55);

        MemoryWindowSizer sizer = new MemoryWindowSizer(properties, new WorkspaceSandboxGuard(properties));
        assertEquals(55, sizer.computeMaxMessages());
    }
}
