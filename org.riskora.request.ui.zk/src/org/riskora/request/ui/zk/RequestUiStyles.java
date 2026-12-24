package org.riskora.request.ui.zk;

/**
 * Visual tokens of the request center. These constants are the single source of truth;
 * a host platform may reference them so its own screens render list rows and the
 * "+ New" button identically.
 *
 * <p>Accent colors come from CSS variables: {@code --reqo-color-action} (the "+ New" button
 * and the current row) and {@code --reqo-color-primary} (primary action, links). Both default
 * to the ZK primary color; a theme can define them to apply its own branding.
 */
public final class RequestUiStyles {

    private RequestUiStyles() {}

    public static final String HEADER_BLOCK = "background: #FFFFFF; border: 1px solid #E2E8F0; border-radius: 10px; padding: 6px 10px; box-shadow: 0 1px 2px rgba(0,0,0,0.04); display: flex; align-items: center;";

    public static final String TOPBAR_BTN_BASE = "border-radius: 6px; font-size: 13px; height: 32px; line-height: 32px; box-sizing: border-box; outline: none; ";
    /** Accent color of toolbar actions and the current row ({@code --reqo-color-action}). */
    public static final String ACTION_COLOR = "var(--reqo-color-action, var(--zk-color-primary))";

    /** "+ New" button. */
    public static final String TOPBAR_ACTION_SECONDARY = TOPBAR_BTN_BASE + "font-weight: 600; background: " + ACTION_COLOR
            + "; color: #FFFFFF; border: 1px solid " + ACTION_COLOR + "; padding: 0 16px;";

    // --- List / navigator ---
    public static final String LIST_SURFACE     = "#FFFFFF";
    public static final String LIST_BORDER      = "#E8EDF3";
    public static final String LIST_TEXT        = "#111827";
    public static final String LIST_TEXT2       = "#55607A";
    public static final String LIST_TEXT3       = "#97A2B4";
    public static final String LIST_ACCENT_WEAK = "color-mix(in srgb, " + ACTION_COLOR + " 16%, #FFFFFF)";

    /** Navigator row style: thin accent border on the left; the current row gets a light accent background. */
    public static String listRowStyle(String accent, boolean current) {
        String base = "padding:10px 12px; border-bottom:1px solid " + LIST_BORDER + "; cursor:pointer;"
                + " box-sizing:border-box; border-left:3px solid " + accent + ";";
        return current ? base + " background:" + LIST_ACCENT_WEAK + "; box-shadow: inset 0 0 0 1px " + ACTION_COLOR + ";"
                       : base + " background:" + LIST_SURFACE + ";";
    }
}
