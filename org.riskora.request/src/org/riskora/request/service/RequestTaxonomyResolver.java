package org.riskora.request.service;

import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;

import org.compiere.util.CLogger;
import org.compiere.util.DB;
import org.compiere.util.Env;

/**
 * Resolves the request taxonomy cascade (type → category → group). Single source used by
 * the custom ZK form ({@code WRequestForm}) and any other caller; the form builds its own
 * dropdowns and does not inherit dictionary {@code AD_Val_Rule}s, so the cascade rule
 * lives here.
 *
 * <p>Model:
 * <ul>
 *   <li>{@code R_RequestType.RKR_RestrictsCategory} / {@code RKR_RestrictsGroup}
 *       (Y/N): explicit flag. {@code N}, null or an invalid type ⇒ show everything.</li>
 *   <li>{@code RKR_RequestTypeCategory} (type→category): valid categories of the type.</li>
 *   <li>{@code RKR_RequestTypeGroup} (type→group, with nullable {@code R_Category_ID}):
 *       per-type relation. {@code R_Category_ID} NULL = the group applies to any
 *       category; set = the group applies only to that category.</li>
 * </ul>
 *
 * <p>No cache (always read from the database, like {@code OrchestratorService}): the
 * configuration rarely changes and the volume is low.
 */
public class RequestTaxonomyResolver {

    private static final CLogger log = CLogger.getCLogger(RequestTaxonomyResolver.class);

    private static volatile RequestTaxonomyResolver instance;

    public static RequestTaxonomyResolver get() {
        if (instance == null) {
            synchronized (RequestTaxonomyResolver.class) {
                if (instance == null)
                    instance = new RequestTaxonomyResolver();
            }
        }
        return instance;
    }

    /** Whether the type restricts categories ({@code RKR_RestrictsCategory='Y'}). Default N (permissive). */
    public boolean restrictsCategory(int requestTypeId, String trxName) {
        if (requestTypeId <= 0) return false;
        return "Y".equals(DB.getSQLValueString(trxName,
                "SELECT RKR_RestrictsCategory FROM R_RequestType WHERE R_RequestType_ID=?", requestTypeId));
    }

    /** Whether the type restricts groups ({@code RKR_RestrictsGroup='Y'}). Default N (permissive). */
    public boolean restrictsGroup(int requestTypeId, String trxName) {
        if (requestTypeId <= 0) return false;
        return "Y".equals(DB.getSQLValueString(trxName,
                "SELECT RKR_RestrictsGroup FROM R_RequestType WHERE R_RequestType_ID=?", requestTypeId));
    }

    /**
     * Valid {@code R_Category_ID}s for the type, ordered by name. A type without
     * {@code RestrictsCategory='Y'} (or an invalid type) ⇒ all active categories of the
     * client (and System).
     */
    public List<Integer> categoriesForType(Properties ctx, int requestTypeId, String trxName) {
        int clientId = Env.getAD_Client_ID(ctx);
        if (!restrictsCategory(requestTypeId, trxName)) {
            return queryIds(trxName,
                    "SELECT R_Category_ID FROM R_Category"
                    + " WHERE IsActive='Y' AND AD_Client_ID IN (0,?) ORDER BY Name",
                    clientId);
        }
        return queryIds(trxName,
                "SELECT rtc.R_Category_ID FROM RKR_RequestTypeCategory rtc"
                + " JOIN R_Category c ON c.R_Category_ID=rtc.R_Category_ID AND c.IsActive='Y'"
                + " WHERE rtc.IsActive='Y' AND rtc.R_RequestType_ID=? ORDER BY c.Name",
                requestTypeId);
    }

    /**
     * Valid {@code R_Group_ID}s for (type, category), ordered by name.
     * <ul>
     *   <li>Type without {@code RestrictsGroup='Y'} (or invalid) ⇒ all active groups of the client.</li>
     *   <li>{@code categoryId <= 0} (no category chosen yet) ⇒ all groups of the type
     *       (ignores the category link so the user is not blocked).</li>
     *   <li>Category chosen ⇒ groups with {@code R_Category_ID} NULL or equal to the category.</li>
     * </ul>
     */
    public List<Integer> groupsForType(Properties ctx, int requestTypeId, int categoryId, String trxName) {
        int clientId = Env.getAD_Client_ID(ctx);
        if (!restrictsGroup(requestTypeId, trxName)) {
            return queryIds(trxName,
                    "SELECT R_Group_ID FROM R_Group"
                    + " WHERE IsActive='Y' AND AD_Client_ID IN (0,?) ORDER BY Name",
                    clientId);
        }
        if (categoryId <= 0) {
            return queryIds(trxName,
                    "SELECT DISTINCT rtg.R_Group_ID, g.Name FROM RKR_RequestTypeGroup rtg"
                    + " JOIN R_Group g ON g.R_Group_ID=rtg.R_Group_ID AND g.IsActive='Y'"
                    + " WHERE rtg.IsActive='Y' AND rtg.R_RequestType_ID=? ORDER BY g.Name",
                    requestTypeId);
        }
        return queryIds(trxName,
                "SELECT DISTINCT rtg.R_Group_ID, g.Name FROM RKR_RequestTypeGroup rtg"
                + " JOIN R_Group g ON g.R_Group_ID=rtg.R_Group_ID AND g.IsActive='Y'"
                + " WHERE rtg.IsActive='Y' AND rtg.R_RequestType_ID=?"
                + " AND (rtg.R_Category_ID IS NULL OR rtg.R_Category_ID=?) ORDER BY g.Name",
                requestTypeId, categoryId);
    }

    /** Runs a SELECT whose first column is the ID; returns the IDs in SQL order. */
    private List<Integer> queryIds(String trxName, String sql, Object... params) {
        List<Integer> out = new ArrayList<>();
        PreparedStatement ps = null;
        ResultSet rs = null;
        try {
            ps = DB.prepareStatement(sql, trxName);
            for (int i = 0; i < params.length; i++)
                ps.setObject(i + 1, params[i]);
            rs = ps.executeQuery();
            while (rs.next())
                out.add(rs.getInt(1));
        } catch (Exception ex) {
            log.warning("RequestTaxonomyResolver.queryIds failed: "
 + ex.getMessage() + " | SQL=" + sql);
        } finally {
            DB.close(rs, ps);
        }
        return out;
    }
}
