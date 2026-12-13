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
 * Camada de dados (DAO) da Central de Solicitações. Concentra TODO o acesso a
 * banco do {@link WRequestForm} — queries de lookup/listagem via PO
 * ({@link Query}) e as consultas analíticas em SQL cru (contagens em lote,
 * "não-lidas", recibo de leitura). A form passa a ser só view: zero
 * {@code DB.}/{@code new Query} direto nela.
 *
 * <p>Convenção: queries set-based (JOIN/agregação/UNION) ficam em SQL cru de
 * propósito — expressá-las via PO seria N+1. O único <i>write</i>
 * ({@link #markRead}) é um upsert atômico {@code ON CONFLICT} numa tabela sem
 * model gerado — PO não cobre o upsert atômico, então o SQL cru é a escolha
 * robusta, isolada aqui.
 */
public class RequestQueryService {

    private static final CLogger log = CLogger.getCLogger(RequestQueryService.class);

    /** Fluxo de status da Central no tenant atual (ver {@link RequestBoardConfig}). */
    public static int statusCategoryId() {
        return RequestBoardConfig.statusCategoryId(Env.getCtx());
    }

    private RequestQueryService() {}

    // =========================================================================
    // Lookups (via PO)
    // =========================================================================

    /** Status do fluxo da Central, ordenados por SeqNo. */
    public static List<MStatus> statuses() {
        return new Query(Env.getCtx(), MStatus.Table_Name,
                "R_StatusCategory_ID=? AND IsActive='Y'", null)
                .setParameters(statusCategoryId()).setOrderBy("SeqNo").list();
    }

    /** Tipos de solicitação do fluxo da Central, ordenados por Name. */
    public static List<MRequestType> requestTypes() {
        return new Query(Env.getCtx(), MRequestType.Table_Name,
                "R_StatusCategory_ID=? AND IsActive='Y'", null)
                .setParameters(statusCategoryId()).setOrderBy("Name").list();
    }

    /** Papéis ativos do client (+ System 0). */
    public static List<MRole> roles(int clientId) {
        return new Query(Env.getCtx(), MRole.Table_Name, "IsActive='Y' AND AD_Client_ID IN (0,?)", null)
                .setParameters(clientId).setOrderBy("Name").<MRole>list();
    }

    /** Grupos ativos do client (+ System 0). */
    public static List<MGroup> groups(int clientId) {
        return new Query(Env.getCtx(), MGroup.Table_Name, "IsActive='Y' AND AD_Client_ID IN (0,?)", null)
                .setParameters(clientId).setOrderBy("Name").<MGroup>list();
    }

    /** Categorias de solicitação do client, ordenadas por Name. */
    public static List<MRequestCategory> categories(int clientId) {
        return new Query(Env.getCtx(), MRequestCategory.Table_Name,
                "IsActive='Y' AND AD_Client_ID=?", null)
                .setParameters(clientId).setOrderBy("Name").list();
    }

    /** Possíveis responsáveis: mesma validação dinâmica do lookup nativo de
     *  SalesRep_ID do R_Request (AD_Reference 286) — só usuários cujo C_BPartner
     *  é Empregado OU SalesRep, não os 100+ do client. */
    public static List<MUser> owners(int clientId) {
        return new Query(Env.getCtx(), MUser.Table_Name,
                "IsActive='Y' AND AD_Client_ID IN (0, ?) AND EXISTS (SELECT 1 FROM C_BPartner bp "
                        + "WHERE bp.C_BPartner_ID=AD_User.C_BPartner_ID AND (bp.IsEmployee='Y' OR bp.IsSalesRep='Y'))", null)
                .setParameters(clientId).setOrderBy("Name").list();
    }

    // =========================================================================
    // Listagem (via PO) — where/params montados na form a partir dos filtros
    // =========================================================================

    /** Lista de solicitações pelo WHERE + params já montados (lista e kanban). */
    public static List<MRequest> searchRequests(String where, List<Object> params, String orderBy) {
        return new Query(Env.getCtx(), MRequest.Table_Name, where, null)
                .setParameters(params).setOrderBy(orderBy).list();
    }

    /** Filhas de uma solicitação pelo vínculo nativo R_RequestRelated_ID (mais recentes por último). */
    public static List<MRequest> childrenOf(int parentId) {
        if (parentId <= 0) return Collections.emptyList();
        return new Query(Env.getCtx(), MRequest.Table_Name, "R_RequestRelated_ID=? AND IsActive='Y'", null)
                .setParameters(parentId).setOrderBy("Created").list();
    }

    // =========================================================================
    // Leituras escalares
    // =========================================================================

    /** Template de card por escopo (cascata grupo → categoria → tipo; null = card padrão). */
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

    /** URL da pasta padrão do Tipo (projeto). */
    public static String typeFolderUrl(int typeId) {
        if (typeId <= 0) return null;
        return DB.getSQLValueString(null, "SELECT RKR_FolderUrl FROM R_RequestType WHERE R_RequestType_ID=?", typeId);
    }

    /** Total de iterações (R_RequestUpdate) da solicitação. */
    public static int iterationCount(int reqId) {
        return DB.getSQLValueEx(null, "SELECT COUNT(*) FROM R_RequestUpdate WHERE R_Request_ID=?", reqId);
    }

    /** Contagem de relacionadas (filhas) — query leve pro badge do card. */
    public static int childCount(int reqId) {
        if (reqId <= 0) return 0;
        int n = DB.getSQLValueEx(null, "SELECT COUNT(*) FROM R_Request WHERE R_RequestRelated_ID=? AND IsActive='Y'", reqId);
        return n < 0 ? 0 : n;
    }

    /** Contagem de relacionadas (filhas) em status ainda ABERTO — pro card (regra "pendente/cinza enquanto houver filha aberta"). */
    public static int openChildCount(int reqId) {
        if (reqId <= 0) return 0;
        int n = DB.getSQLValueEx(null,
            "SELECT COUNT(*) FROM R_Request r JOIN R_Status s ON s.R_Status_ID=r.R_Status_ID "
            + "WHERE r.R_RequestRelated_ID=? AND r.IsActive='Y' AND COALESCE(s.IsClosed,'N')='N'", reqId);
        return n < 0 ? 0 : n;
    }

    /** Iterações não-vistas pelo usuário (Created > z_LastReadDate do ledger, ou todas se nunca abriu) —
     *  pro card do kanban. Mesma semântica do badge "novas" da lista; sai do MESMO timestamp do ledger. */
    public static int unreadUpdateCount(int reqId, int userId) {
        if (reqId <= 0 || userId <= 0) return 0;
        int n = DB.getSQLValueEx(null,
            "SELECT COUNT(*) FROM R_RequestUpdate u "
            + "LEFT JOIN RKR_Request_Read rr ON rr.R_Request_ID=u.R_Request_ID AND rr.AD_User_ID=? "
            + "WHERE u.R_Request_ID=? AND (rr.z_LastReadDate IS NULL OR u.Created > rr.z_LastReadDate)",
            userId, reqId);
        return n < 0 ? 0 : n;
    }

    /** Identificador curto do registro via a coluna de nome usual da tabela (1 query leve). */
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

    /** Registro AD_User é um lead (sales ou vendor)? 1 query leve. */
    public static boolean isLead(int userId) {
        if (userId <= 0) return false;
        return "Y".equals(DB.getSQLValueString(null,
                "SELECT CASE WHEN IsSalesLead='Y' OR IsVendorLead='Y' THEN 'Y' ELSE 'N' END "
                + "FROM AD_User WHERE AD_User_ID=?", userId));
    }

    // =========================================================================
    // Consultas analíticas (set-based) — SQL cru de propósito
    // =========================================================================

    /** Dentre os IDs dados, quais NÃO foram lidos pelo usuário (sem registro ou leitura anterior
     *  à última mudança = R_Request.Updated ou a última R_RequestUpdate). Uma query só. */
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

    /** Contagens em lote pra lista: nº de iterações (R_RequestUpdate) e de relacionadas (filhas via
     *  R_RequestRelated_ID) por solicitação. Duas queries agregadas (não N+1). Mapa reqId →
     *  int[]{iterações, relacionadas}; ausente = ambos 0. */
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

    /** Recibo de leitura: entre os ENVOLVIDOS (responsável + quem interagiu via iterações), quem já
     *  viu a solicitação e quando. "Visto" = z_LastReadDate >= última mudança. */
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

    /** Linhas do recibo de leitura ("visto por") + o timestamp da última mudança (igual pra todas). */
    public static final class ReadReceipt {
        public long lastChange;
        public final List<Row> rows = new ArrayList<>();

        public static final class Row {
            public final int uid;
            public final String name;
            public final long readEpoch; // epoch seconds; 0 = nunca leu

            Row(int uid, String name, long readEpoch) {
                this.uid = uid; this.name = name; this.readEpoch = readEpoch;
            }
        }
    }

    // =========================================================================
    // Write — ledger de leitura (upsert atômico)
    // =========================================================================

    /** Marca a solicitação como lida pelo usuário (upsert no ledger RKR_Request_Read).
     *  SQL cru de propósito: a tabela não tem model gerado e o {@code ON CONFLICT}
     *  dá o upsert atômico que o PO não cobre. */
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
