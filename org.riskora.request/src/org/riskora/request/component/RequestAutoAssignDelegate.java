package org.riskora.request.component;

import org.adempiere.base.annotation.EventTopicDelegate;
import org.adempiere.base.annotation.ModelEventTopic;
import org.adempiere.base.event.annotations.ModelEventDelegate;
import org.adempiere.base.event.annotations.po.BeforeNew;
import org.compiere.model.MRequest;
import org.compiere.util.CLogger;
import org.compiere.util.DB;
import org.compiere.util.Util;
import org.osgi.service.event.Event;
import org.riskora.request.service.RequestAssignmentResolver;

/**
 * Auto-atribuição na CRIAÇÃO (regras + IA). {@code @BeforeNew} em R_Request: se o
 * TIPO ({@code R_RequestType}) tem {@code RKR_AutoAssignMode} (R/A) + papel-pool
 * ({@code AD_Role_ID}), resolve o responsável e grava {@code SalesRep_ID}/
 * {@code AD_Role_ID} antes do insert (sem re-save).
 *
 * <p>Pula subdemandas ({@code R_RequestRelated_ID > 0}) — essas já nascem roteadas
 * pelo criador/engine. Tipo sem modo = no-op (1 SELECT barato por insert).
 */
@EventTopicDelegate
@ModelEventTopic(modelClass = MRequest.class)
public class RequestAutoAssignDelegate extends ModelEventDelegate<MRequest> {

    private static final CLogger log = CLogger.getCLogger(RequestAutoAssignDelegate.class);

    public RequestAutoAssignDelegate(MRequest po, Event event) {
        super(po, event);
    }

    @BeforeNew
    public void onBeforeNew() {
        MRequest r = getModel();
        if (r.getR_RequestRelated_ID() > 0) return; // subdemanda já roteada
        int typeId = r.getR_RequestType_ID();
        if (typeId <= 0) return;
        String trx = r.get_TrxName();

        String mode = DB.getSQLValueString(trx,
                "SELECT RKR_AutoAssignMode FROM R_RequestType WHERE R_RequestType_ID=?", typeId);
        if (Util.isEmpty(mode, true)) return; // auto-atribuição desligada no tipo

        int poolRole = DB.getSQLValueEx(trx,
                "SELECT COALESCE(AD_Role_ID,0) FROM R_RequestType WHERE R_RequestType_ID=?", typeId);
        if (poolRole <= 0) {
            log.warning("Auto-atribuição ligada no tipo " + typeId + " mas sem papel-pool (AD_Role_ID)");
            return;
        }
        String criteria = DB.getSQLValueString(trx,
                "SELECT RKR_AssignCriteria FROM R_RequestType WHERE R_RequestType_ID=?", typeId);

        int assignee = RequestAssignmentResolver.resolve(
                poolRole, mode.trim(), criteria, reqContext(r), r.getCtx(), trx);
        if (assignee > 0) {
            r.setSalesRep_ID(assignee);
            r.setAD_Role_ID(poolRole);
            log.info("Solicitação nova (tipo " + typeId + ") auto-atribuída ao usuário " + assignee);
        }
    }

    private String reqContext(MRequest r) {
        String t = r.get_ValueAsString("Title");
        return "Tipo " + r.getR_RequestType_ID()
                + (Util.isEmpty(t, true) ? "" : " | " + t)
                + (Util.isEmpty(r.getSummary(), true) ? "" : " | " + r.getSummary());
    }
}
