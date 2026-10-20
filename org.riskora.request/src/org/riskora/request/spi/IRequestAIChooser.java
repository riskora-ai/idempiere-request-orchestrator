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
 * confiança alta — retorna {@code 0} quando sem convicção/IA off/erro, deixando o
 * caller cair no seu fallback. <b>Transação:</b> pode ser chamada dentro da trx de
 * criação da solicitação — timeout curto, nunca segura locks.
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
     * @return id escolhido (deve estar em {@code options}) ou {@code 0} se não decidir
     */
    int choose(Map<Integer, String> options, String guidance, String content, String featureTag, Properties ctx);
}
