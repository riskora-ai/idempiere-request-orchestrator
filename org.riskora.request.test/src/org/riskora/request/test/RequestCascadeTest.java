package org.riskora.request.test;

import java.sql.Timestamp;
import java.util.List;

import org.adempiere.exceptions.AdempiereException;
import org.compiere.model.MRequest;
import org.compiere.model.MRequestType;
import org.compiere.model.MRequestUpdate;
import org.compiere.model.MStatus;
import org.compiere.model.MStatusCategory;
import org.compiere.model.MUser;
import org.compiere.model.Query;
import org.compiere.util.Env;
import org.compiere.util.Language;
import org.compiere.util.Trx;
import org.junit.After;
import org.junit.Assert;
import org.junit.Before;
import org.junit.Test;
import org.riskora.request.engine.OrchestratorEngine;
import org.riskora.request.model.MRequestEffect;
import org.riskora.request.model.MRequestTransition;
import org.riskora.request.test.support.RequiresDatabase;
import org.riskora.request.i18n.RequestMsg;

/**
 * Cascata de solicitações no orquestrador (migration 202611191000):
 * vínculo sucessora × bloqueante no CREATE_CHILD/NO_OPEN_CHILDREN e o efeito RUN_ACTION
 * (mãe/filhas e solicitações vinculadas a um documento).
 *
 * <p>Cada teste monta o próprio fluxo. Categoria de status, status e tipos são gravados numa
 * transação de fixture COMMITADA e apagados no {@code tearDown}: o {@code MRequest.beforeSave}
 * do core busca {@code MStatus}/{@code MRequestType} pelo cache, sem transação, e não enxerga
 * registro ainda não commitado (NPE em {@code sta.getR_StatusCategory_ID()}). Solicitações,
 * transições e efeitos ficam na transação do teste, que é desfeita no fim — nada fica no banco.
 * Client via {@code REQO_TEST_CLIENT_ID} (default 11, GardenWorld).
 */
public class RequestCascadeTest extends RequiresDatabase {

    private static final int USER_ID = 100;

    private String trxName;
    private Trx trx;
    /** Trx da fixture (categoria/status/tipos): commitada, apagada no tearDown. */
    private String fixtureTrxName;

    // fluxo de teste: Não iniciado → Executando → Aguardando → Revisar → Encerrado
    private MStatusCategory cat;
    private MStatus stNI, stEX, stAG, stRV, stEN;
    private MRequestType tLead, tOrc, tPla;

    @Before
    public void setUp() {
        int clientId = Integer.parseInt(System.getenv().getOrDefault("REQO_TEST_CLIENT_ID", "11"));
        Env.setContext(Env.getCtx(), Env.AD_CLIENT_ID, clientId);
        Env.setContext(Env.getCtx(), Env.AD_ORG_ID, 0);
        Env.setContext(Env.getCtx(), Env.AD_USER_ID, USER_ID);
        Env.setContext(Env.getCtx(), Env.LANGUAGE, Language.getBaseLanguage().getAD_Language());
        Env.setContext(Env.getCtx(), Env.DATE, new Timestamp(System.currentTimeMillis()));
        fixtureTrxName = Trx.createTrxName("RkrCascadeFix_");
        Trx fixtureTrx = Trx.get(fixtureTrxName, true);
        try {
            cat = new MStatusCategory(Env.getCtx(), 0, fixtureTrxName);
            cat.setAD_Org_ID(0);
            cat.setName("TEST cascata " + System.nanoTime());
            cat.setIsDefault(false);
            cat.saveEx();
            stNI = status(cat, "OPEN", "Open", 10, true, false, true);
            stEX = status(cat, "IN_PROGRESS", "In progress", 20, true, false, false);
            stAG = status(cat, "WAITING", "Waiting", 30, true, false, false);
            stRV = status(cat, "IN_REVIEW", "In review", 40, true, false, false);
            stEN = status(cat, "DONE", "Done", 50, false, true, false);

            tLead = type(cat, "TEST Lead");
            tOrc = type(cat, "TEST Orcamento");
            tPla = type(cat, "TEST Planilhamento");
            if (!fixtureTrx.commit())
                throw new AdempiereException("commit da fixture falhou");
        } catch (RuntimeException e) {
            fixtureTrx.rollback();
            throw e;
        } finally {
            fixtureTrx.close();
        }

        trxName = Trx.createTrxName("RkrCascade_");
        trx = Trx.get(trxName, true);
    }

