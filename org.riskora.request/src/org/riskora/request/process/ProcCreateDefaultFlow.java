package org.riskora.request.process;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.adempiere.exceptions.AdempiereException;
import org.compiere.model.MRefList;
import org.compiere.model.MRequest;
import org.compiere.model.MRequestType;
import org.compiere.model.MStatus;
import org.compiere.model.MStatusCategory;
import org.compiere.model.MSysConfig;
import org.compiere.model.MTable;
import org.compiere.model.MUser;
import org.compiere.model.PO;
import org.compiere.process.ProcessInfoParameter;
import org.compiere.process.SvrProcess;
import org.compiere.util.DB;
import org.compiere.util.Env;
import org.riskora.request.i18n.RequestMsg;
import org.riskora.request.model.MRequestEffect;
import org.riskora.request.model.MRequestTransition;
import org.riskora.request.service.RequestBoardConfig;

import static org.riskora.request.service.RequestBoardConfig.STATUS_Done;
import static org.riskora.request.service.RequestBoardConfig.STATUS_FollowUp;
import static org.riskora.request.service.RequestBoardConfig.STATUS_InProgress;
import static org.riskora.request.service.RequestBoardConfig.STATUS_InReview;
import static org.riskora.request.service.RequestBoardConfig.STATUS_Open;
import static org.riskora.request.service.RequestBoardConfig.STATUS_Waiting;

/**
 * "Create Default Request Flow": gives a tenant a working request flow in one step, so the
 * orchestrator does something on an install without seeded data (it has no transitions until
 * someone configures them).
 *
 * <p>Creates, in the tenant of the context (organization *):
 * <ul>
 *   <li>a status category with the 6 statuses the Request Center knows by value
 *       (OPEN, IN_PROGRESS, FOLLOW_UP, WAITING, IN_REVIEW, DONE);</li>
 *   <li>the request type "General", pointing to that category;</li>
 *   <li>the transitions and effects of the default flow (start, wait, follow up, review,
 *       transfer, ask, complete, cancel, reopen), valid for every request type;</li>
 *   <li>optionally, the Lead integration: a "Sales" request type, a follow-up request for each
 *       new lead and the request status following the lead status.</li>
 * </ul>
 * Names are written in the language of the session (they are tenant data, not dictionary).
 * Refuses to run when the tenant already has active transitions, so it never duplicates a flow.
 */
public class ProcCreateDefaultFlow extends SvrProcess {

    private static final String TRANSITION_TABLE = MRequestTransition.Table_Name;
    private static final String TRIGGER_TABLE = "RKR_Request_Trigger";
    private static final String FIELDMAP_TABLE = "RKR_Effect_FieldMap";

    /** Lead status values that end the follow-up (core list: Converted, Expired, Recycled). */
    private static final String[] LEAD_CLOSED = { "C", "E", "R" };
    private static final String LEAD_NEW = "N";

    private boolean p_IncludeLeadFlow;

    private final Map<String, MStatus> statuses = new LinkedHashMap<>();
    private int transitions;
    private int triggers;
    private int types;

    @Override
    protected void prepare() {
        for (ProcessInfoParameter p : getParameter()) {
            if ("RKR_IncludeLeadFlow".equals(p.getParameterName()))
                p_IncludeLeadFlow = p.getParameterAsBoolean();
        }
    }

    @Override
    protected String doIt() throws Exception {
        int clientId = getAD_Client_ID();
        if (clientId <= 0)
            throw new AdempiereException(msg("REQO_DF_TenantRequired"));
        int existing = DB.getSQLValueEx(get_TrxName(),
                "SELECT COUNT(*) FROM " + TRANSITION_TABLE + " WHERE AD_Client_ID=? AND IsActive='Y'", clientId);
        if (existing > 0)
            throw new AdempiereException(msg("REQO_DF_AlreadyExists", existing));
        // flow the Request Center shows today (0 = none): if there is one, point it to the new
        // category; if not, the new one is found as the tenant default
        int boardBefore = RequestBoardConfig.statusCategoryId(getCtx());

        MStatusCategory category = createCategory(clientId);
        MRequestType general = createType(category, msg("REQO_DF_TypeGeneral"), !hasDefaultType(clientId));
        createTransitions(clientId);
        if (p_IncludeLeadFlow)
            createLeadFlow(category);

        StringBuilder result = new StringBuilder(msg("REQO_DF_Created",
                statuses.size(), types, transitions, triggers));
        if (boardBefore > 0) {
            setBoardCategory(clientId, category.get_ID());
            result.append(" ").append(msg("REQO_DF_BoardConfigured", category.getName()));
        }
        addLog(0, null, null, general.getName(), MRequestType.Table_ID, general.get_ID());
        return result.toString();
    }

