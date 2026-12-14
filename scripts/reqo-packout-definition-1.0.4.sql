-- =============================================================================
-- Pack Out definition of org.riskora.request 2Pack_1.0.4 (incremental over 1.0.3): messages
-- that called the request type a "project", and a placeholder that suggested a non-core
-- table.
--
-- NOT a migration: recreates the AD_Package_Exp record "org.riskora.request" (client System)
-- in a development database where the texts were already changed. Then, in the "Pack Out"
-- window (System / System Administrator), open the package and run "Export Package".
--
-- Usage: psql -d <db> -v ON_ERROR_STOP=1 -f scripts/reqo-packout-definition-1.0.4.sql
-- =============================================================================

DELETE FROM AD_Package_Exp_Detail WHERE AD_Package_Exp_ID IN
    (SELECT AD_Package_Exp_ID FROM AD_Package_Exp WHERE AD_Client_ID=0 AND Name='org.riskora.request');
DELETE FROM AD_Package_Exp WHERE AD_Client_ID=0 AND Name='org.riskora.request';

INSERT INTO AD_Package_Exp (AD_Package_Exp_ID, AD_Client_ID, AD_Org_ID, IsActive, Created, CreatedBy, Updated, UpdatedBy,
    AD_Package_Type, Name, Version, PK_Version, Description, Instructions, Processing, Processed,
    IsExportDictionaryEntity, IsIncludeOrganizationId, IsExportOnlyChangedValue, AD_Package_Exp_UU)
VALUES (nextidfunc(50005,'N'), 0, 0, 'Y', now(), 100, now(), 100,
    'X', 'org.riskora.request', '1.0.4', '1.0.4',
    'Request orchestrator (REQO) 1.0.4 - request type folder messages, map table placeholder',
    'Installed automatically by the bundle activator.', 'N', 'N',
    'N', 'N', 'N', generate_uuid());

INSERT INTO AD_Package_Exp_Detail (AD_Package_Exp_Detail_ID, AD_Client_ID, AD_Org_ID, IsActive, Created, CreatedBy,
    Updated, UpdatedBy, AD_Package_Exp_ID, Line, Type, AD_Table_ID, SQLStatement,
    Processing, Processed, AD_Package_Exp_Detail_UU)
SELECT nextidfunc(50006,'N'), 0, 0, 'Y', now(), 100, now(), 100, p.AD_Package_Exp_ID, 10, 'D',
       (SELECT AD_Table_ID FROM AD_Table WHERE TableName='AD_Message'),
       'SELECT * FROM AD_Message WHERE EntityType=''REQO'' AND Value IN (''REQO_FolderProject'', ''REQO_FolderProjectAndRequest'', ''REQO_LinkFolderTooltip'', ''REQO_OpenProjectFolderTooltip'', ''REQO_MapTablePlaceholder'')',
       'N', 'N', generate_uuid()
  FROM AD_Package_Exp p
 WHERE p.AD_Client_ID=0 AND p.Name='org.riskora.request';

SELECT Line, Type, AD_Table_ID, SQLStatement
  FROM AD_Package_Exp_Detail WHERE AD_Package_Exp_ID IN
       (SELECT AD_Package_Exp_ID FROM AD_Package_Exp WHERE AD_Client_ID=0 AND Name='org.riskora.request')
 ORDER BY Line;