    @After
    public void tearDown() {
        if (trx != null) {
            trx.rollback();
            trx.close();
        }
        if (cat == null)
            return;
        String cleanupTrxName = Trx.createTrxName("RkrCascadeDel_");
        Trx cleanup = Trx.get(cleanupTrxName, true);
        try {
            for (MRequestType t : new MRequestType[] { tLead, tOrc, tPla })
                if (t != null)
                    new MRequestType(Env.getCtx(), t.get_ID(), cleanupTrxName).deleteEx(true);
            for (MStatus s : new MStatus[] { stNI, stEX, stAG, stRV, stEN })
                if (s != null)
                    new MStatus(Env.getCtx(), s.get_ID(), cleanupTrxName).deleteEx(true);
            new MStatusCategory(Env.getCtx(), cat.get_ID(), cleanupTrxName).deleteEx(true);
            if (!cleanup.commit())
                throw new AdempiereException("limpeza da fixture falhou");
        } finally {
            cleanup.close();
        }
    }

    // ------------------------------------------------------------------ vínculo

    @Test
    public void createChildUsesConfiguredTypeRelationAndInheritsRecord() {
        MRequest lead = request(tLead, stEX);
        lead.setAD_Table_ID(MUser.Table_ID);
        lead.setRecord_ID(USER_ID);
        lead.saveEx();
        MRequestTransition tr = transition(tLead, stEX, "GERAR_ORC");
        MRequestEffect child = effect(tr, 10, "CREATE_CHILD");
        child.set_ValueOfColumn("R_RequestType_ID", tOrc.get_ID());
        child.set_ValueOfColumn("RKR_RelationType", MRequestEffect.RELATIONTYPE_Successor);
        child.set_ValueOfColumn("RKR_InheritRecord", Boolean.TRUE);
        child.setR_Status_ID(stNI.get_ID());
        child.saveEx();

        int childId = engine().executeAction(lead.get_ID(), "GERAR_ORC", null).getChildRequestId();

        MRequest orc = load(childId);
        Assert.assertEquals(tOrc.get_ID(), orc.getR_RequestType_ID());
        Assert.assertEquals(lead.get_ID(), orc.getR_RequestRelated_ID());
        Assert.assertEquals("S", orc.get_ValueAsString("RKR_RelationType"));
        Assert.assertEquals(stNI.get_ID(), orc.getR_Status_ID());
        Assert.assertEquals(MUser.Table_ID, orc.getAD_Table_ID());
        Assert.assertEquals(USER_ID, orc.getRecord_ID());
    }

    @Test
    public void createChildWithoutTypeKeepsParentTypeAndIsBlocking() {
        MRequest orc = request(tOrc, stEX);
        effect(transition(tOrc, stEX, "SUB"), 10, "CREATE_CHILD");

        int childId = engine().executeAction(orc.get_ID(), "SUB", null).getChildRequestId();

        MRequest sub = load(childId);
        Assert.assertEquals(tOrc.get_ID(), sub.getR_RequestType_ID());
        Assert.assertEquals("B", sub.get_ValueAsString("RKR_RelationType"));
        Assert.assertEquals(0, sub.getAD_Table_ID()); // sem herança por padrão
    }

