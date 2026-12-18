package com.neusoft.cloudclinic.ai.model;

import static org.mockito.Mockito.mock;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.neusoft.cloudclinic.ai.config.DeepSeekAiProperties;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.beans.factory.ObjectProvider;

/**
 * Test-only factory that builds the real {@link DeepSeekSpringAiModelAdapter} on top of a mocked
 * {@link ChatModel}. The mocked model still runs the genuine Spring AI
 * {@code DefaultToolCallingManager} tool-calling loop, so tool callbacks are executed for real.
 */
public final class ToolCallingTestAdapters {

    private ToolCallingTestAdapters() {
    }

    public static AiModelAdapter adapter(ChatModel chatModel, ObjectMapper objectMapper) {
        DeepSeekAiProperties properties = new DeepSeekAiProperties();
        properties.setEnabled(true);
        properties.setApiKey("test-api-key");
        properties.setBaseUrl("https://example.invalid");
        properties.setModel("deepseek-chat");
        properties.setTemperature(0.2);
        properties.setMaxTokens(1600);
        return new DeepSeekSpringAiModelAdapter(boundary(), properties, objectMapper, chatModel);
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static SpringAiBoundary boundary() {
        ObjectProvider<ChatClient.Builder> chatClientBuilder = mock(ObjectProvider.class);
        ObjectProvider<EmbeddingModel> embeddingModel = mock(ObjectProvider.class);
        ObjectProvider<VectorStore> vectorStore = mock(ObjectProvider.class);
        return new SpringAiBoundary(chatClientBuilder, embeddingModel, vectorStore);
    }
}