package org.iaagente.iaagente.tools;

import dev.langchain4j.agent.tool.P;
import dev.langchain4j.agent.tool.Tool;
import org.springframework.stereotype.Component;

/**
 * Strictly read-only facade over FileSystemTools used by PLAN mode
 * to enforce Least Privilege tool binding at runtime.
 */
@Component
public class ReadOnlyFileTools {

    private final FileSystemTools delegate;

    public ReadOnlyFileTools(FileSystemTools delegate) {
        this.delegate = delegate;
    }

    @Tool("Lists all files in an authorized directory to understand the project structure, automatically ignoring build artifacts and sensitive files.")
    public String listProjectStructure(@P("Absolute or relative path to the target directory") String directory) {
        return delegate.listProjectStructure(directory);
    }

    @Tool("Reads the full source code of a file inside the sandbox, returning numbered lines.")
    public String readFile(@P("File path") String filePath) {
        return delegate.readFile(filePath);
    }

    @Tool("Reads a specific inclusive 1-based line range of a file inside the sandbox.")
    public String readFileRange(
            @P("File path") String filePath,
            @P("1-based start line (inclusive)") int startLine,
            @P("1-based end line (inclusive)") int endLine
    ) {
        return delegate.readFileRange(filePath, startLine, endLine);
    }
}