    // ---------------------------------------------------------------------
    // Statuses and types
    // ---------------------------------------------------------------------

    private MStatusCategory createCategory(int clientId) {
        MStatusCategory category = new MStatusCategory(getCtx(), 0, get_TrxName());
        category.setAD_Org_ID(0);
        category.setName(msg("REQO_DF_CategoryName"));
        category.setIsDefault(DB.getSQLValueEx(get_TrxName(),
                "SELECT COUNT(*) FROM R_StatusCategory WHERE AD_Client_ID=? AND IsActive='Y' AND IsDefault='Y'",
                clientId) == 0);
        category.saveEx();

        status(category, STATUS_Open, "REQO_DF_StatusOpen", 10, true);
        status(category, STATUS_InProgress, "REQO_DF_StatusInProgress", 20, false);
        status(category, STATUS_FollowUp, "REQO_DF_StatusFollowUp", 30, false);
        status(category, STATUS_Waiting, "REQO_DF_StatusWaiting", 40, false);
        status(category, STATUS_InReview, "REQO_DF_StatusInReview", 50, false);
        status(category, STATUS_Done, "REQO_DF_StatusDone", 60, false);
        return category;
    }

    private void status(MStatusCategory category, String value, String nameKey, int seqNo, boolean isDefault) {
        MStatus st = new MStatus(getCtx(), 0, get_TrxName());
        st.setAD_Org_ID(0);
        st.setR_StatusCategory_ID(category.get_ID());
        st.setValue(value);
        st.setName(msg(nameKey));
        st.setSeqNo(seqNo);
        st.setIsDefault(isDefault);
        boolean closed = STATUS_Done.equals(value);
        st.setIsOpen(!closed);
        st.setIsClosed(closed);
        // not "final close": a final close marks the request processed and Reopen stops working
        st.setIsFinalClose(false);
        if (st.get_ColumnIndex(RequestBoardConfig.COLUMNNAME_RKR_Color) >= 0)
            st.set_ValueOfColumn(RequestBoardConfig.COLUMNNAME_RKR_Color, RequestBoardConfig.defaultStatusColor(value));
        st.saveEx();
        statuses.put(value, st);
    }

    private boolean hasDefaultType(int clientId) {
        return DB.getSQLValueEx(get_TrxName(),
                "SELECT COUNT(*) FROM R_RequestType WHERE AD_Client_ID=? AND IsActive='Y' AND IsDefault='Y'",
                clientId) > 0;
    }

    private MRequestType createType(MStatusCategory category, String name, boolean isDefault) {
        MRequestType type = new MRequestType(getCtx(), 0, get_TrxName());
        type.setAD_Org_ID(0);
        type.setName(name);
        type.setR_StatusCategory_ID(category.get_ID());
        type.setIsDefault(isDefault);
        type.saveEx();
        types++;
        return type;
    }

    // ---------------------------------------------------------------------
    // Transitions (valid for every request type: R_RequestType_ID empty)
    // ---------------------------------------------------------------------

