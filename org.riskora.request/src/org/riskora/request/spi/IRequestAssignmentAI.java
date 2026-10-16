package org.riskora.request.spi;

import java.util.List;
import java.util.Properties;

/**
 * SPI opcional de roteamento por IA — mantém o bundle {@code org.riskora.request}
 * NEUTRO (round-robin não depende de IA). Um bundle Riskora (ex.: org.riskora.base,
 * que tem a stack de IA) registra uma impl como serviço OSGi; o
 * {@code RequestAssignmentResolver} a descobre via {@code Service.locator()} e,
 * se ausente, cai no round-robin por carga.
 *
 * <p>Contrato: a IA escolhe DENTRO do pool elegível (guardrail das regras) e só
 * "crava" com confiança alta — retorna {@code 0} quando não tem convicção
 * suficiente, deixando o caller cair no round-robin ("regras + IA", IA atribui
 * só com confiança alta).
 *
 * <p><b>Transação:</b> a impl pode ser chamada dentro da trx de criação da
 * solicitação — deve ter timeout curto e nunca segurar locks.
 */
public interface IRequestAssignmentAI {

    /**
     * @param poolUserIds candidatos elegíveis (membros do papel-pool)
     * @param criteria    critério textual configurado no tipo ({@code RKR_AssignCriteria})
     * @param requestContext resumo da solicitação (tipo/título/descrição)
     * @param ctx         contexto da sessão
     * @return AD_User_ID escolhido (deve estar no pool), ou {@code 0} se não decidir com confiança
     */
    int pickAssignee(List<Integer> poolUserIds, String criteria, String requestContext, Properties ctx);
}
