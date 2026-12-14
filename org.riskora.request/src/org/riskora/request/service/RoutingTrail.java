package org.riskora.request.service;

import org.compiere.model.MRequest;
import org.compiere.util.CLogger;
import org.compiere.util.Util;

/**
 * Auditable trail of the automatic routing decision, accumulated in
 * {@code R_Request.RKR_RoutingNote} during {@code BEFORE_NEW} (classification +
 * assignment). An {@code @AfterNew} delegate ({@code RequestRoutingTrailDelegate}) reads the
 * note and posts it as an INTERNAL entry ({@code R_RequestUpdate} with
 * {@code ConfidentialTypeEntry='I'}) on the Request Center timeline: visible to the team,
 * never to external users.
 *
 * <p>It is the persisted record of why the decision was made. If the column does not exist
 * (migration not applied) it is a no-op.
 */
public final class RoutingTrail {

    private static final CLogger log = CLogger.getCLogger(RoutingTrail.class);

    /** R_Request column that holds the trail. */
    public static final String COLUMN = "RKR_RoutingNote";

    /** Column size (VARCHAR 2000); the trail is truncated instead of failing the save. */
    private static final int MAX = 2000;

    private RoutingTrail() {}

    /** Appends a line to the trail (no-op if the column does not exist). */
    public static void append(MRequest r, String line) {
        if (r == null || Util.isEmpty(line, true)) return;
        if (r.get_ColumnIndex(COLUMN) < 0) return; // migration not applied
        try {
            String cur = r.get_ValueAsString(COLUMN);
            String next = Util.isEmpty(cur, true) ? line.trim() : cur + "\n" + line.trim();
            if (next.length() > MAX) next = next.substring(0, MAX);
            r.set_ValueOfColumn(COLUMN, next);
        } catch (Exception ex) {
            log.fine("RKR_RoutingNote unavailable (continuing): " + ex.getMessage());

        }
    }
}
