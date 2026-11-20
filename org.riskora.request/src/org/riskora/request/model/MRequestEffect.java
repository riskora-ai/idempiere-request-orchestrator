package org.riskora.request.model;

import java.sql.ResultSet;
import java.util.Properties;

/**
 * Modelo de {@code RKR_Request_Effect} — efeito ordenado de uma transição
 * (vocabulário fechado: SET_STATUS / REASSIGN / CREATE_CHILD / NOTIFY /
 * VALIDATE / UPDATE_FIELD / CREATE_RECORD / UPDATE_RECORD / CLASSIFY_AI / RUN_ACTION).
 *
 * <p>Wrapper de negócio sobre o {@link X_RKR_Request_Effect} gerado.
 * Validações/invariantes (beforeSave) entram na Fase 1.
 */
public class MRequestEffect extends X_RKR_Request_Effect {

    private static final long serialVersionUID = 1L;

    /** Efeito RUN_ACTION: executa uma ação (transição) em outra(s) solicitação(ões), com guards e efeitos dela. */
    public static final String EFFECTTYPE_RunAction = "RUN_ACTION";
    /** Escopo LINKED: solicitações abertas vinculadas (AD_Table_ID/Record_ID) ao registro de origem. */
    public static final String TARGETSCOPE_Linked = "LINKED";

    /** Tipo de vínculo filha→mãe (R_Request.RKR_RelationType / efeito): bloqueante (a mãe espera). */
    public static final String RELATIONTYPE_Blocking = "B";
    /** Tipo de vínculo filha→mãe: sucessora (a mãe passa o bastão e segue o próprio ciclo). */
    public static final String RELATIONTYPE_Successor = "S";

    public static final String COLUMNNAME_RKR_RelationType = "RKR_RelationType";
    public static final String COLUMNNAME_RKR_InheritRecord = "RKR_InheritRecord";
    public static final String COLUMNNAME_RKR_TargetActionCode = "RKR_TargetActionCode";
    public static final String COLUMNNAME_R_RequestType_ID = "R_RequestType_ID";

    /** Tipo da solicitação filha (CREATE_CHILD); 0 = mesmo tipo da mãe. */
    public int getChildRequestType_ID() {
        return get_ColumnIndex(COLUMNNAME_R_RequestType_ID) >= 0 ? get_ValueAsInt(COLUMNNAME_R_RequestType_ID) : 0;
    }

    /** Tipo de vínculo da filha criada; vazio = bloqueante (comportamento histórico). */
    public String getRelationType() {
        String v = get_ColumnIndex(COLUMNNAME_RKR_RelationType) >= 0 ? get_ValueAsString(COLUMNNAME_RKR_RelationType) : null;
        return RELATIONTYPE_Successor.equals(v) ? RELATIONTYPE_Successor : RELATIONTYPE_Blocking;
    }

    /** A filha herda o documento vinculado da mãe (AD_Table_ID/Record_ID)? */
    public boolean isInheritRecord() {
        return get_ColumnIndex(COLUMNNAME_RKR_InheritRecord) >= 0 && get_ValueAsBoolean(COLUMNNAME_RKR_InheritRecord);
    }

    /** Código da ação a executar no alvo (RUN_ACTION). */
    public String getTargetActionCode() {
        return get_ColumnIndex(COLUMNNAME_RKR_TargetActionCode) >= 0 ? get_ValueAsString(COLUMNNAME_RKR_TargetActionCode) : null;
    }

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
