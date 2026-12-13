package org.riskora.request.service;

import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.util.List;
import java.util.Properties;

import org.compiere.model.Query;
import org.compiere.util.CLogger;
import org.compiere.util.DB;
import org.compiere.util.Env;
import org.compiere.util.Util;
import org.riskora.request.model.MRequestEffect;
import org.riskora.request.model.MRequestTransition;
import org.riskora.request.model.X_RKR_Request_Effect;

/**
 * Serializa a máquina de estados do orquestrador ({@link RoutingGraph}) pro editor visual:
 * nós = {@code R_Status} da categoria, arestas = {@code RKR_Request_Transition} (destino lido
 * do efeito {@code SET_STATUS} escopo CURRENT), propriedades = efeitos, + gatilhos. Lê as MESMAS
 * tabelas que o grid AD — fonte única, zero duplicação. Neutro (sem JSON; a UI serializa).
 */
public class RoutingGraphService {

    private static final CLogger log = CLogger.getCLogger(RoutingGraphService.class);

    /**
     * @param statusCategoryId categoria de status (colunas do kanban)
     * @param requestTypeId    tipo (0 = todas as transições; &gt;0 = desse tipo + curinga NULL)
     */
    public RoutingGraph build(Properties ctx, int statusCategoryId, int requestTypeId, String trxName) {
        return build(ctx, statusCategoryId, requestTypeId, false, trxName);
    }

    /**
     * @param includeInactive quando true, inclui transições inativas (editor as desenha tracejadas
     *                        pra permitir reativar); efeitos exibidos seguem só ativos.
     */
    public RoutingGraph build(Properties ctx, int statusCategoryId, int requestTypeId,
            boolean includeInactive, String trxName) {
        RoutingGraph g = new RoutingGraph();

        // --- Nós: R_Status da categoria ---
        List<org.compiere.model.MStatus> statuses = new Query(ctx, "R_Status",
                "R_StatusCategory_ID=? AND IsActive='Y'", trxName)
                .setParameters(statusCategoryId).setOrderBy("SeqNo").list();
        for (org.compiere.model.MStatus s : statuses) {
            RoutingGraph.Node n = new RoutingGraph.Node();
            n.id = s.getR_Status_ID();
            n.value = s.getValue();
            n.label = s.getName();
            n.seqNo = s.get_ValueAsInt("SeqNo");
            n.isOpen = s.isOpen();
            n.isClosed = s.get_ValueAsBoolean("IsClosed");
            g.nodes.add(n);
        }

        // --- Arestas: transições (tipo-específico + curinga) ---
        String tWhere = includeInactive ? "1=1" : "IsActive='Y'";
        Object[] tParams;
        if (requestTypeId > 0) {
            tWhere += " AND (R_RequestType_ID=? OR R_RequestType_ID IS NULL)";
            tParams = new Object[] { requestTypeId };
        } else {
            tParams = new Object[0];
        }
        List<MRequestTransition> transitions = new Query(ctx, MRequestTransition.Table_Name, tWhere, trxName)
                .setParameters(tParams).setClient_ID().setOrderBy("R_Status_ID, SeqNo").list();
        for (MRequestTransition t : transitions) {
            RoutingGraph.Edge e = new RoutingGraph.Edge();
            e.transitionId = t.get_ID();
            e.action = t.getRKR_ActionCode();
            e.label = t.getName();
            e.fromStatus = t.getR_Status_ID();
            e.typeId = t.getR_RequestType_ID();
            e.active = t.isActive();
            e.confirmPrompt = t.getRKR_ConfirmPrompt();
            e.availableLogic = t.getRKR_AvailableLogic();

            List<MRequestEffect> effects = new Query(ctx, MRequestEffect.Table_Name,
                    "RKR_Request_Transition_ID=? AND IsActive='Y'", trxName)
                    .setParameters(e.transitionId).setOrderBy("SeqNo").list();
            for (MRequestEffect ef : effects) {
                RoutingGraph.Eff ee = new RoutingGraph.Eff();
                ee.id = ef.get_ID();
                ee.seqNo = ef.getSeqNo();
                ee.type = ef.getRKR_EffectType();
                ee.scope = ef.getRKR_TargetScope();
                ee.label = ef.getName();
                ee.targetStatus = ef.getR_Status_ID();
                ee.targetTableId = ef.get_ValueAsInt("RKR_Target_Table_ID");
                ee.linkMode = ef.get_ValueAsString("RKR_LinkMode");
                ee.message = ef.getRKR_Message();
                ee.validateRule = ef.getRKR_ValidateRule();
                e.effects.add(ee);
                // destino da aresta = SET_STATUS escopo CURRENT (ou sem escopo = CURRENT)
                if (X_RKR_Request_Effect.RKR_EFFECTTYPE_SetStatus.equals(ee.type) && e.toStatus == 0
                        && (Util.isEmpty(ee.scope, true)
                            || X_RKR_Request_Effect.RKR_TARGETSCOPE_Current.equals(ee.scope))) {
                    e.toStatus = ee.targetStatus;
                }
            }
            g.edges.add(e);
        }

        // --- Gatilhos (inbound) ---
        String sql = "SELECT trg.RKR_Request_Trigger_ID, trg.Name, trg.RKR_TriggerEvent, trg.AD_Table_ID, "
                + "t.TableName, trg.RKR_WatchColumns, trg.RKR_Condition, "
                + "COALESCE(trg.RKR_Request_Effect_ID,0), COALESCE(trg.RKR_Request_Transition_ID,0) "
                + "FROM RKR_Request_Trigger trg JOIN AD_Table t ON t.AD_Table_ID=trg.AD_Table_ID "
                + "WHERE trg.IsActive='Y' AND trg.AD_Client_ID IN (0,?) ORDER BY trg.SeqNo, trg.RKR_Request_Trigger_ID";
        PreparedStatement ps = null;
        ResultSet rs = null;
        try {
            ps = DB.prepareStatement(sql, trxName);
            ps.setInt(1, Env.getAD_Client_ID(ctx));
            rs = ps.executeQuery();
            while (rs.next()) {
                RoutingGraph.Trig tr = new RoutingGraph.Trig();
                tr.id = rs.getInt(1);
                tr.name = rs.getString(2);
                tr.event = rs.getString(3);
                tr.tableId = rs.getInt(4);
                tr.tableName = rs.getString(5);
                tr.watchColumns = rs.getString(6);
                tr.condition = rs.getString(7);
                tr.effectId = rs.getInt(8);
                tr.transitionId = rs.getInt(9);
                g.triggers.add(tr);
            }
        } catch (Exception ex) {
            log.warning("RoutingGraphService: could not read triggers: "
 + ex.getMessage());
        } finally {
            DB.close(rs, ps);
        }

        return g;
    }
}
