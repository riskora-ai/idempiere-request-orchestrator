package org.riskora.request.ai;

import java.util.Map;
import java.util.Properties;
import java.util.logging.Level;

import org.adempiere.base.IServiceHolder;
import org.adempiere.base.Service;
import org.compiere.model.MSysConfig;
import org.compiere.util.CLogger;
import org.compiere.util.Env;
import org.compiere.util.Util;
import org.riskora.request.spi.IRequestAIChooser;
import org.riskora.request.spi.IRequestLLM;

import com.google.gson.Gson;
import com.google.gson.JsonObject;

/**
 * Default {@link IRequestAIChooser} (ranking 0): "the LLM picks ONE id from a labelled set,
 * based on the content and the guidance". The CALLER builds and labels the candidates
 * ({@code options}) and gives the {@code guidance}; this class is domain-agnostic (it knows
 * nothing about people, load or request types).
 *
 * <p>WHICH model to call (and usage accounting) is infrastructure, plugged in through
 * {@link IRequestLLM} (e.g. the optional {@code org.riskora.request.ai.anthropic} bundle or a
 * host platform implementation). Without an {@link IRequestLLM}, AI choice is disabled.
 *
 * <p>Confidence threshold via SysConfig, per {@code featureTag}:
 * <ul>
 *   <li>{@code ROUTING}  → {@code RKR_ASSIGN_AI_MIN_CONFIDENCE} (0.80)</li>
 *   <li>{@code CLASSIFY} → {@code RKR_CLASSIFY_AI_MIN_CONFIDENCE} (0.70)</li>
 * </ul>
 * Returns {@link IRequestAIChooser.Result#NONE} (caller falls back) when the AI is disabled,
 * unavailable, not confident, or picks an id outside the candidates; otherwise the chosen id,
 * confidence and reason.
 */
public class RequestAIChooser implements IRequestAIChooser {

    private static final CLogger log = CLogger.getCLogger(RequestAIChooser.class);

    /** Example of the expected output shape (not a formal JSON Schema). */
    static final String SCHEMA = ""
            + "{\n"
            + "  \"chosen_id\": 0,\n"
            + "  \"confidence\": 0.0,\n"
            + "  \"reason\": \"1 short sentence\"\n"
            + "}";

    @Override
    public IRequestAIChooser.Result choose(Map<Integer, String> options, String guidance, String content, String featureTag, Properties ctx) {
        if (options == null || options.isEmpty()) return IRequestAIChooser.Result.NONE;
        IRequestLLM llm = locateLLM();
        if (llm == null) {
            log.fine("No IRequestLLM registered — AI choice (" + featureTag + ") disabled");
            return IRequestAIChooser.Result.NONE;
        }
        double minConf = minConfidence(featureTag, ctx);

        String system = buildSystemPrompt(guidance, Env.getLanguage(ctx == null ? Env.getCtx() : ctx).getName());
        String user = buildUserPrompt(content, renderOptions(options));

        IRequestLLM.Reply resp;
        try {
            resp = llm.complete(system, user, SCHEMA, featureTag, ctx);
        } catch (Exception ex) {
            log.log(Level.WARNING, "AI call failed (" + featureTag + ") (fallback)", ex);
            return IRequestAIChooser.Result.NONE;
        }
        if (resp == null || Util.isEmpty(resp.content, true)) return IRequestAIChooser.Result.NONE;

        try {
            JsonObject root = new Gson().fromJson(AIJson.sanitize(resp.content), JsonObject.class);
            int pick = jsonInt(root, "chosen_id");
            double conf = jsonDouble(root, "confidence");
            String reason = jsonStr(root, "reason");
            if (pick > 0 && options.containsKey(pick) && conf >= minConf) {
                log.info("AI (" + featureTag + "): chose id " + pick + " (confidence " + conf + ") — " + reason);
                return new IRequestAIChooser.Result(pick, conf, reason);
            }
            log.info("AI (" + featureTag + ") not confident (pick=" + pick + " conf=" + conf + " < " + minConf
                    + ") — caller falls back");
            return IRequestAIChooser.Result.NONE;
        } catch (Exception ex) {
            log.log(Level.WARNING, "Parsing the AI reply (" + featureTag + ") failed (fallback)", ex);
            return IRequestAIChooser.Result.NONE;
        }
    }

    /** Confidence threshold of the feature (SysConfig, per client). */
    protected double minConfidence(String featureTag, Properties ctx) {
        boolean classify = "CLASSIFY".equals(featureTag);
        String confKey = classify ? "RKR_CLASSIFY_AI_MIN_CONFIDENCE" : "RKR_ASSIGN_AI_MIN_CONFIDENCE";
        double defConf = classify ? 0.70 : 0.80;
        return MSysConfig.getDoubleValue(confKey, defConf, Env.getAD_Client_ID(ctx));
    }

    /** The highest-ranked {@link IRequestLLM}, or null. */
    protected IRequestLLM locateLLM() {
        try {
            IServiceHolder<IRequestLLM> ref = Service.locator().locate(IRequestLLM.class);
            return ref != null ? ref.getService() : null;
        } catch (Throwable ex) {
            log.warning("Could not locate IRequestLLM: " + ex.getMessage());
            return null;
        }
    }

    /** Renders the candidates as "- id=.. label" lines (order preserved for a LinkedHashMap). */
    static String renderOptions(Map<Integer, String> options) {
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<Integer, String> e : options.entrySet())
            sb.append("- id=").append(e.getKey()).append(" ").append(e.getValue() == null ? "" : e.getValue()).append("\n");
        return sb.toString();
    }

    /** System prompt; {@code language} is the language of the "reason" (shown to users in the routing trail). */
    static String buildSystemPrompt(String guidance, String language) {
        StringBuilder sb = new StringBuilder();
        sb.append("You choose ONLY ONE id from the list of OPTIONS that best fits the request, ")
          .append("following the guidance. Reply in the requested JSON schema (chosen_id must be an id from the list). ")
          .append("Use a high confidence (close to 1) only when there is a clear best option; ")
          .append("when in doubt or with equivalent options, use a low confidence (the system decides on its own).");
        if (!Util.isEmpty(language, true))
            sb.append(" Write the reason in ").append(language).append('.');
        if (!Util.isEmpty(guidance, true))
            sb.append("\n\nGuidance:\n").append(guidance.trim());
        return sb.toString();
    }

    static String buildUserPrompt(String content, String roster) {
        return "REQUEST:\n" + (content == null ? "" : content)
             + "\n\nOPTIONS (choose one id):\n" + roster;
    }


    private static int jsonInt(JsonObject o, String k) {
        try { return o.has(k) && !o.get(k).isJsonNull() ? o.get(k).getAsInt() : 0; }
        catch (Exception e) { return 0; }
    }
    private static double jsonDouble(JsonObject o, String k) {
        try { return o.has(k) && !o.get(k).isJsonNull() ? o.get(k).getAsDouble() : 0d; }
        catch (Exception e) { return 0d; }
    }
    private static String jsonStr(JsonObject o, String k) {
        try { return o.has(k) && !o.get(k).isJsonNull() ? o.get(k).getAsString() : ""; }
        catch (Exception e) { return ""; }
    }
}
