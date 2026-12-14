package org.riskora.request.engine;

import java.math.BigDecimal;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Timestamp;
import java.sql.Savepoint;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Properties;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.adempiere.base.IServiceHolder;
import org.adempiere.base.Service;
import org.adempiere.exceptions.AdempiereException;
import org.compiere.model.MClient;
import org.compiere.model.MRequest;
import org.compiere.model.MRequestUpdate;
import org.compiere.model.MSysConfig;
import org.compiere.model.MTable;
import org.compiere.model.MUser;
import org.compiere.model.PO;
import org.compiere.model.POInfo;
import org.compiere.model.Query;
import org.compiere.util.CLogger;
import org.compiere.util.DB;
import org.compiere.util.Env;
import org.compiere.util.Trx;
import org.compiere.util.TrxEventListener;
import org.compiere.util.Util;
import org.riskora.request.model.MRequestEffect;
import org.riskora.request.model.MRequestTransition;
import org.riskora.request.model.X_RKR_Request_Effect;
import org.riskora.request.service.OrchestratorService;
import org.riskora.request.service.RequestAssignmentResolver;
import org.riskora.request.service.RequestTaxonomyResolver;
import org.riskora.request.service.RoutingTrail;
import org.riskora.request.spi.IRequestAIChooser;
import org.riskora.request.spi.IRequestExpressionEvaluator;
import org.riskora.request.spi.IRequestGuard;
import org.riskora.request.spi.IRequestNotifier;
import org.riskora.request.spi.RequestNotification;
import org.riskora.request.i18n.RequestMsg;

/**
 * Orchestrator engine: interprets the declarative request configuration at runtime.
 *
 * <p>Given a request and an action code, resolves the applicable transition, runs
 * its guards (VALIDATE effects), applies the remaining effects in sequence and
 * records the action in the request timeline (R_RequestUpdate).
 *
 * <p>Stateful: create one instance per operation with (ctx, trxName). It joins the
 * caller's transaction, so all effects commit or roll back together.
 */
public class OrchestratorEngine {

    private static final CLogger log = CLogger.getCLogger(OrchestratorEngine.class);

    /**
     * Re-entrancy guard for nested automations. When a {@code CREATE_RECORD} effect with
     * {@code RKR_LinkMode=NATIVE_SOURCE} creates its target (e.g. a request creating a
     * lead), the target is saved with this flag set so that {@code RequestTriggerEventHandler}
     * skips the triggers fired by that save (e.g. lead creates request). This prevents a
     * duplicate record of the pair; the source record becomes the link instead.
     */
    public static final ThreadLocal<Boolean> SUPPRESS_CASCADE = ThreadLocal.withInitial(() -> Boolean.FALSE);

    /** Maximum depth of chained actions (RUN_ACTION, action, RUN_ACTION, ...). */
    public static final int MAX_ACTION_DEPTH = 5;

    /** Stack of "R_Request_ID:ActionCode" entries running on this thread (cycle and depth detection). */
    private static final ThreadLocal<Deque<String>> ACTION_STACK = ThreadLocal.withInitial(ArrayDeque::new);

    // Parent/child link uses the native R_Request.R_RequestRelated_ID ("Master Issue"):
    // child.R_RequestRelated_ID = parent.

    private final Properties ctx;
    private final String trxName;
    // NOTIFY notifications are collected here and sent after commit (Trx.afterCommit),
    // so the action's transaction is never held open during SMTP delivery.
    private final List<RequestNotification> pendingNotifications = new ArrayList<>();

    public OrchestratorEngine(Properties ctx, String trxName) {
        this.ctx = ctx;
        this.trxName = trxName;
    }

    /**
     * Executes action {@code actionCode} on request {@code R_Request_ID}.
     *
     * @throws AdempiereException if the request does not exist, the action is not
     *         available for its current status, or a VALIDATE guard fails.
     */
    public ActionResult executeAction(int R_Request_ID, String actionCode, ActionInput input) {
        // RUN_ACTION can chain actions on other requests: reject cycles (same request+action)
        // and chains deeper than MAX_ACTION_DEPTH
        Deque<String> stack = ACTION_STACK.get();
        String key = R_Request_ID + ":" + actionCode;
        if (stack.contains(key))
            throw new AdempiereException(RequestMsg.get("REQO_ActionCycle", actionCode, R_Request_ID));
        if (stack.size() >= MAX_ACTION_DEPTH)
            throw new AdempiereException(RequestMsg.get("REQO_ActionChainTooDeep", MAX_ACTION_DEPTH));
        stack.push(key);
        try {
            return doExecuteAction(R_Request_ID, actionCode, input);
        } finally {
            stack.pop();
            if (stack.isEmpty())
                ACTION_STACK.remove();
        }
    }

    /** Reason why RUN_ACTION must skip this request+action (cycle or depth limit), or null if allowed. */
    static String chainBlockReason(int R_Request_ID, String actionCode) {
        Deque<String> stack = ACTION_STACK.get();
        if (stack.contains(R_Request_ID + ":" + actionCode))
            return "cycle (the same action is already running in this chain)";
        if (stack.size() >= MAX_ACTION_DEPTH)
            return "action chain at the limit of " + MAX_ACTION_DEPTH + " levels";
        return null;
    }

    private ActionResult doExecuteAction(int R_Request_ID, String actionCode, ActionInput input) {
        if (input == null)
            input = new ActionInput();

        MRequest req = new MRequest(ctx, R_Request_ID, trxName);
        if (req.get_ID() != R_Request_ID)
            throw new AdempiereException(RequestMsg.get("REQO_RequestNotFound", R_Request_ID));

        MRequestTransition tr = OrchestratorService.get().resolveTransition(req, actionCode, trxName);
        if (tr == null)
            throw new AdempiereException(RequestMsg.get("REQO_ActionNotAvailable", actionCode));

        List<MRequestEffect> effects = new Query(ctx, MRequestEffect.Table_Name,
                "RKR_Request_Transition_ID=? AND IsActive='Y'", trxName)
                .setParameters(tr.get_ID())
                .setOrderBy("SeqNo")
                .list();

        // 1) Guards (VALIDATE) first: they abort before any mutating effect runs.
        for (MRequestEffect ef : effects) {
            if (X_RKR_Request_Effect.RKR_EFFECTTYPE_Validate.equals(ef.getRKR_EffectType()))
                runGuard(req, ef);
        }

        // 2) Mutating effects, in sequence.
        int childId = 0;
        int createdTableId = 0, createdRecordId = 0; // last created record = navigation target
        for (MRequestEffect ef : effects) {
            String type = ef.getRKR_EffectType();
            if (type == null)
                continue;
            switch (type) {
                case X_RKR_Request_Effect.RKR_EFFECTTYPE_SetStatus:
                    applySetStatus(req, ef);
                    break;
                case X_RKR_Request_Effect.RKR_EFFECTTYPE_Reassign:
                    applyReassign(req, ef, input);
                    break;
                case X_RKR_Request_Effect.RKR_EFFECTTYPE_CreateChild:
                    childId = applyCreateChild(req, ef, input);
                    if (childId > 0) { createdTableId = MRequest.Table_ID; createdRecordId = childId; }
                    break;
                case "CREATE_RECORD":
                    int rid = createRecord(req, ef);
                    if (rid > 0) { createdTableId = ef.get_ValueAsInt("RKR_Target_Table_ID"); createdRecordId = rid; }
                    break;
                case "UPDATE_RECORD":
                    updateRecord(req, ef);
                    break;
                case "CLASSIFY_AI":
                    classifyRequestType(req, ef.get_ID());
                    break;
                case X_RKR_Request_Effect.RKR_EFFECTTYPE_UpdateField:
                    applyUpdateField(req, ef);
                    break;
                case X_RKR_Request_Effect.RKR_EFFECTTYPE_Notify:
                    applyNotify(req, ef, tr, input);
                    break;
                case MRequestEffect.EFFECTTYPE_RunAction:
                    // save first: the target's guards (e.g. the parent's NO_OPEN_CHILDREN)
                    // must see this request in its new status
                    req.saveEx();
                    runAction(req, ef, false);
                    req.load(trxName); // the target action may have changed this request (e.g. SET_STATUS CHILD)
                    break;
                case X_RKR_Request_Effect.RKR_EFFECTTYPE_Validate:
                    break; // already handled as a guard
                default:
                    log.warning("Unknown effect type: " + type);
            }
        }

        req.saveEx();
        appendTimeline(req, tr, input, childId);
        flushNotifications(); // sent after commit (immediately when there is no trx)

        return ActionResult.ok(RequestMsg.get("REQO_ActionExecuted", tr.getName()), childId)

                .withCreated(createdTableId, createdRecordId);
    }

