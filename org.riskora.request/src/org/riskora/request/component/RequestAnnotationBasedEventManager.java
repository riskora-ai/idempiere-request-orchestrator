package org.riskora.request.component;

import org.adempiere.base.AnnotationBasedEventManager;
import org.osgi.service.component.annotations.Component;

/**
 * Registra os pacotes do orquestrador de solicitações para scan de
 * {@code @EventTopicDelegate}. Sem esta classe, o iDempiere não descobre
 * os delegates anotados neste bundle (mesmo padrão do
 * {@code org.riskora.base.component.RiskoraAnnotationBasedEventManager}).
 *
 * Os delegates vivem em {@code org.riskora.request.component} — ex.: o
 * guard de invariantes de R_Request (Fase 1, "Finalizar" encerra a filha
 * vinculada; status final é terminal).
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
