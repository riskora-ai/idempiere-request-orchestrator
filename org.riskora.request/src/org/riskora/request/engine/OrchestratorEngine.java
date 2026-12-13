package org.riskora.request.engine;

import java.math.BigDecimal;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Timestamp;
import java.sql.Savepoint;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Properties;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.adempiere.base.IServiceHolder;
import org.adempiere.base.Service;
import org.adempiere.exceptions.AdempiereException;
import org.compiere.model.MClient;
import org.compiere.model.MRequest;
import org.compiere.model.MRequestUpdate;
import org.compiere.model.MSysConfig;
import org.compiere.model.MTable;
import org.compiere.model.MUser;
import org.compiere.model.PO;
import org.compiere.model.POInfo;
import org.compiere.model.Query;
import org.compiere.util.CLogger;
import org.compiere.util.DB;
import org.compiere.util.Env;
import org.compiere.util.Trx;
import org.compiere.util.TrxEventListener;
import org.compiere.util.Util;
import org.riskora.request.model.MRequestEffect;
import org.riskora.request.model.MRequestTransition;
import org.riskora.request.model.X_RKR_Request_Effect;
import org.riskora.request.service.OrchestratorService;
import org.riskora.request.service.RequestAssignmentResolver;
import org.riskora.request.service.RequestTaxonomyResolver;
import org.riskora.request.service.RoutingTrail;
import org.riskora.request.spi.IRequestAIChooser;
import org.riskora.request.spi.IRequestExpressionEvaluator;
import org.riskora.request.spi.IRequestGuard;
import org.riskora.request.spi.IRequestNotifier;
import org.riskora.request.spi.RequestNotification;
import org.riskora.request.i18n.RequestMsg;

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

    /**
     * Guard anti-reentrância das automações aninhadas: quando um efeito
     * {@code CREATE_RECORD} com {@code RKR_LinkMode=NATIVE_SOURCE} cria o alvo
     * (ex.: solicitação Comercial → cria lead), o save do alvo é feito com este
     * flag LIGADO para que o {@code RequestTriggerEventHandler} PULE os gatilhos
     * disparados por esse save (ex.: lead→solicitação) — evita a solicitação
     * duplicada do par lead↔solicitação. É a origem que vira o vínculo.
     */
    public static final ThreadLocal<Boolean> SUPPRESS_CASCADE = ThreadLocal.withInitial(() -> Boolean.FALSE);

    /** Profundidade máxima de ações encadeadas (RUN_ACTION → ação → RUN_ACTION ...). */
    public static final int MAX_ACTION_DEPTH = 5;

    /** Pilha "R_Request_ID:ActionCode" das ações em execução na thread (anti-ciclo/profundidade). */
    private static final ThreadLocal<Deque<String>> ACTION_STACK = ThreadLocal.withInitial(ArrayDeque::new);

    // Vínculo pai/filha = campo NATIVO R_Request.R_RequestRelated_ID ("Master Issue"):
    // filha.R_RequestRelated_ID = pai (mesma direção do helper nativo de "criar a partir de").

    private final Properties ctx;
    private final String trxName;
    // notificações do efeito NOTIFY são colhidas aqui e disparadas APÓS o commit
    // (Trx.afterCommit) — nunca segurar a trx da ação durante o SMTP (freeze de prod).
    private final List<RequestNotification> pendingNotifications = new ArrayList<>();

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
        // pilha de ações em andamento nesta thread (RUN_ACTION encadeia ações em outras solicitações):
        // protege contra ciclo (mesmo par solicitação+ação) e cadeia profunda demais
        Deque<String> stack = ACTION_STACK.get();
        String key = R_Request_ID + ":" + actionCode;
        if (stack.contains(key))
            throw new AdempiereException(RequestMsg.get("REQO_ActionCycle", actionCode, R_Request_ID));
        if (stack.size() >= MAX_ACTION_DEPTH)
            throw new AdempiereException(RequestMsg.get("REQO_ActionChainTooDeep", MAX_ACTION_DEPTH));
        stack.push(key);
        try {
            return doExecuteAction(R_Request_ID, actionCode, input);
        } finally {
            stack.pop();
            if (stack.isEmpty())
                ACTION_STACK.remove();
        }
    }

    /** Ação (solicitação+código) já em execução nesta thread, ou cadeia no limite? (RUN_ACTION pula). */
    static String chainBlockReason(int R_Request_ID, String actionCode) {
        Deque<String> stack = ACTION_STACK.get();
        if (stack.contains(R_Request_ID + ":" + actionCode))
            return "cycle (the same action is already running in this chain)";
        if (stack.size() >= MAX_ACTION_DEPTH)
            return "action chain at the limit of " + MAX_ACTION_DEPTH + " levels";
        return null;
    }

    private ActionResult doExecuteAction(int R_Request_ID, String actionCode, ActionInput input) {
        if (input == null)
            input = new ActionInput();

        MRequest req = new MRequest(ctx, R_Request_ID, trxName);
        if (req.get_ID() != R_Request_ID)
            throw new AdempiereException(RequestMsg.get("REQO_RequestNotFound", R_Request_ID));

        MRequestTransition tr = OrchestratorService.get().resolveTransition(req, actionCode, trxName);
        if (tr == null)
            throw new AdempiereException(RequestMsg.get("REQO_ActionNotAvailable", actionCode));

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
        int createdTableId = 0, createdRecordId = 0; // Fase D: último registro criado = alvo de navegação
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
                    if (childId > 0) { createdTableId = MRequest.Table_ID; createdRecordId = childId; }
                    break;
                case "CREATE_RECORD":
                    int rid = createRecord(req, ef);
                    if (rid > 0) { createdTableId = ef.get_ValueAsInt("RKR_Target_Table_ID"); createdRecordId = rid; }
                    break;
                case "UPDATE_RECORD":
                    updateRecord(req, ef);
                    break;
                case "CLASSIFY_AI":
                    classifyRequestType(req, ef.get_ID());
                    break;
                case X_RKR_Request_Effect.RKR_EFFECTTYPE_UpdateField:
                    applyUpdateField(req, ef);
                    break;
                case X_RKR_Request_Effect.RKR_EFFECTTYPE_Notify:
                    applyNotify(req, ef, tr, input);
                    break;
                case MRequestEffect.EFFECTTYPE_RunAction:
                    // grava o estado atual antes: os guards do alvo (ex.: NO_OPEN_CHILDREN da mãe)
                    // precisam enxergar esta solicitação já no status novo
                    req.saveEx();
                    runAction(req, ef, false);
                    req.load(trxName); // o alvo pode ter mexido nesta (ex.: SET_STATUS CHILD)
                    break;
                case X_RKR_Request_Effect.RKR_EFFECTTYPE_Validate:
                    break; // já tratado nos guards
                default:
                    log.warning("Unknown effect type: " + type);
            }
        }

        req.saveEx();
        appendTimeline(req, tr, input, childId);
        flushNotifications(); // dispara após o commit (ou já, se autocommit)

        return ActionResult.ok(RequestMsg.get("REQO_ActionExecuted", tr.getName()), childId)

                .withCreated(createdTableId, createdRecordId);
    }

    /** Guard (VALIDATE): avalia a regra ANTES dos efeitos mutantes; se reprovar, lança
     *  AdempiereException e aborta a ação. Guards NOMEADOS são nativos/neutros; regras
     *  ricas vão pro SPI {@link IRequestGuard} (FormulaParser etc.), se registrado. */
    private void runGuard(MRequest req, MRequestEffect ef) {
        String rule = ef.getRKR_ValidateRule();
        if (Util.isEmpty(rule, true))
            return;
        String r = rule.trim();
        String block = null; // null = OK; !=null = mensagem de bloqueio

        if ("HAS_RESPONSIBLE".equalsIgnoreCase(r)) {
            if (req.getSalesRep_ID() <= 0)
                block = RequestMsg.get("REQO_GuardNeedsResponsible");
        } else if ("NO_OPEN_CHILDREN".equalsIgnoreCase(r)) {
            if (hasOpenChildren(req))
                block = RequestMsg.get("REQO_GuardOpenChildren");
        } else if (r.length() > 10 && "FIELD_SET:".equalsIgnoreCase(r.substring(0, 10))) {
            String col = r.substring(10).trim();
            Object v = req.get_Value(col);
            if (v == null || Util.isEmpty(String.valueOf(v), true))
                block = RequestMsg.get("REQO_GuardFieldRequired", col);
        } else if (r.length() > 13 && "NO_DUPLICATE:".equalsIgnoreCase(r.substring(0, 13))) {
            block = checkNoDuplicate(req, r.substring(13), trxName);
        } else {
            // regra não-nomeada → EXPRESSÃO JEXL que DEVE valer p/ permitir a ação.
            // 1) SPI dedicado IRequestGuard (se registrado → devolve mensagem de bloqueio própria);
            // 2) senão IRequestExpressionEvaluator (JEXL via FormulaParser, JÁ registrado):
            //    TRUE = passa · FALSE = bloqueia · null (erro de avaliação) = fail-safe, não bloqueia;
            // 3) sem nenhum dos dois → ignora com warning (fail-safe; nunca trava a ação).
            IRequestGuard guard = locateGuard();
            if (guard != null) {
                block = guard.evaluate(req.get_ID(), r, ctx, trxName);
                if (Util.isEmpty(block, true))
                    return;
            } else {
                IRequestExpressionEvaluator ev = locateExpressionEvaluator();
                if (ev == null) {
                    log.warning("VALIDATE: unknown rule and no SPI (IRequestGuard/IRequestExpressionEvaluator), ignored: " + r);
                    return;
                }
                Object res = ev.evaluate(req, r, new HashMap<>());
                if (res == null) { // erro/ausência de avaliação → fail-safe: não bloqueia
                    log.warning("VALIDATE: expression could not be evaluated (ignored, does not block): " + r);
                    return;
                }
                boolean ok = (res instanceof Boolean) ? ((Boolean) res).booleanValue()
                        : "true".equalsIgnoreCase(String.valueOf(res).trim())
                        || "Y".equalsIgnoreCase(String.valueOf(res).trim());
                if (ok)
                    return; // condição satisfeita → ação permitida
                block = RequestMsg.get("REQO_GuardConditionFailed", r);
            }
        }

        if (block != null) {
            // mensagem de bloqueio: prefere a dedicada RKR_ValidateMessage (o editor grava ali —
            // "Mensagem de bloqueio"), cai pra RKR_Message (compat) e por fim o texto padrão.
            String vmsg = ef.get_ValueAsString("RKR_ValidateMessage");
            String msg = !Util.isEmpty(vmsg, true) ? vmsg
                    : !Util.isEmpty(ef.getRKR_Message(), true) ? ef.getRKR_Message()
                    : block;
            throw new AdempiereException(msg);
        }
    }

    /** Tem alguma filha BLOQUEANTE com status ainda ABERTO (R_Status.IsOpen)? Sucessoras não
     *  seguram a mãe (a Lead encerra com o Orçamento em andamento). Sem tipo = bloqueante. */
    private boolean hasOpenChildren(MRequest req) {
        return new Query(ctx, MRequest.Table_Name,
                "R_RequestRelated_ID=? AND IsActive='Y' AND COALESCE(RKR_RelationType,'B')='B' AND R_Status_ID IN "
                        + "(SELECT R_Status_ID FROM R_Status WHERE IsOpen='Y')", trxName)
                .setParameters(req.get_ID()).count() > 0;
    }

    /**
     * Guard {@code NO_DUPLICATE:col1,col2,...} — bloqueia se já existe OUTRO registro ATIVO
     * com a mesma chave (as colunas dadas), excluindo o próprio. GENÉRICO: consulta a PRÓPRIA
     * tabela da origem (não só R_Request), então vale pra anti-duplicação de qualquer tabela
     * configurada num gatilho. Em tabelas com {@code R_Status_ID} (R_Request), restringe aos
     * status NÃO-encerrados (dá pra recriar se a anterior foi fechada); nas demais, só IsActive.
     * Estático e sobre {@link PO} cru (pode ainda não estar salvo).
     *
     * @return mensagem de bloqueio se achar duplicata; {@code null} se OK
     */
    static String checkNoDuplicate(PO src, String spec, String trxName) {
        if (src == null || Util.isEmpty(spec, true))
            return null;
        POInfo info = POInfo.getPOInfo(src.getCtx(), src.get_Table_ID());
        boolean hasActive = info != null && info.getColumnIndex("IsActive") >= 0;
        boolean hasStatus = info != null && info.getColumnIndex("R_Status_ID") >= 0;
        String[] keys = src.get_KeyColumns();
        String keyCol = (keys != null && keys.length == 1) ? keys[0] : null;

        StringBuilder where = new StringBuilder(hasActive ? "IsActive='Y'" : "1=1");
        if (hasStatus) // tabelas com status: só duplica entre status NÃO-encerrados
            where.append(" AND R_Status_ID IN (SELECT R_Status_ID FROM R_Status WHERE COALESCE(IsClosed,'N')='N')");
        java.util.List<Object> params = new java.util.ArrayList<>();
        int selfId = src.get_ID();
        if (selfId > 0 && keyCol != null) {
            where.append(" AND ").append(keyCol).append("<>?");
            params.add(selfId);
        }
        int keyCount = 0;
        for (String raw : spec.split(",")) {
            String col = raw.trim();
            if (col.isEmpty())
                continue;
            if (!col.matches("[A-Za-z0-9_]+")) { // só identificadores — config é de admin, mas defende SQLi
                log.warning("NO_DUPLICATE: invalid column ignored: " + col);
                continue;
            }
            Object v = src.get_Value(col);
            if (v == null) {
                where.append(" AND ").append(col).append(" IS NULL");
            } else {
                where.append(" AND ").append(col).append("=?");
                params.add(v);
            }
            keyCount++;
        }
        if (keyCount == 0)
            return null; // sem chave = não há o que deduplicar
        int n = new Query(src.getCtx(), src.get_TableName(), where.toString(), trxName)
                .setParameters(params.toArray()).count();
        return n > 0 ? RequestMsg.get("REQO_GuardDuplicate") : null;
    }

    /**
     * Avalia um guard NOMEADO contra um {@link PO} cru (contexto de gatilho — ex.:
     * {@code BEFORE_NEW}, registro ainda não salvo). Suporta {@code NO_DUPLICATE:cols}
     * e {@code FIELD_SET:col}. Regras JEXL ficam pro SPI em contexto de transição.
     *
     * @return mensagem de bloqueio se reprovar; {@code null} se OK
     */
    public static String evalGuardOnPO(PO src, String rule, String trxName) {
        if (src == null || Util.isEmpty(rule, true))
            return null;
        String r = rule.trim();
        if (r.length() > 13 && "NO_DUPLICATE:".equalsIgnoreCase(r.substring(0, 13)))
            return checkNoDuplicate(src, r.substring(13), trxName);
        if (r.length() > 10 && "FIELD_SET:".equalsIgnoreCase(r.substring(0, 10))) {
            String col = r.substring(10).trim();
            Object v = src.get_Value(col);
            if (v == null || Util.isEmpty(String.valueOf(v), true))
                return RequestMsg.get("REQO_GuardFieldRequired", col);
        }
        return null; // regra não-nomeada em contexto de PO cru: no-op seguro
    }

    private IRequestGuard locateGuard() {
        try {
            IServiceHolder<IRequestGuard> ref = Service.locator().locate(IRequestGuard.class);
            return ref != null ? ref.getService() : null;
        } catch (Throwable ex) {
            log.warning("Could not locate IRequestGuard: " + ex.getMessage());
            return null;
        }
    }

    private void applySetStatus(MRequest current, MRequestEffect ef) {
        int statusId = ef.getR_Status_ID();
        if (statusId <= 0) {
            log.warning("SET_STATUS without R_Status_ID (effect " + ef.get_ID() + ")");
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
                log.warning("Unknown TargetScope: " + scope);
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
        // tipo da filha: o do efeito (ex.: Lead gera Orçamento) ou, se vazio, o da mãe (histórico)
        int childType = ef.getChildRequestType_ID();
        child.setR_RequestType_ID(childType > 0 ? childType : parent.getR_RequestType_ID());
        // vínculo: bloqueante (mãe espera) ou sucessora (mãe passa o bastão)
        if (child.get_ColumnIndex(MRequestEffect.COLUMNNAME_RKR_RelationType) >= 0)
            child.set_ValueOfColumn(MRequestEffect.COLUMNNAME_RKR_RelationType, ef.getRelationType());
        // herança do documento vinculado (ex.: o Planilhamento nasce apontando pro mesmo orçamento)
        if (ef.isInheritRecord() && parent.getAD_Table_ID() > 0 && parent.getRecord_ID() > 0) {
            child.setAD_Table_ID(parent.getAD_Table_ID());
            child.setRecord_ID(parent.getRecord_ID());
        }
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
        String forwarded = RequestMsg.get("REQO_ForwardedFrom", parent.getDocumentNo());
        return Util.isEmpty(input.getNote(), true) ? forwarded : forwarded + " — " + input.getNote();
    }

    private void applyUpdateField(MRequest target, MRequestEffect ef) {
        String column = ef.getRKR_ColumnName();
        if (Util.isEmpty(column, true)) {
            log.warning("UPDATE_FIELD without column (effect " + ef.get_ID() + ")");
            return;
        }
        target.set_ValueOfColumn(column, ef.getRKR_NewValue());
    }

    // ---------------------------------------------------------------------
    // CREATE_RECORD (Fase B) — efeito genérico cross-entity
    // ---------------------------------------------------------------------

    /** Entrada p/ o trigger handler: carrega o efeito por ID e cria o registro. */
    public int createRecord(PO source, int effectId) {
        return createRecord(source, new MRequestEffect(ctx, effectId, trxName));
    }

    /**
     * CREATE_RECORD — cria um registro de QUALQUER AD_Table ({@code RKR_Target_Table_ID})
     * aplicando o mapa de campos ({@code RKR_Effect_FieldMap}) + link-back
     * ({@code RKR_LinkMode}). Neutro: manipula o alvo via API genérica de PO. A FONTE é o
     * registro de origem (request atual numa transição, ou o PO do gatilho).
     *
     * @return PK do registro criado, ou 0
     */
    public int createRecord(PO source, MRequestEffect ef) {
        int targetTableId = ef.get_ValueAsInt("RKR_Target_Table_ID");
        if (targetTableId <= 0) {
            log.warning("CREATE_RECORD without RKR_Target_Table_ID (effect " + ef.get_ID() + ")");
            return 0;
        }
        MTable table = MTable.get(ctx, targetTableId);
        PO target = table != null ? table.getPO(0, trxName) : null;
        if (target == null) {
            log.warning("CREATE_RECORD: invalid target table " + targetTableId);
            return 0;
        }
        if (source != null && target.get_ColumnIndex("AD_Org_ID") >= 0)
            target.set_ValueOfColumn("AD_Org_ID", source.getAD_Org_ID());

        applyFieldMap(target, source, ef.get_ID());
        applyLinkBack(target, source, ef);

        // rede de segurança: R_Request.SalesRep_ID é NOT NULL
        if (target.get_ColumnIndex("SalesRep_ID") >= 0 && target.get_ValueAsInt("SalesRep_ID") <= 0) {
            int sr = (source != null && source.get_ColumnIndex("SalesRep_ID") >= 0)
                    ? source.get_ValueAsInt("SalesRep_ID") : 0;
            target.set_ValueOfColumn("SalesRep_ID", sr > 0 ? sr : Env.getAD_User_ID(ctx));
        }

        // NATIVE_SOURCE: a ORIGEM vira o vínculo do alvo criado (ex.: a solicitação Comercial
        // "aponta" pro lead criado). Suprime automações aninhadas durante o save do alvo pra
        // criar o lead NÃO re-disparar lead→solicitação (anti-duplicação do par).
        boolean linkSource = "NATIVE_SOURCE".equals(ef.get_ValueAsString("RKR_LinkMode"));
        if (linkSource) {
            Boolean prev = SUPPRESS_CASCADE.get();
            SUPPRESS_CASCADE.set(Boolean.TRUE);
            try { target.saveEx(); }
            finally { SUPPRESS_CASCADE.set(prev); }
        } else {
            target.saveEx();
        }
        int targetId = target.get_ID();

        // Link-back na ORIGEM: source.(AD_Table_ID, Record_ID) → alvo criado. SQL direto (sem
        // re-disparar evento de modelo na origem, que está no meio do próprio AFTER_NEW).
        if (linkSource && source != null
                && source.get_ColumnIndex("AD_Table_ID") >= 0 && source.get_ColumnIndex("Record_ID") >= 0) {
            String srcTable = MTable.get(ctx, source.get_Table_ID()).getTableName();
            DB.executeUpdateEx("UPDATE " + srcTable + " SET AD_Table_ID=?, Record_ID=? WHERE " + srcTable + "_ID=?",
                    new Object[] { targetTableId, targetId, source.get_ID() }, trxName);
            source.set_ValueNoCheck("AD_Table_ID", targetTableId);
            source.set_ValueNoCheck("Record_ID", targetId);
        }
        return targetId;
    }

    // ---------------------------------------------------------------------
    // UPDATE_RECORD (Fase C) — atualiza registro(s) de outra tabela
    // ---------------------------------------------------------------------

    /** Entrada p/ o trigger handler: carrega o efeito por ID e atualiza o(s) registro(s). */
    public int updateRecord(PO source, int effectId) {
        return updateRecord(source, new MRequestEffect(ctx, effectId, trxName));
    }

    /**
     * UPDATE_RECORD — localiza registro(s) da tabela {@code RKR_Target_Table_ID} via
     * {@code RKR_TargetLocator} (WHERE com tokens {@code @coluna@} da origem) e aplica o mapa
     * de campos + link-back em cada um. Generaliza UPDATE_FIELD (que só mexe no request).
     *
     * @return quantos registros foram atualizados
     */
    public int updateRecord(PO source, MRequestEffect ef) {
        int targetTableId = ef.get_ValueAsInt("RKR_Target_Table_ID");
        String locator = ef.get_ValueAsString("RKR_TargetLocator");
        if (targetTableId <= 0 || Util.isEmpty(locator, true)) {
            log.warning("UPDATE_RECORD without RKR_Target_Table_ID/RKR_TargetLocator (effect " + ef.get_ID() + ")");
            return 0;
        }
        MTable table = MTable.get(ctx, targetTableId);
        if (table == null)
            return 0;
        List<Object> params = new ArrayList<>();
        String where = resolveLocatorTokens(locator, source, params);
        List<PO> targets = new Query(ctx, table.getTableName(), where, trxName)
                .setParameters(params.toArray()).list();
        String note = ef.get_ValueAsString("RKR_Message"); // nota opcional na timeline do alvo
        int count = 0;
        for (PO target : targets) {
            applyFieldMap(target, source, ef.get_ID());
            applyLinkBack(target, source, ef);
            target.saveEx();
            appendUpdateNote(target, note);
            count++;
        }
        log.info("UPDATE_RECORD updated " + count + " record(s) of " + table.getTableName()
                + " (effect " + ef.get_ID() + ")");
        return count;
    }

    // ---------------------------------------------------------------------
    // RUN_ACTION — executa uma ação (transição) em outra(s) solicitação(ões)
    // ---------------------------------------------------------------------

    /** Entrada p/ o trigger handler: documento (ou solicitação) salvo dispara ação nas solicitações alvo. */
    public int runActionFromTrigger(PO source, int effectId) {
        return runAction(source, new MRequestEffect(ctx, effectId, trxName), true);
    }

    /**
     * RUN_ACTION — roda a ação {@code RKR_TargetActionCode} em cada solicitação alvo, passando
     * pelos guards e efeitos DELA (via {@link #executeAction}). Alvos pelo escopo:
     * <ul>
     *   <li>{@code PARENT}/{@code CHILD} — mãe/filhas da solicitação de origem;</li>
     *   <li>{@code LINKED} — solicitações abertas vinculadas ao registro de origem
     *       ({@code AD_Table_ID}/{@code Record_ID}), ou pelo {@code RKR_TargetLocator}
     *       (WHERE sobre R_Request com tokens {@code @coluna@} da origem);</li>
     *   <li>{@code CURRENT} — a própria origem; só em gatilho (numa transição seria re-entrar
     *       na ação em andamento).</li>
     * </ul>
     * Alvo sem a ação disponível no status atual, ou bloqueado por ciclo/profundidade, é
     * PULADO (log + nota no alvo). Guard reprovado no alvo: em gatilho ({@code fromTrigger})
     * o documento salva mesmo assim — desfaz só o que a ação do alvo fez (savepoint) e anota
     * no alvo; numa transição, a exceção sobe e cancela a ação inteira.
     *
     * @return quantas ações foram executadas
     */
    int runAction(PO source, MRequestEffect ef, boolean fromTrigger) {
        String actionCode = ef.getTargetActionCode();
        if (Util.isEmpty(actionCode, true)) {
            log.warning("RUN_ACTION without RKR_TargetActionCode (effect " + ef.get_ID() + ")");
            return 0;
        }
        actionCode = actionCode.trim();
        String origin = describeOrigin(source);
        int done = 0;
        for (MRequest target : resolveRunActionTargets(source, ef, fromTrigger)) {
            String chainBlock = chainBlockReason(target.get_ID(), actionCode);
            if (chainBlock != null) {
                log.warning("RUN_ACTION " + actionCode + " on #" + target.getDocumentNo() + " skipped: " + chainBlock);
                continue;
            }
            if (OrchestratorService.get().resolveTransition(target, actionCode, trxName) == null) {
                appendRequestNote(target, RequestMsg.get("REQO_RunActionSkipped", actionCode, origin));
                continue;
            }
            ActionInput in = new ActionInput().setNote(RequestMsg.get("REQO_TriggeredBy", origin));
            if (!fromTrigger) {
                new OrchestratorEngine(ctx, trxName).executeAction(target.get_ID(), actionCode, in);
                done++;
                continue;
            }
            Trx trx = Util.isEmpty(trxName, true) ? null : Trx.get(trxName, false);
            Savepoint sp = null;
            try {
                if (trx != null)
                    sp = trx.setSavepoint(null);
                new OrchestratorEngine(ctx, trxName).executeAction(target.get_ID(), actionCode, in);
                if (sp != null)
                    trx.releaseSavepoint(sp);
                done++;
            } catch (Exception ex) {
                String msg = ex.getLocalizedMessage();
                log.warning("RUN_ACTION " + actionCode + " failed on #" + target.getDocumentNo() + ": " + msg);
                if (sp != null) {
                    try {
                        trx.rollback(sp); // desfaz só o que a ação do alvo aplicou
                    } catch (Exception rb) {
                        // não dá pra isolar: re-lança pra não deixar efeito pela metade
                        throw new AdempiereException(RequestMsg.get("REQO_RunActionRollbackFailed", actionCode, msg), ex);
                    }
                } else if (trx == null) {
                    log.warning("RUN_ACTION without trx: partial effects may remain on #" + target.getDocumentNo());
                }
                appendRequestNote(new MRequest(ctx, target.get_ID(), trxName),
                        RequestMsg.get("REQO_RunActionFailed", actionCode, msg, origin));
            }
        }
        return done;
    }

    private List<MRequest> resolveRunActionTargets(PO source, MRequestEffect ef, boolean fromTrigger) {
        String scope = ef.getRKR_TargetScope();
        if (Util.isEmpty(scope, true))
            scope = X_RKR_Request_Effect.RKR_TARGETSCOPE_Current;
        List<MRequest> out = new ArrayList<>();
        if (MRequestEffect.TARGETSCOPE_Linked.equals(scope)) {
            String locator = ef.get_ValueAsString("RKR_TargetLocator");
            StringBuilder where = new StringBuilder("R_Request.IsActive='Y' AND R_Request.R_Status_ID IN "
                    + "(SELECT R_Status_ID FROM R_Status WHERE COALESCE(IsClosed,'N')='N')");
            List<Object> params = new ArrayList<>();
            if (Util.isEmpty(locator, true)) {
                where.append(" AND R_Request.AD_Table_ID=? AND R_Request.Record_ID=?");
                params.add(source.get_Table_ID());
                params.add(source.get_ID());
            } else {
                where.append(" AND (").append(resolveLocatorTokens(locator, source, params)).append(")");
            }
            out.addAll(new Query(ctx, MRequest.Table_Name, where.toString(), trxName)
                    .setParameters(params.toArray()).setOrderBy("R_Request_ID").list());
            return out;
        }
        if (!(source instanceof MRequest)) {
            // PARENT/CHILD/CURRENT exigem solicitação de origem; trigger em documento usa LINKED
            MRequest asReq = source.get_Table_ID() == MRequest.Table_ID
                    ? new MRequest(ctx, source.get_ID(), trxName) : null;
            if (asReq == null || asReq.get_ID() <= 0) {
                log.warning("RUN_ACTION scope " + scope + " requires an R_Request source (effect " + ef.get_ID() + ")");
                return out;
            }
            source = asReq;
        }
        MRequest req = (MRequest) source;
        if (X_RKR_Request_Effect.RKR_TARGETSCOPE_Current.equals(scope)) {
            if (!fromTrigger) {
                log.warning("RUN_ACTION scope CURRENT in a transition ignored (it would re-enter the running action)");
                return out;
            }
            out.add(req);
            return out;
        }
        return resolveScopeTargets(req, scope);
    }

    /** Rótulo da origem pra timeline: "Solicitacao #123" ou "C_Order #1000456". */
    private String describeOrigin(PO source) {
        if (source instanceof MRequest)
            return RequestMsg.get("REQO_RequestNumber", ((MRequest) source).getDocumentNo());
        String dn = source.get_ColumnIndex("DocumentNo") >= 0 ? source.get_ValueAsString("DocumentNo") : null;
        if (Util.isEmpty(dn, true) && source.get_ColumnIndex("Name") >= 0)
            dn = source.get_ValueAsString("Name");
        return source.get_TableName() + " " + (Util.isEmpty(dn, true) ? "#" + source.get_ID() : dn);
    }

    private void appendRequestNote(MRequest target, String note) {
        MRequestUpdate upd = new MRequestUpdate(target);
        upd.setResult(note);
        upd.saveEx();
    }

    /** Se o alvo for uma solicitacao (MRequest) e houver RKR_Message, registra uma iteracao
     *  (R_RequestUpdate) com o texto — entra no feed de atualizacoes SEM tocar no corpo
     *  (Summary). Generico: qualquer UPDATE_RECORD sobre R_Request pode logar nota. */
    private void appendUpdateNote(PO target, String note) {
        if (Util.isEmpty(note, true) || !(target instanceof MRequest))
            return;
        MRequestUpdate upd = new MRequestUpdate((MRequest) target);
        upd.setResult(note);
        upd.saveEx();
    }

    // ---------------------------------------------------------------------
    // Roteamento (trigger self-apply) — classifica o PRÓPRIO registro de origem
    // ---------------------------------------------------------------------

    /**
     * Aplica um efeito de classificação ao PRÓPRIO registro que disparou o gatilho
     * (ex.: roteamento no {@code BEFORE_NEW} de R_Request setando {@code R_RequestType_ID}/
     * {@code R_Group_ID}/{@code AD_Role_ID}). Reusa o resolvedor de {@code RKR_Effect_FieldMap}
     * (CONSTANT / SOURCE_COLUMN / EXPRESSION) com {@code target==source}, e também a forma de
     * coluna única ({@code RKR_ColumnName}/{@code RKR_NewValue}).
     *
     * <p><b>Não salva</b>: em contexto {@code BEFORE_*} os valores entram com o próprio
     * insert/update (um {@code saveEx} aqui recursaria). Colunas inexistentes no alvo são
     * ignoradas ({@link #applyFieldMap} já faz o guard).
     *
     * @return 1 se aplicou, 0 se não havia o que fazer
     */
    public int applyFieldMapsToCurrent(PO po, int effectId) {
        if (po == null || effectId <= 0)
            return 0;
        MRequestEffect ef = new MRequestEffect(ctx, effectId, trxName);
        int typeBefore = (po instanceof MRequest) ? po.get_ValueAsInt("R_RequestType_ID") : 0;
        applyFieldMap(po, po, effectId); // mapa multi-coluna resolvido contra o próprio registro
        String col = ef.getRKR_ColumnName(); // forma de coluna única (opcional)
        if (!Util.isEmpty(col, true) && po.get_ColumnIndex(col) >= 0)
            po.set_ValueOfColumn(col, coerce(po, col, ef.getRKR_NewValue()));
        if (po instanceof MRequest) {
            // trilha: só quando a regra (keyword) de fato trocou o TIPO — não para outros field maps
            int typeAfter = po.get_ValueAsInt("R_RequestType_ID");
            if (typeAfter > 0 && typeAfter != typeBefore) {
                String nm = DB.getSQLValueString(trxName,
                        "SELECT Name FROM R_RequestType WHERE R_RequestType_ID=?", typeAfter);
                RoutingTrail.append((MRequest) po, "Tipo: "
                        + (Util.isEmpty(nm, true) ? "#" + typeAfter : nm) + " (regra)");
            }
            // roteamento por keyword também seta o tipo → encadeia a atribuição (mesmo motivo do
            // CLASSIFY_AI: vence a ordem do RequestAutoAssignDelegate). No-op se o tipo não tem autoassign.
            RequestAssignmentResolver.applyAutoAssign((MRequest) po, true);
        }
        return 1;
    }

    // ---------------------------------------------------------------------
    // CLASSIFY_AI (P3) — a IA escolhe o TIPO da solicitação pelo conteúdo
    // ---------------------------------------------------------------------

    /**
     * Classifica a solicitação: pede ao chooser de IA ({@link IRequestAIChooser}, feature
     * {@code CLASSIFY}) que escolha o TIPO cujo escopo melhor casa com o conteúdo, dentre os
     * tipos ATIVOS (candidatos = {@code id → "Nome — Descrição"} — config <b>type-centric</b>:
     * o conhecimento de classificação mora na Descrição de cada tipo, não num prompt do gatilho).
     * Seta {@code R_RequestType_ID} no próprio registro e deriva o {@code R_Group_ID} da cascata
     * da taxonomia (se o tipo tem exatamente 1 grupo).
     *
     * <p>Em {@code BEFORE_NEW} os valores entram com o insert (não salva). Sem IA registrada /
     * sem convicção / erro → <b>no-op</b> (o tipo default permanece). O gatilho já gateia
     * "respeita manual" (só roda quando o tipo veio no default). {@code effectId} dá um override
     * opcional de orientação via {@code RKR_Message} do efeito (vazio = instrução padrão).
     *
     * @return R_RequestType_ID escolhido, ou 0 se não classificou
     */
    public int classifyRequestType(PO po, int effectId) {
        if (po == null || po.get_Table_ID() != MRequest.Table_ID) return 0;
        IRequestAIChooser chooser = locateChooser();
        if (chooser == null) return 0; // IA não registrada → mantém o default

        int currentType = po.get_ValueAsInt("R_RequestType_ID");
        LinkedHashMap<Integer, String> options = new LinkedHashMap<>();
        PreparedStatement ps = null;
        ResultSet rs = null;
        try {
            ps = DB.prepareStatement("SELECT R_RequestType_ID, Name, COALESCE(Description,'') "
                    + "FROM R_RequestType WHERE IsActive='Y' AND AD_Client_ID IN (0,?) ORDER BY Name", trxName);
            ps.setInt(1, po.getAD_Client_ID());
            rs = ps.executeQuery();
            while (rs.next()) {
                int id = rs.getInt(1);
                String label = rs.getString(2);
                String desc = rs.getString(3);
                if (!Util.isEmpty(desc, true)) label = label + " — " + desc;
                options.put(id, label);
            }
        } catch (Exception ex) {
            log.warning("CLASSIFY_AI: could not list types (no-op): " + ex.getMessage());
            return 0;
        } finally {
            DB.close(rs, ps);
        }
        if (options.size() < 2) return 0; // nada a escolher

        String guidance = new MRequestEffect(ctx, effectId, trxName).getRKR_Message(); // override opcional
        if (Util.isEmpty(guidance, true))
            guidance = classifyGuidance();
        String content = buildRequestContent(po);

        IRequestAIChooser.Result res = chooser.choose(options, guidance, content, "CLASSIFY", ctx);
        int chosen = res == null ? 0 : res.id;
        if (chosen <= 0 || !options.containsKey(chosen)) return 0; // sem convicção → mantém default

        po.set_ValueOfColumn("R_RequestType_ID", chosen);
        // trilha: a IA escolheu o tipo (confiança + motivo) — aparece na timeline interna
        String typeName = DB.getSQLValueString(trxName,
                "SELECT Name FROM R_RequestType WHERE R_RequestType_ID=?", chosen);
        String conf = (res != null && res.confidence > 0) ? " · " + Math.round(res.confidence * 100) + "%" : "";
        RoutingTrail.append((MRequest) po, "Tipo: " + (Util.isEmpty(typeName, true) ? "#" + chosen : typeName)
                + " (IA" + conf + ")"
                + (res == null || Util.isEmpty(res.reason, true) ? "" : " — " + res.reason.trim()));
        // grupo pela cascata da taxonomia (só se o tipo tiver exatamente 1 grupo)
        try {
            List<Integer> groups = RequestTaxonomyResolver.get().groupsForType(ctx, chosen, 0, trxName);
            if (groups != null && groups.size() == 1 && po.get_ColumnIndex("R_Group_ID") >= 0) {
                po.set_ValueOfColumn("R_Group_ID", groups.get(0));
                String gName = DB.getSQLValueString(trxName,
                        "SELECT Name FROM R_Group WHERE R_Group_ID=?", groups.get(0));
                if (!Util.isEmpty(gName, true)) RoutingTrail.append((MRequest) po, "Grupo: " + gName);
            }
        } catch (Exception ex) {
            log.warning("CLASSIFY_AI: group derivation failed (continuing with the type only): " + ex.getMessage());
        }
        // re-atribui a pessoa pelo tipo classificado (force) — vence o RequestAutoAssignDelegate
        // independente da ordem dos dois handlers @BeforeNew
        if (po instanceof MRequest)
            RequestAssignmentResolver.applyAutoAssign((MRequest) po, true);
        log.info("CLASSIFY_AI: type " + currentType + " → " + chosen);
        return chosen;
    }

    /** Orientação padrão da classificação (override por SysConfig RKR_CLASSIFY_AI_GUIDANCE). */
    private String classifyGuidance() {
        String g = MSysConfig.getValue("RKR_CLASSIFY_AI_GUIDANCE", "", Env.getAD_Client_ID(ctx));
        return Util.isEmpty(g, true)
                ? "Classify the request by choosing the TYPE whose scope (description) best matches the content."
                : g;
    }

    /** Conteúdo da solicitação pro classificador: título + resumo. */
    private String buildRequestContent(PO po) {
        String title = po.get_ValueAsString("Title");
        String summary = po.get_ValueAsString("Summary");
        StringBuilder sb = new StringBuilder();
        if (!Util.isEmpty(title, true)) sb.append(title.trim()).append("\n");
        if (!Util.isEmpty(summary, true)) sb.append(summary.trim());
        return sb.toString().trim();
    }

    private IRequestAIChooser locateChooser() {
        try {
            IServiceHolder<IRequestAIChooser> ref = Service.locator().locate(IRequestAIChooser.class);
            return ref != null ? ref.getService() : null;
        } catch (Throwable ex) {
            log.warning("Could not locate IRequestAIChooser: " + ex.getMessage());
            return null;
        }
    }

    /** Substitui tokens {@code @coluna@} do locator por {@code ?} + params lidos da origem. */
    private String resolveLocatorTokens(String locator, PO source, List<Object> params) {
        Matcher m = Pattern.compile("@(\\w+)@").matcher(locator);
        StringBuffer sb = new StringBuffer();
        while (m.find()) {
            Object v = source != null ? source.get_Value(m.group(1)) : null;
            params.add(v);
            m.appendReplacement(sb, "?");
        }
        m.appendTail(sb);
        return sb.toString();
    }

    private void applyFieldMap(PO target, PO source, int effectId) {
        String sql = "SELECT RKR_TargetColumnName, RKR_SourceKind, RKR_SourceValue "
                + "FROM RKR_Effect_FieldMap WHERE RKR_Request_Effect_ID=? AND IsActive='Y' ORDER BY SeqNo";
        PreparedStatement ps = null;
        ResultSet rs = null;
        try {
            ps = DB.prepareStatement(sql, trxName);
            ps.setInt(1, effectId);
            rs = ps.executeQuery();
            while (rs.next()) {
                String col = rs.getString(1);
                if (Util.isEmpty(col, true) || target.get_ColumnIndex(col) < 0)
                    continue;
                Object raw = resolveMapValue(source, rs.getString(2), rs.getString(3));
                target.set_ValueOfColumn(col, coerce(target, col, raw));
            }
        } catch (Exception ex) {
            throw new AdempiereException(RequestMsg.get("REQO_FieldMapFailed", ex.getMessage()), ex);
        } finally {
            DB.close(rs, ps);
        }
    }

    private Object resolveMapValue(PO source, String kind, String val) {
        if ("CONSTANT".equals(kind))
            return val;
        if ("SOURCE_COLUMN".equals(kind))
            return (source != null && !Util.isEmpty(val, true)) ? source.get_Value(val.trim()) : null;
        if ("EXPRESSION".equals(kind)) {
            IRequestExpressionEvaluator ev = locateExpressionEvaluator();
            if (ev == null) {
                log.warning("CREATE_RECORD EXPRESSION without SPI, null value: " + val);
                return null;
            }
            return ev.evaluate(source, val, new HashMap<>());
        }
        return null;
    }

    /** Coerção do valor (sobretudo CONSTANT string) p/ o tipo da coluna alvo. */
    private Object coerce(PO target, String col, Object v) {
        if (v == null)
            return null;
        POInfo info = POInfo.getPOInfo(target.getCtx(), target.get_Table_ID());
        int idx = info != null ? info.getColumnIndex(col) : -1;
        if (idx < 0)
            return v;
        Class<?> clazz = info.getColumnClass(idx);
        String s = String.valueOf(v).trim();
        try {
            if (clazz == Integer.class)
                return Integer.valueOf(s);
            if (clazz == BigDecimal.class)
                return new BigDecimal(s);
            if (clazz == Boolean.class)
                return "Y".equalsIgnoreCase(s) || "true".equalsIgnoreCase(s);
            if (clazz == Timestamp.class)
                return Timestamp.valueOf(s.length() <= 10 ? s + " 00:00:00" : s);
        } catch (Exception ex) {
            log.warning("CREATE_RECORD: coercion " + col + "=" + s + " to " + clazz.getSimpleName() + " failed: " + ex.getMessage());
        }
        return v;
    }

    private void applyLinkBack(PO target, PO source, MRequestEffect ef) {
        String mode = ef.get_ValueAsString("RKR_LinkMode");
        // NATIVE_SOURCE linka a ORIGEM (tratado no createRecord), não o alvo → no-op aqui.
        if (Util.isEmpty(mode, true) || "NONE".equals(mode) || "NATIVE_SOURCE".equals(mode) || source == null)
            return;
        int sourceId = source.get_ID();
        switch (mode) {
            case "NATIVE_REQUEST":
                if (target.get_ColumnIndex("AD_Table_ID") >= 0)
                    target.set_ValueOfColumn("AD_Table_ID", source.get_Table_ID());
                if (target.get_ColumnIndex("Record_ID") >= 0)
                    target.set_ValueOfColumn("Record_ID", sourceId);
                break;
            case "RELATED_REQUEST":
                if (target.get_ColumnIndex("R_RequestRelated_ID") >= 0)
                    target.set_ValueOfColumn("R_RequestRelated_ID", sourceId);
                if (target.get_ColumnIndex(MRequestEffect.COLUMNNAME_RKR_RelationType) >= 0)
                    target.set_ValueOfColumn(MRequestEffect.COLUMNNAME_RKR_RelationType, ef.getRelationType());
                break;
            case "FK_COLUMN":
                String fk = ef.get_ValueAsString("RKR_LinkColumnName");
                if (!Util.isEmpty(fk, true) && target.get_ColumnIndex(fk) >= 0)
                    target.set_ValueOfColumn(fk, sourceId);
                break;
            default:
                log.warning("CREATE_RECORD: unknown RKR_LinkMode: " + mode);
        }
    }

    private IRequestExpressionEvaluator locateExpressionEvaluator() {
        try {
            IServiceHolder<IRequestExpressionEvaluator> ref =
                    Service.locator().locate(IRequestExpressionEvaluator.class);
            return ref != null ? ref.getService() : null;
        } catch (Throwable ex) {
            log.warning("Could not locate IRequestExpressionEvaluator: " + ex.getMessage());
            return null;
        }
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

    // =========================================================================
    // NOTIFY (Fase 3) — colhe destinatários + mensagem; envia APÓS o commit.
    // =========================================================================

    /** Colhe uma notificação: resolve alvo(s) pelo escopo, destinatários (pool do
     *  papel OU responsável) e mensagem; guarda pra disparar após o commit. */
    private void applyNotify(MRequest req, MRequestEffect ef, MRequestTransition tr, ActionInput input) {
        String scope = ef.getRKR_TargetScope();
        if (scope == null)
            scope = X_RKR_Request_Effect.RKR_TARGETSCOPE_Current;
        for (MRequest t : resolveScopeTargets(req, scope)) {
            List<Integer> recipients = resolveRecipients(t, ef);
            if (recipients.isEmpty()) {
                log.warning("NOTIFY without recipient for #" + t.getDocumentNo() + " (effect " + ef.get_ID() + ")");
                continue;
            }
            String subject = RequestMsg.get("REQO_NotifySubject", t.getDocumentNo(), tr.getName());
            String body = buildNotifyBody(t, ef, tr, input);
            pendingNotifications.add(new RequestNotification(
                    t.get_ID(), t.getDocumentNo(), recipients, subject, body, tr.getRKR_ActionCode()));
        }
    }

    /** Alvos pelo escopo: CURRENT=a própria, PARENT=a mãe, CHILD=as filhas (via R_RequestRelated_ID). */
    private List<MRequest> resolveScopeTargets(MRequest req, String scope) {
        List<MRequest> out = new ArrayList<>();
        if (X_RKR_Request_Effect.RKR_TARGETSCOPE_Parent.equals(scope)) {
            int pid = req.getR_RequestRelated_ID();
            if (pid > 0) {
                MRequest p = new MRequest(ctx, pid, trxName);
                if (p.get_ID() == pid) out.add(p);
            }
        } else if (X_RKR_Request_Effect.RKR_TARGETSCOPE_Child.equals(scope)) {
            out.addAll(new Query(ctx, MRequest.Table_Name, "R_RequestRelated_ID=? AND IsActive='Y'", trxName)
                    .setParameters(req.get_ID()).list());
        } else {
            out.add(req); // CURRENT (default)
        }
        return out;
    }

    /** Destinatários: se o efeito fixa papel (AD_Role_ID), todo o pool ativo; senão, o responsável. */
    private List<Integer> resolveRecipients(MRequest t, MRequestEffect ef) {
        List<Integer> out = new ArrayList<>();
        if (ef.getAD_Role_ID() > 0) {
            int[] ids = new Query(ctx, MUser.Table_Name,
                    "IsActive='Y' AND AD_User_ID IN (SELECT AD_User_ID FROM AD_User_Roles WHERE AD_Role_ID=? AND IsActive='Y')",
                    trxName).setParameters(ef.getAD_Role_ID()).getIDs();
            for (int id : ids)
                out.add(Integer.valueOf(id));
            return out;
        }
        if (t.getSalesRep_ID() > 0)
            out.add(Integer.valueOf(t.getSalesRep_ID()));
        return out;
    }

    /** Corpo: RKR_Message com tokens ({numero}/{titulo}/{resumo}/{acao}/{nota}/{responsavel}) ou padrão. */
    private String buildNotifyBody(MRequest t, MRequestEffect ef, MRequestTransition tr, ActionInput input) {
        String title = t.get_ValueAsString("Title");
        if (Util.isEmpty(title, true))
            title = t.getSummary();
        String tmpl = ef.getRKR_Message();
        if (Util.isEmpty(tmpl, true))
            return RequestMsg.get("REQO_NotifyBody", t.getDocumentNo(),
                    Util.isEmpty(title, true) ? "" : " - " + title, tr.getName(),
                    Util.isEmpty(input.getNote(), true) ? "" : ": " + input.getNote());
        // tokens em inglês + os originais em português (compatibilidade com mensagens já cadastradas)
        String responsible = t.getSalesRep_ID() > 0 ? userName(t.getSalesRep_ID()) : "";
        return tmpl
                .replace("{number}", nz(t.getDocumentNo()))
                .replace("{numero}", nz(t.getDocumentNo()))
                .replace("{nro}", nz(t.getDocumentNo()))
                .replace("{title}", nz(title))
                .replace("{titulo}", nz(title))
                .replace("{summary}", nz(t.getSummary()))
                .replace("{resumo}", nz(t.getSummary()))
                .replace("{action}", nz(tr.getName()))
                .replace("{acao}", nz(tr.getName()))
                .replace("{note}", nz(input.getNote()))
                .replace("{nota}", nz(input.getNote()))
                .replace("{responsible}", responsible)
                .replace("{responsavel}", responsible);
    }

    private String userName(int userId) {
        MUser u = MUser.get(ctx, userId);
        return u != null ? u.getName() : ("#" + userId);
    }

    private static String nz(String s) {
        return s == null ? "" : s;
    }

    /** Dispara as notificações colhidas APÓS o commit (Trx.afterCommit) — sem segurar
     *  a trx durante o envio. Sem trx (autocommit), envia já. */
    private void flushNotifications() {
        if (pendingNotifications.isEmpty())
            return;
        final List<RequestNotification> toSend = new ArrayList<>(pendingNotifications);
        pendingNotifications.clear();
        Trx trx = Util.isEmpty(trxName, true) ? null : Trx.get(trxName, false);
        if (trx != null) {
            trx.addTrxEventListener(new TrxEventListener() {
                @Override public void afterCommit(Trx t, boolean success) { if (success) sendAll(toSend); }
                @Override public void afterRollback(Trx t, boolean success) { }
                @Override public void afterClose(Trx t) { }
            });
        } else {
            sendAll(toSend);
        }
    }

    /** Entrega fora da trx da ação: SPI rico (Riskora, se registrado) OU e-mail nativo. */
    private void sendAll(List<RequestNotification> list) {
        IRequestNotifier notifier = null;
        try {
            IServiceHolder<IRequestNotifier> ref = Service.locator().locate(IRequestNotifier.class);
            notifier = ref != null ? ref.getService() : null;
        } catch (Throwable ex) {
            log.warning("Could not locate IRequestNotifier: " + ex.getMessage());
        }
        for (RequestNotification n : list) {
            try {
                if (notifier != null)
                    notifier.notify(n, ctx, null);
                else
                    sendNativeEmail(n);
            } catch (Throwable ex) {
                log.warning("NOTIFY failed for #" + n.getDocumentNo() + ": " + ex.getMessage());

            }
        }
    }

    /** Fallback neutro: e-mail do iDempiere pro(s) AD_User destino. */
    private void sendNativeEmail(RequestNotification n) {
        MClient client = MClient.get(ctx);
        for (Integer uid : n.getRecipientUserIds()) {
            if (uid == null || uid.intValue() <= 0)
                continue;
            boolean ok = client.sendEMail(uid.intValue(), n.getSubject(), n.getBody(), null);
            if (!ok)
                log.warning("NOTIFY: e-mail not sent to user " + uid + " (#" + n.getDocumentNo()
                        + ") — check AD_User.EMail and SMTP");

        }
    }
}
