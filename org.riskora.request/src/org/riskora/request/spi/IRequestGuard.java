package org.riskora.request.spi;

import java.util.Properties;

/**
 * SPI opcional de guard (VALIDATE) do orquestrador — mantém o bundle
 * {@code org.riskora.request} NEUTRO. O motor avalia nativamente um conjunto de
 * guards NOMEADOS simples ({@code HAS_RESPONSIBLE}, {@code NO_OPEN_CHILDREN},
 * {@code FIELD_SET:<coluna>}); regras mais ricas (ex.: JEXL sobre o retorno do
 * bureau, que exige o {@code FormulaParser} não-neutro) são delegadas a uma impl
 * registrada como serviço OSGi (ex.: em {@code org.riskora.base}), descoberta via
 * {@code Service.locator()}. Sem impl, regra desconhecida é ignorada (log) — nunca
 * bloqueia por engano.
 *
 * <p><b>Contrato:</b> roda ANTES de qualquer efeito mutante da transição. Retorna a
 * mensagem de bloqueio quando a regra REPROVA (o motor lança
 * {@code AdempiereException} e aborta a ação); {@code null}/vazio = OK.
 */
public interface IRequestGuard {

    /**
     * @param requestId a solicitação sob a ação
     * @param rule      a regra configurada em {@code RKR_ValidateRule}
     * @param ctx       contexto da sessão
     * @param trxName   trx da ação (a avaliação deve ser read-only)
     * @return mensagem de bloqueio se reprovar; {@code null}/vazio se OK
     */
    String evaluate(int requestId, String rule, Properties ctx, String trxName);
}
