-- =============================================================================
-- Pack Out definition of org.riskora.request 2Pack_1.0.1 (incremental over 1.0.0): the
-- "Create Default Request Flow" process and the "Requests" menu folder.
--
-- NOT a migration: recreates the AD_Package_Exp record "org.riskora.request" (client System)
-- in a development database that has the process and the folder. Then, in the "Pack Out"
-- window (System / System Administrator), open the package and run "Export Package".
--
-- Usage: psql -d <db> -v ON_ERROR_STOP=1 -f scripts/reqo-packout-definition-1.0.1.sql
--
-- A folder menu exports the folder and everything below it in the default tree (menus and their
-- windows, forms and process), with Parent_ID: on a 1.0.0 install the 4 REQO menus move into the
-- folder. The parameter element goes explicitly (the process only references it).
-- =============================================================================

DELETE FROM AD_Package_Exp_Detail WHERE AD_Package_Exp_ID IN
    (SELECT AD_Package_Exp_ID FROM AD_Package_Exp WHERE AD_Client_ID=0 AND Name='org.riskora.request');
DELETE FROM AD_Package_Exp WHERE AD_Client_ID=0 AND Name='org.riskora.request';

INSERT INTO AD_Package_Exp (AD_Package_Exp_ID, AD_Client_ID, AD_Org_ID, IsActive, Created, CreatedBy, Updated, UpdatedBy,
    AD_Package_Type, Name, Version, PK_Version, Description, Instructions, Processing, Processed,
    IsExportDictionaryEntity, IsIncludeOrganizationId, IsExportOnlyChangedValue, AD_Package_Exp_UU)
VALUES (nextidfunc(50005,'N'), 0, 0, 'Y', now(), 100, now(), 100,
    'X', 'org.riskora.request', '1.0.1', '1.0.1',
    'Orquestrador de solicitações (REQO) 1.0.1 — processo Create Default Request Flow e pasta de menu Requests',
    'Instalado automaticamente pelo Incremental2PackActivator do bundle.', 'N', 'N',
    'N', 'N', 'N', generate_uuid());

INSERT INTO AD_Package_Exp_Detail (AD_Package_Exp_Detail_ID, AD_Client_ID, AD_Org_ID, IsActive, Created, CreatedBy,
    Updated, UpdatedBy, AD_Package_Exp_ID, Line, Type, AD_Table_ID, SQLStatement, AD_Menu_ID,
    Processing, Processed, AD_Package_Exp_Detail_UU)
SELECT nextidfunc(50006,'N'), 0, 0, 'Y', now(), 100, now(), 100, p.AD_Package_Exp_ID, d.line, d.type,
       d.ad_table_id, d.sqlstatement, d.ad_menu_id, 'N', 'N', generate_uuid()
  FROM AD_Package_Exp p CROSS JOIN (
        -- 10 element of the RKR_IncludeLeadFlow parameter
        SELECT 10 AS line, 'D' AS type, (SELECT AD_Table_ID FROM AD_Table WHERE TableName='AD_Element') AS ad_table_id,
               'SELECT * FROM AD_Element WHERE EntityType=''REQO'' AND ColumnName=''RKR_IncludeLeadFlow''' AS sqlstatement,
               NULL::int AS ad_menu_id
        UNION ALL
        -- 20 "Requests" folder (with the menus, windows, forms and process below it)
        SELECT 20, 'M', NULL, NULL,
               (SELECT AD_Menu_ID FROM AD_Menu WHERE EntityType='REQO' AND IsSummary='Y')
        UNION ALL
        -- 30 process messages (with translations)
        SELECT 30, 'D', (SELECT AD_Table_ID FROM AD_Table WHERE TableName='AD_Message'),
               'SELECT * FROM AD_Message WHERE EntityType=''REQO'' AND Value LIKE ''REQO\_DF\_%''', NULL
       ) d
 WHERE p.AD_Client_ID=0 AND p.Name='org.riskora.request';

SELECT Line, Type, COALESCE(AD_Menu_ID, AD_Table_ID) AS ref, SQLStatement
  FROM AD_Package_Exp_Detail WHERE AD_Package_Exp_ID IN
       (SELECT AD_Package_Exp_ID FROM AD_Package_Exp WHERE AD_Client_ID=0 AND Name='org.riskora.request')
 ORDER BY Line;
