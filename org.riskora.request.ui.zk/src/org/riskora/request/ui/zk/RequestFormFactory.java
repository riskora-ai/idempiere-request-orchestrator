package org.riskora.request.ui.zk;

import org.adempiere.webui.factory.IFormFactory;
import org.adempiere.webui.panel.ADForm;
import org.riskora.request.ui.zk.form.WRequestForm;
import org.riskora.request.ui.zk.form.WRoutingEditorForm;

/**
 * Form factory for the request center and the routing editor. Also accepts the legacy
 * class names (forms previously lived in {@code org.riskora.ui.zk}), which may still be
 * stored in {@code AD_Form.ClassName} of existing databases.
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
