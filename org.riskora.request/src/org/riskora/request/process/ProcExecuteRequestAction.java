package org.riskora.request.process;

import org.adempiere.exceptions.AdempiereException;
import org.compiere.process.ProcessInfoParameter;
import org.compiere.process.SvrProcess;
import org.riskora.request.engine.ActionInput;
import org.riskora.request.engine.ActionResult;
import org.riskora.request.engine.OrchestratorEngine;
import org.riskora.request.i18n.RequestMsg;

/**
 * Processo genérico "Executar Ação da Solicitação" — ponto de entrada único da
 * UI (botão na janela nativa de R_Request) que delega ao {@link OrchestratorEngine}.
 * Substitui a pilha de processos "executar comando" por UM processo config-driven:
 * o código da ação ({@code RKR_ActionCode}) seleciona a transição; o motor resolve
 * os efeitos a partir da config {@code RKR_Request_*}.
 */
public class ProcExecuteRequestAction extends SvrProcess {

    private String p_RKR_ActionCode;
    private String p_Note;
    private int p_AD_User_ID;

    @Override
    protected void prepare() {
        for (ProcessInfoParameter p : getParameter()) {
            String name = p.getParameterName();
            if (name == null)
                continue;
            switch (name) {
                case "RKR_ActionCode":
                    p_RKR_ActionCode = p.getParameterAsString();
                    break;
                case "Note":
                    p_Note = p.getParameterAsString();
                    break;
                case "AD_User_ID":
                    p_AD_User_ID = p.getParameterAsInt();
                    break;
                default:
                    break;
            }
        }
    }

    @Override
    protected String doIt() throws Exception {
        int reqId = getRecord_ID();
        if (reqId <= 0)
            throw new AdempiereException(RequestMsg.get("REQO_NoRequestSelected"));
        if (p_RKR_ActionCode == null || p_RKR_ActionCode.isEmpty())
            throw new AdempiereException(RequestMsg.get("REQO_ActionCodeRequired"));


        ActionInput input = new ActionInput()
                .setNote(p_Note)
                .setRouteUserId(p_AD_User_ID);

        OrchestratorEngine engine = new OrchestratorEngine(getCtx(), get_TrxName());
        ActionResult r = engine.executeAction(reqId, p_RKR_ActionCode, input);
        return r.getMessage();
    }
}
