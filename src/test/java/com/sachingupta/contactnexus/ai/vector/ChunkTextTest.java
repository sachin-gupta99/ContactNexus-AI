package com.sachingupta.contactnexus.ai.vector;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

class ChunkTextTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private final ChunkText chunks = new ChunkText("gemini-embedding-001", 1024);

    private static JsonNode json(String s) {
        return JSON.readTree(s);
    }

    @Test
    void fullContactRendersLabeledLines() {
        Chunk c = chunks.contact(json("""
                {"contactId":42,"ownerId":7,"firstName":"Ravi","lastName":"Kumar","email":"ravi@example.com",
                 "phone":"+91 98000 00000","bio":"Builds bikes","notes":"Met at a meetup",
                 "street":"1 MG Road","city":"Pune","state":"MH","country":"India","zipCode":"411001",
                 "githubUrl":"https://github.com/ravi","linkedinUrl":null,"instagramUrl":null,
                 "tags":["friend","work"],"favorite":true,
                 "birthdayMonth":3,"birthdayDay":14,"birthdayYear":1990,
                 "lastContactedAt":"2026-11-01T10:00:00Z"}"""));

        assertThat(c.text()).isEqualTo("""
                Contact: Ravi Kumar
                Email: ravi@example.com
                Location: Pune, MH, India
                Tags: friend, work
                Birthday: 14 March 1990
                Favorite: yes
                Bio: Builds bikes
                Notes: Met at a meetup""");
        assertThat(c.ownerId()).isEqualTo(7);
        assertThat(c.sourceType()).isEqualTo("contact");
        assertThat(c.sourceId()).isEqualTo(42);
        assertThat(c.metadata().keySet()).containsExactly(
                "contactId", "name", "email", "phone", "tags", "favorite", "birthdayMonth", "birthdayDay", "contentHash");
        assertThat(c.metadata().get("name")).isEqualTo("Ravi Kumar");
        assertThat(c.text()).doesNotContain("98000", "MG Road", "411001", "github", "2026-11-01");
        assertThat(c.metadata().toString()).doesNotContain("lastContactedAt", "2026-11-01");
    }

    @Test
    void contactWithOnlyNameHasOneLine() {
        Chunk c = chunks.contact(json("""
                {"contactId":1,"ownerId":7,"firstName":"Asha","lastName":null,"email":null,"phone":null,
                 "tags":[],"favorite":false,"birthdayMonth":null,"birthdayDay":null}"""));

        assertThat(c.text()).isEqualTo("Contact: Asha");
        assertThat(c.metadata()).doesNotContainKeys("email", "phone");
        assertThat(c.metadata()).doesNotContainValue(null);
    }

    @Test
    void birthdayWithoutYear() {
        Chunk c = chunks.contact(json("""
                {"contactId":1,"ownerId":7,"firstName":"Asha","birthdayDay":5,"birthdayMonth":11,"birthdayYear":null}"""));

        assertThat(c.text()).contains("Birthday: 5 November").doesNotContain("November ");
    }

    @Test
    void interactionRendersTypeDateNote() {
        Optional<Chunk> c = chunks.interaction(json("""
                {"interactionId":10,"contactId":1,"ownerId":7,"type":"CALL",
                 "note":"Discussed the trip","occurredAt":"2026-11-30T18:45:00Z"}"""), 42);

        assertThat(c).isPresent();
        assertThat(c.get().text()).isEqualTo("Call on 2026-11-30: Discussed the trip");
        assertThat(c.get().sourceType()).isEqualTo("interaction");
        assertThat(c.get().sourceId()).isEqualTo(10);
        assertThat(c.get().metadata().keySet())
                .containsExactly("interactionId", "contactId", "type", "occurredAt", "contentHash");
        assertThat(c.get().metadata().get("contactId")).isEqualTo(42L);
        assertThat(c.get().metadata().get("type")).isEqualTo("CALL");
        assertThat(c.get().metadata().get("occurredAt")).isEqualTo("2026-11-30T18:45:00Z");
    }

    @Test
    void interactionOccurredAtAsEpochSeconds() {
        Optional<Chunk> c = chunks.interaction(json("""
                {"interactionId":10,"contactId":1,"ownerId":7,"type":"MEETING",
                 "note":"Coffee","occurredAt":1796064300.0}"""), 1);

        assertThat(c.orElseThrow().text()).isEqualTo("Meeting on 2026-11-30: Coffee");
    }

    @Test
    void blankNoteInteractionIsSkipped() {
        assertThat(chunks.interaction(json("""
                {"interactionId":10,"contactId":1,"ownerId":7,"type":"CALL",
                 "note":"  ","occurredAt":"2026-11-30T18:45:00Z"}"""), 1)).isEmpty();
    }

    @Test
    void hashChangesWithTextModelAndDimensions() {
        String base = ChunkText.contentHash("t", "m", 1024);
        assertThat(base).hasSize(64).matches("[0-9a-f]{64}");
        assertThat(ChunkText.contentHash("t", "m", 1024)).isEqualTo(base);
        assertThat(java.util.Set.of(base,
                ChunkText.contentHash("t2", "m", 1024),
                ChunkText.contentHash("t", "m2", 1024),
                ChunkText.contentHash("t", "m", 768))).hasSize(4);
    }
}
