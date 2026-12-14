package org.riskora.request.component;

import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.adempiere.base.Service;
import org.adempiere.base.IServiceHolder;
import org.adempiere.base.event.AbstractEventHandler;
import org.adempiere.base.event.IEventTopics;
import org.adempiere.exceptions.AdempiereException;
import org.compiere.model.MRequest;
import org.compiere.model.PO;
import org.compiere.util.CLogger;
import org.compiere.util.DB;
import org.compiere.util.Env;
import org.compiere.util.Trx;
import org.compiere.util.TrxEventListener;
import org.compiere.util.Util;
import org.osgi.service.event.Event;
import org.riskora.request.engine.ActionInput;
import org.riskora.request.engine.OrchestratorEngine;
import org.riskora.request.model.MRequestEffect;
import org.riskora.request.spi.IRequestExpressionEvaluator;

/**
 * Configuration-driven event trigger engine. Fires the triggers defined in
 * {@code RKR_Request_Trigger} on PO model events of the watched tables. For each
 * matching trigger it evaluates the optional JEXL condition (via SPI) and runs either:
 * <ul>
 *   <li>an effect: {@code VALIDATE} runs the guard on the source PO and throws
 *       {@code AdempiereException} if it fails (in {@code BEFORE_*} this aborts the
 *       insert/update, which is how {@code NO_DUPLICATE} prevents duplicates);
 *       {@code CREATE_RECORD}, {@code UPDATE_RECORD}, {@code UPDATE_FIELD},
 *       {@code RUN_ACTION} and {@code CLASSIFY_AI} delegate to {@link OrchestratorEngine};</li>
 *   <li>or a transition: calls {@code OrchestratorEngine.executeAction} (R_Request source only).</li>
 * </ul>
 */
public class RequestTriggerEventHandler extends AbstractEventHandler {

    private static final CLogger log = CLogger.getCLogger(RequestTriggerEventHandler.class);

    /**
     * AD_Table_IDs watched by at least one active trigger. Loaded lazily on the first event
     * (when the database is available, not at startup) and discarded when a trigger is saved
     * on this server. Trigger conditions and effects are still read fresh on each event in
     * {@link #loadTriggers}.
     */
    private volatile Set<Integer> watchedTableIds = null;

    private static final String TRIGGER_TABLE = "RKR_Request_Trigger";

    @Override
    protected void initialize() {
        // Do NOT query the database here. This DS component (immediate=true) can activate
        // on a cold start before the iDempiere database connection exists
        // (DB.getDatabase()==null); a query would fail and no table would ever be registered.
        // Instead, the four PO topics are registered globally and filtered by table in
        // doHandleEvent (lazy cache).
        registerEvent(IEventTopics.PO_BEFORE_NEW);
        registerEvent(IEventTopics.PO_AFTER_NEW);
        registerEvent(IEventTopics.PO_BEFORE_CHANGE);
        registerEvent(IEventTopics.PO_AFTER_CHANGE);
    }

    /**
     * Discards the watched-tables cache after the saved trigger commits. Before the commit,
     * a reload (outside the transaction) would not see the new trigger and would cache the
     * old list.
     */
    private void resetWatchedTablesAfterCommit(String trxName) {
        Trx trx = trxName != null ? Trx.get(trxName, false) : null;
        if (trx == null) {
            watchedTableIds = null;
            return;
        }
        trx.addTrxEventListener(new TrxEventListener() {
            @Override
            public void afterCommit(Trx t, boolean success) {
                if (success)
                    watchedTableIds = null;
            }

            @Override
            public void afterRollback(Trx t, boolean success) {
            }

            @Override
            public void afterClose(Trx t) {
            }
        });
    }

    /** Tables watched by active triggers; null while the database is not ready (retried on the next event). */
    private Set<Integer> getWatchedTableIds() {
        Set<Integer> local = watchedTableIds;
        if (local != null) return local;
        if (DB.getDatabase() == null) return null; // database not ready: do not cache the failure
        Set<Integer> loaded = new HashSet<>();
        String sql = "SELECT DISTINCT AD_Table_ID FROM RKR_Request_Trigger WHERE IsActive='Y'";
        PreparedStatement ps = null; ResultSet rs = null;
        try {
            ps = DB.prepareStatement(sql, null);
            rs = ps.executeQuery();
            while (rs.next()) loaded.add(rs.getInt(1));
        } catch (Exception ex) {
            log.warning("RequestTriggerEventHandler: could not load the watched tables (" + ex.getMessage() + ")");
            return null; // retried on the next event
        } finally {
            DB.close(rs, ps);
        }
        watchedTableIds = loaded;
        log.info("Orchestrator: tables watched by triggers = " + loaded);
        return loaded;
    }

