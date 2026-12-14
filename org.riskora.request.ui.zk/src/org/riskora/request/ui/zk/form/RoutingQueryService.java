package org.riskora.request.ui.zk.form;

import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.util.ArrayList;
import java.util.List;

import org.compiere.model.PO;
import org.compiere.model.Query;
import org.compiere.util.CLogger;
import org.compiere.util.DB;
import org.compiere.util.Env;
import org.compiere.util.Util;

/**
 * Read-only data access for the routing editor ({@link WRoutingEditorForm}): lookups
 * that feed the UI (combos, properties panel, dialogs).
 *
 * <p>Write operations on the routing graph (create/edit/remove transitions, triggers
 * and effects) remain in the form, where they run as PO persistence inside
 * {@code Trx.run}.
 */
public class RoutingQueryService {

    private static final CLogger log = CLogger.getCLogger(RoutingQueryService.class);

    private RoutingQueryService() {}

    /** Request types selectable in the editor: active, with a status category, from the client or System. */
    public static List<PO> requestTypes(int clientId) {
        return new Query(Env.getCtx(), "R_RequestType",
                "IsActive='Y' AND R_StatusCategory_ID IS NOT NULL AND AD_Client_ID IN (0, ?)", null)
                .setParameters(clientId).setOrderBy("Name").list();
    }

    /** Number of field mappings of an effect. */
    public static int fieldMapCount(int effectId) {
        return DB.getSQLValueEx(null, "SELECT COUNT(*) FROM RKR_Effect_FieldMap WHERE RKR_Request_Effect_ID=?", effectId);
    }

    /** Loads a trigger by ID; null if not found. */
    public static PO loadTrigger(int triggerId) {
        return new Query(Env.getCtx(), "RKR_Request_Trigger", "RKR_Request_Trigger_ID=?", null)
                .setParameters(triggerId).first();
    }

    /** Field mappings of an effect, ordered by SeqNo. */
    public static List<PO> fieldMaps(int effectId) {
        return new Query(Env.getCtx(), "RKR_Effect_FieldMap", "RKR_Request_Effect_ID=?", null)
                .setParameters(effectId).setOrderBy("SeqNo").list();
    }

    /** Transition that owns the given effect. */
    public static int transitionOfEffect(int effectId) {
        return DB.getSQLValueEx(null, "SELECT RKR_Request_Transition_ID FROM RKR_Request_Effect WHERE RKR_Request_Effect_ID=?", effectId);
    }

    /** Active records of a table (client + System), ordered by Name. */
    public static List<PO> activeRecords(String tableName, int clientId) {
        return new Query(Env.getCtx(), tableName, "IsActive='Y' AND AD_Client_ID IN (0,?)", null)
                .setParameters(clientId).setOrderBy("Name").list();
    }

    /** List values of a column of the RKR_ effect/trigger/field-map tables, as [Value, Name]. */
    public static List<String[]> enumItems(String columnName) {
        List<String[]> out = new ArrayList<>();
        // AD_Table_IDs: RKR_Request_Effect 1506091, RKR_Request_Trigger 1506092, RKR_Effect_FieldMap 1506093
        String sql = "SELECT DISTINCT rl.Value, rl.Name FROM AD_Column c "
                + "JOIN AD_Reference r ON r.AD_Reference_ID=c.AD_Reference_Value_ID "
                + "JOIN AD_Ref_List rl ON rl.AD_Reference_ID=r.AD_Reference_ID "
                + "WHERE c.AD_Table_ID IN (1506091,1506092,1506093) AND c.ColumnName=? AND rl.IsActive='Y' ORDER BY rl.Name";
        PreparedStatement ps = null;
        ResultSet rs = null;
        try {
            ps = DB.prepareStatement(sql, null);
            ps.setString(1, columnName);
            rs = ps.executeQuery();
            while (rs.next()) out.add(new String[] { rs.getString(1), rs.getString(2) });
        } catch (Exception ex) {
            log.warning("enumItems(" + columnName + ") failed: " + ex.getMessage());
        } finally {
            DB.close(rs, ps);
        }
        return out;
    }

    /** AD_Table_ID for a table name (case-insensitive); 0 if empty or not found. */
    public static int tableId(String tableName) {
        if (Util.isEmpty(tableName, true)) return 0;
        return DB.getSQLValueEx(null, "SELECT AD_Table_ID FROM AD_Table WHERE UPPER(TableName)=UPPER(?)", tableName.trim());
    }

    /** Table name for an AD_Table_ID; null if not found. */
    public static String tableName(int tableId) {
        return DB.getSQLValueString(null, "SELECT TableName FROM AD_Table WHERE AD_Table_ID=?", tableId);
    }

    /** Request type name for an ID; null if not found. */
    public static String requestTypeName(int typeId) {
        return DB.getSQLValueString(null, "SELECT Name FROM R_RequestType WHERE R_RequestType_ID=?", typeId);
    }
}