    /** Guard (VALIDATE): evaluates the rule before the mutating effects and throws
     *  AdempiereException to abort the action if it fails. Named rules are built in; any
     *  other rule is a JEXL expression handled by {@link IRequestGuard} if registered,
     *  otherwise by {@link IRequestExpressionEvaluator}. */
    private void runGuard(MRequest req, MRequestEffect ef) {
        String rule = ef.getRKR_ValidateRule();
        if (Util.isEmpty(rule, true))
            return;
        String r = rule.trim();
        String block = null; // null = pass; otherwise the blocking message

        if ("HAS_RESPONSIBLE".equalsIgnoreCase(r)) {
            if (req.getSalesRep_ID() <= 0)
                block = RequestMsg.get("REQO_GuardNeedsResponsible");
        } else if ("NO_OPEN_CHILDREN".equalsIgnoreCase(r)) {
            if (hasOpenChildren(req))
                block = RequestMsg.get("REQO_GuardOpenChildren");
        } else if (r.length() > 10 && "FIELD_SET:".equalsIgnoreCase(r.substring(0, 10))) {
            String col = r.substring(10).trim();
            Object v = req.get_Value(col);
            if (v == null || Util.isEmpty(String.valueOf(v), true))
                block = RequestMsg.get("REQO_GuardFieldRequired", col);
        } else if (r.length() > 13 && "NO_DUPLICATE:".equalsIgnoreCase(r.substring(0, 13))) {
            block = checkNoDuplicate(req, r.substring(13), trxName);
        } else {
            // Unnamed rule: a JEXL expression that must hold for the action to proceed.
            // 1) IRequestGuard SPI, if registered (returns its own blocking message);
            // 2) otherwise IRequestExpressionEvaluator: true = pass, false = block,
            //    null (evaluation error) = fail-safe, does not block;
            // 3) neither available: ignored with a warning (never blocks the action).
            IRequestGuard guard = locateGuard();
            if (guard != null) {
                block = guard.evaluate(req.get_ID(), r, ctx, trxName);
                if (Util.isEmpty(block, true))
                    return;
            } else {
                IRequestExpressionEvaluator ev = locateExpressionEvaluator();
                if (ev == null) {
                    log.warning("VALIDATE: unknown rule and no SPI (IRequestGuard/IRequestExpressionEvaluator), ignored: " + r);
                    return;
                }
                Object res = ev.evaluate(req, r, new HashMap<>());
                if (res == null) { // evaluation error: fail-safe, does not block
                    log.warning("VALIDATE: expression could not be evaluated (ignored, does not block): " + r);
                    return;
                }
                boolean ok = (res instanceof Boolean) ? ((Boolean) res).booleanValue()
                        : "true".equalsIgnoreCase(String.valueOf(res).trim())
                        || "Y".equalsIgnoreCase(String.valueOf(res).trim());
                if (ok)
                    return;
                block = RequestMsg.get("REQO_GuardConditionFailed", r);
            }
        }

        if (block != null) {
            // Blocking message: RKR_ValidateMessage, then RKR_Message (legacy), then the default text.
            String vmsg = ef.get_ValueAsString("RKR_ValidateMessage");
            String msg = !Util.isEmpty(vmsg, true) ? vmsg
                    : !Util.isEmpty(ef.getRKR_Message(), true) ? ef.getRKR_Message()
                    : block;
            throw new AdempiereException(msg);
        }
    }

    /** True if a blocking child is still in an open status (R_Status.IsOpen). Successor children
     *  do not hold the parent back; children without a relation type count as blocking. */
    private boolean hasOpenChildren(MRequest req) {
        return new Query(ctx, MRequest.Table_Name,
                "R_RequestRelated_ID=? AND IsActive='Y' AND COALESCE(RKR_RelationType,'B')='B' AND R_Status_ID IN "
                        + "(SELECT R_Status_ID FROM R_Status WHERE IsOpen='Y')", trxName)
                .setParameters(req.get_ID()).count() > 0;
    }

    /**
     * Guard {@code NO_DUPLICATE:col1,col2,...}: blocks if another active record with the same
     * values in the given columns exists, excluding the record itself. Queries the source's own
     * table, so it works for any table configured in a trigger. On tables with
     * {@code R_Status_ID} only non-closed statuses count (a record can be recreated once the
     * previous one is closed); otherwise only IsActive is checked. Works on an unsaved {@link PO}.
     *
     * @return blocking message if a duplicate is found; {@code null} otherwise
     */
    static String checkNoDuplicate(PO src, String spec, String trxName) {
        if (src == null || Util.isEmpty(spec, true))
            return null;
        POInfo info = POInfo.getPOInfo(src.getCtx(), src.get_Table_ID());
        boolean hasActive = info != null && info.getColumnIndex("IsActive") >= 0;
        boolean hasStatus = info != null && info.getColumnIndex("R_Status_ID") >= 0;
        String[] keys = src.get_KeyColumns();
        String keyCol = (keys != null && keys.length == 1) ? keys[0] : null;

        StringBuilder where = new StringBuilder(hasActive ? "IsActive='Y'" : "1=1");
        if (hasStatus)
            where.append(" AND R_Status_ID IN (SELECT R_Status_ID FROM R_Status WHERE COALESCE(IsClosed,'N')='N')");
        java.util.List<Object> params = new java.util.ArrayList<>();
        int selfId = src.get_ID();
        if (selfId > 0 && keyCol != null) {
            where.append(" AND ").append(keyCol).append("<>?");
            params.add(selfId);
        }
        int keyCount = 0;
        for (String raw : spec.split(",")) {
            String col = raw.trim();
            if (col.isEmpty())
                continue;
            if (!col.matches("[A-Za-z0-9_]+")) { // identifiers only (SQL injection defense)
                log.warning("NO_DUPLICATE: invalid column ignored: " + col);
                continue;
            }
            Object v = src.get_Value(col);
            if (v == null) {
                where.append(" AND ").append(col).append(" IS NULL");
            } else {
                where.append(" AND ").append(col).append("=?");
                params.add(v);
            }
            keyCount++;
        }
        if (keyCount == 0)
            return null;
        int n = new Query(src.getCtx(), src.get_TableName(), where.toString(), trxName)
                .setParameters(params.toArray()).count();
        return n > 0 ? RequestMsg.get("REQO_GuardDuplicate") : null;
    }

