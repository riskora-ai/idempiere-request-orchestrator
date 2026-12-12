-- =============================================================================
-- Definição do Pack Out do plugin de solicitações (EntityType REQO) → 2Pack do bundle
-- org.riskora.request (META-INF/2Pack_<versão>.zip, aplicado pelo Incremental2PackActivator).
--
-- NÃO é migration: cria/recria um registro de AD_Package_Exp (client System) numa base de
-- desenvolvimento com o dicionário REQO aplicado (202612121100). Depois, na janela
-- "Pack Out" (logado em System / System Administrator), abrir o pacote e "Export Package".
--
-- Uso: psql -d <db> -v ON_ERROR_STOP=1 -v version=1.0.0 -f scripts/reqo-packout-definition.sql
--
-- Por que não "T" para as tabelas do core: o handler de tabela exporta TODAS as colunas que
-- não são 'D' — em R_Request/R_RequestType viriam junto colunas BrERP e Riskora ('U'). As
-- colunas e campos REQO dessas tabelas vão como "D" (dados) filtrados por EntityType; o
-- export genérico delega AD_Column/AD_Field aos handlers próprios (IsSyncDatabase=Y,
-- elemento/referência e traduções junto).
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
-- 11..2x referências REQO (listas/tabelas) — explícitas: o export de AD_Column por "D" não arrasta
-- a definição da referência (ex.: RKR AutoAssign Mode da R_RequestType.RKR_AutoAssignMode)
INSERT INTO reqo_det (line, type)
SELECT 10 + row_number() OVER (ORDER BY AD_Reference_ID), 'REF' FROM AD_Reference WHERE EntityType='REQO';
UPDATE reqo_det d SET ad_table_id = NULL WHERE d.type='REF';
ALTER TABLE reqo_det ADD COLUMN ad_reference_id int;
UPDATE reqo_det d SET ad_reference_id = r.AD_Reference_ID
  FROM (SELECT AD_Reference_ID, 10 + row_number() OVER (ORDER BY AD_Reference_ID) AS line
          FROM AD_Reference WHERE EntityType='REQO') r
 WHERE d.type='REF' AND d.line = r.line;
-- 30..80 tabelas do plugin (todas as colunas são REQO)
INSERT INTO reqo_det (line, type, ad_table_id)
SELECT 20 + 10 * row_number() OVER (ORDER BY TableName), 'T', AD_Table_ID FROM AD_Table
 WHERE TableName IN ('RKR_Request_Transition','RKR_Request_Effect','RKR_Request_Trigger',
                     'RKR_RequestTypeCategory','RKR_RequestTypeGroup','RKR_Effect_FieldMap');
-- 90 colunas REQO nas tabelas do core (só elas, sem as BrERP/Riskora vizinhas)
INSERT INTO reqo_det (line, type, ad_table_id, sqlstatement)
SELECT 90, 'D', AD_Table_ID, 'SELECT * FROM AD_Column WHERE EntityType=''REQO'' AND AD_Table_ID IN '
    || '(SELECT AD_Table_ID FROM AD_Table WHERE TableName IN (''R_Request'',''R_RequestType'',''R_Category'',''R_Group''))'
  FROM AD_Table WHERE TableName='AD_Column';
-- 100..110 janelas do plugin
INSERT INTO reqo_det (line, type, ad_window_id) SELECT 100, 'W', 1502327;  -- Request Routing
INSERT INTO reqo_det (line, type, ad_window_id) SELECT 110, 'W', 1502328; -- Request Triggers
-- 120 campos REQO nas janelas do core (Request, Request Type, Category, Group)
INSERT INTO reqo_det (line, type, ad_table_id, sqlstatement)
SELECT 120, 'D', AD_Table_ID, 'SELECT * FROM AD_Field WHERE EntityType=''REQO'' AND AD_Tab_ID NOT IN '
    || '(SELECT AD_Tab_ID FROM AD_Tab WHERE AD_Window_ID IN (1502327,1502328))'
  FROM AD_Table WHERE TableName='AD_Field';
-- 130..140 forms
INSERT INTO reqo_det (line, type, ad_form_id) SELECT 130, 'X', 1500482; -- Central de Solicitações
INSERT INTO reqo_det (line, type, ad_form_id) SELECT 140, 'X', 1500489; -- Mapa do Roteamento
-- 150..180 menus
INSERT INTO reqo_det (line, type, ad_menu_id)
SELECT 140 + 10 * row_number() OVER (ORDER BY AD_Menu_ID), 'M', AD_Menu_ID FROM AD_Menu
 WHERE EntityType='REQO';
-- 190 SysConfig de sistema
INSERT INTO reqo_det (line, type, ad_table_id, sqlstatement)
SELECT 190, 'D', AD_Table_ID, 'SELECT * FROM AD_SysConfig WHERE AD_Client_ID=0 AND EntityType=''REQO'''
  FROM AD_Table WHERE TableName='AD_SysConfig';

INSERT INTO AD_Package_Exp_Detail (AD_Package_Exp_Detail_ID, AD_Client_ID, AD_Org_ID, IsActive, Created, CreatedBy,
    Updated, UpdatedBy, AD_Package_Exp_ID, Line, Type, AD_EntityType_ID, AD_Table_ID, SQLStatement,
    AD_Window_ID, AD_Form_ID, AD_Menu_ID, AD_Reference_ID, Processing, Processed, AD_Package_Exp_Detail_UU)
SELECT nextidfunc(50006,'N'), 0, 0, 'Y', now(), 100, now(), 100, p.AD_Package_Exp_ID, d.line, d.type,
       d.ad_entitytype_id, d.ad_table_id, d.sqlstatement, d.ad_window_id, d.ad_form_id, d.ad_menu_id, d.ad_reference_id,
       'N', 'N', generate_uuid()
  FROM reqo_det d CROSS JOIN reqo_pkg p ORDER BY d.line;

SELECT line, type, coalesce(ad_entitytype_id, ad_reference_id, ad_table_id, ad_window_id, ad_form_id, ad_menu_id) AS ref
  FROM AD_Package_Exp_Detail WHERE AD_Package_Exp_ID IN (SELECT AD_Package_Exp_ID FROM reqo_pkg) ORDER BY line;
