package org.riskora.request.ui.zk.form;

import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.compiere.model.MGroup;
import org.compiere.model.MRequest;
import org.compiere.model.MRequestCategory;
import org.compiere.model.MRequestType;
import org.compiere.model.MRole;
import org.compiere.model.MStatus;
import org.compiere.model.MUser;
import org.compiere.model.Query;
import org.compiere.util.CLogger;
import org.compiere.util.DB;
import org.compiere.util.Env;
import org.riskora.request.service.RequestBoardConfig;
import org.compiere.util.Util;

/**
 * Data access for the request center ({@link WRequestForm}). All database access of the
 * form goes through this class: lookups and listings via {@link Query}, and set-based
 * queries in plain SQL (batch counts, unread state, read receipts).
 *
 * <p>Set-based queries (JOIN/aggregation/UNION) are plain SQL on purpose; expressing them
 * through POs would be N+1. The only write ({@link #markRead}) is an atomic
 * {@code ON CONFLICT} upsert on a table without a generated model, which PO does not support.
 */
public class RequestQueryService {

    private static final CLogger log = CLogger.getCLogger(RequestQueryService.class);

    /** Status category used by the request center for the current tenant (see {@link RequestBoardConfig}). */
    public static int statusCategoryId() {
        return RequestBoardConfig.statusCategoryId(Env.getCtx());
    }

    private RequestQueryService() {}

    // =========================================================================
    // Lookups (via PO)
    // =========================================================================

    /** Statuses of the request center's status category, ordered by SeqNo. */
    public static List<MStatus> statuses() {
        return new Query(Env.getCtx(), MStatus.Table_Name,
                "R_StatusCategory_ID=? AND IsActive='Y'", null)
                .setParameters(statusCategoryId()).setOrderBy("SeqNo").list();
    }

    /** Request types of the request center's status category, ordered by Name. */
    public static List<MRequestType> requestTypes() {
        return new Query(Env.getCtx(), MRequestType.Table_Name,
                "R_StatusCategory_ID=? AND IsActive='Y'", null)
                .setParameters(statusCategoryId()).setOrderBy("Name").list();
    }

    /** Active roles of the client and System. */
    public static List<MRole> roles(int clientId) {
        return new Query(Env.getCtx(), MRole.Table_Name, "IsActive='Y' AND AD_Client_ID IN (0,?)", null)
                .setParameters(clientId).setOrderBy("Name").<MRole>list();
    }

    /** Active groups of the client and System. */
    public static List<MGroup> groups(int clientId) {
        return new Query(Env.getCtx(), MGroup.Table_Name, "IsActive='Y' AND AD_Client_ID IN (0,?)", null)
                .setParameters(clientId).setOrderBy("Name").<MGroup>list();
    }

    /** Request categories of the client, ordered by Name. */
    public static List<MRequestCategory> categories(int clientId) {
        return new Query(Env.getCtx(), MRequestCategory.Table_Name,
                "IsActive='Y' AND AD_Client_ID=?", null)
                .setParameters(clientId).setOrderBy("Name").list();
    }

    /** Possible owners. Mirrors the dynamic validation of the standard R_Request.SalesRep_ID
     *  lookup (AD_Reference 286): only users whose business partner is an employee or sales rep. */
    public static List<MUser> owners(int clientId) {
        return new Query(Env.getCtx(), MUser.Table_Name,
                "IsActive='Y' AND AD_Client_ID IN (0, ?) AND EXISTS (SELECT 1 FROM C_BPartner bp "
                        + "WHERE bp.C_BPartner_ID=AD_User.C_BPartner_ID AND (bp.IsEmployee='Y' OR bp.IsSalesRep='Y'))", null)
                .setParameters(clientId).setOrderBy("Name").list();
    }

    // =========================================================================
    // Listing (via PO); WHERE and parameters are built by the form from its filters
    // =========================================================================

    /** Requests matching the given WHERE clause and parameters (list and kanban views). */
    public static List<MRequest> searchRequests(String where, List<Object> params, String orderBy) {
        return new Query(Env.getCtx(), MRequest.Table_Name, where, null)
                .setParameters(params).setOrderBy(orderBy).list();
    }