    /**
     * Evaluates a named guard against a plain {@link PO} in trigger context (e.g.
     * {@code BEFORE_NEW}, record not saved yet). Supports {@code NO_DUPLICATE:cols} and
     * {@code FIELD_SET:col}; any other rule is a no-op here.
     *
     * @return blocking message if the guard fails; {@code null} otherwise
     */
    public static String evalGuardOnPO(PO src, String rule, String trxName) {
        if (src == null || Util.isEmpty(rule, true))
            return null;
        String r = rule.trim();
        if (r.length() > 13 && "NO_DUPLICATE:".equalsIgnoreCase(r.substring(0, 13)))
            return checkNoDuplicate(src, r.substring(13), trxName);
        if (r.length() > 10 && "FIELD_SET:".equalsIgnoreCase(r.substring(0, 10))) {
            String col = r.substring(10).trim();
            Object v = src.get_Value(col);
            if (v == null || Util.isEmpty(String.valueOf(v), true))
                return RequestMsg.get("REQO_GuardFieldRequired", col);
        }
        return null;
    }

    private IRequestGuard locateGuard() {
        try {
            IServiceHolder<IRequestGuard> ref = Service.locator().locate(IRequestGuard.class);
            return ref != null ? ref.getService() : null;
        } catch (Throwable ex) {
            log.warning("Could not locate IRequestGuard: " + ex.getMessage());
            return null;
        }
    }

    private void applySetStatus(MRequest current, MRequestEffect ef) {
        int statusId = ef.getR_Status_ID();
        if (statusId <= 0) {
            log.warning("SET_STATUS without R_Status_ID (effect " + ef.get_ID() + ")");
            return;
        }
        String scope = ef.getRKR_TargetScope();
        if (scope == null)
            scope = X_RKR_Request_Effect.RKR_TARGETSCOPE_Current;
        switch (scope) {
            case X_RKR_Request_Effect.RKR_TARGETSCOPE_Current:
                current.setR_Status_ID(statusId); // saved at the end of executeAction
                break;
            case X_RKR_Request_Effect.RKR_TARGETSCOPE_Parent:
                int parentId = current.getR_RequestRelated_ID();
                if (parentId > 0) {
                    MRequest parent = new MRequest(ctx, parentId, trxName);
                    parent.setR_Status_ID(statusId);
                    parent.saveEx();
                }
                break;
            case X_RKR_Request_Effect.RKR_TARGETSCOPE_Child:
                List<MRequest> children = new Query(ctx, MRequest.Table_Name,
                        "R_RequestRelated_ID=? AND IsActive='Y'", trxName)
                        .setParameters(current.get_ID())
                        .list();
                for (MRequest child : children) {
                    child.setR_Status_ID(statusId);
                    child.saveEx();
                }
                break;
            default:
                log.warning("Unknown TargetScope: " + scope);
        }
    }

    private void applyReassign(MRequest target, MRequestEffect ef, ActionInput input) {
        int userId = input.getRouteUserId(); // the responsible user only comes from runtime input
        int groupId = ef.getR_Group_ID() > 0 ? ef.getR_Group_ID() : input.getRouteGroupId();
        int categoryId = ef.getR_Category_ID() > 0 ? ef.getR_Category_ID() : input.getRouteCategoryId();
        int roleId = ef.getAD_Role_ID() > 0 ? ef.getAD_Role_ID() : input.getRouteRoleId();
        // no explicit user: pick one from the role's pool when the routing mode asks for it
        if (userId <= 0 && roleId > 0) {
            String rm = ef.getRKR_RoutingMode();
            if ("ROUND_ROBIN".equals(rm) || "AI".equals(rm)) {
                String aaMode = "AI".equals(rm)
                        ? RequestAssignmentResolver.MODE_AI : RequestAssignmentResolver.MODE_ROUNDROBIN;
                userId = RequestAssignmentResolver.resolve(roleId, aaMode, ef.getRKR_Message(),
                        reqContext(target), ctx, trxName);
            }
        }
        if (userId > 0)
            target.setSalesRep_ID(userId);
        if (groupId > 0)
            target.setR_Group_ID(groupId);
        if (categoryId > 0)
            target.setR_Category_ID(categoryId);
        if (roleId > 0)
            target.setAD_Role_ID(roleId);
    }

    private String reqContext(MRequest r) {
        String t = r.get_ValueAsString("Title");
        return "Request type " + r.getR_RequestType_ID()
                + (Util.isEmpty(t, true) ? "" : " | " + t)
                + (Util.isEmpty(r.getSummary(), true) ? "" : " | " + r.getSummary());
    }

    private int applyCreateChild(MRequest parent, MRequestEffect ef, ActionInput input) {
        MRequest child = new MRequest(ctx, 0, trxName);
        child.setAD_Org_ID(parent.getAD_Org_ID());
        // child type: the effect's, or the parent's when not set
        int childType = ef.getChildRequestType_ID();
        child.setR_RequestType_ID(childType > 0 ? childType : parent.getR_RequestType_ID());
        // relation: blocking (parent waits for the child) or successor (parent hands over)
        if (child.get_ColumnIndex(MRequestEffect.COLUMNNAME_RKR_RelationType) >= 0)
            child.set_ValueOfColumn(MRequestEffect.COLUMNNAME_RKR_RelationType, ef.getRelationType());
        // optionally inherit the parent's linked document (AD_Table_ID/Record_ID)
        if (ef.isInheritRecord() && parent.getAD_Table_ID() > 0 && parent.getRecord_ID() > 0) {
            child.setAD_Table_ID(parent.getAD_Table_ID());
            child.setRecord_ID(parent.getRecord_ID());
        }
        child.setSummary(buildChildSummary(parent, input));
        if (ef.getR_Status_ID() > 0)
            child.setR_Status_ID(ef.getR_Status_ID());

        int userId = input.getRouteUserId();
        int groupId = ef.getR_Group_ID() > 0 ? ef.getR_Group_ID() : input.getRouteGroupId();
        int categoryId = ef.getR_Category_ID() > 0 ? ef.getR_Category_ID() : input.getRouteCategoryId();
        // R_Request.SalesRep_ID is mandatory: routed user, otherwise the parent's
        child.setSalesRep_ID(userId > 0 ? userId : parent.getSalesRep_ID());
        if (groupId > 0)
            child.setR_Group_ID(groupId);
        if (categoryId > 0)
            child.setR_Category_ID(categoryId);

        child.setR_RequestRelated_ID(parent.get_ID());
        child.saveEx();
        return child.get_ID();
    }