    @Test
    public void noOpenChildrenIgnoresSuccessorButBlocksOnBlocking() {
        MRequest lead = request(tLead, stEX);
        MRequestTransition close = transition(tLead, stEX, "ENCERRAR");
        MRequestEffect guard = effect(close, 10, "VALIDATE");
        guard.setRKR_ValidateRule("NO_OPEN_CHILDREN");
        guard.saveEx();
        setStatusEffect(close, 20, stEN, "CURRENT");

        MRequest successor = request(tOrc, stEX);
        successor.setR_RequestRelated_ID(lead.get_ID());
        successor.set_ValueOfColumn("RKR_RelationType", "S");
        successor.saveEx();

        engine().executeAction(lead.get_ID(), "ENCERRAR", null);
        Assert.assertEquals("sucessora aberta nao segura a mae", stEN.get_ID(), load(lead.get_ID()).getR_Status_ID());

        MRequest orc = request(tOrc, stEX);
        MRequestTransition closeOrc = transition(tOrc, stEX, "ENCERRAR");
        MRequestEffect g2 = effect(closeOrc, 10, "VALIDATE");
        g2.setRKR_ValidateRule("NO_OPEN_CHILDREN");
        g2.saveEx();
        setStatusEffect(closeOrc, 20, stEN, "CURRENT");
        MRequest blocking = request(tPla, stEX);
        blocking.setR_RequestRelated_ID(orc.get_ID()); // sem tipo = bloqueante
        blocking.saveEx();

        try {
            engine().executeAction(orc.get_ID(), "ENCERRAR", null);
            Assert.fail("filha bloqueante aberta deveria impedir o encerramento");
        } catch (AdempiereException expected) {
            Assert.assertEquals(stEX.get_ID(), load(orc.get_ID()).getR_Status_ID());
        }
    }

    // ------------------------------------------------------------------ RUN_ACTION

    @Test
    public void childClosingRunsReturnActionOnParent() {
        // Orçamento em Aguardando; ação RETORNO (com NO_OPEN_CHILDREN) leva a Revisar
        MRequest orc = request(tOrc, stAG);
        MRequestTransition ret = transition(tOrc, stAG, "RETORNO");
        MRequestEffect g = effect(ret, 10, "VALIDATE");
        g.setRKR_ValidateRule("NO_OPEN_CHILDREN");
        g.saveEx();
        setStatusEffect(ret, 20, stRV, "CURRENT");

        MRequest pla = request(tPla, stEX);
        pla.setR_RequestRelated_ID(orc.get_ID());
        pla.saveEx();
        MRequestTransition concluir = transition(tPla, stEX, "CONCLUIR");
        setStatusEffect(concluir, 10, stEN, "CURRENT");
        runActionEffect(concluir, 20, "PARENT", "RETORNO", null);

        engine().executeAction(pla.get_ID(), "CONCLUIR", null);

        Assert.assertEquals(stEN.get_ID(), load(pla.get_ID()).getR_Status_ID());
        // o guard da mãe enxergou a filha já encerrada (gravada antes do RUN_ACTION)
        Assert.assertEquals(stRV.get_ID(), load(orc.get_ID()).getR_Status_ID());
        Assert.assertTrue(hasNote(orc.get_ID(), RequestMsg.get("REQO_TriggeredBy", RequestMsg.get("REQO_RequestNumber", ""))));
    }

    @Test
    public void documentTriggerRunsActionOnLinkedOpenRequestsOnly() {
        MUser lead = new MUser(Env.getCtx(), 0, trxName);
        lead.setName("TEST lead " + System.nanoTime());
        lead.saveEx();
        MRequest open = request(tLead, stNI);
        link(open, lead);
        MRequest closed = request(tLead, stEN);
        link(closed, lead);
        MRequestTransition qual = transition(tLead, null, "QUALIFICAR"); // qualquer status
        setStatusEffect(qual, 10, stEX, "CURRENT");
        MRequestEffect trig = runActionEffect(null, 10, "LINKED", "QUALIFICAR", null);

        int n = engine().runActionFromTrigger(lead, trig.get_ID());

        Assert.assertEquals(1, n);
        Assert.assertEquals(stEX.get_ID(), load(open.get_ID()).getR_Status_ID());
        Assert.assertEquals("encerrada nao e alvo", stEN.get_ID(), load(closed.get_ID()).getR_Status_ID());
    }

