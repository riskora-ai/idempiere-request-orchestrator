package org.riskora.request.process;

import org.adempiere.exceptions.AdempiereException;
import org.compiere.process.ProcessInfoParameter;
import org.compiere.process.SvrProcess;
import org.riskora.request.engine.ActionInput;
import org.riskora.request.engine.ActionResult;
import org.riskora.request.engine.OrchestratorEngine;
import org.riskora.request.i18n.RequestMsg;

/**
 * Generic "Execute Request Action" process: the UI entry point (a button on the
 * R_Request window) that delegates to {@link OrchestratorEngine}. The action code
 * ({@code RKR_ActionCode}) selects the transition; the engine resolves the effects
 * from the {@code RKR_Request_*} configuration.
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