    @Override
    protected void doHandleEvent(Event event) {
        // Re-entrancy guard: a NATIVE_SOURCE effect suppresses the triggers fired by saving its
        // target, so the pair is not duplicated (see OrchestratorEngine.SUPPRESS_CASCADE).
        if (Boolean.TRUE.equals(OrchestratorEngine.SUPPRESS_CASCADE.get())) return;
        PO po = getPO(event);
        if (po == null) return;
        String evt = eventFor(event.getTopic());
        if (evt == null) return;
        // a trigger was created/changed: reload the watched tables on the next event, no restart needed
        if (TRIGGER_TABLE.equals(po.get_TableName())) {
            if (evt.startsWith("AFTER"))
                resetWatchedTablesAfterCommit(po.get_TrxName());
            return;
        }

        // PO topics are registered for all tables: filter in memory so that only tables with
        // an active trigger reach loadTriggers, avoiding a query on every PO save.
        Set<Integer> watched = getWatchedTableIds();
        if (watched == null || !watched.contains(po.get_Table_ID())) return;

        List<Object[]> triggers = loadTriggers(po.get_Table_ID(), evt, po.getAD_Client_ID(), po.get_TrxName());
        if (triggers.isEmpty()) return;

        // Rule chain (firewall / activation-group style): when a matching rule stops its group,
        // the following rules of the same group are skipped. Ungrouped rules always run.
        Set<String> stoppedGroups = new HashSet<>();

        for (Object[] t : triggers) {
            // t = {triggerId, condition, watchCols, effectId, transitionId, matchGroup, stopsGroup}
            String condition = (String) t[1];
            String watchCols = (String) t[2];
            int effectId = (Integer) t[3];
            int transitionId = (Integer) t[4];
            String matchGroup = (String) t[5];
            boolean stopsGroup = "Y".equals(t[6]);
            boolean grouped = !Util.isEmpty(matchGroup, true);

            if (grouped && stoppedGroups.contains(matchGroup))
                continue;

            // *_CHANGE: fire only if one of the watched columns changed
            if ((evt.endsWith("CHANGE")) && !Util.isEmpty(watchCols, true) && !anyChanged(po, watchCols))
                continue;

            // JEXL condition (via SPI): empty = always; set but no evaluator = not fired (fail-safe)
            if (!Util.isEmpty(condition, true) && !evalCondition(po, condition))
                continue;

            if (effectId > 0)
                runEffect(po, effectId, evt);
            else if (transitionId > 0)
                runTransition(po, transitionId);

            if (grouped && stopsGroup)
                stoppedGroups.add(matchGroup);
        }
    }

    /** Runs the trigger's effect against the source PO. */
    private void runEffect(PO po, int effectId, String evt) {
        String[] eff = loadEffect(effectId, po.get_TrxName()); // {type, validateRule, message}
        if (eff == null) return;
        String type = eff[0];
        if ("VALIDATE".equals(type)) {
            String block = OrchestratorEngine.evalGuardOnPO(po, eff[1], po.get_TrxName());
            if (!Util.isEmpty(block, true)) {
                String msg = Util.isEmpty(eff[2], true) ? block : eff[2];
                throw new AdempiereException(msg); // in BEFORE_* this aborts the insert/update
            }
        } else if ("CREATE_RECORD".equals(type)) {
            new OrchestratorEngine(po.getCtx(), po.get_TrxName()).createRecord(po, effectId);
        } else if ("UPDATE_RECORD".equals(type)) {
            new OrchestratorEngine(po.getCtx(), po.get_TrxName()).updateRecord(po, effectId);
        } else if ("UPDATE_FIELD".equals(type)) {
            // routing/triage: applies the effect to the triggering record itself (e.g. type/group in BEFORE_NEW)
            new OrchestratorEngine(po.getCtx(), po.get_TrxName()).applyFieldMapsToCurrent(po, effectId);
        } else if (MRequestEffect.EFFECTTYPE_RunAction.equals(type)) {
            // saved document runs an action on linked requests. AFTER_* only: in BEFORE_* the
            // record is not written yet and the target request would read the old state.
            if (!evt.startsWith("AFTER")) {
                log.warning("RUN_ACTION trigger requires an AFTER_* event; ignored on " + evt + " (effect " + effectId + ")");
                return;
            }
            new OrchestratorEngine(po.getCtx(), po.get_TrxName()).runActionFromTrigger(po, effectId);
        } else if ("CLASSIFY_AI".equals(type)) {
            new OrchestratorEngine(po.getCtx(), po.get_TrxName()).classifyRequestType(po, effectId);
        } else {
            log.info("Trigger: effect " + type + " not supported via trigger yet. Effect " + effectId);
        }
    }

