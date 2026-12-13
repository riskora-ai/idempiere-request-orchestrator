package org.riskora.request.component;

import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.adempiere.base.Service;
import org.adempiere.base.IServiceHolder;
import org.adempiere.base.event.AbstractEventHandler;
import org.adempiere.base.event.IEventTopics;
import org.adempiere.exceptions.AdempiereException;
import org.compiere.model.MRequest;
import org.compiere.model.PO;
import org.compiere.util.CLogger;
import org.compiere.util.DB;
import org.compiere.util.Env;
import org.compiere.util.Trx;
import org.compiere.util.TrxEventListener;
import org.compiere.util.Util;
import org.osgi.service.event.Event;
import org.riskora.request.engine.ActionInput;
import org.riskora.request.engine.OrchestratorEngine;
import org.riskora.request.model.MRequestEffect;
import org.riskora.request.spi.IRequestExpressionEvaluator;

/**
 * Motor de GATILHOS por evento, config-driven (Fase A da camada de automação).
 * Lê {@code RKR_Request_Trigger} e registra dinamicamente os eventos de modelo das
 * tabelas observadas. Ao disparar, avalia a condição JEXL (via SPI) e executa:
 * <ul>
 *   <li>um efeito {@code VALIDATE} → roda o guard sobre o PO de origem; se reprovar,
 *       lança {@code AdempiereException} (em {@code BEFORE_*} isso ABORTA o insert/update —
 *       é como a anti-duplicação {@code NO_DUPLICATE} funciona);</li>
 *   <li>uma transição → dispara {@code OrchestratorEngine.executeAction} (origem R_Request).</li>
 * </ul>
 *
 * <p>Efeitos genéricos cross-entity ({@code CREATE_RECORD}/{@code UPDATE_RECORD}) ficam
 * pra Fase B. Contraste com o Udiaço: lá o event handler era hardcoded; aqui é config.
 */
public class RequestTriggerEventHandler extends AbstractEventHandler {

    private static final CLogger log = CLogger.getCLogger(RequestTriggerEventHandler.class);

    /**
     * AD_Table_ID observados por algum gatilho ATIVO. Cache lazy (carregado no 1º
     * evento, já com o banco pronto — NÃO no boot) e descartado quando um gatilho é salvo
     * neste servidor; a condição/efeito de cada gatilho segue lida FRESCA por evento em
     * {@link #loadTriggers}.
     */
    private volatile Set<Integer> watchedTableIds = null;

    private static final String TRIGGER_TABLE = "RKR_Request_Trigger";

    @Override
    protected void initialize() {
        // IMPORTANTE: NÃO consultar o banco aqui. Este componente DS (immediate=true)
        // ativa no cold-start ANTES de a conexão de banco do iDempiere existir
        // (DB.getDatabase()==null) — uma query falharia e o handler ficaria SEM
        // registrar tabela nenhuma (bug de prod out/2026: criar lead não gerava
        // a solicitação porque o evento AD_User/AFTER_NEW nunca era registrado).
        // Registramos os 4 tópicos de PO GLOBALMENTE (sem DB) e filtramos por tabela
        // em doHandleEvent (cache lazy), lendo os gatilhos frescos por evento.
        registerEvent(IEventTopics.PO_BEFORE_NEW);
        registerEvent(IEventTopics.PO_AFTER_NEW);
        registerEvent(IEventTopics.PO_BEFORE_CHANGE);
        registerEvent(IEventTopics.PO_AFTER_CHANGE);
    }

    /**
     * Descarta o cache de tabelas observadas depois do commit do gatilho salvo: antes dele, a
     * releitura (sem transação) não enxergaria o gatilho novo e cachearia a lista antiga.
     */
    private void resetWatchedTablesAfterCommit(String trxName) {
        Trx trx = trxName != null ? Trx.get(trxName, false) : null;
        if (trx == null) {
            watchedTableIds = null;
            return;
        }
        trx.addTrxEventListener(new TrxEventListener() {
            @Override
            public void afterCommit(Trx t, boolean success) {
                if (success)
                    watchedTableIds = null;
            }

            @Override
            public void afterRollback(Trx t, boolean success) {
            }

            @Override
            public void afterClose(Trx t) {
            }
        });
    }

