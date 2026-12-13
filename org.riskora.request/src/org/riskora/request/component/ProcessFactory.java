package org.riskora.request.component;

import org.adempiere.base.IProcessFactory;
import org.compiere.process.ProcessCall;
import org.riskora.request.process.ProcCreateDefaultFlow;
import org.riskora.request.process.ProcExecuteRequestAction;

/**
 * Carrega os processos do orquestrador por classname. Registrado como
 * {@link IProcessFactory} via OSGI-INF/requestprocessfactory.xml (ranking 1).
 * (No fork, {@code @Process} sozinho não basta — precisa de uma factory.)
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
