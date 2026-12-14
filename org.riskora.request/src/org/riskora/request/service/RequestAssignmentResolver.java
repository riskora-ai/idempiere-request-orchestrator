package org.riskora.request.service;

import java.util.LinkedHashMap;
import java.util.Properties;

import org.adempiere.base.IServiceHolder;
import org.adempiere.base.Service;
import org.compiere.model.MRequest;
import org.compiere.util.CLogger;
import org.compiere.util.DB;
import org.compiere.util.Util;
import org.riskora.request.spi.IRequestAIChooser;
import org.riskora.request.i18n.RequestMsg;

/**
 * Resolves the person responsible for a request from a pool role and a mode. Used both on
 * creation (per-type {@code @BeforeNew} delegate) and in the flow (REASSIGN effect with
 * RoutingMode ROUND_ROBIN/AI).
 *
 * <p><b>Rules + AI.</b> The pool (members of the role) is the guardrail. In AI mode the
 * generic {@link IRequestAIChooser} (if registered) picks WITHIN the pool and only commits
 * when confident; in every other case (mode R, low confidence, no chooser, error) it falls
 * back to <b>load-based round-robin</b>: the pool member with the fewest open requests. The
 * load logic (candidate labels and the {@link #leastLoaded} fallback) is person-specific
 * and lives here, not in the chooser.
 */
public final class RequestAssignmentResolver {

    private static final CLogger log = CLogger.getCLogger(RequestAssignmentResolver.class);

    public static final String MODE_ROUNDROBIN = "R";
    public static final String MODE_AI = "A";

    private RequestAssignmentResolver() {}

    /**
     * Auto-assignment on creation, by request TYPE: reads {@code RKR_AutoAssignMode},
     * {@code AD_Role_ID} (pool) and {@code RKR_AssignCriteria} from {@code R_RequestType} and
     * sets {@code SalesRep_ID}/{@code AD_Role_ID} on the request (without saving; meant for
     * {@code @BeforeNew}).
     *
     * <p>Shared by {@code RequestAutoAssignDelegate} and the AI classification (which must
     * re-assign when it changes the type). Handles the undefined order of the two
     * {@code @BeforeNew} handlers:
     * <ul>
     *   <li>the delegate calls with {@code force=false} (skips if already assigned);</li>
     *   <li>the classification calls with {@code force=true} after setting the type
     *       (re-assigns by the classified type, overriding whichever ran first).</li>
     * </ul>
     * Sub-requests ({@code R_RequestRelated_ID>0}) are skipped. Type without a mode = no-op.
     *
     * @return {@code true} if assigned
     */
    public static boolean applyAutoAssign(MRequest r, boolean force) {
        if (r == null || r.getR_RequestRelated_ID() > 0) return false;
        if (!force && r.getSalesRep_ID() > 0) return false; // already assigned and not forced
        int typeId = r.getR_RequestType_ID();
        if (typeId <= 0) return false;
        String trx = r.get_TrxName();
        String mode = DB.getSQLValueString(trx,
                "SELECT RKR_AutoAssignMode FROM R_RequestType WHERE R_RequestType_ID=?", typeId);
        if (Util.isEmpty(mode, true)) return false; // auto-assign disabled for the type
        int poolRole = DB.getSQLValueEx(trx,
                "SELECT COALESCE(AD_Role_ID,0) FROM R_RequestType WHERE R_RequestType_ID=?", typeId);
        if (poolRole <= 0) {
            log.warning("Auto-assign enabled on type " + typeId + " but without a pool role (AD_Role_ID)");
            return false;
        }
        String criteria = DB.getSQLValueString(trx,
                "SELECT RKR_AssignCriteria FROM R_RequestType WHERE R_RequestType_ID=?", typeId);
        int assignee = resolve(poolRole, mode.trim(), criteria, reqContext(r), r.getCtx(), trx);
        if (assignee > 0) {
            r.setSalesRep_ID(assignee);
            r.setAD_Role_ID(poolRole);
            log.info("Auto-assign (type " + typeId + (force ? ", after classification" : "") + "): user " + assignee);
            String nm = DB.getSQLValueString(trx, "SELECT Name FROM AD_User WHERE AD_User_ID=?", assignee);
            RoutingTrail.append(r, RequestMsg.get("REQO_TrailResponsible", Util.isEmpty(nm, true) ? "#" + assignee : nm));
            return true;
        }
        return false;
    }

