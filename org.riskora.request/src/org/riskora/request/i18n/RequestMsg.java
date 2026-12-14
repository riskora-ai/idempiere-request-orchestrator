package org.riskora.request.i18n;

import java.util.Properties;

import org.compiere.util.Env;
import org.compiere.util.Msg;

/**
 * User-visible texts of the plugin: {@code AD_Message} entries prefixed {@code REQO_}
 * (EntityType REQO), English in the base language with translations; the 2Pack ships both.
 *
 * <p>With arguments the text goes through {@link java.text.MessageFormat}: placeholders
 * {@code {0}}, {@code {1}}..., apostrophe written as {@code ''}. Arguments are converted to
 * text first so that numbers such as document numbers are not locale-formatted ("1.000").
 * A missing key returns the key itself (standard Msg behavior). Server logs do not use
 * this class; they stay in English in the code.
 */
public final class RequestMsg {

    private RequestMsg() {}

    /** Text in the session language (current context). */
    public static String get(String key, Object... args) {
        return get(Env.getCtx(), key, args);
    }

    /** Text in the language of the given context. */
    public static String get(Properties ctx, String key, Object... args) {
        if (args == null || args.length == 0)
            return Msg.getMsg(ctx, key);
        Object[] text = new Object[args.length];
        for (int i = 0; i < args.length; i++)
            text[i] = args[i] == null ? "" : String.valueOf(args[i]);
        return Msg.getMsg(ctx, key, text);
    }
}