    private String buildChildSummary(MRequest parent, ActionInput input) {
        String forwarded = RequestMsg.get("REQO_ForwardedFrom", parent.getDocumentNo());
        return Util.isEmpty(input.getNote(), true) ? forwarded : forwarded + " — " + input.getNote();
    }

    private void applyUpdateField(MRequest target, MRequestEffect ef) {
        String column = ef.getRKR_ColumnName();
        if (Util.isEmpty(column, true)) {
            log.warning("UPDATE_FIELD without column (effect " + ef.get_ID() + ")");
            return;
        }
        target.set_ValueOfColumn(column, ef.getRKR_NewValue());
    }

    // ---------------------------------------------------------------------
    // CREATE_RECORD: creates a record in any table
    // ---------------------------------------------------------------------

    /** Trigger handler entry point: loads the effect by ID and creates the record. */
    public int createRecord(PO source, int effectId) {
        return createRecord(source, new MRequestEffect(ctx, effectId, trxName));
    }

    /**
     * CREATE_RECORD: creates a record in any table ({@code RKR_Target_Table_ID}) through
     * the generic PO API, applying the field map ({@code RKR_Effect_FieldMap}) and the
     * link-back ({@code RKR_LinkMode}). The source is the current request in a transition,
     * or the triggering PO in a trigger.
     *
     * @return ID of the created record, or 0
     */
    public int createRecord(PO source, MRequestEffect ef) {
        int targetTableId = ef.get_ValueAsInt("RKR_Target_Table_ID");
        if (targetTableId <= 0) {
            log.warning("CREATE_RECORD without RKR_Target_Table_ID (effect " + ef.get_ID() + ")");
            return 0;
        }
        MTable table = MTable.get(ctx, targetTableId);
        PO target = table != null ? table.getPO(0, trxName) : null;
        if (target == null) {
            log.warning("CREATE_RECORD: invalid target table " + targetTableId);
            return 0;
        }
        if (source != null && target.get_ColumnIndex("AD_Org_ID") >= 0)
            target.set_ValueOfColumn("AD_Org_ID", source.getAD_Org_ID());

        applyFieldMap(target, source, ef.get_ID());
        applyLinkBack(target, source, ef);

        // fallback for mandatory SalesRep_ID (e.g. R_Request)
        if (target.get_ColumnIndex("SalesRep_ID") >= 0 && target.get_ValueAsInt("SalesRep_ID") <= 0) {
            int sr = (source != null && source.get_ColumnIndex("SalesRep_ID") >= 0)
                    ? source.get_ValueAsInt("SalesRep_ID") : 0;
            target.set_ValueOfColumn("SalesRep_ID", sr > 0 ? sr : Env.getAD_User_ID(ctx));
        }

        // NATIVE_SOURCE: the source record is linked to the created target. Nested triggers are
        // suppressed while saving the target, so its own triggers do not create a duplicate
        // source (see SUPPRESS_CASCADE).
        boolean linkSource = "NATIVE_SOURCE".equals(ef.get_ValueAsString("RKR_LinkMode"));
        if (linkSource) {
            Boolean prev = SUPPRESS_CASCADE.get();
            SUPPRESS_CASCADE.set(Boolean.TRUE);
            try { target.saveEx(); }
            finally { SUPPRESS_CASCADE.set(prev); }
        } else {
            target.saveEx();
        }
        int targetId = target.get_ID();

        // Link-back on the source: source.(AD_Table_ID, Record_ID) = created target. Uses plain SQL
        // to avoid firing model events on the source, which may be inside its own AFTER_NEW.
        if (linkSource && source != null
                && source.get_ColumnIndex("AD_Table_ID") >= 0 && source.get_ColumnIndex("Record_ID") >= 0) {
            String srcTable = MTable.get(ctx, source.get_Table_ID()).getTableName();
            DB.executeUpdateEx("UPDATE " + srcTable + " SET AD_Table_ID=?, Record_ID=? WHERE " + srcTable + "_ID=?",
                    new Object[] { targetTableId, targetId, source.get_ID() }, trxName);
            source.set_ValueNoCheck("AD_Table_ID", targetTableId);
            source.set_ValueNoCheck("Record_ID", targetId);
        }
        return targetId;
    }

    // ---------------------------------------------------------------------
    // UPDATE_RECORD: updates records in any table
    // ---------------------------------------------------------------------

    /** Trigger handler entry point: loads the effect by ID and updates the target records. */
    public int updateRecord(PO source, int effectId) {
        return updateRecord(source, new MRequestEffect(ctx, effectId, trxName));
    }

    /**
     * UPDATE_RECORD: finds records of table {@code RKR_Target_Table_ID} using
     * {@code RKR_TargetLocator} (a WHERE clause with {@code @column@} tokens read from the
     * source) and applies the field map and link-back to each. Generalizes UPDATE_FIELD,
     * which only changes the current request.
     *
     * @return number of records updated
     */
    public int updateRecord(PO source, MRequestEffect ef) {
        int targetTableId = ef.get_ValueAsInt("RKR_Target_Table_ID");
        String locator = ef.get_ValueAsString("RKR_TargetLocator");
        if (targetTableId <= 0 || Util.isEmpty(locator, true)) {
            log.warning("UPDATE_RECORD without RKR_Target_Table_ID/RKR_TargetLocator (effect " + ef.get_ID() + ")");
            return 0;
        }
        MTable table = MTable.get(ctx, targetTableId);
        if (table == null)
            return 0;
        List<Object> params = new ArrayList<>();
        String where = resolveLocatorTokens(locator, source, params);
        List<PO> targets = new Query(ctx, table.getTableName(), where, trxName)
                .setParameters(params.toArray()).list();
        String note = ef.get_ValueAsString("RKR_Message"); // optional note on the target's timeline
        int count = 0;
        for (PO target : targets) {
            applyFieldMap(target, source, ef.get_ID());
            applyLinkBack(target, source, ef);
            target.saveEx();
            appendUpdateNote(target, note);
            count++;
        }
        log.info("UPDATE_RECORD updated " + count + " record(s) of " + table.getTableName()
                + " (effect " + ef.get_ID() + ")");
        return count;
    }

    // ---------------------------------------------------------------------
    // RUN_ACTION: runs an action (transition) on other requests
    // ---------------------------------------------------------------------

    /** Trigger handler entry point: a saved document or request runs an action on the target requests. */
    public int runActionFromTrigger(PO source, int effectId) {
        return runAction(source, new MRequestEffect(ctx, effectId, trxName), true);
    }

