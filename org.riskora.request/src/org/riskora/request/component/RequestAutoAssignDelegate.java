package org.riskora.request.component;

import org.adempiere.base.annotation.EventTopicDelegate;
import org.adempiere.base.annotation.ModelEventTopic;
import org.adempiere.base.event.annotations.ModelEventDelegate;
import org.adempiere.base.event.annotations.po.BeforeNew;
import org.compiere.model.MRequest;
import org.osgi.service.event.Event;
import org.riskora.request.service.RequestAssignmentResolver;

/**
 * Auto-atribuição na CRIAÇÃO (regras + IA). {@code @BeforeNew} em R_Request: delega pro
 * {@link RequestAssignmentResolver#applyAutoAssign(MRequest, boolean)} com
 * {@code force=false} (idempotente — pula se já há responsável). A lógica vive no resolver
 * pra ser reusada pela classificação por IA, que re-atribui pelo tipo classificado com
 * {@code force=true} — resolvendo a ordem indefinida entre este handler e o da classificação.
 */
@EventTopicDelegate
@ModelEventTopic(modelClass = MRequest.class)
public class RequestAutoAssignDelegate extends ModelEventDelegate<MRequest> {

    public RequestAutoAssignDelegate(MRequest po, Event event) {
        super(po, event);
    }

    @BeforeNew
    public void onBeforeNew() {
        RequestAssignmentResolver.applyAutoAssign(getModel(), false);
    }
}
