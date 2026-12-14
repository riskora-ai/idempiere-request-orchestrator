package org.riskora.request.service;

import java.util.List;

import org.compiere.model.MRequest;
import org.compiere.model.Query;
import org.riskora.request.model.MRequestEffect;
import org.riskora.request.model.MRequestTransition;

/**
 * Orchestrator facade (singleton), usable from other bundles. Resolves, from the
 * declarative {@code RKR_Request_Transition} configuration, which outgoing actions a
 * request has; the UI renders its buttons from this.
 *
 * <p>No cache (always read from the database): the configuration rarely changes and the
 * volume is low.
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

    /** WHERE matching the transitions applicable to the request (type + status, NULL =
     *  wildcard), scoped to the request's client (and System). */
    private static final String WHERE_APPLICABLE =
            "IsActive='Y'"
            + " AND AD_Client_ID IN (0, ?)"
            + " AND (R_RequestType_ID IS NULL OR R_RequestType_ID=?)"
            + " AND (R_Status_ID IS NULL OR R_Status_ID=?)";

    /** Most specific first (non-null status and type win over the wildcard). */
    private static final String ORDER_SPECIFIC =
            "R_Status_ID NULLS LAST, R_RequestType_ID NULLS LAST, SeqNo";

    /**
     * Outgoing actions available for the request, most specific first, then by SeqNo.
     */
    public List<MRequestTransition> getAvailableActions(MRequest request, String trxName) {
        return new Query(request.getCtx(), MRequestTransition.Table_Name, WHERE_APPLICABLE, trxName)
                .setParameters(request.getAD_Client_ID(), request.getR_RequestType_ID(), request.getR_Status_ID())
                .setOrderBy(ORDER_SPECIFIC)
                .list();
    }

    /**
     * Resolves the applicable transition for (request, action code): the most specific one,
     * or {@code null} if none matches.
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
     * Active effects of a transition, ordered by SeqNo. The UI inspects them to know what the
     * action requires (routing, child creation, ConfirmPrompt).
     */
    public List<MRequestEffect> getEffects(MRequestTransition tr, String trxName) {
        return new Query(tr.getCtx(), MRequestEffect.Table_Name,
                "RKR_Request_Transition_ID=? AND IsActive='Y'", trxName)
                .setParameters(tr.get_ID())
                .setOrderBy("SeqNo")
                .list();
    }
}
