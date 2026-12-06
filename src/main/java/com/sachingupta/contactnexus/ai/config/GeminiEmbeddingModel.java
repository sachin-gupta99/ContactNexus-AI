package com.sachingupta.contactnexus.ai.config;

import com.google.genai.types.EmbedContentConfig;
import com.google.genai.types.EmbedContentResponse;
import org.springframework.ai.document.Document;
import org.springframework.ai.embedding.Embedding;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.ai.embedding.EmbeddingRequest;
import org.springframework.ai.embedding.EmbeddingResponse;

import java.util.ArrayList;
import java.util.List;

/**
 * Gemini embeddings through the google-genai SDK, sending the task type and size.
 *
 * <p>Spring AI 2.0.3's GoogleGenAiTextEmbeddingModel builds its request config with
 * only outputDimensionality: the task type it is configured with never reaches
 * Gemini. RETRIEVAL_DOCUMENT vs RETRIEVAL_QUERY matters for search quality, so
 * this calls the SDK directly. autoTruncate is not sent: the Gemini Developer API
 * rejects it (Vertex only).
 * https://ai.google.dev/gemini-api/docs/embeddings
 */
public class GeminiEmbeddingModel implements EmbeddingModel {

    /** {@code client.models::embedContent}; a seam so tests can see the request. */
    @FunctionalInterface
    public interface EmbedCall {
        EmbedContentResponse embed(String model, String text, EmbedContentConfig config);
    }

    private final EmbedCall gemini;
    private final String model;
    private final int dimensions;
    private final String taskType;

    public GeminiEmbeddingModel(EmbedCall gemini, String model, int dimensions, String taskType) {
        this.gemini = gemini;
        this.model = model;
        this.dimensions = dimensions;
        this.taskType = taskType;
    }

    @Override
    public float[] embed(String text) {
        EmbedContentConfig config = EmbedContentConfig.builder()
                .taskType(taskType)
                .outputDimensionality(dimensions)
                .build();
        List<Float> values = gemini.embed(model, text, config).embeddings()
                .filter(list -> !list.isEmpty())
                .flatMap(list -> list.getFirst().values())
                .orElseThrow(() -> new IllegalStateException("Gemini returned no embedding"));
        float[] v = new float[values.size()];
        for (int i = 0; i < v.length; i++) v[i] = values.get(i);
        return v;
    }

    @Override
    public float[] embed(Document document) {
        return embed(document.getText());
    }

    @Override
    public EmbeddingResponse call(EmbeddingRequest request) {
        List<Embedding> results = new ArrayList<>();
        List<String> inputs = request.getInstructions();
        for (int i = 0; i < inputs.size(); i++) {
            results.add(new Embedding(embed(inputs.get(i)), i));
        }
        return new EmbeddingResponse(results);
    }

    @Override
    public int dimensions() {
        return dimensions;
    }

    public String model() {
        return model;
    }

    public String taskType() {
        return taskType;
    }
}
