package org.riskora.request.spi;

import java.util.Map;
import java.util.Properties;

/**
 * SPI opcional de ESCOLHA por IA — primitivo genérico "o LLM escolhe UM id de um
 * conjunto rotulado, pelo conteúdo + orientação". Mantém o bundle
 * {@code org.riskora.request} NEUTRO (os fallbacks não dependem de IA). Um bundle
 * Riskora (ex.: org.riskora.base, que tem a stack de IA) registra uma impl como
 * serviço OSGi; os callers a descobrem via {@code Service.locator()} e, se ausente,
 * caem no seu próprio fallback.
 *
 * <p>Dois usos (mesmo primitivo, callers diferentes montam os candidatos):
 * <ul>
 *   <li><b>Atribuição</b> ({@code featureTag="ROUTING"}) — candidatos = pessoas do
 *       pool; o {@code RequestAssignmentResolver} rotula com a carga e cai no
 *       round-robin por carga se a IA não decidir.</li>
 *   <li><b>Classificação</b> ({@code featureTag="CLASSIFY"}) — candidatos = tipos
 *       ativos (nome+descrição); o {@code OrchestratorEngine} seta o tipo escolhido.</li>
 * </ul>
 *
 * <p>Contrato: a IA escolhe DENTRO dos candidatos (guardrail) e só "crava" com
 * confiança alta — retorna {@link Result#NONE} (id 0) quando sem convicção/IA off/erro,
 * deixando o caller cair no seu fallback. O {@code Result} também expõe a confiança e o
 * motivo da escolha (a trilha de roteamento registra ambos). <b>Transação:</b> pode ser
 * chamada dentro da trx de criação da solicitação — timeout curto, nunca segura locks.
 */
public interface IRequestAIChooser {

    /**
     * @param options    candidatos: id → rótulo legível (o caller monta e rotula; a
     *                   ordem de iteração é preservada — use {@code LinkedHashMap})
     * @param guidance   como escolher (orientação do caller: "equilibre carga" /
     *                   "o tipo cujo escopo melhor casa")
     * @param content    conteúdo da solicitação (título + resumo)
     * @param featureTag feature p/ billing/config: {@code "ROUTING"} (pessoa) ou
     *                   {@code "CLASSIFY"} (tipo)
     * @param ctx        contexto da sessão
     * @return escolha ({@link Result}: id ∈ options + confiança + motivo), ou
     *         {@link Result#NONE} (id 0) se não decidir
     */
    Result choose(Map<Integer, String> options, String guidance, String content, String featureTag, Properties ctx);

    /** Resultado da escolha: {@code id} ∈ options (0 = sem decisão), confiança (0-1) e motivo (1 frase). */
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
