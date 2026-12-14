-- =============================================================================
-- Pack Out definition of org.riskora.request 2Pack_1.0.3 (incremental over 1.0.2):
--   - R_Status.RKR_Color: optional color of the status in the Request Center (Color reference),
--     with its field in the Request Status window;
--   - translations other than pt_BR that 2Pack 1.0.1 shipped with Portuguese text (es_CO) go
--     back to the English base text. Only rows equal to the pt_BR translation are touched.
--
-- NOT a migration: recreates the AD_Package_Exp record "org.riskora.request" (client System)
-- in a development database that already has RKR_Color. Then, in the "Pack Out" window
-- (System / System Administrator), open the package and run "Export Package".
--
-- Usage: psql -d <db> -v ON_ERROR_STOP=1 -f scripts/reqo-packout-definition-1.0.3.sql
-- =============================================================================

DELETE FROM AD_Package_Exp_Detail WHERE AD_Package_Exp_ID IN
    (SELECT AD_Package_Exp_ID FROM AD_Package_Exp WHERE AD_Client_ID=0 AND Name='org.riskora.request');
DELETE FROM AD_Package_Exp WHERE AD_Client_ID=0 AND Name='org.riskora.request';

INSERT INTO AD_Package_Exp (AD_Package_Exp_ID, AD_Client_ID, AD_Org_ID, IsActive, Created, CreatedBy, Updated, UpdatedBy,
    AD_Package_Type, Name, Version, PK_Version, Description, Instructions, Processing, Processed,
    IsExportDictionaryEntity, IsIncludeOrganizationId, IsExportOnlyChangedValue, AD_Package_Exp_UU)
VALUES (nextidfunc(50005,'N'), 0, 0, 'Y', now(), 100, now(), 100,
    'X', 'org.riskora.request', '1.0.3', '1.0.3',
    'Request orchestrator (REQO) 1.0.3 - status color, translations back to the base text',
    'Installed automatically by the bundle activator.', 'N', 'N',
    'N', 'N', 'N', generate_uuid());

INSERT INTO AD_Package_Exp_Detail (AD_Package_Exp_Detail_ID, AD_Client_ID, AD_Org_ID, IsActive, Created, CreatedBy,
    Updated, UpdatedBy, AD_Package_Exp_ID, Line, Type, AD_Table_ID, SQLStatement, DBType,
    Processing, Processed, AD_Package_Exp_Detail_UU)
SELECT nextidfunc(50006,'N'), 0, 0, 'Y', now(), 100, now(), 100, p.AD_Package_Exp_ID, d.line, d.type,
       d.ad_table_id, d.sqlstatement, d.dbtype, 'N', 'N', generate_uuid()
  FROM AD_Package_Exp p CROSS JOIN (
        -- 10 the physical column first (idempotent)
        SELECT 10 AS line, 'SQM' AS type, NULL::numeric AS ad_table_id,
               'ALTER TABLE R_Status ADD COLUMN IF NOT EXISTS RKR_Color VARCHAR(7)' AS sqlstatement, 'Postgres' AS dbtype
        UNION ALL
        SELECT 20, 'D', (SELECT AD_Table_ID FROM AD_Table WHERE TableName='AD_Element'),
               'SELECT * FROM AD_Element WHERE EntityType=''REQO'' AND ColumnName=''RKR_Color''', NULL
        UNION ALL
        SELECT 30, 'D', (SELECT AD_Table_ID FROM AD_Table WHERE TableName='AD_Column'),
               'SELECT * FROM AD_Column WHERE EntityType=''REQO'' AND ColumnName=''RKR_Color''', NULL
        UNION ALL
        SELECT 40, 'D', (SELECT AD_Table_ID FROM AD_Table WHERE TableName='AD_Field'),
               'SELECT * FROM AD_Field WHERE EntityType=''REQO'' AND AD_Column_ID IN (SELECT AD_Column_ID FROM AD_Column WHERE ColumnName=''RKR_Color'')', NULL
        UNION ALL
        -- 50 translations: back to the base text where they repeat the pt_BR text
        SELECT 50, 'SQM', NULL, 'DO $reqo$
DECLARE
  r record;
  col text;
  n int;
  total int := 0;
BEGIN
  FOR r IN SELECT * FROM (VALUES
      (''AD_Element'', ''AD_Element_ID'', ''Name,PrintName,Description,Help,PO_Name,PO_PrintName,PO_Description,PO_Help''),
      (''AD_Column'', ''AD_Column_ID'', ''Name''),
      (''AD_Table'', ''AD_Table_ID'', ''Name''),
      (''AD_Field'', ''AD_Field_ID'', ''Name,Description,Help''),
      (''AD_Tab'', ''AD_Tab_ID'', ''Name,Description,Help,CommitWarning''),
      (''AD_Window'', ''AD_Window_ID'', ''Name,Description,Help''),
      (''AD_Form'', ''AD_Form_ID'', ''Name,Description,Help''),
      (''AD_Menu'', ''AD_Menu_ID'', ''Name,Description''),
      (''AD_Process'', ''AD_Process_ID'', ''Name,Description,Help''),
      (''AD_Process_Para'', ''AD_Process_Para_ID'', ''Name,Description,Help''),
      (''AD_Reference'', ''AD_Reference_ID'', ''Name,Description,Help''),
      (''AD_Ref_List'', ''AD_Ref_List_ID'', ''Name,Description''),
      (''AD_Message'', ''AD_Message_ID'', ''MsgText,MsgTip'')
    ) AS v(tbl, keycol, cols)
  LOOP
    FOREACH col IN ARRAY string_to_array(r.cols, '','') LOOP
      EXECUTE format(
        ''UPDATE %1$s_Trl t SET %3$s = b.%3$s, IsTranslated = ''''N'''', Updated = now()
           FROM %1$s b, %1$s_Trl p
          WHERE b.%2$s = t.%2$s AND b.EntityType = ''''REQO''''
            AND p.%2$s = t.%2$s AND p.AD_Language = ''''pt_BR''''
            AND t.AD_Language NOT IN (''''pt_BR'''', (SELECT AD_Language FROM AD_Language WHERE IsBaseLanguage = ''''Y''''))
            AND t.%3$s IS NOT NULL AND t.%3$s = p.%3$s AND t.%3$s IS DISTINCT FROM b.%3$s'',
        r.tbl, r.keycol, col);
      GET DIAGNOSTICS n = ROW_COUNT;
      total := total + n;
    END LOOP;
  END LOOP;
  RAISE NOTICE ''REQO translations reset to the base text: %'', total;
END
$reqo$', 'Postgres'
       ) d
 WHERE p.AD_Client_ID=0 AND p.Name='org.riskora.request';

SELECT Line, Type, AD_Table_ID, left(SQLStatement, 80) AS sql
  FROM AD_Package_Exp_Detail WHERE AD_Package_Exp_ID IN
       (SELECT AD_Package_Exp_ID FROM AD_Package_Exp WHERE AD_Client_ID=0 AND Name='org.riskora.request')
 ORDER BY Line;
