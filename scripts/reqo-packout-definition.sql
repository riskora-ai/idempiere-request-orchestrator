-- =============================================================================
-- Pack Out definition of the full plugin dictionary (EntityType REQO), 2Pack_1.0.0 of the
-- org.riskora.request bundle (META-INF/2Pack_<version>.zip, applied by the bundle activator).
--
-- NOT a migration: creates/recreates the AD_Package_Exp record (client System) in a development
-- database with the REQO dictionary. Then, in the "Pack Out" window (System / System
-- Administrator), open the package and run "Export Package".
--
-- Usage: psql -d <db> -v ON_ERROR_STOP=1 -v version=1.0.0 -f scripts/reqo-packout-definition.sql
--
-- Why not "T" for core tables: the table handler exports EVERY non-'D' column, so columns of
-- other entity types on R_Request/R_RequestType would come along. REQO columns and fields of
-- those tables go as "D" (data) filtered by EntityType; the generic export delegates
-- AD_Column/AD_Field to their own handlers (IsSyncDatabase=Y, element/reference and
-- translations included).
-- =============================================================================

DELETE FROM AD_Package_Exp_Detail WHERE AD_Package_Exp_ID IN
    (SELECT AD_Package_Exp_ID FROM AD_Package_Exp WHERE AD_Client_ID=0 AND Name='org.riskora.request');
DELETE FROM AD_Package_Exp WHERE AD_Client_ID=0 AND Name='org.riskora.request';

INSERT INTO AD_Package_Exp (AD_Package_Exp_ID, AD_Client_ID, AD_Org_ID, IsActive, Created, CreatedBy, Updated, UpdatedBy,
    AD_Package_Type, Name, Version, PK_Version, Description, Instructions, Processing, Processed,
    IsExportDictionaryEntity, IsIncludeOrganizationId, IsExportOnlyChangedValue, AD_Package_Exp_UU)
VALUES (nextidfunc(50005,'N'), 0, 0, 'Y', now(), 100, now(), 100,
    'X', 'org.riskora.request', :'version', :'version',
    'Orquestrador de solicitações (EntityType REQO) — dicionário do bundle org.riskora.request',
    'Instalado automaticamente pelo Incremental2PackActivator do bundle.', 'N', 'N',
    'N', 'N', 'N', generate_uuid());

CREATE TEMP TABLE reqo_pkg AS SELECT AD_Package_Exp_ID FROM AD_Package_Exp WHERE AD_Client_ID=0 AND Name='org.riskora.request';

CREATE TEMP TABLE reqo_det (line int, type varchar, ad_entitytype_id int, ad_table_id int, sqlstatement text,
    ad_window_id int, ad_form_id int, ad_menu_id int);

-- 10 EntityType
INSERT INTO reqo_det (line, type, ad_entitytype_id) SELECT 10, 'ET', AD_EntityType_ID FROM AD_EntityType WHERE EntityType='REQO';
-- 11..2x REQO references (lists/tables), explicit: exporting AD_Column as "D" does not bring
-- the reference definition (e.g. RKR AutoAssign Mode of R_RequestType.RKR_AutoAssignMode)
INSERT INTO reqo_det (line, type)
SELECT 10 + row_number() OVER (ORDER BY AD_Reference_ID), 'REF' FROM AD_Reference WHERE EntityType='REQO';
UPDATE reqo_det d SET ad_table_id = NULL WHERE d.type='REF';
ALTER TABLE reqo_det ADD COLUMN ad_reference_id int;
UPDATE reqo_det d SET ad_reference_id = r.AD_Reference_ID
  FROM (SELECT AD_Reference_ID, 10 + row_number() OVER (ORDER BY AD_Reference_ID) AS line
          FROM AD_Reference WHERE EntityType='REQO') r
 WHERE d.type='REF' AND d.line = r.line;
-- 25 REQO elements, explicit: exporting AD_Column as "D" (columns on core tables) does not
-- bring the element; on a plain iDempiere the column would be "Unresolved" (e.g. RKR_FolderUrl)
INSERT INTO reqo_det (line, type, ad_table_id, sqlstatement)
SELECT 25, 'D', AD_Table_ID, 'SELECT * FROM AD_Element WHERE EntityType=''REQO'''
  FROM AD_Table WHERE TableName='AD_Element';
-- 30..80 plugin tables (all columns are REQO)
INSERT INTO reqo_det (line, type, ad_table_id)
SELECT 20 + 10 * row_number() OVER (ORDER BY TableName), 'T', AD_Table_ID FROM AD_Table
 WHERE TableName IN ('RKR_Request_Transition','RKR_Request_Effect','RKR_Request_Trigger',
                     'RKR_RequestTypeCategory','RKR_RequestTypeGroup','RKR_Effect_FieldMap');
