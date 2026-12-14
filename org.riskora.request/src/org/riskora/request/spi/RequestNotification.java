package org.riskora.request.spi;

import java.util.Collections;
import java.util.List;

/**
 * Immutable orchestrator notification. The engine has already resolved the recipients
 * (AD_User_IDs), subject and body; the {@link IRequestNotifier} (or the native e-mail
 * fallback) only delivers it.
 */
public class RequestNotification {

    private final int requestId;
    private final String documentNo;
    private final List<Integer> recipientUserIds;
    private final String subject;
    private final String body;
    private final String actionCode;

    public RequestNotification(int requestId, String documentNo, List<Integer> recipientUserIds,
            String subject, String body, String actionCode) {
        this.requestId = requestId;
        this.documentNo = documentNo;
        this.recipientUserIds = recipientUserIds == null
                ? Collections.<Integer>emptyList() : Collections.unmodifiableList(recipientUserIds);
        this.subject = subject;
        this.body = body;
        this.actionCode = actionCode;
    }

    public int getRequestId() { return requestId; }
    public String getDocumentNo() { return documentNo; }
    public List<Integer> getRecipientUserIds() { return recipientUserIds; }
    public String getSubject() { return subject; }
    public String getBody() { return body; }
    public String getActionCode() { return actionCode; }
}