    /** Child requests linked via R_RequestRelated_ID, oldest first. */
    public static List<MRequest> childrenOf(int parentId) {
        if (parentId <= 0) return Collections.emptyList();
        return new Query(Env.getCtx(), MRequest.Table_Name, "R_RequestRelated_ID=? AND IsActive='Y'", null)
                .setParameters(parentId).setOrderBy("Created").list();
    }

    // =========================================================================
    // Scalar reads
    // =========================================================================

    /** Card template resolved by scope: group, then category, then type; null means the default card. */
    public static String cardTemplate(int groupId, int categoryId, int typeId) {
        if (groupId > 0) {
            String t = DB.getSQLValueString(null, "SELECT RKR_CardTemplate FROM R_Group WHERE R_Group_ID=?", groupId);
            if (!Util.isEmpty(t, true)) return t;
        }
        if (categoryId > 0) {
            String t = DB.getSQLValueString(null, "SELECT RKR_CardTemplate FROM R_Category WHERE R_Category_ID=?", categoryId);
            if (!Util.isEmpty(t, true)) return t;
        }
        if (typeId > 0) {
            String t = DB.getSQLValueString(null, "SELECT RKR_CardTemplate FROM R_RequestType WHERE R_RequestType_ID=?", typeId);
            if (!Util.isEmpty(t, true)) return t;
        }
        return null;
    }

    /** Default folder URL of the request type. */
    public static String typeFolderUrl(int typeId) {
        if (typeId <= 0) return null;
        return DB.getSQLValueString(null, "SELECT RKR_FolderUrl FROM R_RequestType WHERE R_RequestType_ID=?", typeId);
    }

    /** Number of updates (R_RequestUpdate) of the request. */
    public static int iterationCount(int reqId) {
        return DB.getSQLValueEx(null, "SELECT COUNT(*) FROM R_RequestUpdate WHERE R_Request_ID=?", reqId);
    }

    /** Number of active child requests. */
    public static int childCount(int reqId) {
        if (reqId <= 0) return 0;
        int n = DB.getSQLValueEx(null, "SELECT COUNT(*) FROM R_Request WHERE R_RequestRelated_ID=? AND IsActive='Y'", reqId);
        return n < 0 ? 0 : n;
    }

    /** Number of active child requests whose status is not closed. */
    public static int openChildCount(int reqId) {
        if (reqId <= 0) return 0;
        int n = DB.getSQLValueEx(null,
            "SELECT COUNT(*) FROM R_Request r JOIN R_Status s ON s.R_Status_ID=r.R_Status_ID "
            + "WHERE r.R_RequestRelated_ID=? AND r.IsActive='Y' AND COALESCE(s.IsClosed,'N')='N'", reqId);
        return n < 0 ? 0 : n;
    }

    /** Updates not yet seen by the user: created after the user's z_LastReadDate, or all of them if
     *  the user never opened the request. Uses the same read ledger as {@link #unreadIds}. */
    public static int unreadUpdateCount(int reqId, int userId) {
        if (reqId <= 0 || userId <= 0) return 0;
        int n = DB.getSQLValueEx(null,
            "SELECT COUNT(*) FROM R_RequestUpdate u "
            + "LEFT JOIN RKR_Request_Read rr ON rr.R_Request_ID=u.R_Request_ID AND rr.AD_User_ID=? "
            + "WHERE u.R_Request_ID=? AND (rr.z_LastReadDate IS NULL OR u.Created > rr.z_LastReadDate)",
            userId, reqId);
        return n < 0 ? 0 : n;
    }

