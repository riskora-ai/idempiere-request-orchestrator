package org.riskora.request.engine;

/**
 * Runtime input for executing an orchestrator action.
 *
 * <p>Carries what does not come from the declarative configuration: the user's note,
 * the answer to a {@code RKR_ConfirmPrompt} (e.g. a cancellation reason) and the routing
 * targets when an effect uses {@code RKR_RoutingMode=PROMPT} (the user picks the target
 * organization/group/user when running the action).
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