    /**
     * RUN_ACTION: runs action {@code RKR_TargetActionCode} on each target request, through
     * that request's own guards and effects (via {@link #executeAction}). Targets by scope:
     * <ul>
     *   <li>{@code PARENT}/{@code CHILD}: parent/children of the source request;</li>
     *   <li>{@code LINKED}: open requests linked to the source record
     *       ({@code AD_Table_ID}/{@code Record_ID}), or selected by {@code RKR_TargetLocator}
     *       (WHERE on R_Request with {@code @column@} tokens read from the source);</li>
     *   <li>{@code CURRENT}: the source itself; triggers only (in a transition it would
     *       re-enter the running action).</li>
     * </ul>
     * Targets where the action is not available in the current status, or that would exceed
     * the cycle/depth limits, are skipped (logged and noted on the target). If a target's guard
     * fails: from a trigger ({@code fromTrigger}) the source is still saved, only the target
     * action's changes are rolled back (savepoint) and a note is added to the target; in a
     * transition the exception propagates and cancels the whole action.
     *
     * @return number of actions executed
     */
    int runAction(PO source, MRequestEffect ef, boolean fromTrigger) {
        String actionCode = ef.getTargetActionCode();
        if (Util.isEmpty(actionCode, true)) {
            log.warning("RUN_ACTION without RKR_TargetActionCode (effect " + ef.get_ID() + ")");
            return 0;
        }
        actionCode = actionCode.trim();
        String origin = describeOrigin(source);
        int done = 0;
        for (MRequest target : resolveRunActionTargets(source, ef, fromTrigger)) {
            String chainBlock = chainBlockReason(target.get_ID(), actionCode);
            if (chainBlock != null) {
                log.warning("RUN_ACTION " + actionCode + " on #" + target.getDocumentNo() + " skipped: " + chainBlock);
                continue;
            }
            if (OrchestratorService.get().resolveTransition(target, actionCode, trxName) == null) {
                appendRequestNote(target, RequestMsg.get("REQO_RunActionSkipped", actionCode, origin));
                continue;
            }
            ActionInput in = new ActionInput().setNote(RequestMsg.get("REQO_TriggeredBy", origin));
            if (!fromTrigger) {
                new OrchestratorEngine(ctx, trxName).executeAction(target.get_ID(), actionCode, in);
                done++;
                continue;
            }
            Trx trx = Util.isEmpty(trxName, true) ? null : Trx.get(trxName, false);
            Savepoint sp = null;
            try {
                if (trx != null)
                    sp = trx.setSavepoint(null);
                new OrchestratorEngine(ctx, trxName).executeAction(target.get_ID(), actionCode, in);
                if (sp != null)
                    trx.releaseSavepoint(sp);
                done++;
            } catch (Exception ex) {
                String msg = ex.getLocalizedMessage();
                log.warning("RUN_ACTION " + actionCode + " failed on #" + target.getDocumentNo() + ": " + msg);
                if (sp != null) {
                    try {
                        trx.rollback(sp); // undo only what the target action applied
                    } catch (Exception rb) {
                        // cannot isolate the failure: rethrow rather than leave partial effects
                        throw new AdempiereException(RequestMsg.get("REQO_RunActionRollbackFailed", actionCode, msg), ex);
                    }
                } else if (trx == null) {
                    log.warning("RUN_ACTION without trx: partial effects may remain on #" + target.getDocumentNo());
                }
                appendRequestNote(new MRequest(ctx, target.get_ID(), trxName),
                        RequestMsg.get("REQO_RunActionFailed", actionCode, msg, origin));
            }
        }
        return done;
    }

    private List<MRequest> resolveRunActionTargets(PO source, MRequestEffect ef, boolean fromTrigger) {
        String scope = ef.getRKR_TargetScope();
        if (Util.isEmpty(scope, true))
            scope = X_RKR_Request_Effect.RKR_TARGETSCOPE_Current;
        List<MRequest> out = new ArrayList<>();
        if (MRequestEffect.TARGETSCOPE_Linked.equals(scope)) {
            String locator = ef.get_ValueAsString("RKR_TargetLocator");
            StringBuilder where = new StringBuilder("R_Request.IsActive='Y' AND R_Request.R_Status_ID IN "
                    + "(SELECT R_Status_ID FROM R_Status WHERE COALESCE(IsClosed,'N')='N')");
            List<Object> params = new ArrayList<>();
            if (Util.isEmpty(locator, true)) {
                where.append(" AND R_Request.AD_Table_ID=? AND R_Request.Record_ID=?");
                params.add(source.get_Table_ID());
                params.add(source.get_ID());
            } else {
                where.append(" AND (").append(resolveLocatorTokens(locator, source, params)).append(")");
            }
            out.addAll(new Query(ctx, MRequest.Table_Name, where.toString(), trxName)
                    .setParameters(params.toArray()).setOrderBy("R_Request_ID").list());
            return out;
        }
        if (!(source instanceof MRequest)) {
            // PARENT/CHILD/CURRENT need a request source; triggers on other documents use LINKED
            MRequest asReq = source.get_Table_ID() == MRequest.Table_ID
                    ? new MRequest(ctx, source.get_ID(), trxName) : null;
            if (asReq == null || asReq.get_ID() <= 0) {
                log.warning("RUN_ACTION scope " + scope + " requires an R_Request source (effect " + ef.get_ID() + ")");
                return out;
            }
            source = asReq;
        }
        MRequest req = (MRequest) source;
        if (X_RKR_Request_Effect.RKR_TARGETSCOPE_Current.equals(scope)) {
            if (!fromTrigger) {
                log.warning("RUN_ACTION scope CURRENT in a transition ignored (it would re-enter the running action)");
                return out;
            }
            out.add(req);
            return out;
        }
        return resolveScopeTargets(req, scope);
    }

    /** Source label for the timeline, e.g. "Request #123" or "C_Order 1000456". */
    private String describeOrigin(PO source) {
        if (source instanceof MRequest)
            return RequestMsg.get("REQO_RequestNumber", ((MRequest) source).getDocumentNo());
        String dn = source.get_ColumnIndex("DocumentNo") >= 0 ? source.get_ValueAsString("DocumentNo") : null;
        if (Util.isEmpty(dn, true) && source.get_ColumnIndex("Name") >= 0)
            dn = source.get_ValueAsString("Name");
        return source.get_TableName() + " " + (Util.isEmpty(dn, true) ? "#" + source.get_ID() : dn);
    }

    private void appendRequestNote(MRequest target, String note) {
        MRequestUpdate upd = new MRequestUpdate(target);
        upd.setResult(note);
        upd.saveEx();
    }

    /** If the target is a request and a note is given, adds it as an R_RequestUpdate entry
     *  without touching the request's Summary. */
    private void appendUpdateNote(PO target, String note) {
        if (Util.isEmpty(note, true) || !(target instanceof MRequest))
            return;
        MRequestUpdate upd = new MRequestUpdate((MRequest) target);
        upd.setResult(note);
        upd.saveEx();
    }

