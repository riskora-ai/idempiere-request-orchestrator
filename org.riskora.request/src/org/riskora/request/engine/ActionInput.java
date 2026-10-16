package org.riskora.request.engine;

/**
 * Entradas de runtime para executar uma ação no orquestrador.
 *
 * Carrega o que não vem da config declarativa: a nota do composer, a resposta
 * de um {@code RKR_ConfirmPrompt} (ex.: motivo do cancelamento) e os alvos de
 * roteamento quando o efeito usa {@code RKR_RoutingMode=PROMPT} (o usuário
 * escolhe unidade/área/responsável destino na hora da ação).
 */
public class ActionInput {

    private String note;
    private String confirmValue;
    private int routeOrgId;
    private int routeUserId;
    private int routeRoleId;
    private int routeGroupId;
    private int routeCategoryId;

    public String getNote() { return note; }
    public ActionInput setNote(String note) { this.note = note; return this; }

    public String getConfirmValue() { return confirmValue; }
    public ActionInput setConfirmValue(String confirmValue) { this.confirmValue = confirmValue; return this; }

    public int getRouteOrgId() { return routeOrgId; }
    public ActionInput setRouteOrgId(int routeOrgId) { this.routeOrgId = routeOrgId; return this; }

    public int getRouteUserId() { return routeUserId; }
    public ActionInput setRouteUserId(int routeUserId) { this.routeUserId = routeUserId; return this; }

    public int getRouteRoleId() { return routeRoleId; }
    public ActionInput setRouteRoleId(int routeRoleId) { this.routeRoleId = routeRoleId; return this; }

    public int getRouteGroupId() { return routeGroupId; }
    public ActionInput setRouteGroupId(int routeGroupId) { this.routeGroupId = routeGroupId; return this; }

    public int getRouteCategoryId() { return routeCategoryId; }
    public ActionInput setRouteCategoryId(int routeCategoryId) { this.routeCategoryId = routeCategoryId; return this; }
}
