package org.riskora.request.spi;

import java.util.Collections;
import java.util.List;

/**
 * DTO imutável de uma notificação do orquestrador — o motor já resolveu os
 * destinatários (AD_User_IDs), o assunto e o corpo; o {@link IRequestNotifier}
 * (ou o e-mail nativo de fallback) só precisa entregar.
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
