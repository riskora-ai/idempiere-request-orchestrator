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
import org.riskora.request.i18n.RequestMsg;

/**
 * Posts the routing decision trail on the Request Center timeline. {@code @AfterNew} on
 * R_Request: if classification/assignment accumulated text in {@code RKR_RoutingNote}
 * (via {@link RoutingTrail} in the {@code @BeforeNew} CLASSIFY_AI/keyword/auto-assign
 * paths), creates ONE {@code R_RequestUpdate} marked {@code ConfidentialTypeEntry='I'}
 * (Internal): visible to the team, never to external users.
 *
 * <p>Runs after the insert, so the column was saved with the record and carries the
 * {@code @BeforeNew} text without a ThreadLocal. Best-effort: a failure here NEVER breaks the
 * creation.
 */
@EventTopicDelegate
@ModelEventTopic(modelClass = MRequest.class)
public class RequestRoutingTrailDelegate extends ModelEventDelegate<MRequest> {

    private static final CLogger log = CLogger.getCLogger(RequestRoutingTrailDelegate.class);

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
            // plain ASCII prefix, no emoji (system message convention)
            upd.setResult(RequestMsg.get("REQO_RoutingNotePrefix") + "\n" + trail.trim());
            upd.setConfidentialTypeEntry(X_R_RequestUpdate.CONFIDENTIALTYPEENTRY_Internal);
            upd.saveEx();
        } catch (Exception ex) {
            log.warning("Routing note not recorded (continuing): " + ex.getMessage());

        }
    }
}