    private void createTransitions(int clientId) {
        for (String from : new String[] { STATUS_Open, STATUS_FollowUp, STATUS_Waiting, STATUS_InReview }) {
            transition(from, "REQO_DF_ActStart", MRequestTransition.ACTIONCODE_Start, 10, null, "REQO_DF_DescStart", STATUS_InProgress);
            complete(from);
        }
        cancel(STATUS_Open);

        transition(STATUS_InProgress, "REQO_DF_ActWait", MRequestTransition.ACTIONCODE_Wait, 20, null, "REQO_DF_DescWait", STATUS_Waiting);
        transition(STATUS_InProgress, "REQO_DF_ActFollowUp", MRequestTransition.ACTIONCODE_FollowUp, 30, null, "REQO_DF_DescFollowUp", STATUS_FollowUp);
        transition(STATUS_InProgress, "REQO_DF_ActReview", MRequestTransition.ACTIONCODE_Review, 40, null, "REQO_DF_DescReview", STATUS_InReview);
        MRequestTransition transfer = transition(STATUS_InProgress, "REQO_DF_ActTransfer",
                MRequestTransition.ACTIONCODE_Transfer, 50, null, "REQO_DF_DescTransfer", null);
        save(effect(transfer, 10, EffectType.REASSIGN, msg("REQO_DF_EffReassign"), null),
                m -> m.setRKR_RoutingMode(MRequestEffect.RKR_ROUTINGMODE_Prompt));
        // no role on the effect = the notification goes to the (new) responsible
        save(effect(transfer, 20, EffectType.NOTIFY, msg("REQO_DF_EffNotifyNew"), null),
                m -> m.setRKR_Message(msg("REQO_DF_NotifyNewText")));
        complete(STATUS_InProgress);
        cancel(STATUS_InProgress);

        transition(STATUS_Done, "REQO_DF_ActReopen", MRequestTransition.ACTIONCODE_Reopen, 10, null, "REQO_DF_DescReopen", STATUS_InProgress);

        // "Ask": from any status, creates a related request for someone else and waits for it
        MRequestTransition ask = transition(null, "REQO_DF_ActAsk", MRequestTransition.ACTIONCODE_Ask, 15,
                msg("REQO_DF_AskPrompt"), "REQO_DF_DescAsk", STATUS_Waiting);
        save(effect(ask, 20, EffectType.CREATE_CHILD, msg("REQO_DF_EffCreateRelated"), statuses.get(STATUS_Open)),
                m -> m.setRKR_RoutingMode(MRequestEffect.RKR_ROUTINGMODE_Prompt));
    }

    private void complete(String from) {
        MRequestTransition tr = transition(from, "REQO_DF_ActComplete", MRequestTransition.ACTIONCODE_Complete, 90,
                null, "REQO_DF_DescComplete", STATUS_Done);
        save(effect(tr, 5, EffectType.VALIDATE, msg("REQO_DF_EffBlockOpenRelated"), null), m -> {
            m.setRKR_ValidateRule("NO_OPEN_CHILDREN");
            m.setRKR_Message(msg("REQO_DF_OpenRelatedMsg"));
        });
    }

    private void cancel(String from) {
        transition(from, "REQO_DF_ActCancel", MRequestTransition.ACTIONCODE_Cancel, 100,
                msg("REQO_DF_CancelPrompt"), "REQO_DF_DescCancel", STATUS_Done);
    }

    /**
     * One transition, plus its SET_STATUS effect when {@code toStatus} is given.
     * {@code from} null = available in every status.
     */
    private MRequestTransition transition(String from, String nameKey, String actionCode, int seqNo,
            String confirmPrompt, String descKey, String toStatus) {
        MRequestTransition tr = new MRequestTransition(getCtx(), 0, get_TrxName());
        tr.setAD_Org_ID(0);
        tr.setName(msg(nameKey));
        if (from != null)
            tr.setR_Status_ID(statuses.get(from).get_ID());
        tr.setRKR_ActionCode(actionCode);
        tr.setSeqNo(seqNo);
        tr.setRKR_ConfirmPrompt(confirmPrompt);
        tr.setDescription(msg(descKey));
        tr.saveEx();
        transitions++;
        if (toStatus != null) {
            MStatus to = statuses.get(toStatus);
            effect(tr, 10, EffectType.SET_STATUS, msg("REQO_DF_EffSetStatus", to.getName()), to).saveEx();
        }
        return tr;
    }

    // ---------------------------------------------------------------------
    // Effects
    // ---------------------------------------------------------------------

    /** Effect types used here (values of the RKR_EffectType list). */
    private static final class EffectType {
        static final String SET_STATUS = MRequestEffect.RKR_EFFECTTYPE_SetStatus;
        static final String REASSIGN = MRequestEffect.RKR_EFFECTTYPE_Reassign;
        static final String NOTIFY = MRequestEffect.RKR_EFFECTTYPE_Notify;
        static final String CREATE_CHILD = MRequestEffect.RKR_EFFECTTYPE_CreateChild;
        static final String VALIDATE = MRequestEffect.RKR_EFFECTTYPE_Validate;
        static final String CREATE_RECORD = "CREATE_RECORD";
        static final String UPDATE_RECORD = "UPDATE_RECORD";
    }