-- 90 REQO columns on core tables (only those)
INSERT INTO reqo_det (line, type, ad_table_id, sqlstatement)
SELECT 90, 'D', AD_Table_ID, 'SELECT * FROM AD_Column WHERE EntityType=''REQO'' AND AD_Table_ID IN '
    || '(SELECT AD_Table_ID FROM AD_Table WHERE TableName IN (''R_Request'',''R_RequestType'',''R_Category'',''R_Group''))'
  FROM AD_Table WHERE TableName='AD_Column';
-- 100..110 plugin windows
INSERT INTO reqo_det (line, type, ad_window_id) SELECT 100, 'W', 1502327;  -- Request Routing
INSERT INTO reqo_det (line, type, ad_window_id) SELECT 110, 'W', 1502328; -- Request Triggers
-- 120 REQO fields in core windows (Request, Request Type, Category, Group)
INSERT INTO reqo_det (line, type, ad_table_id, sqlstatement)
SELECT 120, 'D', AD_Table_ID, 'SELECT * FROM AD_Field WHERE EntityType=''REQO'' AND AD_Tab_ID NOT IN '
    || '(SELECT AD_Tab_ID FROM AD_Tab WHERE AD_Window_ID IN (1502327,1502328))'
  FROM AD_Table WHERE TableName='AD_Field';
-- 130..140 forms
INSERT INTO reqo_det (line, type, ad_form_id) SELECT 130, 'X', 1500482; -- Request Center
INSERT INTO reqo_det (line, type, ad_form_id) SELECT 140, 'X', 1500489; -- Routing Map
-- 150..180 menus
INSERT INTO reqo_det (line, type, ad_menu_id)
SELECT 140 + 10 * row_number() OVER (ORDER BY AD_Menu_ID), 'M', AD_Menu_ID FROM AD_Menu
 WHERE EntityType='REQO';
-- 180 plugin messages (AD_Message REQO_*, with translations)
INSERT INTO reqo_det (line, type, ad_table_id, sqlstatement)
SELECT 180, 'D', AD_Table_ID, 'SELECT * FROM AD_Message WHERE EntityType=''REQO'''
  FROM AD_Table WHERE TableName='AD_Message';
-- 190 System SysConfig

INSERT INTO reqo_det (line, type, ad_table_id, sqlstatement)
SELECT 190, 'D', AD_Table_ID, 'SELECT * FROM AD_SysConfig WHERE AD_Client_ID=0 AND EntityType=''REQO'''
  FROM AD_Table WHERE TableName='AD_SysConfig';

