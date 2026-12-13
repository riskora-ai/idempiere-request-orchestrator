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
 * Escolha por IA do orquestrador — a FEATURE: "o LLM escolhe UM id de um conjunto rotulado,
 * pelo conteúdo + orientação". Registrada como {@link IRequestAIChooser} (ranking 0). O CALLER
 * monta/rotula os candidatos ({@code options}) e dá a orientação ({@code guidance}) — esta
 * classe é agnóstica ao domínio (não conhece pessoa/carga nem tipo).
 *
 * <p>QUAL modelo chamar (e a bilhetagem) é infraestrutura, plugada por {@link IRequestLLM}:
 * a Riskora (produto por feature + {@code Z_Usage}) ou o bundle opcional
 * {@code org.riskora.request.ai.anthropic}. Sem {@link IRequestLLM}, a escolha fica desligada.
 *
 * <p>Limiar de confiança por SysConfig, por {@code featureTag}:
 * <ul>
 *   <li>{@code ROUTING}  → {@code RKR_ASSIGN_AI_MIN_CONFIDENCE} (0.80)</li>
 *   <li>{@code CLASSIFY} → {@code RKR_CLASSIFY_AI_MIN_CONFIDENCE} (0.70)</li>
 * </ul>
 * Devolve {@link IRequestAIChooser.Result#NONE} (→ fallback do caller) quando a IA está
 * desligada, indisponível, sem convicção, ou escolhe um id fora dos candidatos; caso
 * contrário, devolve o id escolhido + confiança + motivo.
 */
public class RequestAIChooser implements IRequestAIChooser {

    private static final CLogger log = CLogger.getCLogger(RequestAIChooser.class);

    /** Exemplo-shape da saída (padrão das features de IA do fork — não é JSON Schema formal). */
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

    /** Limiar de confiança da feature (SysConfig por client). */
    protected double minConfidence(String featureTag, Properties ctx) {
        boolean classify = "CLASSIFY".equals(featureTag);
        String confKey = classify ? "RKR_CLASSIFY_AI_MIN_CONFIDENCE" : "RKR_ASSIGN_AI_MIN_CONFIDENCE";
        double defConf = classify ? 0.70 : 0.80;
        return MSysConfig.getDoubleValue(confKey, defConf, Env.getAD_Client_ID(ctx));
    }

    /** O {@link IRequestLLM} de maior ranking, ou null. */
    protected IRequestLLM locateLLM() {
        try {
            IServiceHolder<IRequestLLM> ref = Service.locator().locate(IRequestLLM.class);
            return ref != null ? ref.getService() : null;
        } catch (Throwable ex) {
            log.warning("Could not locate IRequestLLM: " + ex.getMessage());
            return null;
        }
    }

    /** Renderiza os candidatos: "- id=.. rótulo" por linha (ordem preservada se LinkedHashMap). */
    static String renderOptions(Map<Integer, String> options) {
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<Integer, String> e : options.entrySet())
            sb.append("- id=").append(e.getKey()).append(" ").append(e.getValue() == null ? "" : e.getValue()).append("\n");
        return sb.toString();
    }

    /** Prompt de sistema; {@code language} = idioma do "reason" (vai pra trilha que o usuário lê). */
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
