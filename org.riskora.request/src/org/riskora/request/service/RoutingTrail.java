package org.riskora.request.service;

import org.compiere.model.MRequest;
import org.compiere.util.CLogger;
import org.compiere.util.Util;

/**
 * Trilha (auditável) da decisão automática de roteamento, acumulada na coluna
 * {@code R_Request.RKR_RoutingNote} durante o {@code BEFORE_NEW} (classificação +
 * atribuição). Um delegate {@code @AfterNew} ({@code RequestRoutingTrailDelegate}) lê a
 * nota e emite dela uma iteração INTERNA ({@code R_RequestUpdate} com
 * {@code ConfidentialTypeEntry='I'}) na timeline da Central — visível ao time, nunca ao
 * externo/parceiro.
 *
 * <p>É a fonte persistida/portável do "porquê" da decisão (o que antes só vivia em
 * log/{@code Z_Usage}) e a base da futura auditoria guiada. Degrada em silêncio
 * pré-migration (coluna ausente → no-op).
 */
public final class RoutingTrail {

    private static final CLogger log = CLogger.getCLogger(RoutingTrail.class);

    /** Coluna Riskora (RKR_) em R_Request que carrega e persiste a trilha. */
    public static final String COLUMN = "RKR_RoutingNote";

    /** Teto da coluna (VARCHAR 2000) — a trilha trunca em vez de estourar o save. */
    private static final int MAX = 2000;

    private RoutingTrail() {}

    /** Acumula uma linha na trilha (no-op seguro se a coluna ainda não existe). */
    public static void append(MRequest r, String line) {
        if (r == null || Util.isEmpty(line, true)) return;
        if (r.get_ColumnIndex(COLUMN) < 0) return; // pré-migration: degrada silencioso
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
