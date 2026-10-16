package org.riskora.request.model;

import java.sql.ResultSet;
import java.util.Properties;

/**
 * Modelo de {@code RKR_Request_Effect} — efeito ordenado de uma transição
 * (vocabulário fechado: SET_STATUS / REASSIGN / CREATE_CHILD / NOTIFY /
 * GENERATE_DOC / VALIDATE / UPDATE_FIELD).
 *
 * <p>Wrapper de negócio sobre o {@link X_RKR_Request_Effect} gerado.
 * Validações/invariantes (beforeSave) entram na Fase 1.
 */
public class MRequestEffect extends X_RKR_Request_Effect {

    private static final long serialVersionUID = 1L;

    public MRequestEffect(Properties ctx, int RKR_Request_Effect_ID, String trxName) {
        super(ctx, RKR_Request_Effect_ID, trxName);
    }

    public MRequestEffect(Properties ctx, String RKR_Request_Effect_UU, String trxName) {
        super(ctx, RKR_Request_Effect_UU, trxName);
    }

    public MRequestEffect(Properties ctx, ResultSet rs, String trxName) {
        super(ctx, rs, trxName);
    }
}
