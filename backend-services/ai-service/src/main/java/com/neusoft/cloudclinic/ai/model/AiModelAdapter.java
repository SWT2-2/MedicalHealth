package com.neusoft.cloudclinic.ai.model;

import java.util.function.Consumer;

public interface AiModelAdapter {

    AiModelResult generate(AiModelRequest request);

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
