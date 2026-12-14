package org.riskora.request.model;

import java.sql.ResultSet;
import java.util.Properties;

/**
 * Model of {@code RKR_Request_Effect}: an ordered effect of a transition (closed
 * vocabulary: SET_STATUS / REASSIGN / CREATE_CHILD / NOTIFY / VALIDATE / UPDATE_FIELD /
 * CREATE_RECORD / UPDATE_RECORD / CLASSIFY_AI / RUN_ACTION).
 */
public class MRequestEffect extends X_RKR_Request_Effect {

    private static final long serialVersionUID = 1L;

    /** RUN_ACTION effect: runs an action (transition) on other request(s), with that transition's guards and effects. */
    public static final String EFFECTTYPE_RunAction = "RUN_ACTION";
    /** LINKED scope: open requests linked (AD_Table_ID/Record_ID) to the source record. */
    public static final String TARGETSCOPE_Linked = "LINKED";

    /** Child→parent relation type (R_Request.RKR_RelationType / effect): blocking (the parent waits). */
    public static final String RELATIONTYPE_Blocking = "B";
    /** Child→parent relation type: successor (the parent hands over and continues its own lifecycle). */
    public static final String RELATIONTYPE_Successor = "S";

    public static final String COLUMNNAME_RKR_RelationType = "RKR_RelationType";
    public static final String COLUMNNAME_RKR_InheritRecord = "RKR_InheritRecord";
    public static final String COLUMNNAME_RKR_TargetActionCode = "RKR_TargetActionCode";
    public static final String COLUMNNAME_R_RequestType_ID = "R_RequestType_ID";

    /** Request type of the child (CREATE_CHILD); 0 = same type as the parent. */
    public int getChildRequestType_ID() {
        return get_ColumnIndex(COLUMNNAME_R_RequestType_ID) >= 0 ? get_ValueAsInt(COLUMNNAME_R_RequestType_ID) : 0;
    }

    /** Relation type of the created child; empty = blocking. */
    public String getRelationType() {
        String v = get_ColumnIndex(COLUMNNAME_RKR_RelationType) >= 0 ? get_ValueAsString(COLUMNNAME_RKR_RelationType) : null;
        return RELATIONTYPE_Successor.equals(v) ? RELATIONTYPE_Successor : RELATIONTYPE_Blocking;
    }

    /** Whether the child inherits the parent's linked document (AD_Table_ID/Record_ID). */
    public boolean isInheritRecord() {
        return get_ColumnIndex(COLUMNNAME_RKR_InheritRecord) >= 0 && get_ValueAsBoolean(COLUMNNAME_RKR_InheritRecord);
    }

    /** Action code to run on the target (RUN_ACTION). */
    public String getTargetActionCode() {
        return get_ColumnIndex(COLUMNNAME_RKR_TargetActionCode) >= 0 ? get_ValueAsString(COLUMNNAME_RKR_TargetActionCode) : null;
    }

    public MRequestEffect(Properties ctx, int RKR_Request_Effect_ID, String trxName) {
        super(ctx, RKR_Request_Effect_ID, trxName);
    }

    public MRequestEffect(Properties ctx, String RKR_Request_Effect_UU, String trxName) {
        super(ctx, RKR_Request_Effect_UU, trxName);
    }

    public MRequestEffect(Properties ctx, ResultSet rs, String trxName) {
        super(ctx, rs, trxName);
    }
}
