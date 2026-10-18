package org.riskora.request.engine;

/**
 * Resultado da execução de uma ação pelo {@link OrchestratorEngine}.
 */
public class ActionResult {

    private final boolean success;
    private final String message;
    private final int childRequestId;
    private int createdTableId;   // Fase D: alvo de navegação (AD_Table do registro criado)
    private int createdRecordId;  // Fase D: PK do registro criado (CREATE_RECORD/CREATE_CHILD)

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

    /** Fase D: registra o registro criado (tabela + PK) como alvo de navegação. */
    public ActionResult withCreated(int tableId, int recordId) {
        this.createdTableId = tableId;
        this.createdRecordId = recordId;
        return this;
    }
    public int getCreatedTableId() { return createdTableId; }
    public int getCreatedRecordId() { return createdRecordId; }
    /** True se a ação criou um registro navegável. */
    public boolean hasCreatedRecord() { return createdTableId > 0 && createdRecordId > 0; }
}
