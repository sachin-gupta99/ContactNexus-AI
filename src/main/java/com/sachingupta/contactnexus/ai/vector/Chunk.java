package com.sachingupta.contactnexus.ai.vector;

import java.util.Map;

/**
 * One row of document_chunk before it is embedded: the text to embed and the
 * metadata stored beside it. {@code metadata} is insertion-ordered and already
 * holds {@code contentHash}.
 */
public record Chunk(long ownerId, String sourceType, long sourceId, String text, Map<String, Object> metadata) {

    public String contentHash() {
        return (String) metadata.get("contentHash");
    }
}
