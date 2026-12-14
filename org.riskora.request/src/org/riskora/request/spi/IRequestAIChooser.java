package org.riskora.request.spi;

import java.util.Map;
import java.util.Properties;

/**
 * Optional SPI for AI choice: a generic primitive where "the LLM picks ONE id from a
 * labelled set, based on the content and the guidance". The engine does not depend on
 * it (every caller has a non-AI fallback). The plugin ships a default implementation
 * ({@code org.riskora.request.ai.RequestAIChooser}, ranking 0) that delegates the model call
 * to {@link IRequestLLM}; a host platform can register its own with a higher
 * {@code service.ranking}. Callers locate it via {@code Service.locator()} and fall back
 * when it is absent.
 *
 * <p>Two uses (same primitive, each caller builds its own candidates):
 * <ul>
 *   <li><b>Assignment</b> ({@code featureTag="ROUTING"}): candidates = people in the pool;
 *       {@code RequestAssignmentResolver} labels them with their load and falls back to
 *       load-based round-robin if the AI does not decide.</li>
 *   <li><b>Classification</b> ({@code featureTag="CLASSIFY"}): candidates = active request
 *       types (name + description); {@code OrchestratorEngine} sets the chosen type.</li>
 * </ul>
 *
 * <p><b>Contract:</b> the AI chooses WITHIN the candidates (guardrail) and only commits when
 * confident; it returns {@link Result#NONE} (id 0) on low confidence, AI disabled or error,
 * letting the caller fall back. {@link Result} also carries the confidence and the reason
 * (both are recorded in the routing trail). <b>Transaction:</b> may be called inside the
 * request creation transaction, so use a short timeout and never hold locks.
 */
public interface IRequestAIChooser {

    /**
     * @param options    candidates: id → human-readable label (built by the caller; iteration
     *                   order is preserved, so use a {@code LinkedHashMap})
     * @param guidance   how to choose (caller guidance, e.g. "balance the workload" or
     *                   "the type whose scope fits best")
     * @param content    request content (title + summary)
     * @param featureTag feature, for configuration and usage accounting: {@code "ROUTING"}
     *                   (person) or {@code "CLASSIFY"} (type)
     * @param ctx        session context
     * @return the choice ({@link Result}: id from {@code options}, confidence and reason), or
     *         {@link Result#NONE} (id 0) when undecided
     */
    Result choose(Map<Integer, String> options, String guidance, String content, String featureTag, Properties ctx);

    /** Choice result: {@code id} from the options (0 = no decision), confidence (0-1) and reason (one sentence). */
    final class Result {
        public final int id;
        public final double confidence;
        public final String reason;
        public Result(int id, double confidence, String reason) {
            this.id = id; this.confidence = confidence; this.reason = reason;
        }
        public static final Result NONE = new Result(0, 0d, null);
    }
}
