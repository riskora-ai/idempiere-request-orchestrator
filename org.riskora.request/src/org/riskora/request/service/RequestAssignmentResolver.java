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
 * Resolve o responsável de uma solicitação a partir de um papel-pool + modo —
 * usado tanto na CRIAÇÃO (delegate {@code @BeforeNew} por tipo) quanto em FLUXO
 * (efeito REASSIGN com RoutingMode ROUND_ROBIN/AI).
 *
 * <p><b>Regras + IA.</b> O pool (membros do papel) é o guardrail das regras. No
 * modo IA, consulta o chooser genérico {@link IRequestAIChooser} (se registrado) que
 * escolhe DENTRO do pool e só crava com confiança alta; qualquer outro caso (modo R,
 * IA sem convicção, IA ausente, erro) cai no <b>round-robin por carga</b> — o membro
 * do pool com menos solicitações abertas. A lógica por carga (rótulo dos candidatos +
 * fallback {@link #leastLoaded}) é específica de PESSOA e mora aqui, não no chooser.
 */
public final class RequestAssignmentResolver {

    private static final CLogger log = CLogger.getCLogger(RequestAssignmentResolver.class);

    public static final String MODE_ROUNDROBIN = "R";
    public static final String MODE_AI = "A";

    private RequestAssignmentResolver() {}

    /**
     * Auto-atribuição na criação por TIPO: lê {@code RKR_AutoAssignMode}/{@code AD_Role_ID}
     * (pool)/{@code RKR_AssignCriteria} do {@code R_RequestType} e grava
     * {@code SalesRep_ID}/{@code AD_Role_ID} no request (sem salvar — uso em {@code @BeforeNew}).
     *
     * <p>Centraliza o que o {@code RequestAutoAssignDelegate} fazia inline, pra ser
     * reusável pela CLASSIFICAÇÃO por IA (que, ao trocar o tipo, precisa re-atribuir pelo
     * tipo novo). Resolve a ordem indefinida dos dois handlers {@code @BeforeNew}:
     * <ul>
     *   <li>delegate chama com {@code force=false} (pula se já há responsável);</li>
     *   <li>a classificação chama com {@code force=true} depois de setar o tipo
     *       (re-atribui pelo tipo classificado, vencendo quem rodou antes).</li>
     * </ul>
     * Subdemandas ({@code R_RequestRelated_ID>0}) são puladas. Tipo sem modo = no-op.
     *
     * @return {@code true} se atribuiu
     */
    public static boolean applyAutoAssign(MRequest r, boolean force) {
        if (r == null || r.getR_RequestRelated_ID() > 0) return false;
        if (!force && r.getSalesRep_ID() > 0) return false; // já atribuído e não é pra forçar
        int typeId = r.getR_RequestType_ID();
        if (typeId <= 0) return false;
        String trx = r.get_TrxName();
        String mode = DB.getSQLValueString(trx,
                "SELECT RKR_AutoAssignMode FROM R_RequestType WHERE R_RequestType_ID=?", typeId);
        if (Util.isEmpty(mode, true)) return false; // auto-atribuição desligada no tipo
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

    /** Resumo da solicitação pro contexto da IA de atribuição. */
    private static String reqContext(MRequest r) {
        String t = r.get_ValueAsString("Title");
        return "Tipo " + r.getR_RequestType_ID()
                + (Util.isEmpty(t, true) ? "" : " | " + t)
                + (Util.isEmpty(r.getSummary(), true) ? "" : " | " + r.getSummary());
    }

    /**
     * @return AD_User_ID escolhido no pool, ou 0 se o pool estiver vazio.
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
            // confiança baixa / IA ausente / erro → round-robin por carga
        }
        return leastLoaded(pool, trxName);
    }

    /** Membro do pool com menos solicitações ABERTAS (R_Status.IsClosed='N'). */
    private static int leastLoaded(int[] pool, String trxName) {
        int best = 0;
        long bestCount = Long.MAX_VALUE;
        for (int uid : pool) {
            int c = openLoad(uid, trxName);
            if (c < bestCount) { bestCount = c; best = uid; }
        }
        return best;
    }

    /** Nº de solicitações abertas do responsável (0 se indefinido). */
    private static int openLoad(int uid, String trxName) {
        int c = DB.getSQLValueEx(trxName,
                "SELECT COUNT(*) FROM R_Request r JOIN R_Status s ON s.R_Status_ID=r.R_Status_ID"
                + " WHERE r.SalesRep_ID=? AND s.IsClosed='N'", uid);
        return c < 0 ? 0 : c;
    }

    /**
     * Consulta o chooser de IA (opcional) p/ escolher a PESSOA. Monta os candidatos
     * rotulados com a carga (buildRoster vive aqui, não no chooser) e a orientação
     * (critério do tipo + equilíbrio de carga). Retorna 0 se ausente/sem convicção/erro
     * → fallback round-robin.
     */
    private static int aiPick(int[] pool, String criteria, String requestContext, Properties ctx, String trxName) {
        try {
            IServiceHolder<IRequestAIChooser> ref = Service.locator().locate(IRequestAIChooser.class);
            IRequestAIChooser ai = ref != null ? ref.getService() : null;
            if (ai == null) return 0; // sem impl registrada → round-robin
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