    // ---------------------------------------------------------------------
    // Routing (trigger self-apply): classifies the triggering record itself
    // ---------------------------------------------------------------------

    /**
     * Applies an effect to the record that fired the trigger (e.g. routing in R_Request
     * {@code BEFORE_NEW} setting {@code R_RequestType_ID}/{@code R_Group_ID}/{@code AD_Role_ID}).
     * Uses the {@code RKR_Effect_FieldMap} resolver (CONSTANT / SOURCE_COLUMN / EXPRESSION)
     * with {@code target==source}, plus the single-column form
     * ({@code RKR_ColumnName}/{@code RKR_NewValue}).
     *
     * <p><b>Does not save</b>: in {@code BEFORE_*} the values go in with the pending
     * insert/update (calling {@code saveEx} here would recurse). Columns missing on the
     * target are ignored.
     *
     * @return 1 if applied, 0 if there was nothing to do
     */
    public int applyFieldMapsToCurrent(PO po, int effectId) {
        if (po == null || effectId <= 0)
            return 0;
        MRequestEffect ef = new MRequestEffect(ctx, effectId, trxName);
        int typeBefore = (po instanceof MRequest) ? po.get_ValueAsInt("R_RequestType_ID") : 0;
        applyFieldMap(po, po, effectId);
        String col = ef.getRKR_ColumnName(); // optional single-column form
        if (!Util.isEmpty(col, true) && po.get_ColumnIndex(col) >= 0)
            po.set_ValueOfColumn(col, coerce(po, col, ef.getRKR_NewValue()));
        if (po instanceof MRequest) {
            // routing trail entry only when the rule actually changed the request type
            int typeAfter = po.get_ValueAsInt("R_RequestType_ID");
            if (typeAfter > 0 && typeAfter != typeBefore) {
                String nm = DB.getSQLValueString(trxName,
                        "SELECT Name FROM R_RequestType WHERE R_RequestType_ID=?", typeAfter);
                RoutingTrail.append((MRequest) po, "Tipo: "
                        + (Util.isEmpty(nm, true) ? "#" + typeAfter : nm) + " (regra)");
            }
            // the type may have changed: re-run auto-assignment here so the result does not depend
            // on the order of RequestAutoAssignDelegate. No-op if the type has no auto-assign.
            RequestAssignmentResolver.applyAutoAssign((MRequest) po, true);
        }
        return 1;
    }

    // ---------------------------------------------------------------------
    // CLASSIFY_AI: an AI chooser picks the request type from the content
    // ---------------------------------------------------------------------

    /**
     * Classifies the request: asks the {@link IRequestAIChooser} (feature {@code CLASSIFY}) to
     * pick, among the active request types, the one whose scope best matches the content.
     * Candidates are {@code id -> "Name — Description"}, so the classification knowledge lives
     * in each type's Description rather than in a trigger prompt. Sets {@code R_RequestType_ID}
     * on the record and derives {@code R_Group_ID} from the taxonomy when the type has exactly
     * one group.
     *
     * <p>Does not save (in {@code BEFORE_NEW} the values go in with the insert). No chooser
     * registered, low confidence or error: <b>no-op</b>, the current type is kept. The trigger
     * condition is expected to skip requests whose type was set manually. The effect's
     * {@code RKR_Message} optionally overrides the default guidance.
     *
     * @return chosen R_RequestType_ID, or 0 if not classified
     */
    public int classifyRequestType(PO po, int effectId) {
        if (po == null || po.get_Table_ID() != MRequest.Table_ID) return 0;
        IRequestAIChooser chooser = locateChooser();
        if (chooser == null) return 0;

        int currentType = po.get_ValueAsInt("R_RequestType_ID");
        LinkedHashMap<Integer, String> options = new LinkedHashMap<>();
        PreparedStatement ps = null;
        ResultSet rs = null;
        try {
            ps = DB.prepareStatement("SELECT R_RequestType_ID, Name, COALESCE(Description,'') "
                    + "FROM R_RequestType WHERE IsActive='Y' AND AD_Client_ID IN (0,?) ORDER BY Name", trxName);
            ps.setInt(1, po.getAD_Client_ID());
            rs = ps.executeQuery();
            while (rs.next()) {
                int id = rs.getInt(1);
                String label = rs.getString(2);
                String desc = rs.getString(3);
                if (!Util.isEmpty(desc, true)) label = label + " — " + desc;
                options.put(id, label);
            }
        } catch (Exception ex) {
            log.warning("CLASSIFY_AI: could not list types (no-op): " + ex.getMessage());
            return 0;
        } finally {
            DB.close(rs, ps);
        }
        if (options.size() < 2) return 0; // nothing to choose from

        String guidance = new MRequestEffect(ctx, effectId, trxName).getRKR_Message();
        if (Util.isEmpty(guidance, true))
            guidance = classifyGuidance();
        String content = buildRequestContent(po);

        IRequestAIChooser.Result res = chooser.choose(options, guidance, content, "CLASSIFY", ctx);
        int chosen = res == null ? 0 : res.id;
        if (chosen <= 0 || !options.containsKey(chosen)) return 0; // no confident choice: keep current type

        po.set_ValueOfColumn("R_RequestType_ID", chosen);
        // routing trail: chosen type with confidence and reason
        String typeName = DB.getSQLValueString(trxName,
                "SELECT Name FROM R_RequestType WHERE R_RequestType_ID=?", chosen);
        String conf = (res != null && res.confidence > 0) ? " · " + Math.round(res.confidence * 100) + "%" : "";
        RoutingTrail.append((MRequest) po, "Tipo: " + (Util.isEmpty(typeName, true) ? "#" + chosen : typeName)
                + " (IA" + conf + ")"
                + (res == null || Util.isEmpty(res.reason, true) ? "" : " — " + res.reason.trim()));
        // group from the taxonomy, only when the type has exactly one group
        try {
            List<Integer> groups = RequestTaxonomyResolver.get().groupsForType(ctx, chosen, 0, trxName);
            if (groups != null && groups.size() == 1 && po.get_ColumnIndex("R_Group_ID") >= 0) {
                po.set_ValueOfColumn("R_Group_ID", groups.get(0));
                String gName = DB.getSQLValueString(trxName,
                        "SELECT Name FROM R_Group WHERE R_Group_ID=?", groups.get(0));
                if (!Util.isEmpty(gName, true)) RoutingTrail.append((MRequest) po, "Grupo: " + gName);
            }
        } catch (Exception ex) {
            log.warning("CLASSIFY_AI: group derivation failed (continuing with the type only): " + ex.getMessage());
        }
        // re-assign by the classified type (forced), so the result does not depend on the order
        // of this handler and RequestAutoAssignDelegate (both @BeforeNew)
        if (po instanceof MRequest)
            RequestAssignmentResolver.applyAutoAssign((MRequest) po, true);
        log.info("CLASSIFY_AI: type " + currentType + " → " + chosen);
        return chosen;
    }

