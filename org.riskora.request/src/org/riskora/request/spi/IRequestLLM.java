package org.riskora.request.spi;

import java.util.Properties;

/**
 * SPI de INFRAESTRUTURA de LLM — "dado o system + user + o formato de saída, responda".
 * A feature de IA (escolha por IA: atribuição e classificação) mora no plugin
 * ({@code org.riskora.request.ai.RequestAIChooser}); quem implementa este SPI só decide
 * QUAL modelo/provedor chamar e, se for o caso, registra o consumo.
 *
 * <ul>
 *   <li>Riskora ({@code org.riskora.base}, ranking 1): produto de IA por feature
 *       ({@code Z_Provider_Product}), {@code AIProviderFactory} e bilhetagem em {@code Z_Usage}.</li>
 *   <li>Bundle opcional {@code org.riskora.request.ai.anthropic} (ranking 0): Claude via SDK
 *       oficial, chave/modelo por SysConfig — para instalações sem a Riskora.</li>
 * </ul>
 * Sem nenhuma implementação, a escolha por IA fica desligada e os callers usam seus fallbacks.
 *
 * <p><b>Transação:</b> pode ser chamado dentro da trx de criação da solicitação — timeout
 * curto, nunca segura locks; registro de consumo vai em trx própria.
 */
public interface IRequestLLM {

    /**
     * @param system       instrução de sistema
     * @param user         mensagem do usuário
     * @param schema       exemplo do JSON esperado na resposta (não é JSON Schema formal)
     * @param featureTag   feature que chama ({@code "ROUTING"} / {@code "CLASSIFY"}) — config/bilhetagem
     * @param ctx          contexto da sessão
     * @return a resposta, ou {@code null} se o LLM estiver desligado/indisponível/com erro
     */
    Reply complete(String system, String user, String schema, String featureTag, Properties ctx);

    /** Resposta do LLM: texto (o JSON pedido, possivelmente com fences) + modelo + tokens. */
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