    /** Short identifier of a record (Name or DocumentNo) for a fixed set of known tables; null otherwise. */
    public static String recordIdentifier(String tableName, int recordId) {
        if (Util.isEmpty(tableName, true) || recordId <= 0) return null;
        String col = null;
        if ("C_BPartner".equals(tableName) || "C_Project".equals(tableName)
                || "M_Product".equals(tableName) || "AD_User".equals(tableName)
                || "C_Activity".equals(tableName) || "C_Campaign".equals(tableName)) col = "Name";
        else if ("C_Order".equals(tableName) || "C_Invoice".equals(tableName)
                || "C_Payment".equals(tableName) || "M_InOut".equals(tableName)) col = "DocumentNo";
        else if ("A_Asset".equals(tableName)) col = "Name";
        if (col == null) return null;
        try {
            String v = DB.getSQLValueString(null,
                    "SELECT " + col + " FROM " + tableName + " WHERE " + tableName + "_ID=?", recordId);
            return v;
        } catch (Exception ex) {
            return null;
        }
    }

    /** Whether the AD_User is a sales or vendor lead. */
    public static boolean isLead(int userId) {
        if (userId <= 0) return false;
        return "Y".equals(DB.getSQLValueString(null,
                "SELECT CASE WHEN IsSalesLead='Y' OR IsVendorLead='Y' THEN 'Y' ELSE 'N' END "
                + "FROM AD_User WHERE AD_User_ID=?", userId));
    }

    // =========================================================================
    // Set-based queries (plain SQL on purpose)
    // =========================================================================

    /** IDs among {@code ids} not read by the user: no read record, or last read before the latest
     *  change (R_Request.Updated or the newest R_RequestUpdate). Single query. */
    public static Set<Integer> unreadIds(List<Integer> ids, int userId) {
        Set<Integer> out = new HashSet<>();
        if (ids == null || ids.isEmpty() || userId <= 0) return out;
        StringBuilder in = new StringBuilder();
        for (int i = 0; i < ids.size(); i++) { if (i > 0) in.append(','); in.append(ids.get(i).intValue()); }
        String sql = "SELECT r.R_Request_ID FROM R_Request r "
                + "LEFT JOIN RKR_Request_Read rr ON rr.R_Request_ID=r.R_Request_ID AND rr.AD_User_ID=? "
                + "WHERE r.R_Request_ID IN (" + in + ") "
                + "AND (rr.z_LastReadDate IS NULL OR rr.z_LastReadDate < GREATEST(r.Updated, "
                + "COALESCE((SELECT MAX(u.Created) FROM R_RequestUpdate u WHERE u.R_Request_ID=r.R_Request_ID), r.Updated)))";
        PreparedStatement ps = null;
        ResultSet rs = null;
        try {
            ps = DB.prepareStatement(sql, null);
            ps.setInt(1, userId);
            rs = ps.executeQuery();
            while (rs.next()) out.add(Integer.valueOf(rs.getInt(1)));
        } catch (Exception ex) {
            log.warning("unreadIds failed: " + ex.getMessage());
        } finally {
            DB.close(rs, ps);
        }
        return out;
    }

    /** Batch counts per request: updates (R_RequestUpdate) and active children (R_RequestRelated_ID),
     *  using two aggregate queries. Maps request ID to {@code int[]{updates, children}}; a missing
     *  entry means both are 0. */
    public static Map<Integer, int[]> activityCounts(List<Integer> ids) {
        Map<Integer, int[]> out = new HashMap<>();
        if (ids == null || ids.isEmpty()) return out;
        StringBuilder in = new StringBuilder();
        for (int i = 0; i < ids.size(); i++) { if (i > 0) in.append(','); in.append(ids.get(i).intValue()); }
        String inList = in.toString();
        loadActivityCount(out, 0, "SELECT R_Request_ID, COUNT(*) FROM R_RequestUpdate "
                + "WHERE R_Request_ID IN (" + inList + ") GROUP BY R_Request_ID");
        loadActivityCount(out, 1, "SELECT R_RequestRelated_ID, COUNT(*) FROM R_Request "
                + "WHERE R_RequestRelated_ID IN (" + inList + ") AND IsActive='Y' GROUP BY R_RequestRelated_ID");
        return out;
    }