    /** Default classification guidance, overridable by SysConfig RKR_CLASSIFY_AI_GUIDANCE. */
    private String classifyGuidance() {
        String g = MSysConfig.getValue("RKR_CLASSIFY_AI_GUIDANCE", "", Env.getAD_Client_ID(ctx));
        return Util.isEmpty(g, true)
                ? "Classify the request by choosing the TYPE whose scope (description) best matches the content."
                : g;
    }

    /** Content sent to the classifier: title and summary. */
    private String buildRequestContent(PO po) {
        String title = po.get_ValueAsString("Title");
        String summary = po.get_ValueAsString("Summary");
        StringBuilder sb = new StringBuilder();
        if (!Util.isEmpty(title, true)) sb.append(title.trim()).append("\n");
        if (!Util.isEmpty(summary, true)) sb.append(summary.trim());
        return sb.toString().trim();
    }

    private IRequestAIChooser locateChooser() {
        try {
            IServiceHolder<IRequestAIChooser> ref = Service.locator().locate(IRequestAIChooser.class);
            return ref != null ? ref.getService() : null;
        } catch (Throwable ex) {
            log.warning("Could not locate IRequestAIChooser: " + ex.getMessage());
            return null;
        }
    }

    /** Replaces {@code @column@} tokens in the locator with {@code ?} and adds the source values to params. */
    private String resolveLocatorTokens(String locator, PO source, List<Object> params) {
        Matcher m = Pattern.compile("@(\\w+)@").matcher(locator);
        StringBuffer sb = new StringBuffer();
        while (m.find()) {
            Object v = source != null ? source.get_Value(m.group(1)) : null;
            params.add(v);
            m.appendReplacement(sb, "?");
        }
        m.appendTail(sb);
        return sb.toString();
    }

    private void applyFieldMap(PO target, PO source, int effectId) {
        String sql = "SELECT RKR_TargetColumnName, RKR_SourceKind, RKR_SourceValue "
                + "FROM RKR_Effect_FieldMap WHERE RKR_Request_Effect_ID=? AND IsActive='Y' ORDER BY SeqNo";
        PreparedStatement ps = null;
        ResultSet rs = null;
        try {
            ps = DB.prepareStatement(sql, trxName);
            ps.setInt(1, effectId);
            rs = ps.executeQuery();
            while (rs.next()) {
                String col = rs.getString(1);
                if (Util.isEmpty(col, true) || target.get_ColumnIndex(col) < 0)
                    continue;
                Object raw = resolveMapValue(source, rs.getString(2), rs.getString(3));
                target.set_ValueOfColumn(col, coerce(target, col, raw));
            }
        } catch (Exception ex) {
            throw new AdempiereException(RequestMsg.get("REQO_FieldMapFailed", ex.getMessage()), ex);
        } finally {
            DB.close(rs, ps);
        }
    }

    private Object resolveMapValue(PO source, String kind, String val) {
        if ("CONSTANT".equals(kind))
            return val;
        if ("SOURCE_COLUMN".equals(kind))
            return (source != null && !Util.isEmpty(val, true)) ? source.get_Value(val.trim()) : null;
        if ("EXPRESSION".equals(kind)) {
            IRequestExpressionEvaluator ev = locateExpressionEvaluator();
            if (ev == null) {
                log.warning("CREATE_RECORD EXPRESSION without SPI, null value: " + val);
                return null;
            }
            return ev.evaluate(source, val, new HashMap<>());
        }
        return null;
    }

    /** Converts the value (typically a CONSTANT string) to the target column's type. */
    private Object coerce(PO target, String col, Object v) {
        if (v == null)
            return null;
        POInfo info = POInfo.getPOInfo(target.getCtx(), target.get_Table_ID());
        int idx = info != null ? info.getColumnIndex(col) : -1;
        if (idx < 0)
            return v;
        Class<?> clazz = info.getColumnClass(idx);
        String s = String.valueOf(v).trim();
        try {
            if (clazz == Integer.class)
                return Integer.valueOf(s);
            if (clazz == BigDecimal.class)
                return new BigDecimal(s);
            if (clazz == Boolean.class)
                return "Y".equalsIgnoreCase(s) || "true".equalsIgnoreCase(s);
            if (clazz == Timestamp.class)
                return Timestamp.valueOf(s.length() <= 10 ? s + " 00:00:00" : s);
        } catch (Exception ex) {
            log.warning("CREATE_RECORD: coercion " + col + "=" + s + " to " + clazz.getSimpleName() + " failed: " + ex.getMessage());
        }
        return v;
    }

    private void applyLinkBack(PO target, PO source, MRequestEffect ef) {
        String mode = ef.get_ValueAsString("RKR_LinkMode");
        // NATIVE_SOURCE links the source, not the target (handled in createRecord).
        if (Util.isEmpty(mode, true) || "NONE".equals(mode) || "NATIVE_SOURCE".equals(mode) || source == null)
            return;
        int sourceId = source.get_ID();
        switch (mode) {
            case "NATIVE_REQUEST":
                if (target.get_ColumnIndex("AD_Table_ID") >= 0)
                    target.set_ValueOfColumn("AD_Table_ID", source.get_Table_ID());
                if (target.get_ColumnIndex("Record_ID") >= 0)
                    target.set_ValueOfColumn("Record_ID", sourceId);
                break;
            case "RELATED_REQUEST":
                if (target.get_ColumnIndex("R_RequestRelated_ID") >= 0)
                    target.set_ValueOfColumn("R_RequestRelated_ID", sourceId);
                if (target.get_ColumnIndex(MRequestEffect.COLUMNNAME_RKR_RelationType) >= 0)
                    target.set_ValueOfColumn(MRequestEffect.COLUMNNAME_RKR_RelationType, ef.getRelationType());
                break;
            case "FK_COLUMN":
                String fk = ef.get_ValueAsString("RKR_LinkColumnName");
                if (!Util.isEmpty(fk, true) && target.get_ColumnIndex(fk) >= 0)
                    target.set_ValueOfColumn(fk, sourceId);
                break;
            default:
                log.warning("CREATE_RECORD: unknown RKR_LinkMode: " + mode);
        }
    }

    private IRequestExpressionEvaluator locateExpressionEvaluator() {
        try {
            IServiceHolder<IRequestExpressionEvaluator> ref =
                    Service.locator().locate(IRequestExpressionEvaluator.class);
            return ref != null ? ref.getService() : null;
        } catch (Throwable ex) {
            log.warning("Could not locate IRequestExpressionEvaluator: " + ex.getMessage());
            return null;
        }
    }

    private void appendTimeline(MRequest req, MRequestTransition tr, ActionInput input, int childId) {
        StringBuilder sb = new StringBuilder("[Acao: ").append(tr.getRKR_ActionCode()).append("] ")
                .append(tr.getName());
        if (!Util.isEmpty(input.getNote(), true))
            sb.append(" — ").append(input.getNote());
        if (childId > 0)
            sb.append(" (filha #").append(childId).append(")");
        MRequestUpdate upd = new MRequestUpdate(req);
        upd.setResult(sb.toString());
        upd.saveEx();
    }

