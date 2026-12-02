package org.iaagente.iaagente.agent;

import dev.langchain4j.service.MemoryId;
import dev.langchain4j.service.UserMessage;
import dev.langchain4j.service.V;

public interface CodeAgent {

    @UserMessage("{{user_input}}")
    String executeTask(@MemoryId String sessionId, @V("user_input") String prompt);
}