    @Test
    public void linkedWithLocatorFindsRequestByCustomWhere() {
        MUser lead = new MUser(Env.getCtx(), 0, trxName);
        lead.setName("TEST lead loc " + System.nanoTime());
        lead.saveEx();
        MRequest req = request(tLead, stNI);
        req.setSalesRep_ID(USER_ID);
        req.saveEx();
        setStatusEffect(transition(tLead, stNI, "QUALIFICAR"), 10, stEX, "CURRENT");
        MRequestEffect trig = runActionEffect(null, 10, "LINKED", "QUALIFICAR",
                "R_Request.R_Request_ID=" + req.get_ID() + " AND R_Request.SalesRep_ID=@CreatedBy@");

        Assert.assertEquals(1, engine().runActionFromTrigger(lead, trig.get_ID()));
        Assert.assertEquals(stEX.get_ID(), load(req.get_ID()).getR_Status_ID());
    }

    @Test
    public void unavailableActionIsSkippedWithNote() {
        MRequest orc = request(tOrc, stEX); // RETORNO só existe a partir de Aguardando
        setStatusEffect(transition(tOrc, stAG, "RETORNO"), 10, stRV, "CURRENT");
        MRequest pla = request(tPla, stEX);
        pla.setR_RequestRelated_ID(orc.get_ID());
        pla.saveEx();
        MRequestTransition concluir = transition(tPla, stEX, "CONCLUIR");
        setStatusEffect(concluir, 10, stEN, "CURRENT");
        runActionEffect(concluir, 20, "PARENT", "RETORNO", null);

        engine().executeAction(pla.get_ID(), "CONCLUIR", null);

        Assert.assertEquals(stEN.get_ID(), load(pla.get_ID()).getR_Status_ID());
        Assert.assertEquals(stEX.get_ID(), load(orc.get_ID()).getR_Status_ID());
        Assert.assertTrue(hasNote(orc.get_ID(), noteHead(RequestMsg.get("REQO_RunActionSkipped", "RETORNO", ""))));
    }

    @Test
    public void guardFailureFromDocumentDoesNotThrowAndIsNoted() {
        MUser lead = new MUser(Env.getCtx(), 0, trxName);
        lead.setName("TEST lead guard " + System.nanoTime());
        lead.saveEx();
        MRequest req = request(tLead, stNI);
        link(req, lead);
        MRequestTransition qual = transition(tLead, stNI, "QUALIFICAR");
        setStatusEffect(qual, 10, stEX, "CURRENT");
        MRequestEffect g = effect(qual, 20, "VALIDATE");
        g.setRKR_ValidateRule("FIELD_SET:Result");
        g.saveEx();
        MRequestEffect trig = runActionEffect(null, 10, "LINKED", "QUALIFICAR", null);

        Assert.assertEquals(0, engine().runActionFromTrigger(lead, trig.get_ID()));
        Assert.assertEquals(stNI.get_ID(), load(req.get_ID()).getR_Status_ID());
        Assert.assertTrue(hasNote(req.get_ID(), noteHead(RequestMsg.get("REQO_RunActionFailed", "QUALIFICAR", "", ""))));

    }

    @Test
    public void guardFailureInsideTransitionCancelsTheWholeAction() {
        MRequest orc = request(tOrc, stAG);
        MRequestTransition ret = transition(tOrc, stAG, "RETORNO");
        MRequestEffect g = effect(ret, 10, "VALIDATE");
        g.setRKR_ValidateRule("FIELD_SET:Result");
        g.saveEx();
        MRequest pla = request(tPla, stEX);
        pla.setR_RequestRelated_ID(orc.get_ID());
        pla.saveEx();
        MRequestTransition concluir = transition(tPla, stEX, "CONCLUIR");
        setStatusEffect(concluir, 10, stEN, "CURRENT");
        runActionEffect(concluir, 20, "PARENT", "RETORNO", null);

        try {
            engine().executeAction(pla.get_ID(), "CONCLUIR", null);
            Assert.fail("guard da mae reprovado deveria cancelar a acao da filha");
        } catch (AdempiereException expected) {
            // ok — o chamador (processo) faz rollback da trx inteira
        }
    }