    // =========================================================================
    // NOTIFY: collects recipients and message; sends after commit.
    // =========================================================================

    /** Queues a notification: resolves targets by scope, recipients (role pool or
     *  responsible user) and message; sent after commit. */
    private void applyNotify(MRequest req, MRequestEffect ef, MRequestTransition tr, ActionInput input) {
        String scope = ef.getRKR_TargetScope();
        if (scope == null)
            scope = X_RKR_Request_Effect.RKR_TARGETSCOPE_Current;
        for (MRequest t : resolveScopeTargets(req, scope)) {
            List<Integer> recipients = resolveRecipients(t, ef);
            if (recipients.isEmpty()) {
                log.warning("NOTIFY without recipient for #" + t.getDocumentNo() + " (effect " + ef.get_ID() + ")");
                continue;
            }
            String subject = RequestMsg.get("REQO_NotifySubject", t.getDocumentNo(), tr.getName());
            String body = buildNotifyBody(t, ef, tr, input);
            pendingNotifications.add(new RequestNotification(
                    t.get_ID(), t.getDocumentNo(), recipients, subject, body, tr.getRKR_ActionCode()));
        }
    }

    /** Targets by scope: CURRENT = this request, PARENT = its parent, CHILD = its children (R_RequestRelated_ID). */
    private List<MRequest> resolveScopeTargets(MRequest req, String scope) {
        List<MRequest> out = new ArrayList<>();
        if (X_RKR_Request_Effect.RKR_TARGETSCOPE_Parent.equals(scope)) {
            int pid = req.getR_RequestRelated_ID();
            if (pid > 0) {
                MRequest p = new MRequest(ctx, pid, trxName);
                if (p.get_ID() == pid) out.add(p);
            }
        } else if (X_RKR_Request_Effect.RKR_TARGETSCOPE_Child.equals(scope)) {
            out.addAll(new Query(ctx, MRequest.Table_Name, "R_RequestRelated_ID=? AND IsActive='Y'", trxName)
                    .setParameters(req.get_ID()).list());
        } else {
            out.add(req); // CURRENT (default)
        }
        return out;
    }

    /** Recipients: all active users of the effect's role (AD_Role_ID) if set; otherwise the responsible user. */
    private List<Integer> resolveRecipients(MRequest t, MRequestEffect ef) {
        List<Integer> out = new ArrayList<>();
        if (ef.getAD_Role_ID() > 0) {
            int[] ids = new Query(ctx, MUser.Table_Name,
                    "IsActive='Y' AND AD_User_ID IN (SELECT AD_User_ID FROM AD_User_Roles WHERE AD_Role_ID=? AND IsActive='Y')",
                    trxName).setParameters(ef.getAD_Role_ID()).getIDs();
            for (int id : ids)
                out.add(Integer.valueOf(id));
            return out;
        }
        if (t.getSalesRep_ID() > 0)
            out.add(Integer.valueOf(t.getSalesRep_ID()));
        return out;
    }

    /** Body: RKR_Message with {number}/{title}/{summary}/{action}/{note}/{responsible} tokens, or the default text. */
    private String buildNotifyBody(MRequest t, MRequestEffect ef, MRequestTransition tr, ActionInput input) {
        String title = t.get_ValueAsString("Title");
        if (Util.isEmpty(title, true))
            title = t.getSummary();
        String tmpl = ef.getRKR_Message();
        if (Util.isEmpty(tmpl, true))
            return RequestMsg.get("REQO_NotifyBody", t.getDocumentNo(),
                    Util.isEmpty(title, true) ? "" : " - " + title, tr.getName(),
                    Util.isEmpty(input.getNote(), true) ? "" : ": " + input.getNote());
        // Portuguese token aliases are kept for backward compatibility with existing messages
        String responsible = t.getSalesRep_ID() > 0 ? userName(t.getSalesRep_ID()) : "";
        return tmpl
                .replace("{number}", nz(t.getDocumentNo()))
                .replace("{numero}", nz(t.getDocumentNo()))
                .replace("{nro}", nz(t.getDocumentNo()))
                .replace("{title}", nz(title))
                .replace("{titulo}", nz(title))
                .replace("{summary}", nz(t.getSummary()))
                .replace("{resumo}", nz(t.getSummary()))
                .replace("{action}", nz(tr.getName()))
                .replace("{acao}", nz(tr.getName()))
                .replace("{note}", nz(input.getNote()))
                .replace("{nota}", nz(input.getNote()))
                .replace("{responsible}", responsible)
                .replace("{responsavel}", responsible);
    }

    private String userName(int userId) {
        MUser u = MUser.get(ctx, userId);
        return u != null ? u.getName() : ("#" + userId);
    }

    private static String nz(String s) {
        return s == null ? "" : s;
    }

    /** Sends the queued notifications after commit (Trx.afterCommit) so the transaction is
     *  not held during delivery. Without a transaction, sends immediately. */
    private void flushNotifications() {
        if (pendingNotifications.isEmpty())
            return;
        final List<RequestNotification> toSend = new ArrayList<>(pendingNotifications);
        pendingNotifications.clear();
        Trx trx = Util.isEmpty(trxName, true) ? null : Trx.get(trxName, false);
        if (trx != null) {
            trx.addTrxEventListener(new TrxEventListener() {
                @Override public void afterCommit(Trx t, boolean success) { if (success) sendAll(toSend); }
                @Override public void afterRollback(Trx t, boolean success) { }
                @Override public void afterClose(Trx t) { }
            });
        } else {
            sendAll(toSend);
        }
    }

    /** Delivers outside the action's transaction: through {@link IRequestNotifier} if a host
     *  platform registers one, otherwise by native iDempiere e-mail. */
    private void sendAll(List<RequestNotification> list) {
        IRequestNotifier notifier = null;
        try {
            IServiceHolder<IRequestNotifier> ref = Service.locator().locate(IRequestNotifier.class);
            notifier = ref != null ? ref.getService() : null;
        } catch (Throwable ex) {
            log.warning("Could not locate IRequestNotifier: " + ex.getMessage());
        }
        for (RequestNotification n : list) {
            try {
                if (notifier != null)
                    notifier.notify(n, ctx, null);
                else
                    sendNativeEmail(n);
            } catch (Throwable ex) {
                log.warning("NOTIFY failed for #" + n.getDocumentNo() + ": " + ex.getMessage());

            }
        }
    }

    /** Default delivery: iDempiere e-mail to each recipient AD_User. */
    private void sendNativeEmail(RequestNotification n) {
        MClient client = MClient.get(ctx);
        for (Integer uid : n.getRecipientUserIds()) {
            if (uid == null || uid.intValue() <= 0)
                continue;
            boolean ok = client.sendEMail(uid.intValue(), n.getSubject(), n.getBody(), null);
            if (!ok)
                log.warning("NOTIFY: e-mail not sent to user " + uid + " (#" + n.getDocumentNo()
                        + ") — check AD_User.EMail and SMTP");

        }
    }
}
