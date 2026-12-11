package org.riskora.request.ui.zk.form;

import java.io.StringReader;
import java.io.StringWriter;
import java.io.Writer;
import java.util.Map;

import org.compiere.util.CLogger;

import freemarker.core.Environment;
import freemarker.core.HTMLOutputFormat;
import freemarker.template.Configuration;
import freemarker.template.Template;
import freemarker.template.TemplateException;
import freemarker.template.TemplateExceptionHandler;

/**
 * Renderiza o template FreeMarker do card ({@code R_RequestType.RKR_CardTemplate}).
 *
 * <p>Mesma configuração que o {@code TemplateService} da Riskora aplica a templates
 * inline (auto-escape HTML, formatos pt-BR, erro de template vira log e não derruba o
 * card), para o mesmo template renderizar igual com ou sem o {@code org.riskora.base}.
 */
final class CardTemplateRenderer {

    private static final CLogger log = CLogger.getCLogger(CardTemplateRenderer.class);
    private static volatile Configuration cfg;

    private CardTemplateRenderer() {}

    static String render(String templateText, Map<String, Object> model) throws Exception {
        Template t = new Template("rkr-card", new StringReader(templateText), configuration());
        try (StringWriter out = new StringWriter()) {
            t.process(model, out);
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
                        log.warning("Erro de template do card: " + te.getMessage());
                    }
                });
                c.setLogTemplateExceptions(false);
                c.setWrapUncheckedExceptions(true);
                c.setDateFormat("dd/MM/yyyy");
                c.setTimeFormat("HH:mm:ss");
                c.setDateTimeFormat("dd/MM/yyyy HH:mm:ss");
                c.setNumberFormat("#,##0.##");
                cfg = c;
            }
            return cfg;
        }
    }
}
