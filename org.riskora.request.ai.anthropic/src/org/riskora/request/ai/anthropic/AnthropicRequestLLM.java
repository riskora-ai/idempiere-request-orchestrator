package org.riskora.request.ai.anthropic;

import java.time.Duration;
import java.util.Properties;
import java.util.logging.Level;
import java.util.stream.Collectors;

import org.compiere.model.MSysConfig;
import org.compiere.util.CLogger;
import org.compiere.util.Env;
import org.compiere.util.Util;
import org.riskora.request.spi.IRequestLLM;

import com.anthropic.client.AnthropicClient;
import com.anthropic.client.okhttp.AnthropicOkHttpClient;
import com.anthropic.models.messages.Message;
import com.anthropic.models.messages.MessageCreateParams;
import com.anthropic.models.messages.OutputConfig;
import com.anthropic.models.messages.StopReason;

/**
 * {@link IRequestLLM} com o SDK oficial da Anthropic — a infra de LLM do orquestrador para
 * instalações SEM a Riskora (que registra a dela com ranking maior). Configuração por SysConfig
 * (nível client):
 * <ul>
 *   <li>{@code REQO_AI_API_KEY} — chave da API; vazia = escolha por IA desligada.</li>
 *   <li>{@code REQO_AI_MODEL} — modelo (default {@code claude-opus-5-5}).</li>
 * </ul>
 * Sem bilhetagem: quem instala sozinho paga a Anthropic direto. Recusa, erro ou timeout →
 * {@code null} (a escolha fica sem decisão e o caller usa o fallback).
 */
public class AnthropicRequestLLM implements IRequestLLM {

    private static final CLogger log = CLogger.getCLogger(AnthropicRequestLLM.class);

    static final String KEY_API_KEY = "REQO_AI_API_KEY";
    static final String KEY_MODEL = "REQO_AI_MODEL";
    static final String DEFAULT_MODEL = "claude-opus-5-5";

    /** Um client por chave (OkHttp mantém pool de conexões; não recriar a cada chamada). */
    private static volatile String cachedKey;
    private static volatile AnthropicClient cachedClient;

    @Override
    public Reply complete(String system, String user, String schema, String featureTag, Properties ctx) {
        int clientId = Env.getAD_Client_ID(ctx);
        String apiKey = MSysConfig.getValue(KEY_API_KEY, "", clientId);
        if (Util.isEmpty(apiKey, true)) {
            log.fine(KEY_API_KEY + " not configured — AI choice (" + featureTag + ") disabled");
            return null;
        }
        String model = MSysConfig.getValue(KEY_MODEL, DEFAULT_MODEL, clientId);

        String enhancedSystem = system + "\n\n"
                + "IMPORTANT: Reply ONLY with valid JSON in the following format:\n" + schema
                + "\n\nDo not include explanations, only the JSON.";

        ClassLoader previous = Thread.currentThread().getContextClassLoader();
        Thread.currentThread().setContextClassLoader(AnthropicRequestLLM.class.getClassLoader());
        try {
            MessageCreateParams params = MessageCreateParams.builder()
                    .model(model)
                    .maxTokens(16000L)
                    .system(enhancedSystem)
                    .addUserMessage(user)
                    .outputConfig(OutputConfig.builder().effort(OutputConfig.Effort.LOW).build())
                    .build();
            Message message = client(apiKey.trim()).messages().create(params);

            if (message.stopReason().map(StopReason.REFUSAL::equals).orElse(false)) {
                log.info("AI (" + featureTag + "): request refused by the model — no decision");
                return null;
            }
            String text = message.content().stream()
                    .flatMap(block -> block.text().stream())
                    .map(t -> t.text())
                    .collect(Collectors.joining());
            return new Reply(text, message.model().asString(),
                    message.usage().inputTokens(), message.usage().outputTokens());
        } catch (Exception ex) {
            log.log(Level.WARNING, "Anthropic AI call failed (" + featureTag + ") (fallback)", ex);

            return null;
        } finally {
            Thread.currentThread().setContextClassLoader(previous);
        }
    }

    private static AnthropicClient client(String apiKey) {
        AnthropicClient c = cachedClient;
        if (c != null && apiKey.equals(cachedKey))
            return c;
        synchronized (AnthropicRequestLLM.class) {
            if (cachedClient == null || !apiKey.equals(cachedKey)) {
                cachedClient = AnthropicOkHttpClient.builder()
                        .apiKey(apiKey)
                        // chamada dentro da trx de criação da solicitação: timeout curto
                        .timeout(Duration.ofSeconds(60))
                        .maxRetries(1)
                        .build();
                cachedKey = apiKey;
            }
            return cachedClient;
        }
    }
}
