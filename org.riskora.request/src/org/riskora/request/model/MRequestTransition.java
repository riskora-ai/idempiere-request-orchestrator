package org.riskora.request.model;

import java.sql.ResultSet;
import java.util.Properties;

/**
 * Model of {@code RKR_Request_Transition}: maps (request type, source status, action) to
 * an outgoing action available from a board column. Has N {@link MRequestEffect}s.
 */
public class MRequestTransition extends X_RKR_Request_Transition {

    private static final long serialVersionUID = 1L;

    /**
     * Action codes of the default flow. RKR_ActionCode is free text, so a flow can add its own;
     * the Request Center treats {@link #ACTIONCODE_Complete} as the primary action and
     * {@link #ACTIONCODE_Cancel}/{@link #ACTIONCODE_Reopen} as secondary ones.
     */
    public static final String ACTIONCODE_Start = "START";
    public static final String ACTIONCODE_Wait = "WAIT";
    public static final String ACTIONCODE_FollowUp = "FOLLOW_UP";
    public static final String ACTIONCODE_Review = "REVIEW";
    public static final String ACTIONCODE_Transfer = "TRANSFER";
    public static final String ACTIONCODE_Ask = "ASK";
    public static final String ACTIONCODE_Complete = "COMPLETE";
    public static final String ACTIONCODE_Cancel = "CANCEL";
    public static final String ACTIONCODE_Reopen = "REOPEN";

    public MRequestTransition(Properties ctx, int RKR_Request_Transition_ID, String trxName) {
        super(ctx, RKR_Request_Transition_ID, trxName);
    }

    public MRequestTransition(Properties ctx, String RKR_Request_Transition_UU, String trxName) {
        super(ctx, RKR_Request_Transition_UU, trxName);
    }

    public MRequestTransition(Properties ctx, ResultSet rs, String trxName) {
        super(ctx, rs, trxName);
    }
}
