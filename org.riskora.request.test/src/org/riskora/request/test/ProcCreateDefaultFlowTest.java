package org.riskora.request.test;

import java.sql.Timestamp;
import java.util.List;

import org.compiere.model.MRequest;
import org.compiere.model.MSysConfig;
import org.compiere.model.MUser;
import org.compiere.model.Query;
import org.compiere.process.ProcessInfo;
import org.compiere.process.ProcessInfoParameter;
import org.compiere.util.DB;
import org.compiere.util.Env;
import org.compiere.util.Language;
import org.compiere.util.Trx;
import org.junit.After;
import org.junit.Assert;
import org.junit.Assume;
import org.junit.Before;
import org.junit.Test;
import org.riskora.request.process.ProcCreateDefaultFlow;
import org.riskora.request.service.RequestBoardConfig;
import org.riskora.request.test.support.RequiresDatabase;

/**
 * "Create Default Request Flow" process. Runs on the test client ({@code REQO_TEST_CLIENT_ID},
 * default 11 - GardenWorld) inside a transaction that is rolled back at the end, so nothing is
 * persisted. The positive cases first deactivate, in the same transaction, the client's existing
 * transitions, since the process refuses to run while any transition is active.
 */
public class ProcCreateDefaultFlowTest extends RequiresDatabase {

    private static final int USER_ID = 100;

    private int clientId;
    private String trxName;
    private Trx trx;

    @Before
    public void setUp() {
        clientId = Integer.parseInt(System.getenv().getOrDefault("REQO_TEST_CLIENT_ID", "11"));
        Env.setContext(Env.getCtx(), Env.AD_CLIENT_ID, clientId);
        Env.setContext(Env.getCtx(), Env.AD_ORG_ID, 0);
        Env.setContext(Env.getCtx(), Env.AD_USER_ID, USER_ID);
        Env.setContext(Env.getCtx(), Env.LANGUAGE, Language.getBaseLanguage().getAD_Language());
        Env.setContext(Env.getCtx(), Env.DATE, new Timestamp(System.currentTimeMillis()));
        trxName = Trx.createTrxName("RkrDefaultFlow_");
        trx = Trx.get(trxName, true);
    }

    @After
    public void tearDown() {
        if (trx != null) {
            trx.rollback();
            trx.close();
        }
    }

    @Test
    public void refusesWhenTenantAlreadyHasAFlow() {
        Assume.assumeTrue(activeTransitions() > 0);
        int categoriesBefore = count("SELECT COUNT(*) FROM R_StatusCategory WHERE AD_Client_ID=?");

        ProcessInfo pi = run(false);

        Assert.assertTrue(pi.isError());
        Assert.assertTrue(pi.getSummary(), pi.getSummary().contains("already has a request flow"));
        Assert.assertEquals(categoriesBefore, count("SELECT COUNT(*) FROM R_StatusCategory WHERE AD_Client_ID=?"));
    }

    @Test
    public void createsStatusesTypesAndTransitions() {
        DB.executeUpdateEx("UPDATE RKR_Request_Transition SET IsActive='N' WHERE AD_Client_ID=?",
                new Object[] { clientId }, trxName);
        int triggersBefore = count("SELECT COUNT(*) FROM RKR_Request_Trigger WHERE AD_Client_ID=?");

        ProcessInfo pi = run(false);

        Assert.assertFalse(pi.getSummary(), pi.isError());
        int categoryId = count("SELECT MAX(R_StatusCategory_ID) FROM R_StatusCategory WHERE AD_Client_ID=? AND Name='Requests'");
        Assert.assertTrue(categoryId > 0);

        // the 6 statuses the Request Center knows by value; only "Done" is closed, and not final
        List<List<Object>> st = DB.getSQLArrayObjectsEx(trxName,
                "SELECT Value, IsOpen, IsClosed, IsFinalClose, IsDefault FROM R_Status"
                + " WHERE R_StatusCategory_ID=? ORDER BY SeqNo", categoryId);
        Assert.assertEquals("[OPEN, IN_PROGRESS, FOLLOW_UP, WAITING, IN_REVIEW, DONE]", st.stream().map(r -> r.get(0)).toList().toString());
        Assert.assertEquals("Y", st.get(0).get(4));
        Assert.assertEquals("N", st.get(5).get(1));
        Assert.assertEquals("Y", st.get(5).get(2));
        Assert.assertEquals("N", st.get(5).get(3));
        // each status gets its color, editable in the Request Status window
        Assert.assertEquals(6, count("SELECT COUNT(*) FROM R_Status WHERE AD_Client_ID=? AND R_StatusCategory_ID=" + categoryId
                + " AND RKR_Color LIKE '#______'"));

        Assert.assertEquals(1, count("SELECT COUNT(*) FROM R_RequestType WHERE AD_Client_ID=? AND R_StatusCategory_ID="
                + categoryId + " AND Name='General'"));
        Assert.assertEquals(17, activeTransitions());
        // every transition but "Transfer" moves the request to another status
        Assert.assertEquals(16, count("SELECT COUNT(*) FROM RKR_Request_Transition t WHERE t.AD_Client_ID=? AND t.IsActive='Y'"
                + " AND EXISTS (SELECT 1 FROM RKR_Request_Effect e WHERE e.RKR_Request_Transition_ID=t.RKR_Request_Transition_ID"
                + " AND e.RKR_EffectType='SET_STATUS')"));
        // "Ask" is available in every status
        Assert.assertEquals(1, count("SELECT COUNT(*) FROM RKR_Request_Transition WHERE AD_Client_ID=? AND IsActive='Y'"
                + " AND RKR_ActionCode='ASK' AND R_Status_ID IS NULL"));
        // without the Lead integration, no trigger
        Assert.assertEquals(triggersBefore, count("SELECT COUNT(*) FROM RKR_Request_Trigger WHERE AD_Client_ID=?"));
    }

