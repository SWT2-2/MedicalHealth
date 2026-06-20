package com.neusoft.cloudclinic.ai.model;

import java.util.Map;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.prompt.PromptTemplate;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.stereotype.Component;

@Component
public class SpringAiBoundary {

    private final ChatClient.Builder chatClientBuilder;
    private final EmbeddingModel embeddingModel;
    private final VectorStore vectorStore;

    public SpringAiBoundary(
            org.springframework.beans.factory.ObjectProvider<ChatClient.Builder> chatClientBuilder,
            org.springframework.beans.factory.ObjectProvider<EmbeddingModel> embeddingModel,
            org.springframework.beans.factory.ObjectProvider<VectorStore> vectorStore) {
        this.chatClientBuilder = chatClientBuilder.getIfAvailable();
        this.embeddingModel = embeddingModel.getIfAvailable();
        this.vectorStore = vectorStore.getIfAvailable();
    }

    public String renderPrompt(String template, Map<String, Object> variables) {
        return new PromptTemplate(template).render(variables == null ? Map.of() : variables);
    }

    public Map<String, Object> metadata(String adapterName) {
        return Map.of(
                "adapter", adapterName,
                "chatClient", chatClientBuilder == null ? "Spring AI ChatClient.Builder not configured; mock adapter active" : "Spring AI ChatClient.Builder configured",
                "promptTemplate", PromptTemplate.class.getName(),
                "embeddingModel", embeddingModel == null ? "Spring AI EmbeddingModel not configured; mock embedding active" : embeddingModel.getClass().getName(),
                "vectorStore", vectorStore == null ? "Spring AI VectorStore not configured; mock vector store active" : vectorStore.getClass().getName());
    }
}