    /** Tabelas observadas por gatilho ativo; null enquanto o banco não estiver pronto (tenta de novo). */
    private Set<Integer> getWatchedTableIds() {
        Set<Integer> local = watchedTableIds;
        if (local != null) return local;
        if (DB.getDatabase() == null) return null; // banco ainda não pronto — não cacheia falha
        Set<Integer> loaded = new HashSet<>();
        String sql = "SELECT DISTINCT AD_Table_ID FROM RKR_Request_Trigger WHERE IsActive='Y'";
        PreparedStatement ps = null; ResultSet rs = null;
        try {
            ps = DB.prepareStatement(sql, null);
            rs = ps.executeQuery();
            while (rs.next()) loaded.add(rs.getInt(1));
        } catch (Exception ex) {
            log.warning("RequestTriggerEventHandler: could not load the watched tables (" + ex.getMessage() + ")");
            return null; // tenta de novo no próximo evento
        } finally {
            DB.close(rs, ps);
        }
        watchedTableIds = loaded;
        log.info("Orchestrator: tables watched by triggers = " + loaded);
        return loaded;
    }

    @Override
    protected void doHandleEvent(Event event) {
        // Guard anti-reentrância: um efeito NATIVE_SOURCE (ex.: solicitação→lead) suprime os
        // gatilhos disparados pelo save do alvo (ex.: lead→solicitação) pra não duplicar o par.
        if (Boolean.TRUE.equals(OrchestratorEngine.SUPPRESS_CASCADE.get())) return;
        PO po = getPO(event);
        if (po == null) return;
        String evt = eventFor(event.getTopic());
        if (evt == null) return;
        // gatilho criado/alterado (janela, processo "Create Default Request Flow"): relê as tabelas
        // observadas no próximo evento, sem precisar de restart
        if (TRIGGER_TABLE.equals(po.get_TableName())) {
            if (evt.startsWith("AFTER"))
                resetWatchedTablesAfterCommit(po.get_TrxName());
            return;
        }

        // Tópicos de PO registrados globalmente (todas as tabelas). Skip rápido em
        // memória: só tabelas com gatilho ativo seguem pro loadTriggers — evita uma
        // query por PO-save do ERP inteiro.
        Set<Integer> watched = getWatchedTableIds();
        if (watched == null || !watched.contains(po.get_Table_ID())) return;

        List<Object[]> triggers = loadTriggers(po.get_Table_ID(), evt, po.getAD_Client_ID(), po.get_TrxName());
        if (triggers.isEmpty()) return;

        // Cadeia de regras (estilo firewall/activation-group): quando uma regra que "encerra o
        // grupo" casa, as seguintes do MESMO grupo são puladas. Regras sem grupo sempre rodam.
        Set<String> stoppedGroups = new HashSet<>();

        for (Object[] t : triggers) {
            // t = {triggerId, condition, watchCols, effectId, transitionId, matchGroup, stopsGroup}
            String condition = (String) t[1];
            String watchCols = (String) t[2];
            int effectId = (Integer) t[3];
            int transitionId = (Integer) t[4];
            String matchGroup = (String) t[5];
            boolean stopsGroup = "Y".equals(t[6]);
            boolean grouped = !Util.isEmpty(matchGroup, true);

            // grupo já encerrado por uma regra anterior → pula o resto da cadeia
            if (grouped && stoppedGroups.contains(matchGroup))
                continue;

            // *_CHANGE: só dispara se uma das colunas observadas mudou
            if ((evt.endsWith("CHANGE")) && !Util.isEmpty(watchCols, true) && !anyChanged(po, watchCols))
                continue;

            // condição JEXL (via SPI); vazia = sempre; não-vazia sem SPI = não dispara (fail-safe)
            if (!Util.isEmpty(condition, true) && !evalCondition(po, condition))
                continue;

            if (effectId > 0)
                runEffect(po, effectId, evt);
            else if (transitionId > 0)
                runTransition(po, transitionId);

            // regra que "encerra o grupo" casou → bloqueia as seguintes do MESMO grupo
            if (grouped && stopsGroup)
                stoppedGroups.add(matchGroup);
        }
    }