    /** Request summary used as context for the assignment AI. */
    private static String reqContext(MRequest r) {
        String t = r.get_ValueAsString("Title");
        return "Request type " + r.getR_RequestType_ID()
                + (Util.isEmpty(t, true) ? "" : " | " + t)
                + (Util.isEmpty(r.getSummary(), true) ? "" : " | " + r.getSummary());
    }

    /**
     * @return AD_User_ID chosen from the pool, or 0 if the pool is empty.
     */
    public static int resolve(int poolRoleId, String mode, String criteria, String requestContext,
            Properties ctx, String trxName) {
        if (poolRoleId <= 0) return 0;
        int[] pool = DB.getIDsEx(trxName,
                "SELECT DISTINCT ur.AD_User_ID FROM AD_User_Roles ur"
                + " JOIN AD_User u ON u.AD_User_ID=ur.AD_User_ID"
                + " WHERE ur.AD_Role_ID=? AND ur.IsActive='Y' AND u.IsActive='Y'", poolRoleId);
        if (pool.length == 0) {
            log.warning("Pool of role " + poolRoleId + " is empty — no auto-assign");
            return 0;
        }
        if (MODE_AI.equals(mode)) {
            int pick = aiPick(pool, criteria, requestContext, ctx, trxName);
            if (pick > 0 && contains(pool, pick)) {
                log.info("AI auto-assign: user " + pick + " (pool role " + poolRoleId + ")");
                return pick;
            }
            // low confidence / no AI / error → load-based round-robin
        }
        return leastLoaded(pool, trxName);
    }

    /** Pool member with the fewest OPEN requests (R_Status.IsClosed='N'). */
    private static int leastLoaded(int[] pool, String trxName) {
        int best = 0;
        long bestCount = Long.MAX_VALUE;
        for (int uid : pool) {
            int c = openLoad(uid, trxName);
            if (c < bestCount) { bestCount = c; best = uid; }
        }
        return best;
    }

    /** Number of open requests of the user (0 if undefined). */
    private static int openLoad(int uid, String trxName) {
        int c = DB.getSQLValueEx(trxName,
                "SELECT COUNT(*) FROM R_Request r JOIN R_Status s ON s.R_Status_ID=r.R_Status_ID"
                + " WHERE r.SalesRep_ID=? AND s.IsClosed='N'", uid);
        return c < 0 ? 0 : c;
    }

    /**
     * Asks the optional AI chooser to pick the PERSON. Builds the candidates labelled with
     * their load and the guidance (type criteria + load balancing). Returns 0 when there is
     * no chooser, low confidence or an error, so the caller falls back to round-robin.
     */
    private static int aiPick(int[] pool, String criteria, String requestContext, Properties ctx, String trxName) {
        try {
            IServiceHolder<IRequestAIChooser> ref = Service.locator().locate(IRequestAIChooser.class);
            IRequestAIChooser ai = ref != null ? ref.getService() : null;
            if (ai == null) return 0; // no implementation registered → round-robin
            LinkedHashMap<Integer, String> options = new LinkedHashMap<>();
            for (int uid : pool) {
                String name = DB.getSQLValueString(trxName, "SELECT Name FROM AD_User WHERE AD_User_ID=?", uid);
                options.put(uid, (name == null ? "?" : name) + " · " + openLoad(uid, trxName) + " open");

            }
            StringBuilder guidance = new StringBuilder("Choose the responsible person. Balance the workload: prefer "
                    + "whoever has fewer open requests, without ignoring the fit to the subject.");
            if (!Util.isEmpty(criteria, true))
                guidance.append("\n\nTeam criteria for this type:\n").append(criteria.trim());
            IRequestAIChooser.Result res = ai.choose(options, guidance.toString(), requestContext, "ROUTING", ctx);
            return res == null ? 0 : res.id;
        } catch (Exception ex) {
            log.warning("Assignment AI unavailable (round-robin fallback): " + ex.getMessage());

            return 0;
        }
    }

    private static boolean contains(int[] a, int v) {
        for (int x : a) if (x == v) return true;
        return false;
    }
}
