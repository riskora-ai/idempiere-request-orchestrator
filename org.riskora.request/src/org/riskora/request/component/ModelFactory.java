package org.riskora.request.component;

import java.sql.ResultSet;

import org.adempiere.base.IModelFactory;
import org.compiere.model.PO;
import org.compiere.util.Env;
import org.riskora.request.model.MRequestEffect;
import org.riskora.request.model.MRequestTransition;

/**
 * Mapeia os nomes de tabela RKR_Request_* para as classes de modelo M*.
 * Registrado como {@link IModelFactory} via OSGI-INF/requestmodelfactory.xml
 * (service.ranking=1). Tabelas fora do dominio do orquestrador retornam null
 * (caem no DefaultModelFactory / GenericPO).
 */
public class ModelFactory implements IModelFactory {

    @Override
    public Class<?> getClass(String tableName) {
        if (MRequestTransition.Table_Name.equals(tableName))
            return MRequestTransition.class;
        if (MRequestEffect.Table_Name.equals(tableName))
            return MRequestEffect.class;
        return null;
    }

    @Override
    public PO getPO(String tableName, int Record_ID, String trxName) {
        if (MRequestTransition.Table_Name.equals(tableName))
            return new MRequestTransition(Env.getCtx(), Record_ID, trxName);
        if (MRequestEffect.Table_Name.equals(tableName))
            return new MRequestEffect(Env.getCtx(), Record_ID, trxName);
        return null;
    }

    @Override
    public PO getPO(String tableName, ResultSet rs, String trxName) {
        if (MRequestTransition.Table_Name.equals(tableName))
            return new MRequestTransition(Env.getCtx(), rs, trxName);
        if (MRequestEffect.Table_Name.equals(tableName))
            return new MRequestEffect(Env.getCtx(), rs, trxName);
        return null;
    }
}
