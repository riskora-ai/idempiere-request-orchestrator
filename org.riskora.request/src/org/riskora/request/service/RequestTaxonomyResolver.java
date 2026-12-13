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
 * Resolve a cascata da taxonomia de solicitações — <b>fonte única</b> consumida
 * pelo form ZK bespoke ({@code WRequestForm}) e por qualquer caller. O form não
 * herda {@code AD_Val_Rule} de dicionário (é ZK custom, monta os próprios
 * dropdowns), então a regra de cascata vive aqui.
 *
 * <p>Modelo (migrations {@code 202610191000} + {@code 202610191500}):
 * <ul>
 *   <li>{@code R_RequestType.RKR_RestrictsCategory} / {@code RKR_RestrictsGroup}
 *       (Y/N): flag EXPLÍCITO. {@code N}/null/tipo inválido ⇒ mostra tudo.</li>
 *   <li>{@code RKR_RequestTypeCategory} (tipo→categoria): categorias válidas do tipo.</li>
 *   <li>{@code RKR_RequestTypeGroup} (tipo→grupo, + {@code R_Category_ID} nullable):
 *       co-relação POR TIPO. {@code R_Category_ID} NULL = grupo vale pra qualquer
 *       categoria (desvinculado); preenchido = grupo só quando aquela categoria.</li>
 * </ul>
 *
 * <p>Sem cache (postura MVP "sempre fresh do banco", igual {@code OrchestratorService}):
 * a config muda raramente e o volume é baixo. Singleton do fork, igual
 * {@code EntitlementService.get()} / {@code OrchestratorService.get()}.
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

    /** O tipo restringe categorias? ({@code RKR_RestrictsCategory='Y'}). Default N (permissivo). */
    public boolean restrictsCategory(int requestTypeId, String trxName) {
        if (requestTypeId <= 0) return false;
        return "Y".equals(DB.getSQLValueString(trxName,
                "SELECT RKR_RestrictsCategory FROM R_RequestType WHERE R_RequestType_ID=?", requestTypeId));
    }

    /** O tipo restringe grupos? ({@code RKR_RestrictsGroup='Y'}). Default N (permissivo). */
    public boolean restrictsGroup(int requestTypeId, String trxName) {
        if (requestTypeId <= 0) return false;
        return "Y".equals(DB.getSQLValueString(trxName,
                "SELECT RKR_RestrictsGroup FROM R_RequestType WHERE R_RequestType_ID=?", requestTypeId));
    }

    /**
     * {@code R_Category_ID} válidos para o tipo (ordenados por nome). Tipo sem
     * {@code RestrictsCategory='Y'} (ou tipo inválido) ⇒ TODAS as categorias
     * ativas do client (+ System 0).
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
     * {@code R_Group_ID} válidos para (tipo, categoria), ordenados por nome.
     * <ul>
     *   <li>Tipo sem {@code RestrictsGroup='Y'} (ou inválido) ⇒ TODOS os grupos ativos do client.</li>
     *   <li>{@code categoryId <= 0} (categoria ainda não escolhida) ⇒ todos os grupos do tipo
     *       (ignora o acoplamento, não bloqueia o usuário).</li>
     *   <li>categoria escolhida ⇒ grupos com {@code R_Category_ID} NULL (desvinculado) OU = categoria.</li>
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

    /** Executa um SELECT cujo PRIMEIRO campo é o ID desejado; devolve a lista (ordem do SQL). */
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
