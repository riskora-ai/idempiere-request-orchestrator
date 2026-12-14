package org.riskora.request.ui.zk.form;

import java.io.StringReader;
import java.io.StringWriter;
import java.io.Writer;
import java.util.Map;

import org.compiere.util.CLogger;
import org.compiere.util.Env;
import org.compiere.util.Language;

import freemarker.core.Environment;
import freemarker.core.HTMLOutputFormat;
import freemarker.template.Configuration;
import freemarker.template.Template;
import freemarker.template.TemplateException;
import freemarker.template.TemplateExceptionHandler;

/**
 * Renders the FreeMarker card template ({@code R_RequestType.RKR_CardTemplate}).
 *
 * <p>Output is HTML auto-escaped. Template errors are logged instead of breaking the card.
 * Dates and numbers are formatted according to the session language.
 */
final class CardTemplateRenderer {

    private static final CLogger log = CLogger.getCLogger(CardTemplateRenderer.class);
    private static volatile Configuration cfg;

    private CardTemplateRenderer() {}

    static String render(String templateText, Map<String, Object> model) throws Exception {
        Template t = new Template("rkr-card", new StringReader(templateText), configuration());
        try (StringWriter out = new StringWriter()) {
            Language lang = Env.getLanguage(Env.getCtx());
            String date = lang.getDateFormat().toPattern();
            Environment env = t.createProcessingEnvironment(model, out);
            env.setLocale(lang.getLocale());
            env.setDateFormat(date);
            env.setDateTimeFormat(date + " HH:mm:ss");
            env.process();
            return out.toString();
        }
    }

    private static Configuration configuration() {
        Configuration c = cfg;
        if (c != null)
            return c;
        synchronized (CardTemplateRenderer.class) {
            if (cfg == null) {
                c = new Configuration(Configuration.VERSION_2_3_34);
                c.setDefaultEncoding("UTF-8");
                c.setOutputFormat(HTMLOutputFormat.INSTANCE);
                c.setTemplateExceptionHandler(new TemplateExceptionHandler() {
                    @Override
                    public void handleTemplateException(TemplateException te, Environment env, Writer out) {
                        log.warning("Card template error: " + te.getMessage());
                    }
                });
                c.setLogTemplateExceptions(false);
                c.setWrapUncheckedExceptions(true);
                c.setTimeFormat("HH:mm:ss");
                c.setNumberFormat("#,##0.##");
                cfg = c;
            }
            return cfg;
        }
    }
}
