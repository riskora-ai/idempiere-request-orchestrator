package org.riskora.request.component;

import org.adempiere.base.annotation.EventTopicDelegate;
import org.adempiere.base.annotation.ModelEventTopic;
import org.adempiere.base.event.annotations.ModelEventDelegate;
import org.adempiere.base.event.annotations.po.AfterNew;
import org.compiere.model.MRequest;
import org.compiere.model.MRequestUpdate;
import org.compiere.model.X_R_RequestUpdate;
import org.compiere.util.CLogger;
import org.compiere.util.Util;
import org.osgi.service.event.Event;
import org.riskora.request.service.RoutingTrail;

/**
 * Emite a trilha da decisão de roteamento na timeline da Central. {@code @AfterNew} em
 * R_Request: se a classificação/atribuição acumulou texto em {@code RKR_RoutingNote}
 * (via {@link RoutingTrail} nos caminhos CLASSIFY_AI/keyword/autoassign do
 * {@code @BeforeNew}), cria UMA iteração {@code R_RequestUpdate} marcada
 * {@code ConfidentialTypeEntry='I'} (Interna) — aparece pro time, nunca pro
 * externo/parceiro (reusa o mecanismo de confidencialidade já existente da Central).
 *
 * <p>Roda depois do insert (a coluna já persistiu com o registro, carregando o texto do
 * {@code @BeforeNew} sem ThreadLocal). Falha de nota NUNCA derruba a criação (best-effort).
 */
@EventTopicDelegate
@ModelEventTopic(modelClass = MRequest.class)
public class RequestRoutingTrailDelegate extends ModelEventDelegate<MRequest> {

    private static final CLogger log = CLogger.getCLogger(RequestRoutingTrailDelegate.class);

    /** Prefixo ASCII da nota (sem emoji — convenção de mensagens de sistema do Riskora). */
    private static final String PREFIX = "[Roteamento automático] ";

    public RequestRoutingTrailDelegate(MRequest po, Event event) {
        super(po, event);
    }

    @AfterNew
    public void onAfterNew() {
        MRequest r = getModel();
        if (r == null || r.get_ColumnIndex(RoutingTrail.COLUMN) < 0) return;
        String trail = r.get_ValueAsString(RoutingTrail.COLUMN);
        if (Util.isEmpty(trail, true)) return;
        try {
            MRequestUpdate upd = new MRequestUpdate(r);
            upd.setResult(PREFIX + "\n" + trail.trim());
            upd.setConfidentialTypeEntry(X_R_RequestUpdate.CONFIDENTIALTYPEENTRY_Internal);
            upd.saveEx();
        } catch (Exception ex) {
            log.warning("Nota de roteamento não registrada (segue): " + ex.getMessage());
        }
    }
}
