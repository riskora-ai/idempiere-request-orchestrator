package org.riskora.request.model;

import java.sql.ResultSet;
import java.util.Properties;

/**
 * Modelo de {@code RKR_Request_Transition} — de-para (tipo, status de origem,
 * ação) que declara uma "ação de saída" disponível a partir de uma coluna do
 * kanban. Tem N {@link MRequestEffect}.
 *
 * <p>Wrapper de negócio sobre o {@link X_RKR_Request_Transition} gerado.
 * Validações/invariantes (beforeSave) entram na Fase 1.
 */
public class MRequestTransition extends X_RKR_Request_Transition {

    private static final long serialVersionUID = 1L;

    /** Códigos de ação de fábrica (RKR_ActionCode é String livre; aceita custom). */
    public static final String ACTIONCODE_Finalizar = "FINALIZAR";
    public static final String ACTIONCODE_FinalizarPendencia = "FINALIZAR_PENDENCIA";
    public static final String ACTIONCODE_AguardarTerceiros = "AGUARDAR_TERCEIROS";
    public static final String ACTIONCODE_Encaminhar = "ENCAMINHAR";
    public static final String ACTIONCODE_Atualizar = "ATUALIZAR";
    public static final String ACTIONCODE_Cancelar = "CANCELAR";

    public MRequestTransition(Properties ctx, int RKR_Request_Transition_ID, String trxName) {
        super(ctx, RKR_Request_Transition_ID, trxName);
    }

    public MRequestTransition(Properties ctx, String RKR_Request_Transition_UU, String trxName) {
        super(ctx, RKR_Request_Transition_UU, trxName);
    }

    public MRequestTransition(Properties ctx, ResultSet rs, String trxName) {
        super(ctx, rs, trxName);
    }
}
