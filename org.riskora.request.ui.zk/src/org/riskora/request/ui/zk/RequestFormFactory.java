package org.riskora.request.ui.zk;

import org.adempiere.webui.factory.IFormFactory;
import org.adempiere.webui.panel.ADForm;
import org.riskora.request.ui.zk.form.WRequestForm;
import org.riskora.request.ui.zk.form.WRoutingEditorForm;

/**
 * Abre a Central de Solicitações e o editor de roteamento. Aceita também os nomes de
 * classe antigos (de quando as telas moravam em {@code org.riskora.ui.zk}), que continuam
 * gravados no {@code AD_Form.ClassName} dos bancos existentes.
 */
public class RequestFormFactory implements IFormFactory {

    public static final String REQUEST_FORM = "org.riskora.request.ui.zk.form.WRequestForm";
    public static final String ROUTING_EDITOR_FORM = "org.riskora.request.ui.zk.form.WRoutingEditorForm";

    private static final String LEGACY_REQUEST_FORM = "org.riskora.ui.zk.form.request.WRequestForm";
    private static final String LEGACY_ROUTING_EDITOR_FORM = "org.riskora.ui.zk.form.request.WRoutingEditorForm";

    @Override
    public ADForm newFormInstance(String formName) {
        if (REQUEST_FORM.equals(formName) || LEGACY_REQUEST_FORM.equals(formName))
            return new WRequestForm();
        if (ROUTING_EDITOR_FORM.equals(formName) || LEGACY_ROUTING_EDITOR_FORM.equals(formName))
            return new WRoutingEditorForm();
        return null;
    }
}