    /** Runs an orchestrator transition; the source must be an R_Request. */
    private void runTransition(PO po, int transitionId) {
        if (po.get_Table_ID() != MRequest.Table_ID) {
            log.warning("Trigger->transition requires an R_Request source; ignored for table " + po.get_Table_ID());
            return;
        }
        int reqId = po.get_ID();
        if (reqId <= 0) return; // needs a saved request (use AFTER_*)
        String actionCode = DB.getSQLValueString(po.get_TrxName(),
                "SELECT RKR_ActionCode FROM RKR_Request_Transition WHERE RKR_Request_Transition_ID=?", transitionId);
        if (Util.isEmpty(actionCode, true)) return;
        try {
            new OrchestratorEngine(po.getCtx(), po.get_TrxName())
                    .executeAction(reqId, actionCode, new ActionInput());
        } catch (Exception ex) {
            log.warning("Trigger->transition " + actionCode + " failed for req " + reqId + ": " + ex.getMessage());
        }
    }

    /** Triggers of the record's client plus System (client 0) triggers, which apply to all clients. */
    private List<Object[]> loadTriggers(int tableId, String evt, int clientId, String trx) {
        List<Object[]> out = new ArrayList<>();
        String sql = "SELECT RKR_Request_Trigger_ID, RKR_Condition, RKR_WatchColumns, "
                + "COALESCE(RKR_Request_Effect_ID,0), COALESCE(RKR_Request_Transition_ID,0), "
                + "COALESCE(RKR_MatchGroup,''), COALESCE(RKR_StopsGroup,'N') "
                + "FROM RKR_Request_Trigger WHERE IsActive='Y' AND AD_Table_ID=? AND RKR_TriggerEvent=? "
                + "AND AD_Client_ID IN (0,?) "
                + "ORDER BY SeqNo, RKR_Request_Trigger_ID";
        PreparedStatement ps = null; ResultSet rs = null;
        try {
            ps = DB.prepareStatement(sql, trx);
            ps.setInt(1, tableId);
            ps.setString(2, evt);
            ps.setInt(3, clientId);
            rs = ps.executeQuery();
            while (rs.next())
                out.add(new Object[] { rs.getInt(1), rs.getString(2), rs.getString(3), rs.getInt(4), rs.getInt(5),
                        rs.getString(6), rs.getString(7) });
        } catch (Exception ex) {
            log.warning("loadTriggers failed: " + ex.getMessage());
        } finally {
            DB.close(rs, ps);
        }
        return out;
    }

    /** @return {type, validateRule, message}, or null if not found */
    private String[] loadEffect(int effectId, String trx) {
        PreparedStatement ps = null; ResultSet rs = null;
        try {
            ps = DB.prepareStatement("SELECT RKR_EffectType, RKR_ValidateRule, RKR_Message "
                    + "FROM RKR_Request_Effect WHERE RKR_Request_Effect_ID=?", trx);
            ps.setInt(1, effectId);
            rs = ps.executeQuery();
            if (rs.next())
                return new String[] { rs.getString(1), rs.getString(2), rs.getString(3) };
        } catch (Exception ex) {
            log.warning("loadEffect failed: " + ex.getMessage());
        } finally {
            DB.close(rs, ps);
        }
        return null;
    }

    private boolean anyChanged(PO po, String watchCols) {
        for (String raw : watchCols.split(",")) {
            String col = raw.trim();
            if (!col.isEmpty() && po.is_ValueChanged(col))
                return true;
        }
        return false;
    }

    private boolean evalCondition(PO po, String jexl) {
        try {
            IServiceHolder<IRequestExpressionEvaluator> ref =
                    Service.locator().locate(IRequestExpressionEvaluator.class);
            IRequestExpressionEvaluator ev = ref != null ? ref.getService() : null;
            if (ev == null) {
                log.warning("Trigger with a condition but no IRequestExpressionEvaluator — not fired: " + jexl);
                return false; // fail-safe: without an evaluator the condition is not met
            }
            Map<String, Object> vars = new HashMap<>();
            vars.put("#AD_User_ID", Env.getAD_User_ID(po.getCtx()));
            return ev.evaluateBoolean(po, jexl, vars);
        } catch (Throwable ex) {
            log.warning("Could not evaluate the trigger condition: " + ex.getMessage());

            return false;
        }
    }

    private static String eventFor(String topic) {
        if (IEventTopics.PO_BEFORE_NEW.equals(topic))    return "BEFORE_NEW";
        if (IEventTopics.PO_AFTER_NEW.equals(topic))     return "AFTER_NEW";
        if (IEventTopics.PO_BEFORE_CHANGE.equals(topic)) return "BEFORE_CHANGE";
        if (IEventTopics.PO_AFTER_CHANGE.equals(topic))  return "AFTER_CHANGE";
        return null;
    }
}
