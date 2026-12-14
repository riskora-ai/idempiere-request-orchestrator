-- =============================================================================
-- Pack Out definition of org.riskora.request 2Pack_1.0.2 (incremental over 1.0.1): the
-- description of RKR_ActionCode names the English action codes of the default flow
-- (COMPLETE, TRANSFER) instead of the old Portuguese ones.
--
-- NOT a migration: recreates the AD_Package_Exp record "org.riskora.request" (client System)
-- in a development database where the texts were already changed. Then, in the "Pack Out"
-- window (System / System Administrator), open the package and run "Export Package".
--
-- Usage: psql -d <db> -v ON_ERROR_STOP=1 -f scripts/reqo-packout-definition-1.0.2.sql
-- =============================================================================

DELETE FROM AD_Package_Exp_Detail WHERE AD_Package_Exp_ID IN
    (SELECT AD_Package_Exp_ID FROM AD_Package_Exp WHERE AD_Client_ID=0 AND Name='org.riskora.request');
DELETE FROM AD_Package_Exp WHERE AD_Client_ID=0 AND Name='org.riskora.request';

INSERT INTO AD_Package_Exp (AD_Package_Exp_ID, AD_Client_ID, AD_Org_ID, IsActive, Created, CreatedBy, Updated, UpdatedBy,
    AD_Package_Type, Name, Version, PK_Version, Description, Instructions, Processing, Processed,
    IsExportDictionaryEntity, IsIncludeOrganizationId, IsExportOnlyChangedValue, AD_Package_Exp_UU)
VALUES (nextidfunc(50005,'N'), 0, 0, 'Y', now(), 100, now(), 100,
    'X', 'org.riskora.request', '1.0.2', '1.0.2',
    'Request orchestrator (REQO) 1.0.2 - English action codes in the RKR_ActionCode description',
    'Installed automatically by the bundle activator.', 'N', 'N',
    'N', 'N', 'N', generate_uuid());

INSERT INTO AD_Package_Exp_Detail (AD_Package_Exp_Detail_ID, AD_Client_ID, AD_Org_ID, IsActive, Created, CreatedBy,
    Updated, UpdatedBy, AD_Package_Exp_ID, Line, Type, AD_Table_ID, SQLStatement, AD_Menu_ID,
    Processing, Processed, AD_Package_Exp_Detail_UU)
SELECT nextidfunc(50006,'N'), 0, 0, 'Y', now(), 100, now(), 100, p.AD_Package_Exp_ID, d.line, d.type,
       d.ad_table_id, d.sqlstatement, NULL, 'N', 'N', generate_uuid()
  FROM AD_Package_Exp p CROSS JOIN (
        -- 10 element (with its translations)
        SELECT 10 AS line, 'D' AS type, (SELECT AD_Table_ID FROM AD_Table WHERE TableName='AD_Element') AS ad_table_id,
               'SELECT * FROM AD_Element WHERE EntityType=''REQO'' AND ColumnName=''RKR_ActionCode''' AS sqlstatement
        UNION ALL
        -- 20 column of RKR_Request_Transition
        SELECT 20, 'D', (SELECT AD_Table_ID FROM AD_Table WHERE TableName='AD_Column'),
               'SELECT * FROM AD_Column WHERE EntityType=''REQO'' AND ColumnName=''RKR_ActionCode'''
        UNION ALL
        -- 30 field of the Request Routing window (with its translations)
        SELECT 30, 'D', (SELECT AD_Table_ID FROM AD_Table WHERE TableName='AD_Field'),
               'SELECT * FROM AD_Field WHERE EntityType=''REQO'' AND AD_Column_ID IN (SELECT AD_Column_ID FROM AD_Column WHERE ColumnName=''RKR_ActionCode'')'
       ) d
 WHERE p.AD_Client_ID=0 AND p.Name='org.riskora.request';

SELECT Line, Type, AD_Table_ID, SQLStatement
  FROM AD_Package_Exp_Detail WHERE AD_Package_Exp_ID IN
       (SELECT AD_Package_Exp_ID FROM AD_Package_Exp WHERE AD_Client_ID=0 AND Name='org.riskora.request')
 ORDER BY Line;