    /** Unsaved effect; {@code tr} null = trigger effect. */
    private MRequestEffect effect(MRequestTransition tr, int seqNo, String type, String name, MStatus status) {
        MRequestEffect ef = new MRequestEffect(getCtx(), 0, get_TrxName());
        ef.setAD_Org_ID(0);
        if (tr != null)
            ef.setRKR_Request_Transition_ID(tr.get_ID());
        ef.setSeqNo(seqNo);
        ef.setRKR_EffectType(type);
        ef.setRKR_TargetScope(MRequestEffect.RKR_TARGETSCOPE_Current);
        ef.setName(name);
        if (status != null)
            ef.setR_Status_ID(status.get_ID());
        return ef;
    }

    private interface Setup<T> { void apply(T t); }

    private MRequestEffect save(MRequestEffect ef, Setup<MRequestEffect> setup) {
        setup.apply(ef);
        ef.saveEx();
        return ef;
    }

    // ---------------------------------------------------------------------
    // Lead integration (AD_User with IsSalesLead)
    // ---------------------------------------------------------------------

    private void createLeadFlow(MStatusCategory category) {
        MRequestType sales = createType(category, msg("REQO_DF_TypeSales"), false);

        // one active request per source record and type (the lead creates only one follow-up)
        MRequestEffect noDup = effect(null, 10, EffectType.VALIDATE, msg("REQO_DF_EffNoDuplicate"), null);
        noDup.setRKR_ValidateRule("NO_DUPLICATE:AD_Table_ID,Record_ID,R_RequestType_ID");
        noDup.setRKR_Message(msg("REQO_DF_NoDuplicateMsg"));
        noDup.saveEx();
        trigger(MRequest.Table_ID, "BEFORE_NEW", null,
                "AD_Table_ID != null && AD_Table_ID > 0 && Record_ID != null && Record_ID > 0",
                noDup, 10);

        // new lead -> follow-up request linked to it (AD_Table_ID/Record_ID)
        MRequestEffect create = effect(null, 10, EffectType.CREATE_RECORD, msg("REQO_DF_EffLeadCreated"), null);
        create.set_ValueOfColumn("RKR_Target_Table_ID", MRequest.Table_ID);
        create.set_ValueOfColumn("RKR_LinkMode", "NATIVE_REQUEST");
        create.saveEx();
        fieldMap(create, 10, "R_RequestType_ID", "CONSTANT", String.valueOf(sales.get_ID()));
        fieldMap(create, 20, "R_Status_ID", "CONSTANT", String.valueOf(statuses.get(STATUS_Open).get_ID()));
        fieldMap(create, 30, "Summary", "SOURCE_COLUMN", "Name");
        trigger(MUser.Table_ID, "AFTER_NEW", null, "IsSalesLead == 'Y'", create, 40);

        // lead status -> request status, from the active values of the LeadStatus list
        // (installs add their own values; anything not new/closed means "in progress")
        Map<String, List<String>> byStatus = new LinkedHashMap<>();
        byStatus.put(STATUS_Open, new ArrayList<>());
        byStatus.put(STATUS_InProgress, new ArrayList<>());
        byStatus.put(STATUS_Done, new ArrayList<>());
        for (String value : leadStatusValues()) {
            String to = LEAD_NEW.equals(value) ? STATUS_Open : isLeadClosed(value) ? STATUS_Done : STATUS_InProgress;
            byStatus.get(to).add(value);
        }
        int seq = 50;
        for (Map.Entry<String, List<String>> e : byStatus.entrySet()) {
            if (e.getValue().isEmpty())
                continue;
            MStatus to = statuses.get(e.getKey());
            List<String> names = new ArrayList<>();
            StringBuilder condition = new StringBuilder();
            for (String v : e.getValue()) {
                names.add(MRefList.getListName(getCtx(), MUser.LEADSTATUS_AD_Reference_ID, v));
                if (condition.length() > 0)
                    condition.append(" || ");
                condition.append("LeadStatus == '").append(v).append("'");
            }
            String leadNames = String.join(" / ", names);
            MRequestEffect mirror = effect(null, 10, EffectType.UPDATE_RECORD,
                    truncate(msg("REQO_DF_EffLeadMirror", leadNames, to.getName()), 60), null);
            mirror.set_ValueOfColumn("RKR_Target_Table_ID", MRequest.Table_ID);
            mirror.set_ValueOfColumn("RKR_TargetLocator", "AD_Table_ID=" + MUser.Table_ID
                    + " AND Record_ID=@AD_User_ID@ AND R_RequestType_ID=" + sales.get_ID() + " AND IsActive='Y'");
            mirror.setRKR_Message(msg("REQO_DF_LeadMirrorNote", leadNames));
            mirror.saveEx();
            fieldMap(mirror, 10, "R_Status_ID", "CONSTANT", String.valueOf(to.get_ID()));
            trigger(MUser.Table_ID, "AFTER_CHANGE", "LeadStatus", condition.toString(), mirror, seq++);
        }
    }

