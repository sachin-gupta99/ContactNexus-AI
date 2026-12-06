package com.sachingupta.contactnexus.ai.vector;

import tools.jackson.databind.JsonNode;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.time.Month;
import java.time.ZoneOffset;
import java.time.format.TextStyle;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Turns event payloads into the text that gets embedded, plus its metadata.
 *
 * <p>Only fields that carry meaning go into the text. Phone, street, zip code and
 * social URLs add little and are more sensitive, so they stay out (phone is kept
 * in metadata). {@code lastContactedAt} is left out of both: logging or deleting
 * an interaction changes it without a contact.updated event, so it would go stale.
 */
public final class ChunkText {

    public static final String CONTACT = "contact";
    public static final String INTERACTION = "interaction";

    private final String model;
    private final int dimensions;

    public ChunkText(String model, int dimensions) {
        this.model = model;
        this.dimensions = dimensions;
    }

    public Chunk contact(JsonNode p) {
        String name = join(" ", text(p, "firstName"), text(p, "lastName"));
        List<String> tags = tags(p);
        boolean favorite = p.path("favorite").asBoolean(false);
        Integer month = integer(p, "birthdayMonth");
        Integer day = integer(p, "birthdayDay");

        List<String> lines = new ArrayList<>();
        line(lines, "Contact", name);
        line(lines, "Email", text(p, "email"));
        line(lines, "Location", join(", ", text(p, "city"), text(p, "state"), text(p, "country")));
        line(lines, "Tags", String.join(", ", tags));
        line(lines, "Birthday", birthday(day, month, integer(p, "birthdayYear")));
        line(lines, "Favorite", favorite ? "yes" : null);
        line(lines, "Bio", text(p, "bio"));
        line(lines, "Notes", text(p, "notes"));
        String text = String.join("\n", lines);

        long contactId = p.path("contactId").asLong();
        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("contactId", contactId);
        putIfPresent(meta, "name", name);
        putIfPresent(meta, "email", text(p, "email"));
        putIfPresent(meta, "phone", text(p, "phone"));
        meta.put("tags", tags);
        meta.put("favorite", favorite);
        putIfPresent(meta, "birthdayMonth", month);
        putIfPresent(meta, "birthdayDay", day);
        meta.put("contentHash", contentHash(text, model, dimensions));
        return new Chunk(p.path("ownerId").asLong(), CONTACT, contactId, text, meta);
    }

    /** Empty when the note is blank: there's nothing to search, and interactions are never edited. */
    public Optional<Chunk> interaction(JsonNode p, long resolvedContactId) {
        String note = text(p, "note");
        if (note == null) return Optional.empty();
        String type = text(p, "type");
        Instant occurredAt = instant(p.path("occurredAt"));

        String label = type == null ? "Interaction" : titleCase(type);
        String when = occurredAt == null ? "" : " on " + occurredAt.atOffset(ZoneOffset.UTC).toLocalDate();
        String text = label + when + ": " + note;

        long interactionId = p.path("interactionId").asLong();
        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("interactionId", interactionId);
        meta.put("contactId", resolvedContactId);
        putIfPresent(meta, "type", type);
        putIfPresent(meta, "occurredAt", occurredAt == null ? null : occurredAt.toString());
        meta.put("contentHash", contentHash(text, model, dimensions));
        return Optional.of(new Chunk(p.path("ownerId").asLong(), INTERACTION, interactionId, text, meta));
    }

    /** SHA-256 (hex) of the text plus the model and dimensions, so a model change re-embeds everything. */
    public static String contentHash(String text, String model, int dimensions) {
        try {
            MessageDigest sha = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(
                    sha.digest((text + "\n" + model + "\n" + dimensions).getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    // ------------------------------------------------------------------ helpers

    /** Trimmed text, or null when the field is missing, null or blank. */
    private static String text(JsonNode p, String field) {
        JsonNode n = p.path(field);
        if (n.isMissingNode() || n.isNull()) return null;
        String s = n.asString().trim();
        return s.isEmpty() ? null : s;
    }

    private static Integer integer(JsonNode p, String field) {
        JsonNode n = p.path(field);
        return n.isNumber() ? n.asInt() : null;
    }

    private static List<String> tags(JsonNode p) {
        List<String> tags = new ArrayList<>();
        for (JsonNode t : p.path("tags")) {
            if (t.isString() && !t.asString().isBlank()) tags.add(t.asString().trim());
        }
        return tags;
    }

    /** An ISO-8601 string, or epoch seconds (with a fraction) if the sender wrote numbers. */
    private static Instant instant(JsonNode n) {
        if (n.isString()) return Instant.parse(n.asString());
        if (n.isNumber()) {
            BigDecimal seconds = n.decimalValue();
            return Instant.ofEpochSecond(seconds.longValue(),
                    seconds.remainder(BigDecimal.ONE).movePointRight(9).longValue());
        }
        return null;
    }

    private static String birthday(Integer day, Integer month, Integer year) {
        if (day == null || month == null || month < 1 || month > 12) return null;
        String s = day + " " + Month.of(month).getDisplayName(TextStyle.FULL, Locale.ENGLISH);
        return year == null ? s : s + " " + year;
    }

    private static String titleCase(String s) {
        String lower = s.toLowerCase(Locale.ROOT);
        return Character.toUpperCase(lower.charAt(0)) + lower.substring(1);
    }

    private static String join(String sep, String... parts) {
        String s = Stream.of(parts).filter(x -> x != null && !x.isEmpty()).collect(Collectors.joining(sep));
        return s.isEmpty() ? null : s;
    }

    private static void line(List<String> lines, String label, String value) {
        if (value != null && !value.isEmpty()) lines.add(label + ": " + value);
    }

    private static void putIfPresent(Map<String, Object> meta, String key, Object value) {
        if (value != null) meta.put(key, value);
    }
}