    @Test
    public void cycleBetweenParentAndChildIsCut() {
        MRequest orc = request(tOrc, stEX);
        MRequest pla = request(tPla, stEX);
        pla.setR_RequestRelated_ID(orc.get_ID());
        pla.saveEx();
        // PING na mãe dispara PONG na filha, que dispara PING de novo na mãe (ciclo)
        MRequestTransition ping = transition(tOrc, null, "PING");
        runActionEffect(ping, 10, "CHILD", "PONG", null);
        MRequestTransition pong = transition(tPla, null, "PONG");
        setStatusEffect(pong, 10, stRV, "CURRENT");
        runActionEffect(pong, 20, "PARENT", "PING", null);

        engine().executeAction(orc.get_ID(), "PING", null); // não pode estourar pilha nem lançar

        Assert.assertEquals(stRV.get_ID(), load(pla.get_ID()).getR_Status_ID());
    }

    @Test
    public void fullScenarioLeadQuoteSheetReview() {
        // Lead --(sucessora)--> Orçamento --(bloqueante)--> Planilhamento; encerrar o
        // planilhamento devolve o orçamento pra Revisar
        MRequestTransition gerarOrc = transition(tLead, stEX, "GERAR_ORC");
        MRequestEffect c1 = effect(gerarOrc, 10, "CREATE_CHILD");
        c1.set_ValueOfColumn("R_RequestType_ID", tOrc.get_ID());
        c1.set_ValueOfColumn("RKR_RelationType", "S");
        c1.setR_Status_ID(stEX.get_ID());
        c1.saveEx();
        setStatusEffect(gerarOrc, 20, stEN, "CURRENT");

        MRequestTransition pedirPla = transition(tOrc, stEX, "PEDIR_PLA");
        MRequestEffect c2 = effect(pedirPla, 10, "CREATE_CHILD");
        c2.set_ValueOfColumn("R_RequestType_ID", tPla.get_ID());
        c2.set_ValueOfColumn("RKR_RelationType", "B");
        c2.setR_Status_ID(stNI.get_ID());
        c2.saveEx();
        setStatusEffect(pedirPla, 20, stAG, "CURRENT");

        setStatusEffect(transition(tOrc, stAG, "RETORNO"), 10, stRV, "CURRENT");
        MRequestTransition concluir = transition(tPla, null, "CONCLUIR");
        setStatusEffect(concluir, 10, stEN, "CURRENT");
        runActionEffect(concluir, 20, "PARENT", "RETORNO", null);

        MRequest lead = request(tLead, stEX);
        int orcId = engine().executeAction(lead.get_ID(), "GERAR_ORC", null).getChildRequestId();
        Assert.assertEquals(stEN.get_ID(), load(lead.get_ID()).getR_Status_ID());
        Assert.assertEquals(stEX.get_ID(), load(orcId).getR_Status_ID());

        int plaId = engine().executeAction(orcId, "PEDIR_PLA", null).getChildRequestId();
        Assert.assertEquals(stAG.get_ID(), load(orcId).getR_Status_ID());

        engine().executeAction(plaId, "CONCLUIR", null);
        Assert.assertEquals(stEN.get_ID(), load(plaId).getR_Status_ID());
        Assert.assertEquals(stRV.get_ID(), load(orcId).getR_Status_ID());
    }

    // ------------------------------------------------------------------ fixtures

    private OrchestratorEngine engine() {
        return new OrchestratorEngine(Env.getCtx(), trxName);
    }