    /** Executa o efeito do gatilho. Fase A: VALIDATE (guard sobre o PO, anti-dup). */
    private void runEffect(PO po, int effectId, String evt) {
        String[] eff = loadEffect(effectId, po.get_TrxName()); // {type, validateRule, message}
        if (eff == null) return;
        String type = eff[0];
        if ("VALIDATE".equals(type)) {
            String block = OrchestratorEngine.evalGuardOnPO(po, eff[1], po.get_TrxName());
            if (!Util.isEmpty(block, true)) {
                String msg = Util.isEmpty(eff[2], true) ? block : eff[2];
                throw new AdempiereException(msg); // em BEFORE_* aborta o insert/update
            }
        } else if ("CREATE_RECORD".equals(type)) {
            new OrchestratorEngine(po.getCtx(), po.get_TrxName()).createRecord(po, effectId);
        } else if ("UPDATE_RECORD".equals(type)) {
            new OrchestratorEngine(po.getCtx(), po.get_TrxName()).updateRecord(po, effectId);
        } else if ("UPDATE_FIELD".equals(type)) {
            // roteamento/triagem: aplica o efeito ao PRÓPRIO registro (ex.: seta tipo/grupo no BEFORE_NEW)
            new OrchestratorEngine(po.getCtx(), po.get_TrxName()).applyFieldMapsToCurrent(po, effectId);
        } else if (MRequestEffect.EFFECTTYPE_RunAction.equals(type)) {
            // documento salvo → ação nas solicitações vinculadas. Só AFTER_*: no BEFORE o registro
            // ainda não está gravado (e a solicitação alvo leria o estado antigo).
            if (!evt.startsWith("AFTER")) {
                log.warning("RUN_ACTION trigger requires an AFTER_* event; ignored on " + evt + " (effect " + effectId + ")");
                return;
            }
            new OrchestratorEngine(po.getCtx(), po.get_TrxName()).runActionFromTrigger(po, effectId);
        } else if ("CLASSIFY_AI".equals(type)) {
            // classificação por IA: escolhe o tipo pelo conteúdo (lê as descrições dos tipos)
            new OrchestratorEngine(po.getCtx(), po.get_TrxName()).classifyRequestType(po, effectId);
        } else {
            log.info("Trigger: effect " + type + " not supported via trigger yet. Effect " + effectId);
        }
    }

    /** Dispara uma transição do orquestrador (origem precisa ser R_Request). */
    private void runTransition(PO po, int transitionId) {
        if (po.get_Table_ID() != MRequest.Table_ID) {
            log.warning("Trigger->transition requires an R_Request source; ignored for table " + po.get_Table_ID());
            return;
        }
        int reqId = po.get_ID();
        if (reqId <= 0) return; // transição precisa de request salvo (use AFTER_*)
        String actionCode = DB.getSQLValueString(po.get_TrxName(),
                "SELECT RKR_ActionCode FROM RKR_Request_Transition WHERE RKR_Request_Transition_ID=?", transitionId);
        if (Util.isEmpty(actionCode, true)) return;
        try {
            new OrchestratorEngine(po.getCtx(), po.get_TrxName())
                    .executeAction(reqId, actionCode, new ActionInput());
        } catch (Exception ex) {
            log.warning("Trigger->transition " + actionCode + " failed for req " + reqId + ": " + ex.getMessage());
        }
    }

