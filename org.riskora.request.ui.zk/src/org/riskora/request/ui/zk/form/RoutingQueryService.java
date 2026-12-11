package org.riskora.request.ui.zk.form;

import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.util.ArrayList;
import java.util.List;

import org.compiere.model.PO;
import org.compiere.model.Query;
import org.compiere.util.CLogger;
import org.compiere.util.DB;
import org.compiere.util.Env;
import org.compiere.util.Util;

/**
 * Camada de leitura (DAO) do editor de roteamento ({@link WRoutingEditorForm}).
 * Concentra as consultas de lookup/leitura que alimentam a UI (combos, painel
 * de propriedades, modais) — tira o acesso a dados de leitura de dentro da view.
 *
 * <p><b>Fronteira:</b> as operações de <i>escrita</i> do grafo de roteamento
 * (criar/editar/remover transição, gatilho e efeito) permanecem no form: são
 * persistência transacional via PO ({@code MRequestTransition}/
 * {@code MRequestEffect} + {@code saveEx}) dentro de {@code Trx.run}, não lógica
 * de view. Mover esse bloco é um passo à parte (toca o caminho de escrita de uma
 * feature já validada E2E).
 */
public class RoutingQueryService {

    private static final CLogger log = CLogger.getCLogger(RoutingQueryService.class);

    private RoutingQueryService() {}

    /** Tipos de solicitação selecionáveis no editor (ativos, com categoria de status, do client + System). */
    public static List<PO> requestTypes(int clientId) {
        return new Query(Env.getCtx(), "R_RequestType",
                "IsActive='Y' AND R_StatusCategory_ID IS NOT NULL AND AD_Client_ID IN (0, ?)", null)
                .setParameters(clientId).setOrderBy("Name").list();
    }

    /** Nº de mapeamentos de campo de um efeito (pro resumo no painel de propriedades). */
    public static int fieldMapCount(int effectId) {
        return DB.getSQLValueEx(null, "SELECT COUNT(*) FROM RKR_Effect_FieldMap WHERE RKR_Request_Effect_ID=?", effectId);
    }

    /** Carrega o gatilho pelo ID (pra popular o modal de edição); null se não existir. */
    public static PO loadTrigger(int triggerId) {
        return new Query(Env.getCtx(), "RKR_Request_Trigger", "RKR_Request_Trigger_ID=?", null)
                .setParameters(triggerId).first();
    }

    /** Mapeamentos de campo de um efeito, ordenados por SeqNo (pro editor de mapa). */
    public static List<PO> fieldMaps(int effectId) {
        return new Query(Env.getCtx(), "RKR_Effect_FieldMap", "RKR_Request_Effect_ID=?", null)
                .setParameters(effectId).setOrderBy("SeqNo").list();
    }

    /** Transição dona de um efeito (pra reabrir o painel após remover o efeito). */
    public static int transitionOfEffect(int effectId) {
        return DB.getSQLValueEx(null, "SELECT RKR_Request_Transition_ID FROM RKR_Request_Effect WHERE RKR_Request_Effect_ID=?", effectId);
    }

    /** Registros ativos de uma tabela (client + System), ordenados por Name — pra montar combos de ID. */
    public static List<PO> activeRecords(String tableName, int clientId) {
        return new Query(Env.getCtx(), tableName, "IsActive='Y' AND AD_Client_ID IN (0,?)", null)
                .setParameters(clientId).setOrderBy("Name").list();
    }

    /** Valores de uma coluna-lista das tabelas RKR_ (Effect/Trigger/FieldMap): [Value, Name]. */
    public static List<String[]> enumItems(String columnName) {
        List<String[]> out = new ArrayList<>();
        // colunas-lista das tabelas RKR_ (Effect 1506091, Trigger 1506092, FieldMap 1506093)
        String sql = "SELECT DISTINCT rl.Value, rl.Name FROM AD_Column c "
                + "JOIN AD_Reference r ON r.AD_Reference_ID=c.AD_Reference_Value_ID "
                + "JOIN AD_Ref_List rl ON rl.AD_Reference_ID=r.AD_Reference_ID "
                + "WHERE c.AD_Table_ID IN (1506091,1506092,1506093) AND c.ColumnName=? AND rl.IsActive='Y' ORDER BY rl.Name";
        PreparedStatement ps = null;
        ResultSet rs = null;
        try {
            ps = DB.prepareStatement(sql, null);
            ps.setString(1, columnName);
            rs = ps.executeQuery();
            while (rs.next()) out.add(new String[] { rs.getString(1), rs.getString(2) });
        } catch (Exception ex) {
            log.warning("enumItems(" + columnName + ") falhou: " + ex.getMessage());
        } finally {
            DB.close(rs, ps);
        }
        return out;
    }

    /** AD_Table_ID a partir do nome da tabela (case-insensitive); 0 se vazio/inexistente. */
    public static int tableId(String tableName) {
        if (Util.isEmpty(tableName, true)) return 0;
        return DB.getSQLValueEx(null, "SELECT AD_Table_ID FROM AD_Table WHERE UPPER(TableName)=UPPER(?)", tableName.trim());
    }

    /** Nome da tabela a partir do AD_Table_ID; null se não existir (o form aplica o fallback "#id"). */
    public static String tableName(int tableId) {
        return DB.getSQLValueString(null, "SELECT TableName FROM AD_Table WHERE AD_Table_ID=?", tableId);
    }

    /** Nome do tipo de solicitação a partir do ID; null se não existir (o form aplica guard/fallback). */
    public static String requestTypeName(int typeId) {
        return DB.getSQLValueString(null, "SELECT Name FROM R_RequestType WHERE R_RequestType_ID=?", typeId);
    }
}
