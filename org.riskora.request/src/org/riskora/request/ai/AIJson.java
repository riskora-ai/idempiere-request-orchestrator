package org.riskora.request.ai;

/**
 * Extracts the JSON payload from an LLM reply. Used by the plugin's AI choice and reusable
 * by a host platform's own AI features.
 */
public final class AIJson {

    private AIJson() {}

    /**
     * Removes markdown fences anchored at the start/end (models often wrap JSON in
     * {@code ```json ... ```}) and, if there is still surrounding text, cuts from the first
     * {@code '{'} to the last {@code '}'}.
     *
     * @param raw the LLM reply
     * @return the JSON object text
     * @throws IllegalArgumentException if the reply is empty or has no JSON object
     */
    public static String sanitize(String raw) {
        if (raw == null) {
            throw new IllegalArgumentException("Empty AI reply");
        }

        // Remove ONLY fences anchored at the start/end: a global replace would corrupt
        // legitimate "```" inside payload strings.
        String sanitized = raw.trim();
        sanitized = sanitized.replaceFirst("(?s)^```(?:json)?\\s*", "");
        sanitized = sanitized.replaceFirst("(?s)\\s*```\\s*$", "");
        sanitized = sanitized.trim();
        if (sanitized.isEmpty()) {
            throw new IllegalArgumentException("Empty AI reply after sanitizing");
        }

        if (sanitized.startsWith("{") && sanitized.endsWith("}")) {
            return sanitized;
        }

        int firstBrace = sanitized.indexOf('{');
        int lastBrace = sanitized.lastIndexOf('}');
        if (firstBrace >= 0 && lastBrace > firstBrace) {
            return sanitized.substring(firstBrace, lastBrace + 1).trim();
        }

        throw new IllegalArgumentException("AI reply has no valid JSON payload");

    }
}
