package org.riskora.request.i18n;

import java.util.Properties;

import org.compiere.util.Env;
import org.compiere.util.Msg;

/**
 * Textos do plugin visíveis ao usuário: {@code AD_Message} com prefixo {@code REQO_}
 * (EntityType REQO), inglês na base e pt_BR na tradução — o 2Pack leva os dois.
 *
 * <p>Com argumentos o texto passa pelo {@link java.text.MessageFormat}: placeholders
 * {@code {0}}, {@code {1}}..., apóstrofo escrito como {@code ''}. Os argumentos chegam
 * já como texto ({@link #get(String, Object...)} converte) pra número de documento não
 * sair formatado ("1.000"). Chave ausente devolve a própria chave (padrão do Msg).
 * Log de servidor não passa por aqui: fica em inglês no código.
 */
public final class RequestMsg {

    private RequestMsg() {}

    /** Texto no idioma da sessão (contexto corrente). */
    public static String get(String key, Object... args) {
        return get(Env.getCtx(), key, args);
    }

    /** Texto no idioma do contexto informado. */
    public static String get(Properties ctx, String key, Object... args) {
        if (args == null || args.length == 0)
            return Msg.getMsg(ctx, key);
        Object[] text = new Object[args.length];
        for (int i = 0; i < args.length; i++)
            text[i] = args[i] == null ? "" : String.valueOf(args[i]);
        return Msg.getMsg(ctx, key, text);
    }
}