    private List<String> leadStatusValues() {
        List<String> values = new ArrayList<>();
        for (List<Object> row : DB.getSQLArrayObjectsEx(get_TrxName(),
                "SELECT Value FROM AD_Ref_List WHERE AD_Reference_ID=? AND IsActive='Y' ORDER BY Value",
                MUser.LEADSTATUS_AD_Reference_ID))
            values.add((String) row.get(0));
        return values;
    }

    private static boolean isLeadClosed(String value) {
        for (String v : LEAD_CLOSED)
            if (v.equals(value))
                return true;
        return false;
    }

    private void trigger(int tableId, String event, String watchColumns, String condition, MRequestEffect ef, int seqNo) {
        PO t = MTable.get(getCtx(), TRIGGER_TABLE).getPO(0, get_TrxName());
        t.setAD_Org_ID(0);
        t.set_ValueOfColumn("Name", ef.getName());
        t.set_ValueOfColumn("AD_Table_ID", tableId);
        t.set_ValueOfColumn("RKR_TriggerEvent", event);
        t.set_ValueOfColumn("RKR_WatchColumns", watchColumns);
        t.set_ValueOfColumn("RKR_Condition", condition);
        t.set_ValueOfColumn("RKR_Request_Effect_ID", ef.get_ID());
        t.set_ValueOfColumn("SeqNo", seqNo);
        t.saveEx();
        triggers++;
    }

    private void fieldMap(MRequestEffect ef, int seqNo, String column, String kind, String value) {
        PO m = MTable.get(getCtx(), FIELDMAP_TABLE).getPO(0, get_TrxName());
        m.setAD_Org_ID(0);
        m.set_ValueOfColumn("RKR_Request_Effect_ID", ef.get_ID());
        m.set_ValueOfColumn("SeqNo", seqNo);
        m.set_ValueOfColumn("RKR_TargetColumnName", column);
        m.set_ValueOfColumn("RKR_SourceKind", kind);
        m.set_ValueOfColumn("RKR_SourceValue", value);
        m.saveEx();
    }

    // ---------------------------------------------------------------------

    /** Points the Request Center of the tenant to the new category (tenant-level SysConfig). */
    private void setBoardCategory(int clientId, int categoryId) {
        MSysConfig sc = new org.compiere.model.Query(getCtx(), MSysConfig.Table_Name,
                "Name=? AND AD_Client_ID=? AND AD_Org_ID=0", get_TrxName())
                .setParameters(RequestBoardConfig.SYSCONFIG_STATUSCATEGORY, clientId)
                .first();
        if (sc == null) {
            sc = new MSysConfig(getCtx(), 0, get_TrxName());
            sc.setAD_Org_ID(0);
            sc.setName(RequestBoardConfig.SYSCONFIG_STATUSCATEGORY);
            sc.setConfigurationLevel(MSysConfig.CONFIGURATIONLEVEL_Client);
        }
        sc.setValue(String.valueOf(categoryId));
        sc.saveEx();
    }

    private String msg(String key, Object... args) {
        return RequestMsg.get(getCtx(), key, args);
    }

    private static String truncate(String s, int max) {
        return s.length() <= max ? s : s.substring(0, max);
    }
}
