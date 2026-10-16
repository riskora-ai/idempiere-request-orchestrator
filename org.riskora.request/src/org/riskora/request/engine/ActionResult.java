package org.riskora.request.engine;

/**
 * Resultado da execução de uma ação pelo {@link OrchestratorEngine}.
 */
public class ActionResult {

    private final boolean success;
    private final String message;
    private final int childRequestId;

    private ActionResult(boolean success, String message, int childRequestId) {
        this.success = success;
        this.message = message;
        this.childRequestId = childRequestId;
    }

    public static ActionResult ok(String message) {
        return new ActionResult(true, message, 0);
    }

    public static ActionResult ok(String message, int childRequestId) {
        return new ActionResult(true, message, childRequestId);
    }

    public static ActionResult fail(String message) {
        return new ActionResult(false, message, 0);
    }

    public boolean isSuccess() { return success; }
    public String getMessage() { return message; }

    /** Id da solicitação filha criada (0 se nenhuma). */
    public int getChildRequestId() { return childRequestId; }
}
