package org.riskora.request.spi;

import java.util.Properties;

/**
 * LLM infrastructure SPI: "given the system prompt, the user message and the output format,
 * reply". The AI feature itself (AI choice for assignment and classification) lives in the
 * plugin ({@code org.riskora.request.ai.RequestAIChooser}); an implementation of this SPI
 * only decides WHICH model/provider to call and, if needed, records usage.
 *
 * <ul>
 *   <li>The optional bundle {@code org.riskora.request.ai.anthropic} (ranking 0) calls Claude
 *       through the official SDK, with key and model configured via SysConfig.</li>
 *   <li>A host platform can register its own implementation with a higher
 *       {@code service.ranking} (e.g. per-feature model selection and usage billing).</li>
 * </ul>
 * Without any implementation, AI choice is disabled and callers use their fallbacks.
 *
 * <p><b>Transaction:</b> may be called inside the request creation transaction, so use a
 * short timeout and never hold locks; record usage in a separate transaction.
 */
public interface IRequestLLM {

    /**
     * @param system       system prompt
     * @param user         user message
     * @param schema       example of the expected JSON reply (not a formal JSON Schema)
     * @param featureTag   calling feature ({@code "ROUTING"} / {@code "CLASSIFY"}), for
     *                     configuration and usage accounting
     * @param ctx          session context
     * @return the reply, or {@code null} if the LLM is disabled, unavailable or failed
     */
    Reply complete(String system, String user, String schema, String featureTag, Properties ctx);

    /** LLM reply: text (the requested JSON, possibly wrapped in markdown fences), model and token counts. */
    final class Reply {
        public final String content;
        public final String model;
        public final long inputTokens;
        public final long outputTokens;

        public Reply(String content, String model, long inputTokens, long outputTokens) {
            this.content = content;
            this.model = model;
            this.inputTokens = inputTokens;
            this.outputTokens = outputTokens;
        }
    }
}
