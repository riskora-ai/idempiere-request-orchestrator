package org.riskora.request.ui.zk;

/**
 * Tokens visuais da Central de Solicitações. FONTE ÚNICA: o cockpit de análises da
 * Riskora ({@code CockpitStyles}) aponta para estas constantes, então a linha da lista e
 * o botão "+ Nova" continuam idênticos nas duas centrais.
 */
public final class RequestUiStyles {

    private RequestUiStyles() {}

    public static final String HEADER_BLOCK = "background: #FFFFFF; border: 1px solid #E2E8F0; border-radius: 10px; padding: 6px 10px; box-shadow: 0 1px 2px rgba(0,0,0,0.04); display: flex; align-items: center;";

    public static final String TOPBAR_BTN_BASE = "border-radius: 6px; font-size: 13px; height: 32px; line-height: 32px; box-sizing: border-box; outline: none; ";
    /** "+ Nova" primário índigo. */
    public static final String TOPBAR_ACTION_SECONDARY = TOPBAR_BTN_BASE + "font-weight: 600; background: #5B5BF0; color: #FFFFFF; border: 1px solid #5B5BF0; padding: 0 16px;";

    // --- Lista/navegador ---
    public static final String LIST_SURFACE     = "#FFFFFF";
    public static final String LIST_BORDER      = "#E8EDF3";
    public static final String LIST_TEXT        = "#111827";
    public static final String LIST_TEXT2       = "#55607A";
    public static final String LIST_TEXT3       = "#97A2B4";
    public static final String LIST_ACCENT_WEAK = "#EEF0FE";

    /** Estilo da linha do navegador: borda-fina de acento à esquerda; current = fundo índigo-fraco. */
    public static String listRowStyle(String accent, boolean current) {
        String base = "padding:10px 12px; border-bottom:1px solid " + LIST_BORDER + "; cursor:pointer;"
                + " box-sizing:border-box; border-left:3px solid " + accent + ";";
        return current ? base + " background:" + LIST_ACCENT_WEAK + ";"
                       : base + " background:" + LIST_SURFACE + ";";
    }
}
