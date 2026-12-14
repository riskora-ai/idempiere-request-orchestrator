package org.riskora.request.component;

import org.adempiere.base.IProcessFactory;
import org.compiere.process.ProcessCall;
import org.riskora.request.process.ProcCreateDefaultFlow;
import org.riskora.request.process.ProcExecuteRequestAction;

/**
 * Instantiates the orchestrator processes by class name. Registered as
 * {@link IProcessFactory} via OSGI-INF/requestprocessfactory.xml (ranking 1).
 */
public class ProcessFactory implements IProcessFactory {

    @Override
    public ProcessCall newProcessInstance(String className) {
        if (className == null)
            return null;
        if (ProcExecuteRequestAction.class.getName().equals(className))
            return new ProcExecuteRequestAction();
        if (ProcCreateDefaultFlow.class.getName().equals(className))
            return new ProcCreateDefaultFlow();
        return null;
    }
}