    // ---- helpers de leitura (SQL direto; sem classe de modelo typed nesta fase) ----

    /** Gatilhos do client do registro + os de System (client 0), que valem para todos. */
    private List<Object[]> loadTriggers(int tableId, String evt, int clientId, String trx) {
        List<Object[]> out = new ArrayList<>();
        String sql = "SELECT RKR_Request_Trigger_ID, RKR_Condition, RKR_WatchColumns, "
                + "COALESCE(RKR_Request_Effect_ID,0), COALESCE(RKR_Request_Transition_ID,0), "
                + "COALESCE(RKR_MatchGroup,''), COALESCE(RKR_StopsGroup,'N') "
                + "FROM RKR_Request_Trigger WHERE IsActive='Y' AND AD_Table_ID=? AND RKR_TriggerEvent=? "
                + "AND AD_Client_ID IN (0,?) "
                + "ORDER BY SeqNo, RKR_Request_Trigger_ID";
        PreparedStatement ps = null; ResultSet rs = null;
        try {
            ps = DB.prepareStatement(sql, trx);
            ps.setInt(1, tableId);
            ps.setString(2, evt);
            ps.setInt(3, clientId);
            rs = ps.executeQuery();
            while (rs.next())
                out.add(new Object[] { rs.getInt(1), rs.getString(2), rs.getString(3), rs.getInt(4), rs.getInt(5),
                        rs.getString(6), rs.getString(7) });
        } catch (Exception ex) {
            log.warning("loadTriggers failed: " + ex.getMessage());
        } finally {
            DB.close(rs, ps);
        }
        return out;
    }

    /** @return {type, validateRule, message} ou null */
    private String[] loadEffect(int effectId, String trx) {
        PreparedStatement ps = null; ResultSet rs = null;
        try {
            ps = DB.prepareStatement("SELECT RKR_EffectType, RKR_ValidateRule, RKR_Message "
                    + "FROM RKR_Request_Effect WHERE RKR_Request_Effect_ID=?", trx);
            ps.setInt(1, effectId);
            rs = ps.executeQuery();
            if (rs.next())
                return new String[] { rs.getString(1), rs.getString(2), rs.getString(3) };
        } catch (Exception ex) {
            log.warning("loadEffect failed: " + ex.getMessage());
        } finally {
            DB.close(rs, ps);
        }
        return null;
    }

    private boolean anyChanged(PO po, String watchCols) {
        for (String raw : watchCols.split(",")) {
            String col = raw.trim();
            if (!col.isEmpty() && po.is_ValueChanged(col))
                return true;
        }
        return false;
    }

    private boolean evalCondition(PO po, String jexl) {
        try {
            IServiceHolder<IRequestExpressionEvaluator> ref =
                    Service.locator().locate(IRequestExpressionEvaluator.class);
            IRequestExpressionEvaluator ev = ref != null ? ref.getService() : null;
            if (ev == null) {
                log.warning("Trigger with a condition but no IRequestExpressionEvaluator — not fired: " + jexl);
                return false; // fail-safe: sem avaliador, condição não é satisfeita
            }
            Map<String, Object> vars = new HashMap<>();
            vars.put("#AD_User_ID", Env.getAD_User_ID(po.getCtx()));
            return ev.evaluateBoolean(po, jexl, vars);
        } catch (Throwable ex) {
            log.warning("Could not evaluate the trigger condition: " + ex.getMessage());

            return false;
        }
    }

    private static String eventFor(String topic) {
        if (IEventTopics.PO_BEFORE_NEW.equals(topic))    return "BEFORE_NEW";
        if (IEventTopics.PO_AFTER_NEW.equals(topic))     return "AFTER_NEW";
        if (IEventTopics.PO_BEFORE_CHANGE.equals(topic)) return "BEFORE_CHANGE";
        if (IEventTopics.PO_AFTER_CHANGE.equals(topic))  return "AFTER_CHANGE";
        return null;
    }
}