    private static void loadActivityCount(Map<Integer, int[]> out, int slot, String sql) {
        PreparedStatement ps = null;
        ResultSet rs = null;
        try {
            ps = DB.prepareStatement(sql, null);
            rs = ps.executeQuery();
            while (rs.next()) {
                Integer id = Integer.valueOf(rs.getInt(1));
                int n = rs.getInt(2);
                int[] a = out.get(id);
                if (a == null) { a = new int[2]; out.put(id, a); }
                a[slot] = n;
            }
        } catch (Exception ex) {
            log.warning("activityCounts failed: " + ex.getMessage());
        } finally {
            DB.close(rs, ps);
        }
    }

    /** Read receipt: for each involved user (the owner and anyone who added an update), when they
     *  last read the request. A user has seen the latest state if their read time is at or after
     *  {@link ReadReceipt#lastChange}. Returns null on error. */
    public static ReadReceipt readReceipt(int reqId) {
        ReadReceipt rc = new ReadReceipt();
        PreparedStatement ps = null;
        ResultSet rs = null;
        try {
            String sql = "SELECT inv.uid, u.Name, "
                    + "EXTRACT(EPOCH FROM rr.z_LastReadDate)::bigint AS read_s, "
                    + "EXTRACT(EPOCH FROM GREATEST(req.Updated, COALESCE((SELECT MAX(up.Created) FROM R_RequestUpdate up WHERE up.R_Request_ID=req.R_Request_ID), req.Updated)))::bigint AS change_s "
                    + "FROM R_Request req "
                    + "JOIN (SELECT SalesRep_ID AS uid FROM R_Request WHERE R_Request_ID=? AND SalesRep_ID>0 "
                    + "      UNION SELECT DISTINCT CreatedBy FROM R_RequestUpdate WHERE R_Request_ID=?) inv ON TRUE "
                    + "JOIN AD_User u ON u.AD_User_ID=inv.uid "
                    + "LEFT JOIN RKR_Request_Read rr ON rr.R_Request_ID=req.R_Request_ID AND rr.AD_User_ID=inv.uid "
                    + "WHERE req.R_Request_ID=? ORDER BY u.Name";
            ps = DB.prepareStatement(sql, null);
            ps.setInt(1, reqId); ps.setInt(2, reqId); ps.setInt(3, reqId);
            rs = ps.executeQuery();
            while (rs.next()) {
                rc.rows.add(new ReadReceipt.Row(rs.getInt(1), rs.getString(2), rs.getLong(3)));
                rc.lastChange = rs.getLong(4);
            }
        } catch (Exception ex) {
            log.warning("renderReadReceipt failed: " + ex.getMessage());
            return null;
        } finally {
            DB.close(rs, ps);
        }
        return rc;
    }

    /** Read receipt rows plus the timestamp (epoch seconds) of the request's latest change. */
    public static final class ReadReceipt {
        public long lastChange;
        public final List<Row> rows = new ArrayList<>();

        public static final class Row {
            public final int uid;
            public final String name;
            public final long readEpoch; // epoch seconds; 0 = never read

            Row(int uid, String name, long readEpoch) {
                this.uid = uid; this.name = name; this.readEpoch = readEpoch;
            }
        }
    }

    // =========================================================================
    // Write: read ledger (atomic upsert)
    // =========================================================================

    /** Marks the request as read by the user (upsert into RKR_Request_Read). Plain SQL on purpose:
     *  the table has no generated model and {@code ON CONFLICT} gives an atomic upsert PO lacks. */
    public static void markRead(int reqId, int userId) {
        if (reqId <= 0 || userId <= 0) return;
        try {
            DB.executeUpdateEx("INSERT INTO RKR_Request_Read (R_Request_ID, AD_User_ID, z_LastReadDate, Updated) "
                    + "VALUES (?, ?, now(), now()) "
                    + "ON CONFLICT (R_Request_ID, AD_User_ID) DO UPDATE SET z_LastReadDate=now(), Updated=now()",
                    new Object[] { reqId, userId }, null);
        } catch (Exception ex) {
            log.warning("markRead failed: " + ex.getMessage());
        }
    }
}