    private MStatus status(MStatusCategory cat, String value, String name, int seq,
            boolean open, boolean closed, boolean isDefault) {
        MStatus s = new MStatus(Env.getCtx(), 0, fixtureTrxName);
        s.setAD_Org_ID(0);
        s.setR_StatusCategory_ID(cat.get_ID());
        s.setValue(value);
        s.setName(name);
        s.setSeqNo(seq);
        s.setIsOpen(open);
        s.setIsClosed(closed);
        s.setIsFinalClose(closed);
        s.setIsDefault(isDefault);
        s.saveEx();
        return s;
    }

    private MRequestType type(MStatusCategory cat, String name) {
        MRequestType t = new MRequestType(Env.getCtx(), 0, fixtureTrxName);
        t.setAD_Org_ID(0);
        t.setName(name + " " + System.nanoTime());
        t.setR_StatusCategory_ID(cat.get_ID());
        t.setIsDefault(false);
        t.saveEx();
        return t;
    }

    private MRequest request(MRequestType t, MStatus st) {
        MRequest r = new MRequest(Env.getCtx(), 0, trxName);
        r.setAD_Org_ID(0);
        r.setR_RequestType_ID(t.get_ID());
        r.setSummary("TEST " + t.getName());
        r.setSalesRep_ID(USER_ID);
        r.setR_Status_ID(st.get_ID());
        r.saveEx();
        return r;
    }

    private void link(MRequest r, MUser doc) {
        r.setAD_Table_ID(MUser.Table_ID);
        r.setRecord_ID(doc.get_ID());
        r.saveEx();
    }

    private MRequest load(int id) {
        return new MRequest(Env.getCtx(), id, trxName);
    }

    private MRequestTransition transition(MRequestType t, MStatus from, String code) {
        MRequestTransition tr = new MRequestTransition(Env.getCtx(), 0, trxName);
        tr.setAD_Org_ID(0);
        tr.setName(code);
        tr.setR_RequestType_ID(t.get_ID());
        if (from != null)
            tr.setR_Status_ID(from.get_ID());
        tr.setRKR_ActionCode(code);
        tr.setSeqNo(10);
        tr.saveEx();
        return tr;
    }

    /** Efeito de transição (ou standalone de gatilho, se {@code tr == null}). */
    private MRequestEffect effect(MRequestTransition tr, int seq, String type) {
        MRequestEffect ef = new MRequestEffect(Env.getCtx(), 0, trxName);
        ef.setAD_Org_ID(0);
        if (tr != null)
            ef.setRKR_Request_Transition_ID(tr.get_ID());
        ef.setSeqNo(seq);
        ef.setName(type + " " + seq);
        ef.setRKR_EffectType(type);
        ef.saveEx();
        return ef;
    }

    private MRequestEffect setStatusEffect(MRequestTransition tr, int seq, MStatus st, String scope) {
        MRequestEffect ef = effect(tr, seq, "SET_STATUS");
        ef.setR_Status_ID(st.get_ID());
        ef.setRKR_TargetScope(scope);
        ef.saveEx();
        return ef;
    }

    private MRequestEffect runActionEffect(MRequestTransition tr, int seq, String scope, String code, String locator) {
        MRequestEffect ef = effect(tr, seq, MRequestEffect.EFFECTTYPE_RunAction);
        ef.setRKR_TargetScope(scope);
        ef.set_ValueOfColumn(MRequestEffect.COLUMNNAME_RKR_TargetActionCode, code);
        if (locator != null)
            ef.set_ValueOfColumn("RKR_TargetLocator", locator);
        ef.saveEx();
        return ef;
    }

    /** Cabeçalho "[...]" da nota (texto do AD_Message no idioma da sessão de teste). */
    private static String noteHead(String note) {
        int end = note.indexOf(']');
        return end > 0 ? note.substring(0, end + 1) : note;
    }

    private boolean hasNote(int requestId, String fragment) {

        List<MRequestUpdate> ups = new Query(Env.getCtx(), MRequestUpdate.Table_Name, "R_Request_ID=?", trxName)
                .setParameters(requestId).list();
        for (MRequestUpdate u : ups)
            if (u.getResult() != null && u.getResult().contains(fragment))
                return true;
        return false;
    }
}