    @Test
    public void leadIntegrationCreatesSalesTypeAndTriggersOfTheTenant() {
        DB.executeUpdateEx("UPDATE RKR_Request_Transition SET IsActive='N' WHERE AD_Client_ID=?",
                new Object[] { clientId }, trxName);
        boolean boardWasConfigured = RequestBoardConfig.statusCategoryId(Env.getCtx()) > 0;
        int maxTrigger = count("SELECT COALESCE(MAX(RKR_Request_Trigger_ID),0) FROM RKR_Request_Trigger WHERE AD_Client_ID=?");

        ProcessInfo pi = run(true);

        Assert.assertFalse(pi.getSummary(), pi.isError());
        int categoryId = count("SELECT MAX(R_StatusCategory_ID) FROM R_StatusCategory WHERE AD_Client_ID=? AND Name='Requests'");
        int salesId = count("SELECT MAX(R_RequestType_ID) FROM R_RequestType WHERE AD_Client_ID=? AND Name='Sales'"
                + " AND R_StatusCategory_ID=" + categoryId);
        Assert.assertTrue(salesId > 0);

        String newTriggers = " FROM RKR_Request_Trigger WHERE AD_Client_ID=? AND RKR_Request_Trigger_ID>" + maxTrigger;
        // one active request per source record
        Assert.assertEquals(1, count("SELECT COUNT(*)" + newTriggers + " AND AD_Table_ID=" + MRequest.Table_ID
                + " AND RKR_TriggerEvent='BEFORE_NEW'"));
        // new lead -> follow-up request of type Sales, linked to the lead
        Assert.assertEquals(1, count("SELECT COUNT(*)" + newTriggers + " AND AD_Table_ID=" + MUser.Table_ID
                + " AND RKR_TriggerEvent='AFTER_NEW' AND RKR_Condition='IsSalesLead == ''Y'''"));
        Assert.assertEquals(1, count("SELECT COUNT(*) FROM RKR_Effect_FieldMap m JOIN RKR_Request_Trigger t"
                + " ON t.RKR_Request_Effect_ID=m.RKR_Request_Effect_ID WHERE t.AD_Client_ID=? AND t.RKR_Request_Trigger_ID>" + maxTrigger
                + " AND m.RKR_TargetColumnName='R_RequestType_ID' AND m.RKR_SourceValue='" + salesId + "'"));
        // lead status mirror: every active LeadStatus value is watched by exactly one trigger
        List<Object> conditions = DB.getSQLValueObjectsEx(trxName,
                "SELECT string_agg(RKR_Condition, ' || ' ORDER BY SeqNo)" + newTriggers
                + " AND RKR_TriggerEvent='AFTER_CHANGE' AND RKR_WatchColumns='LeadStatus'", clientId);
        String all = (String) conditions.get(0);
        for (List<Object> v : DB.getSQLArrayObjectsEx(trxName,
                "SELECT Value FROM AD_Ref_List WHERE AD_Reference_ID=? AND IsActive='Y'", MUser.LEADSTATUS_AD_Reference_ID)) {
            String term = "LeadStatus == '" + v.get(0) + "'";
            Assert.assertEquals(term, all.indexOf(term), all.lastIndexOf(term));
            Assert.assertTrue(term, all.contains(term));
        }
        // the mirror only touches the Sales requests of the lead
        Assert.assertEquals(0, count("SELECT COUNT(*) FROM RKR_Request_Effect e JOIN RKR_Request_Trigger t"
                + " ON t.RKR_Request_Effect_ID=e.RKR_Request_Effect_ID WHERE t.AD_Client_ID=? AND t.RKR_Request_Trigger_ID>" + maxTrigger
                + " AND e.RKR_EffectType='UPDATE_RECORD' AND e.RKR_TargetLocator NOT LIKE '%R_RequestType_ID=" + salesId + "%'"));

        if (boardWasConfigured) {
            String value = DB.getSQLValueStringEx(trxName, "SELECT Value FROM AD_SysConfig WHERE Name=? AND AD_Client_ID=?"
                    + " AND AD_Org_ID=0", RequestBoardConfig.SYSCONFIG_STATUSCATEGORY, clientId);
            Assert.assertEquals(String.valueOf(categoryId), value);
            Assert.assertNotNull(new Query(Env.getCtx(), MSysConfig.Table_Name, "Name=? AND AD_Client_ID=?", trxName)
                    .setParameters(RequestBoardConfig.SYSCONFIG_STATUSCATEGORY, clientId).first());
        }
    }

    private ProcessInfo run(boolean includeLead) {
        ProcessInfo pi = new ProcessInfo("Create Default Request Flow", 0);
        pi.setAD_Client_ID(clientId);
        pi.setAD_User_ID(USER_ID);
        pi.setParameter(new ProcessInfoParameter[] {
                new ProcessInfoParameter("RKR_IncludeLeadFlow", includeLead ? "Y" : "N", null, null, null) });
        new ProcCreateDefaultFlow().startProcess(Env.getCtx(), pi, trx);
        return pi;
    }

    private int activeTransitions() {
        return count("SELECT COUNT(*) FROM RKR_Request_Transition WHERE AD_Client_ID=? AND IsActive='Y'");
    }

    private int count(String sql) {
        return DB.getSQLValueEx(trxName, sql, clientId);
    }
}
