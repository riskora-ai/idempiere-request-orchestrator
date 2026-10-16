package org.riskora.request.engine;

import java.util.List;
import java.util.Properties;

import org.adempiere.exceptions.AdempiereException;
import org.compiere.model.MRequest;
import org.compiere.model.MRequestUpdate;
import org.compiere.model.Query;
import org.compiere.util.CLogger;
import org.compiere.util.Util;
import org.riskora.request.model.MRequestEffect;
import org.riskora.request.model.MRequestTransition;
import org.riskora.request.model.X_RKR_Request_Effect;
import org.riskora.request.service.OrchestratorService;
import org.riskora.request.service.RequestAssignmentResolver;

/**
 * Motor do orquestrador: interpreta a config declarativa em runtime.
 *
 * <p>Dado (solicitação, código de ação), resolve a transição aplicável, roda
 * os guards (efeitos VALIDATE), aplica os efeitos em ordem (vocabulário fechado)
 * e registra a ação na timeline (R_RequestUpdate). Substitui a pilha de
 * processos "executar comando" por UM interpretador.
 *
 * <p>Stateful: instanciado por operação com (ctx, trxName) — segue a trx do
 * caller (o AD_Process), então tudo commita/rollbacka junto.
 *
 * <p>Fase 1 aplica SET_STATUS / REASSIGN / CREATE_CHILD / UPDATE_FIELD.
 * NOTIFY (Fase 3), GENERATE_DOC (Fase 4) e a avaliação de regra do VALIDATE
 * (Fase 2) são reconhecidos mas diferidos — não quebram a ação.
 */
public class OrchestratorEngine {

    private static final CLogger log = CLogger.getCLogger(OrchestratorEngine.class);

    // Vínculo pai/filha = campo NATIVO R_Request.R_RequestRelated_ID ("Master Issue"):
    // filha.R_RequestRelated_ID = pai (mesma direção do helper nativo de "criar a partir de").

    private final Properties ctx;
    private final String trxName;

    public OrchestratorEngine(Properties ctx, String trxName) {
        this.ctx = ctx;
        this.trxName = trxName;
    }

    /**
     * Executa a ação {@code actionCode} sobre a solicitação {@code R_Request_ID}.
     *
     * @throws AdempiereException se a solicitação não existe, a ação não está
     *         disponível para o estado atual, ou um guard VALIDATE falha.
     */
    public ActionResult executeAction(int R_Request_ID, String actionCode, ActionInput input) {
        if (input == null)
            input = new ActionInput();

        MRequest req = new MRequest(ctx, R_Request_ID, trxName);
        if (req.get_ID() != R_Request_ID)
            throw new AdempiereException("Solicitacao nao encontrada: " + R_Request_ID);

        MRequestTransition tr = OrchestratorService.get().resolveTransition(req, actionCode, trxName);
        if (tr == null)
            throw new AdempiereException("Acao nao disponivel para esta solicitacao: " + actionCode);

        List<MRequestEffect> effects = new Query(ctx, MRequestEffect.Table_Name,
                "RKR_Request_Transition_ID=? AND IsActive='Y'", trxName)
                .setParameters(tr.get_ID())
                .setOrderBy("SeqNo")
                .list();

        // 1) Guards (VALIDATE) primeiro — abortam antes de qualquer efeito mutante.
        for (MRequestEffect ef : effects) {
            if (X_RKR_Request_Effect.RKR_EFFECTTYPE_Validate.equals(ef.getRKR_EffectType()))
                runGuard(req, ef);
        }

        // 2) Efeitos mutantes, em ordem.
        int childId = 0;
        for (MRequestEffect ef : effects) {
            String type = ef.getRKR_EffectType();
            if (type == null)
                continue;
            switch (type) {
                case X_RKR_Request_Effect.RKR_EFFECTTYPE_SetStatus:
                    applySetStatus(req, ef);
                    break;
                case X_RKR_Request_Effect.RKR_EFFECTTYPE_Reassign:
                    applyReassign(req, ef, input);
                    break;
                case X_RKR_Request_Effect.RKR_EFFECTTYPE_CreateChild:
                    childId = applyCreateChild(req, ef, input);
                    break;
                case X_RKR_Request_Effect.RKR_EFFECTTYPE_UpdateField:
                    applyUpdateField(req, ef);
                    break;
                case X_RKR_Request_Effect.RKR_EFFECTTYPE_Notify:
                    log.info("NOTIFY diferido p/ Fase 3 (efeito " + ef.get_ID() + ")");
                    break;
                case X_RKR_Request_Effect.RKR_EFFECTTYPE_GenerateDoc:
                    log.info("GENERATE_DOC diferido p/ Fase 4 (efeito " + ef.get_ID() + ")");
                    break;
                case X_RKR_Request_Effect.RKR_EFFECTTYPE_Validate:
                    break; // já tratado nos guards
                default:
                    log.warning("Tipo de efeito desconhecido: " + type);
            }
        }

        req.saveEx();
        appendTimeline(req, tr, input, childId);

        return ActionResult.ok("Acao '" + tr.getName() + "' executada.", childId);
    }

    private void runGuard(MRequest req, MRequestEffect ef) {
        String rule = ef.getRKR_ValidateRule();
        if (Util.isEmpty(rule, true))
            return;
        // A avaliação da regra (JEXL) exige o FormulaParser (org.riskora.base,
        // não neutro) — fica pra Fase 2. Por ora o guard existe mas não bloqueia.
        log.info("VALIDATE: regra nao avaliada ainda (Fase 2): " + rule);
    }