-- 200.. database objects the dictionary does not describe: Request Center access functions,
-- the RKR_Request_Read ledger and performance/business-key indexes. SQM = mandatory SQL (a
-- failure aborts the 2Pack); all idempotent.
ALTER TABLE reqo_det ADD COLUMN IF NOT EXISTS dbtype varchar;
INSERT INTO reqo_det (line, type, sqlstatement, dbtype) VALUES (200, 'SQM', 'CREATE OR REPLACE FUNCTION rkr_request_is_mine(p_req numeric, p_user numeric, p_role numeric) RETURNS character LANGUAGE sql STABLE AS $f$ SELECT CASE WHEN EXISTS (SELECT 1 FROM R_Request r WHERE r.R_Request_ID = p_req AND ( r.SalesRep_ID = p_user OR r.AD_Role_ID = p_role OR r.CreatedBy = p_user OR COALESCE((SELECT bp.SalesRep_ID FROM C_BPartner bp WHERE bp.C_BPartner_ID = r.C_BPartner_ID), 0) = p_user OR r.AD_Role_ID IN (SELECT ur.AD_Role_ID FROM AD_User_Roles ur WHERE ur.AD_User_ID = p_user) )) THEN ''Y'' ELSE ''N'' END; $f$', 'Postgres');
INSERT INTO reqo_det (line, type, sqlstatement, dbtype) VALUES (210, 'SQM', 'CREATE OR REPLACE FUNCTION rkr_request_touched_me(p_req numeric, p_user numeric, p_role numeric) RETURNS character LANGUAGE sql STABLE AS $f$ SELECT CASE WHEN EXISTS (SELECT 1 FROM R_RequestAction ra WHERE ra.R_Request_ID = p_req AND ( ra.SalesRep_ID = p_user OR ra.AD_Role_ID = p_role OR ra.AD_Role_ID IN (SELECT ur.AD_Role_ID FROM AD_User_Roles ur WHERE ur.AD_User_ID = p_user) )) THEN ''Y'' ELSE ''N'' END; $f$', 'Postgres');
INSERT INTO reqo_det (line, type, sqlstatement, dbtype) VALUES (220, 'SQM', 'CREATE TABLE IF NOT EXISTS RKR_Request_Read (R_Request_ID numeric(10) NOT NULL, AD_User_ID numeric(10) NOT NULL, z_LastReadDate timestamp NOT NULL DEFAULT now(), Updated timestamp NOT NULL DEFAULT now(), CONSTRAINT rkr_request_read_key PRIMARY KEY (R_Request_ID, AD_User_ID), CONSTRAINT rkr_request_read_req_fk FOREIGN KEY (R_Request_ID) REFERENCES R_Request(R_Request_ID))', 'Postgres');
INSERT INTO reqo_det (line, type, sqlstatement, dbtype) VALUES (230, 'SQM', 'CREATE INDEX IF NOT EXISTS rkr_request_read_user_idx ON RKR_Request_Read (AD_User_ID)', 'Postgres');
INSERT INTO reqo_det (line, type, sqlstatement, dbtype) VALUES (240, 'SQM', 'CREATE INDEX IF NOT EXISTS rkr_request_trigger_table_idx ON RKR_Request_Trigger (AD_Table_ID)', 'Postgres');
INSERT INTO reqo_det (line, type, sqlstatement, dbtype) VALUES (250, 'SQM', 'CREATE INDEX IF NOT EXISTS rkr_request_effect_transition_idx ON RKR_Request_Effect (RKR_Request_Transition_ID)', 'Postgres');
INSERT INTO reqo_det (line, type, sqlstatement, dbtype) VALUES (260, 'SQM', 'CREATE INDEX IF NOT EXISTS rkr_effect_fieldmap_effect_idx ON RKR_Effect_FieldMap (RKR_Request_Effect_ID)', 'Postgres');
INSERT INTO reqo_det (line, type, sqlstatement, dbtype) VALUES (270, 'SQM', 'CREATE UNIQUE INDEX IF NOT EXISTS rkr_rtc_bk_idx ON RKR_RequestTypeCategory (R_RequestType_ID, R_Category_ID)', 'Postgres');
INSERT INTO reqo_det (line, type, sqlstatement, dbtype) VALUES (280, 'SQM', 'CREATE UNIQUE INDEX IF NOT EXISTS rkr_rtg_bk_idx ON RKR_RequestTypeGroup (R_RequestType_ID, R_Group_ID, COALESCE(R_Category_ID, 0::numeric))', 'Postgres');
INSERT INTO reqo_det (line, type, sqlstatement, dbtype) VALUES (290, 'SQM', 'CREATE INDEX IF NOT EXISTS r_request_rkr_record_idx ON R_Request (AD_Table_ID, Record_ID)', 'Postgres');
INSERT INTO reqo_det (line, type, sqlstatement, dbtype) VALUES (300, 'SQM', 'CREATE INDEX IF NOT EXISTS r_request_rkr_related_idx ON R_Request (R_RequestRelated_ID)', 'Postgres');
INSERT INTO reqo_det (line, type, sqlstatement, dbtype) VALUES (310, 'SQM', 'CREATE INDEX IF NOT EXISTS r_requestaction_request_idx ON R_RequestAction (R_Request_ID)', 'Postgres');
INSERT INTO reqo_det (line, type, sqlstatement, dbtype) VALUES (320, 'SQM', 'CREATE INDEX IF NOT EXISTS r_requestaction_request_salesrep_idx ON R_RequestAction (R_Request_ID, SalesRep_ID)', 'Postgres');
INSERT INTO reqo_det (line, type, sqlstatement, dbtype) VALUES (330, 'SQM', 'CREATE INDEX IF NOT EXISTS r_requestaction_request_role_idx ON R_RequestAction (R_Request_ID, AD_Role_ID)', 'Postgres');

INSERT INTO AD_Package_Exp_Detail (AD_Package_Exp_Detail_ID, AD_Client_ID, AD_Org_ID, IsActive, Created, CreatedBy,
    Updated, UpdatedBy, AD_Package_Exp_ID, Line, Type, AD_EntityType_ID, AD_Table_ID, SQLStatement,
    AD_Window_ID, AD_Form_ID, AD_Menu_ID, AD_Reference_ID, DBType, Processing, Processed, AD_Package_Exp_Detail_UU)
SELECT nextidfunc(50006,'N'), 0, 0, 'Y', now(), 100, now(), 100, p.AD_Package_Exp_ID, d.line, d.type,
       d.ad_entitytype_id, d.ad_table_id, d.sqlstatement, d.ad_window_id, d.ad_form_id, d.ad_menu_id, d.ad_reference_id, d.dbtype,
       'N', 'N', generate_uuid()
  FROM reqo_det d CROSS JOIN reqo_pkg p ORDER BY d.line;

SELECT line, type, coalesce(ad_entitytype_id, ad_reference_id, ad_table_id, ad_window_id, ad_form_id, ad_menu_id) AS ref
  FROM AD_Package_Exp_Detail WHERE AD_Package_Exp_ID IN (SELECT AD_Package_Exp_ID FROM reqo_pkg) ORDER BY line;
