package org.riskora.request.service;

import java.util.Properties;

import org.compiere.model.MRequest;
import org.compiere.model.MRole;
import org.compiere.util.DB;
import org.compiere.util.Env;

/**
 * Resolve as capacidades de um usuário sobre uma solicitação, seguindo o modelo
 * de acesso do kanban centralizado (ver docs do bundle). Singleton como o
 * {@link OrchestratorService}.
 *
 * <p><b>Visibilidade é dado, um predicado.</b> {@link #isMine} delega pra função
 * SQL {@code rkr_request_is_mine} (clone do WHERE da aba nativa 344) e
 * {@link #touchedMe} pra {@code rkr_request_touched_me} (participante histórico
 * via {@code R_RequestAction}) — as MESMAS funções que alimentam o WHERE da aba
 * "Minhas" e o indicador {@code PA_DocumentStatus}. Assim a tela, o badge e a
 * janela nativa nunca divergem.
 *
 * <p>Matriz (decisão de produto travada):
 * <ul>
 *   <li><b>Ver</b> = participante atual OU histórico OU admin interno.
 *   <li><b>Interagir</b> (conversar/agir) = SÓ participante atual — admin que só
 *       observa precisa assumir (reatribuir pra si) antes.
 *   <li><b>Editar</b> = participante atual OU admin (verbo único, edita tudo).
 *   <li><b>Administrar</b> (assumir/reatribuir/confidencialidade/ver Todas) = admin.
 * </ul>
 *
 * <p>"Admin interno" = papel com {@code UserLevel} contendo System (S) ou
 * Client/cross-tenant (C) — mesmo critério de bypass do {@code EntitlementService}.
 * É o seam de generalização: num deploy não-Riskora, o papel de administração do
 * fluxo carrega S/C.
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

    /** Participante ATUAL (dono / papel roteado / criador / salesrep do BP / papéis do user). */
    public boolean isMine(int requestId, Properties ctx) {
        if (requestId <= 0) return false;
        return "Y".equals(DB.getSQLValueString(null,
                "SELECT rkr_request_is_mine(?,?,?)",
                requestId, Env.getAD_User_ID(ctx), Env.getAD_Role_ID(ctx)));
    }

    /** Participante HISTÓRICO (já foi SalesRep/papel numa ação registrada). */
    public boolean touchedMe(int requestId, Properties ctx) {
        if (requestId <= 0) return false;
        return "Y".equals(DB.getSQLValueString(null,
                "SELECT rkr_request_touched_me(?,?,?)",
                requestId, Env.getAD_User_ID(ctx), Env.getAD_Role_ID(ctx)));
    }

    /** Admin interno do fluxo (UserLevel com System/Client → vê Todas, administra). */
    public boolean isAdmin(Properties ctx) {
        MRole role = MRole.getDefault(ctx, false);
        if (role == null) return false;
        String ul = role.getUserLevel();
        return ul != null && (ul.contains("S") || ul.contains("C"));
    }

    public boolean canView(int requestId, Properties ctx) {
        return isAdmin(ctx) || isMine(requestId, ctx) || touchedMe(requestId, ctx);
    }

    /** Interagir = só participante atual (admin assume antes). */
    public boolean canInteract(int requestId, Properties ctx) {
        return isMine(requestId, ctx);
    }

    /** Editar atributos = participante atual OU admin (tudo). */
    public boolean canEdit(int requestId, Properties ctx) {
        return isAdmin(ctx) || isMine(requestId, ctx);
    }

    public boolean canAdminister(Properties ctx) {
        return isAdmin(ctx);
    }

    // ---- overloads de conveniência ----
    public boolean canView(MRequest r, Properties ctx)     { return canView(r.getR_Request_ID(), ctx); }
    public boolean canInteract(MRequest r, Properties ctx) { return canInteract(r.getR_Request_ID(), ctx); }
    public boolean canEdit(MRequest r, Properties ctx)     { return canEdit(r.getR_Request_ID(), ctx); }
}
