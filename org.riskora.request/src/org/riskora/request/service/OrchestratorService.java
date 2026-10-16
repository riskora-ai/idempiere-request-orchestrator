package org.riskora.request.service;

import java.util.List;

import org.compiere.model.MRequest;
import org.compiere.model.Query;
import org.riskora.request.model.MRequestEffect;
import org.riskora.request.model.MRequestTransition;

/**
 * Fachada do orquestrador, consumida cross-bundle (padrão singleton do fork,
 * igual {@code EntitlementService.get()}). Resolve, a partir da config
 * declarativa {@code RKR_Request_Transition}, quais "ações de saída" uma
 * solicitação tem — a UI renderiza os botões a partir disto.
 *
 * <p>Sem cache (postura MVP "sempre fresh do banco"): a config muda raramente
 * e o volume é baixo.
 */
public class OrchestratorService {

    private static volatile OrchestratorService instance;

    public static OrchestratorService get() {
        if (instance == null) {
            synchronized (OrchestratorService.class) {
                if (instance == null)
                    instance = new OrchestratorService();
            }
        }
        return instance;
    }

    /** WHERE que casa transições aplicáveis à solicitação (tipo+status, com
     *  NULL = curinga), escopado ao client da solicitação (+ System 0). */
    private static final String WHERE_APPLICABLE =
            "IsActive='Y'"
            + " AND AD_Client_ID IN (0, ?)"
            + " AND (R_RequestType_ID IS NULL OR R_RequestType_ID=?)"
            + " AND (R_Status_ID IS NULL OR R_Status_ID=?)";

    /** Mais específico primeiro (status e tipo não-nulos vencem o curinga). */
    private static final String ORDER_SPECIFIC =
            "R_Status_ID NULLS LAST, R_RequestType_ID NULLS LAST, SeqNo";

    /**
     * Ações de saída disponíveis para a solicitação, ordenadas (específico
     * primeiro, depois SeqNo).
     */
    public List<MRequestTransition> getAvailableActions(MRequest request, String trxName) {
        return new Query(request.getCtx(), MRequestTransition.Table_Name, WHERE_APPLICABLE, trxName)
                .setParameters(request.getAD_Client_ID(), request.getR_RequestType_ID(), request.getR_Status_ID())
                .setOrderBy(ORDER_SPECIFIC)
                .list();
    }

    /**
     * Resolve a transição aplicável para (solicitação, código de ação).
     * Devolve a mais específica; {@code null} se nenhuma casar.
     */
    public MRequestTransition resolveTransition(MRequest request, String actionCode, String trxName) {
        return new Query(request.getCtx(), MRequestTransition.Table_Name,
                WHERE_APPLICABLE + " AND RKR_ActionCode=?", trxName)
                .setParameters(request.getAD_Client_ID(), request.getR_RequestType_ID(),
                        request.getR_Status_ID(), actionCode)
                .setOrderBy(ORDER_SPECIFIC)
                .first();
    }

    /**
     * Efeitos de uma transição (ordenados por SeqNo). A UI inspeciona pra saber
     * o que a ação exige (roteamento / criar filha / ConfirmPrompt).
     */
    public List<MRequestEffect> getEffects(MRequestTransition tr, String trxName) {
        return new Query(tr.getCtx(), MRequestEffect.Table_Name,
                "RKR_Request_Transition_ID=? AND IsActive='Y'", trxName)
                .setParameters(tr.get_ID())
                .setOrderBy("SeqNo")
                .list();
    }
}
