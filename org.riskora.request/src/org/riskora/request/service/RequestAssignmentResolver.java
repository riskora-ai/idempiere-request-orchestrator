package org.riskora.request.service;

import java.util.ArrayList;
import java.util.List;
import java.util.Properties;

import org.adempiere.base.IServiceHolder;
import org.adempiere.base.Service;
import org.compiere.util.CLogger;
import org.compiere.util.DB;
import org.riskora.request.spi.IRequestAssignmentAI;

/**
 * Resolve o responsável de uma solicitação a partir de um papel-pool + modo —
 * usado tanto na CRIAÇÃO (delegate {@code @BeforeNew} por tipo) quanto em FLUXO
 * (efeito REASSIGN com RoutingMode ROUND_ROBIN/AI).
 *
 * <p><b>Regras + IA.</b> O pool (membros do papel) é o guardrail das regras. No
 * modo IA, consulta a SPI {@link IRequestAssignmentAI} (se registrada) que escolhe
 * DENTRO do pool e só crava com confiança alta; qualquer outro caso (modo R, IA
 * sem convicção, IA ausente, erro) cai no <b>round-robin por carga</b> — o membro
 * do pool com menos solicitações abertas. Neutro: round-robin não depende de IA.
 */
public final class RequestAssignmentResolver {

    private static final CLogger log = CLogger.getCLogger(RequestAssignmentResolver.class);

    public static final String MODE_ROUNDROBIN = "R";
    public static final String MODE_AI = "A";

    private RequestAssignmentResolver() {}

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
            log.warning("Pool do papel " + poolRoleId + " está vazio — sem auto-atribuição");
            return 0;
        }
        if (MODE_AI.equals(mode)) {
            int pick = aiPick(pool, criteria, requestContext, ctx);
            if (pick > 0 && contains(pool, pick)) {
                log.info("Auto-atribuição IA: usuário " + pick + " (pool papel " + poolRoleId + ")");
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
            int c = DB.getSQLValueEx(trxName,
                    "SELECT COUNT(*) FROM R_Request r JOIN R_Status s ON s.R_Status_ID=r.R_Status_ID"
                    + " WHERE r.SalesRep_ID=? AND s.IsClosed='N'", uid);
            if (c < 0) c = 0;
            if (c < bestCount) { bestCount = c; best = uid; }
        }
        return best;
    }

    /** Consulta a SPI de IA (opcional). Retorna 0 se ausente/sem convicção/erro → fallback. */
    private static int aiPick(int[] pool, String criteria, String requestContext, Properties ctx) {
        try {
            IServiceHolder<IRequestAssignmentAI> ref = Service.locator().locate(IRequestAssignmentAI.class);
            IRequestAssignmentAI ai = ref != null ? ref.getService() : null;
            if (ai == null) return 0; // sem impl registrada → round-robin
            List<Integer> candidates = new ArrayList<>(pool.length);
            for (int u : pool) candidates.add(u);
            return ai.pickAssignee(candidates, criteria, requestContext, ctx);
        } catch (Exception ex) {
            log.warning("IA de roteamento indisponível (fallback round-robin): " + ex.getMessage());
            return 0;
        }
    }

    private static boolean contains(int[] a, int v) {
        for (int x : a) if (x == v) return true;
        return false;
    }
}
