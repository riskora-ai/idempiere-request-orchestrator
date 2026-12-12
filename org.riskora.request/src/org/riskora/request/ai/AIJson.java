package org.riskora.request.ai;

/**
 * Extrai o payload JSON da resposta de um LLM — fonte única para a escolha por IA do plugin
 * e para as features de IA da Riskora ({@code EvalAIEngine.sanitizeJsonResponse} delega aqui).
 */
public final class AIJson {

    private AIJson() {}

    /**
     * Remove os markdown fences ancorados no início/fim (o Claude costuma envolver o JSON em
     * {@code ```json ... ```}) e, se ainda houver texto em volta, recorta do primeiro
     * {@code '{'} ao último {@code '}'}.
     *
     * @throws IllegalArgumentException resposta vazia ou sem objeto JSON
     */
    public static String sanitize(String raw) {
        if (raw == null) {
            throw new IllegalArgumentException("Resposta IA vazia");
        }

        // Remove APENAS markdown fences ancorados no inicio/fim da resposta
        // (Claude costuma envolver o JSON em ```json ... ```). Um replace
        // global mutilaria conteudo legitimo que contenha "```" no meio de
        // strings do payload.
        String sanitized = raw.trim();
        sanitized = sanitized.replaceFirst("(?s)^```(?:json)?\\s*", "");
        sanitized = sanitized.replaceFirst("(?s)\\s*```\\s*$", "");
        sanitized = sanitized.trim();
        if (sanitized.isEmpty()) {
            throw new IllegalArgumentException("Resposta IA vazia após sanitização");
        }

        if (sanitized.startsWith("{") && sanitized.endsWith("}")) {
            return sanitized;
        }

        int firstBrace = sanitized.indexOf('{');
        int lastBrace = sanitized.lastIndexOf('}');
        if (firstBrace >= 0 && lastBrace > firstBrace) {
            return sanitized.substring(firstBrace, lastBrace + 1).trim();
        }

        throw new IllegalArgumentException("Resposta IA não contém payload JSON válido");
    }
}
