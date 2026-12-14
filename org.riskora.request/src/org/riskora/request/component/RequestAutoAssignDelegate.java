package org.riskora.request.component;

import org.adempiere.base.annotation.EventTopicDelegate;
import org.adempiere.base.annotation.ModelEventTopic;
import org.adempiere.base.event.annotations.ModelEventDelegate;
import org.adempiere.base.event.annotations.po.BeforeNew;
import org.compiere.model.MRequest;
import org.osgi.service.event.Event;
import org.riskora.request.service.RequestAssignmentResolver;

/**
 * Auto-assignment on CREATION (rules + AI). {@code @BeforeNew} on R_Request: delegates to
 * {@link RequestAssignmentResolver#applyAutoAssign(MRequest, boolean)} with
 * {@code force=false} (idempotent: skips if already assigned). The logic lives in the
 * resolver so the AI classification can re-assign by the classified type with
 * {@code force=true}, which makes the order of this handler and the classification one
 * irrelevant.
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
