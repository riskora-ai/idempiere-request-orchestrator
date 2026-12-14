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
 * Default {@link IRequestLLM} backed by the official Anthropic Java SDK. A host platform can
 * register its own {@link IRequestLLM} with a higher service ranking to replace it.
 * <p>
 * Configured through client-level SysConfig:
 * <ul>
 *   <li>{@code REQO_AI_API_KEY} — API key; empty disables AI choice.</li>
 *   <li>{@code REQO_AI_MODEL} — model (default {@code claude-opus-5-5}).</li>
 * </ul>
 * A refusal, error or timeout returns {@code null} (no decision), so the caller uses its fallback.
 */
public class AnthropicRequestLLM implements IRequestLLM {

    private static final CLogger log = CLogger.getCLogger(AnthropicRequestLLM.class);

    static final String KEY_API_KEY = "REQO_AI_API_KEY";
    static final String KEY_MODEL = "REQO_AI_MODEL";
    static final String DEFAULT_MODEL = "claude-opus-5-5";

    /** One client per API key: OkHttp keeps a connection pool, so do not recreate it per call. */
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
                        // called inside the request creation transaction: keep the timeout short
                        .timeout(Duration.ofSeconds(60))
                        .maxRetries(1)
                        .build();
                cachedKey = apiKey;
            }
            return cachedClient;
        }
    }
}
