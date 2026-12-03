package org.iaagente.iaagente.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.iaagente.iaagente.telemetry.AgentActivityEvent;
import org.springframework.stereotype.Service;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

@Service
public class SseService {

    private final Map<String, SseEmitter> emitters = new ConcurrentHashMap<>();
    private final ObjectMapper objectMapper = new ObjectMapper();
    private static final ThreadLocal<String> contextId = new InheritableThreadLocal<>();

    public static void setContextId(String id) {
        contextId.set(id);
    }

    public static void clearContext() {
        contextId.remove();
    }

    public SseEmitter subscribe(String id) {
        SseEmitter emitter = new SseEmitter(0L);
        emitters.put(id, emitter);

        emitter.onCompletion(() -> emitters.remove(id));
        emitter.onTimeout(() -> emitters.remove(id));
        emitter.onError(e -> emitters.remove(id));

        return emitter;
    }

    public void log(String message) {
        String id = contextId.get();
        if (id != null) {
            SseEmitter emitter = emitters.get(id);
            if (emitter != null) {
                try {
                    emitter.send(message);
                    System.out.println("[SSE SENT][" + id + "] " + message);
                } catch (IOException e) {
                    System.out.println("[SSE ERROR][" + id + "] " + e.getMessage());
                    emitter.completeWithError(e);
                    emitters.remove(id);
                }
            } else {
                System.out.println("[SSE PENDING CLIENT][" + id + "] " + message);
            }
        } else {
            System.out.println("[AGENT LOG] " + message);
        }
    }

    public void emitEvent(AgentActivityEvent event) {
        if (event == null) {
            return;
        }
        try {
            log("[EVENT]" + objectMapper.writeValueAsString(event));
        } catch (Exception e) {
            System.err.println("[SSE EVENT SERIALIZE ERROR] " + e.getMessage());
        }
    }

    public void complete(String id) {
        SseEmitter emitter = emitters.get(id);
        if (emitter != null) {
            emitter.complete();
            emitters.remove(id);
        }
    }
}
