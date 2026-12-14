package org.riskora.request.engine;

/**
 * Result of an action executed by the {@link OrchestratorEngine}.
 */
public class ActionResult {

    private final boolean success;
    private final String message;
    private final int childRequestId;
    private int createdTableId;   // navigation target: AD_Table_ID of the created record
    private int createdRecordId;  // navigation target: ID of the created record (CREATE_RECORD/CREATE_CHILD)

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

    /** ID of the created child request (0 if none). */
    public int getChildRequestId() { return childRequestId; }

    /** Sets the created record (table + ID) as the navigation target. */
    public ActionResult withCreated(int tableId, int recordId) {
        this.createdTableId = tableId;
        this.createdRecordId = recordId;
        return this;
    }
    public int getCreatedTableId() { return createdTableId; }
    public int getCreatedRecordId() { return createdRecordId; }
    /** True if the action created a record to navigate to. */
    public boolean hasCreatedRecord() { return createdTableId > 0 && createdRecordId > 0; }
}
