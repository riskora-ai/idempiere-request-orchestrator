package org.riskora.request.component;

import org.adempiere.base.AnnotationBasedEventManager;
import org.osgi.service.component.annotations.Component;

/**
 * Registers the orchestrator package for {@code @EventTopicDelegate} scanning. Without this
 * class iDempiere does not discover the annotated delegates of this bundle, which live in
 * {@code org.riskora.request.component}.
 */
@Component(immediate = true)
public class RequestAnnotationBasedEventManager extends AnnotationBasedEventManager {

    public RequestAnnotationBasedEventManager() {
    }

    @Override
    public String[] getPackages() {
        return new String[] { "org.riskora.request.component" };
    }
}
