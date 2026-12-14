package org.riskora.request.service;

import java.util.Properties;

import org.compiere.model.MRequest;
import org.compiere.model.MRole;
import org.compiere.util.DB;
import org.compiere.util.Env;

/**
 * Resolves a user's capabilities on a request, following the access model of the
 * Request Center board. Singleton like {@link OrchestratorService}.
 *
 * <p><b>Visibility is data, a predicate.</b> {@link #isMine} delegates to the SQL function
 * {@code rkr_request_is_mine} (a copy of the WHERE clause of the standard "My Requests"
 * tab) and {@link #touchedMe} to {@code rkr_request_touched_me} (historical participant
 * via {@code R_RequestAction}): the same functions used by the "Mine" tab WHERE clause and
 * the {@code PA_DocumentStatus} indicator, so the board, the badge and the standard window
 * never diverge.
 *
 * <p>Matrix:
 * <ul>
 *   <li><b>View</b> = current OR historical participant OR internal admin.
 *   <li><b>Interact</b> (comment/act) = current participant ONLY; an admin who is only
 *       observing must take over (reassign to self) first.
 *   <li><b>Edit</b> = current participant OR admin (edits everything).
 *   <li><b>Administer</b> (take over/reassign/confidentiality/see All) = admin.
 * </ul>
 *
 * <p>"Internal admin" = a role whose {@code UserLevel} contains System (S) or Client (C).
 * To grant flow administration, give the role S or C.
 */
public class RequestAccessService {

    private static volatile RequestAccessService instance;

    public static RequestAccessService get() {
        if (instance == null) {
            synchronized (RequestAccessService.class) {
                if (instance == null)
                    instance = new RequestAccessService();
            }
        }
        return instance;
    }

    /** Current participant (owner, routed role, creator, BP sales rep, or one of the user's roles). */
    public boolean isMine(int requestId, Properties ctx) {
        if (requestId <= 0) return false;
        return "Y".equals(DB.getSQLValueString(null,
                "SELECT rkr_request_is_mine(?,?,?)",
                requestId, Env.getAD_User_ID(ctx), Env.getAD_Role_ID(ctx)));
    }

    /** Historical participant (was the SalesRep or role in a recorded action). */
    public boolean touchedMe(int requestId, Properties ctx) {
        if (requestId <= 0) return false;
        return "Y".equals(DB.getSQLValueString(null,
                "SELECT rkr_request_touched_me(?,?,?)",
                requestId, Env.getAD_User_ID(ctx), Env.getAD_Role_ID(ctx)));
    }

    /** Internal flow admin (UserLevel with System/Client: sees All, administers). */
    public boolean isAdmin(Properties ctx) {
        MRole role = MRole.getDefault(ctx, false);
        if (role == null) return false;
        String ul = role.getUserLevel();
        return ul != null && (ul.contains("S") || ul.contains("C"));
    }

    public boolean canView(int requestId, Properties ctx) {
        return isAdmin(ctx) || isMine(requestId, ctx) || touchedMe(requestId, ctx);
    }

    /** Interact = current participant only (an admin takes over first). */
    public boolean canInteract(int requestId, Properties ctx) {
        return isMine(requestId, ctx);
    }

    /** Edit attributes = current participant OR admin. */
    public boolean canEdit(int requestId, Properties ctx) {
        return isAdmin(ctx) || isMine(requestId, ctx);
    }

    public boolean canAdminister(Properties ctx) {
        return isAdmin(ctx);
    }

    // ---- convenience overloads ----
    public boolean canView(MRequest r, Properties ctx)     { return canView(r.getR_Request_ID(), ctx); }
    public boolean canInteract(MRequest r, Properties ctx) { return canInteract(r.getR_Request_ID(), ctx); }
    public boolean canEdit(MRequest r, Properties ctx)     { return canEdit(r.getR_Request_ID(), ctx); }
}