    private void applySetStatus(MRequest current, MRequestEffect ef) {
        int statusId = ef.getR_Status_ID();
        if (statusId <= 0) {
            log.warning("SET_STATUS sem R_Status_ID (efeito " + ef.get_ID() + ")");
            return;
        }
        String scope = ef.getRKR_TargetScope();
        if (scope == null)
            scope = X_RKR_Request_Effect.RKR_TARGETSCOPE_Current;
        switch (scope) {
            case X_RKR_Request_Effect.RKR_TARGETSCOPE_Current:
                current.setR_Status_ID(statusId); // salvo no fim de executeAction
                break;
            case X_RKR_Request_Effect.RKR_TARGETSCOPE_Parent:
                int parentId = current.getR_RequestRelated_ID();
                if (parentId > 0) {
                    MRequest parent = new MRequest(ctx, parentId, trxName);
                    parent.setR_Status_ID(statusId);
                    parent.saveEx();
                }
                break;
            case X_RKR_Request_Effect.RKR_TARGETSCOPE_Child:
                List<MRequest> children = new Query(ctx, MRequest.Table_Name,
                        "R_RequestRelated_ID=? AND IsActive='Y'", trxName)
                        .setParameters(current.get_ID())
                        .list();
                for (MRequest child : children) {
                    child.setR_Status_ID(statusId);
                    child.saveEx();
                }
                break;
            default:
                log.warning("TargetScope desconhecido: " + scope);
        }
    }

    private void applyReassign(MRequest target, MRequestEffect ef, ActionInput input) {
        int userId = input.getRouteUserId(); // destino de responsável vem do runtime
        int groupId = ef.getR_Group_ID() > 0 ? ef.getR_Group_ID() : input.getRouteGroupId();
        int categoryId = ef.getR_Category_ID() > 0 ? ef.getR_Category_ID() : input.getRouteCategoryId();
        int roleId = ef.getAD_Role_ID() > 0 ? ef.getAD_Role_ID() : input.getRouteRoleId();
        // roteamento automático no pool (papel) quando o modo pede e não veio usuário fixo do runtime
        if (userId <= 0 && roleId > 0) {
            String rm = ef.getRKR_RoutingMode();
            if ("ROUND_ROBIN".equals(rm) || "AI".equals(rm)) {
                String aaMode = "AI".equals(rm)
                        ? RequestAssignmentResolver.MODE_AI : RequestAssignmentResolver.MODE_ROUNDROBIN;
                userId = RequestAssignmentResolver.resolve(roleId, aaMode, ef.getRKR_Message(),
                        reqContext(target), ctx, trxName);
            }
        }
        if (userId > 0)
            target.setSalesRep_ID(userId);
        if (groupId > 0)
            target.setR_Group_ID(groupId);
        if (categoryId > 0)
            target.setR_Category_ID(categoryId);
        if (roleId > 0)
            target.setAD_Role_ID(roleId);
    }

    private String reqContext(MRequest r) {
        String t = r.get_ValueAsString("Title");
        return "Tipo " + r.getR_RequestType_ID()
                + (Util.isEmpty(t, true) ? "" : " | " + t)
                + (Util.isEmpty(r.getSummary(), true) ? "" : " | " + r.getSummary());
    }

    private int applyCreateChild(MRequest parent, MRequestEffect ef, ActionInput input) {
        MRequest child = new MRequest(ctx, 0, trxName);
        child.setAD_Org_ID(parent.getAD_Org_ID());
        child.setR_RequestType_ID(parent.getR_RequestType_ID());
        child.setSummary(buildChildSummary(parent, input));
        if (ef.getR_Status_ID() > 0)
            child.setR_Status_ID(ef.getR_Status_ID());

        int userId = input.getRouteUserId();
        int groupId = ef.getR_Group_ID() > 0 ? ef.getR_Group_ID() : input.getRouteGroupId();
        int categoryId = ef.getR_Category_ID() > 0 ? ef.getR_Category_ID() : input.getRouteCategoryId();
        // SalesRep_ID é NOT NULL no R_Request: destino roteado, senão herda o dono da mãe
        child.setSalesRep_ID(userId > 0 ? userId : parent.getSalesRep_ID());
        if (groupId > 0)
            child.setR_Group_ID(groupId);
        if (categoryId > 0)
            child.setR_Category_ID(categoryId);

        child.setR_RequestRelated_ID(parent.get_ID());
        child.saveEx();
        return child.get_ID();
    }

    private String buildChildSummary(MRequest parent, ActionInput input) {
        StringBuilder sb = new StringBuilder("Encaminhado de #").append(parent.getDocumentNo());
        if (!Util.isEmpty(input.getNote(), true))
            sb.append(" — ").append(input.getNote());
        return sb.toString();
    }

    private void applyUpdateField(MRequest target, MRequestEffect ef) {
        String column = ef.getRKR_ColumnName();
        if (Util.isEmpty(column, true)) {
            log.warning("UPDATE_FIELD sem coluna (efeito " + ef.get_ID() + ")");
            return;
        }
        target.set_ValueOfColumn(column, ef.getRKR_NewValue());
    }

    private void appendTimeline(MRequest req, MRequestTransition tr, ActionInput input, int childId) {
        StringBuilder sb = new StringBuilder("[Acao: ").append(tr.getRKR_ActionCode()).append("] ")
                .append(tr.getName());
        if (!Util.isEmpty(input.getNote(), true))
            sb.append(" — ").append(input.getNote());
        if (childId > 0)
            sb.append(" (filha #").append(childId).append(")");
        MRequestUpdate upd = new MRequestUpdate(req);
        upd.setResult(sb.toString());
        upd.saveEx();
    }
}
