package com.sachingupta.contactnexus.ai.config;

import com.google.genai.types.ContentEmbedding;
import com.google.genai.types.EmbedContentConfig;
import com.google.genai.types.EmbedContentResponse;
import org.junit.jupiter.api.Test;
import org.springframework.ai.embedding.EmbeddingRequest;
import org.springframework.ai.embedding.EmbeddingResponse;

import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** What actually goes to Gemini: Spring AI 2.0.3's model drops taskType, this one must not. */
class GeminiEmbeddingModelTest {

    private final AtomicReference<String> sentModel = new AtomicReference<>();
    private final AtomicReference<String> sentText = new AtomicReference<>();
    private final AtomicReference<EmbedContentConfig> sentConfig = new AtomicReference<>();

    private GeminiEmbeddingModel model(EmbedContentResponse response) {
        return new GeminiEmbeddingModel((model, text, config) -> {
            sentModel.set(model);
            sentText.set(text);
            sentConfig.set(config);
            return response;
        }, "gemini-embedding-001", 1024, "RETRIEVAL_DOCUMENT");
    }

    private static EmbedContentResponse response(Float... values) {
        return EmbedContentResponse.builder()
                .embeddings(List.of(ContentEmbedding.builder().values(List.of(values)).build()))
                .build();
    }

    @Test
    void sendsDocumentTaskTypeAndDimensions() {
        float[] v = model(response(0.25f, -0.5f)).embed("Contact: Ravi");

        assertThat(sentModel.get()).isEqualTo("gemini-embedding-001");
        assertThat(sentText.get()).isEqualTo("Contact: Ravi");
        assertThat(sentConfig.get().taskType()).contains("RETRIEVAL_DOCUMENT");
        assertThat(sentConfig.get().outputDimensionality()).contains(1024);
        // The Gemini Developer API rejects autoTruncate (Vertex only).
        assertThat(sentConfig.get().autoTruncate()).isEmpty();
        assertThat(v).containsExactly(0.25f, -0.5f);
    }

    @Test
    void callEmbedsEachInput() {
        EmbeddingResponse r = model(response(1f)).call(new EmbeddingRequest(List.of("a", "b"), null));

        assertThat(r.getResults()).hasSize(2);
        assertThat(r.getResults().get(1).getIndex()).isEqualTo(1);
    }

    @Test
    void responseWithoutEmbeddingThrows() {
        GeminiEmbeddingModel m = model(EmbedContentResponse.builder().build());

        assertThatThrownBy(() -> m.embed("x")).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void reportsConfiguredDimensions() {
        assertThat(model(response(1f)).dimensions()).isEqualTo(1024);
    }
}
