package org.riskora.request.spi;

import java.util.Map;

import org.compiere.model.PO;

/**
 * SPI opcional de avaliação de EXPRESSÃO (JEXL) do orquestrador — mantém o bundle
 * {@code org.riskora.request} NEUTRO. Usado por:
 * <ul>
 *   <li>a <b>condição</b> de um {@code RKR_Request_Trigger} ({@code RKR_Condition});</li>
 *   <li>o <b>mapa de campos</b> ({@code RKR_Effect_FieldMap}, tipo {@code EXPRESSION}) e o
 *       <b>localizador</b> de {@code UPDATE_RECORD} (Fase B/C).</li>
 * </ul>
 *
 * <p>A impl rica vive fora do bundle neutro (ex.: {@code org.riskora.base} sobre o
 * {@code FormulaParser}) e é descoberta via {@code Service.locator()}. <b>Sem impl
 * registrada, a condição/expressão é tratada como no-op seguro</b> (gatilho não dispara /
 * valor nulo) — nunca quebra a criação/edição do registro de origem.
 */
public interface IRequestExpressionEvaluator {

    /**
     * Avalia uma condição booleana contra o registro de origem.
     *
     * @param source registro que disparou o evento (pode ainda NÃO estar salvo em BEFORE_*)
     * @param jexl   expressão (ex.: {@code R_RequestType_ID == 5000019 && Summary =~ '.*urgente.*'})
     * @param vars   variáveis extras (contexto de sessão, tokens); pode ser vazio
     * @return resultado booleano; {@code false} em erro/ausência (fail-safe)
     */
    boolean evaluateBoolean(PO source, String jexl, Map<String, Object> vars);

    /**
     * Avalia uma expressão que retorna um valor (mapa de campo {@code EXPRESSION},
     * localizador de alvo). Fase B/C.
     *
     * @return o valor avaliado, ou {@code null} em erro/ausência
     */
    Object evaluate(PO source, String jexl, Map<String, Object> vars);
}
