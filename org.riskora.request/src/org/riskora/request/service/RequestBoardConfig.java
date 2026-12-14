package org.riskora.request.service;

import java.util.Properties;

import org.compiere.model.MSysConfig;
import org.compiere.util.DB;
import org.compiere.util.Env;

/**
 * Qual fluxo de status (R_StatusCategory) a Central de Solicitações mostra no tenant.
 *
 * <p>Ordem de resolução:
 * <ol>
 *   <li>SysConfig {@value #SYSCONFIG_STATUSCATEGORY} do client (&gt; 0);</li>
 *   <li>a categoria marcada como padrão ({@code IsDefault='Y'}) do client;</li>
 *   <li>a única categoria ativa do client, se houver só uma.</li>
 * </ol>
 * Nada disso → 0, e a Central avisa que falta configurar. Assim o plugin funciona num
 * iDempiere limpo sem ID fixo, e cada cliente (Riskora, Udiaço…) aponta o seu fluxo.
 */
public final class RequestBoardConfig {

    public static final String SYSCONFIG_STATUSCATEGORY = "RKR_REQUEST_STATUSCATEGORY_ID";

    /** R_Status.Value the Request Center knows (column colors, the "waiting" banner). */
    public static final String STATUS_Open = "OPEN";
    public static final String STATUS_InProgress = "IN_PROGRESS";
    public static final String STATUS_FollowUp = "FOLLOW_UP";
    public static final String STATUS_Waiting = "WAITING";
    public static final String STATUS_InReview = "IN_REVIEW";
    public static final String STATUS_Done = "DONE";

    /** R_Status.RKR_Color: optional color of the status (#RRGGBB), set in the Request Status window. */
    public static final String COLUMNNAME_RKR_Color = "RKR_Color";

    /** Color of a status of the default flow, by value; null for any other value. */
    public static String defaultStatusColor(String value) {
        if (value == null)
            return null;
        switch (value) {
            case STATUS_Open: return "#94A3B8";
            case STATUS_InProgress: return "#2563EB";
            case STATUS_FollowUp: return "#D97706";
            case STATUS_Waiting: return "#7C3AED";
            case STATUS_InReview: return "#EA580C";
            case STATUS_Done: return "#16A34A";
            default: return null;
        }
    }

    private RequestBoardConfig() {}

    public static int statusCategoryId(Properties ctx) {
        int clientId = Env.getAD_Client_ID(ctx);
        int id = MSysConfig.getIntValue(SYSCONFIG_STATUSCATEGORY, 0, clientId);
        if (id > 0)
            return id;
        id = DB.getSQLValueEx(null,
                "SELECT MIN(R_StatusCategory_ID) FROM R_StatusCategory"
                + " WHERE AD_Client_ID=? AND IsActive='Y' AND IsDefault='Y'", clientId);
        if (id > 0)
            return id;
        int n = DB.getSQLValueEx(null,
                "SELECT COUNT(*) FROM R_StatusCategory WHERE AD_Client_ID=? AND IsActive='Y'", clientId);
        if (n == 1)
            return DB.getSQLValueEx(null,
                    "SELECT R_StatusCategory_ID FROM R_StatusCategory WHERE AD_Client_ID=? AND IsActive='Y'",
                    clientId);
        return 0;
    }
}
