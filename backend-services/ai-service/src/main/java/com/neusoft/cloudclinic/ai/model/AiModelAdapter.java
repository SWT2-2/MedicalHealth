package com.neusoft.cloudclinic.ai.model;

import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import org.springframework.ai.tool.ToolCallback;

public interface AiModelAdapter {

    AiModelResult generate(AiModelRequest request);

    AiModelResult generateWithTools(AiModelRequest request, List<ToolCallback> toolCallbacks,
            Map<String, Object> toolContext);

    default AiModelResult stream(AiModelRequest request, Consumer<String> chunkConsumer) {
        AiModelResult result = generate(request);
        Object streamFinal = result.result().get("streamFinal");
        String text = streamFinal == null ? result.result().toString() : streamFinal.toString();
        if (!text.isBlank()) {
            chunkConsumer.accept(text);
        }
        return result;
    }
}
