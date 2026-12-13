-- =============================================================================
-- Definição do Pack Out do 2Pack_1.0.1 do org.riskora.request (incremental sobre o 1.0.0):
-- processo "Create Default Request Flow" e a pasta de menu "Requests" (C3).
--
-- NÃO é migration: recria o registro de AD_Package_Exp "org.riskora.request" (client System)
-- numa base de desenvolvimento com o processo e a pasta de menu criados (2Pack 1.0.1). Depois,
-- na janela "Pack Out" (System / System Administrator), abrir o pacote e "Export Package".
--
-- Uso: psql -d <db> -v ON_ERROR_STOP=1 -f scripts/reqo-packout-definition-1.0.1.sql
--
-- O menu de uma pasta exporta a pasta e tudo abaixo dela na árvore padrão (menus e as janelas,
-- forms e o processo de cada um), com Parent_ID: numa instalação 1.0.0 os 4 menus REQO passam
-- para dentro da pasta. O elemento do parâmetro vai explícito (o processo só o referencia).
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
        -- 10 elemento do parâmetro RKR_IncludeLeadFlow
        SELECT 10 AS line, 'D' AS type, (SELECT AD_Table_ID FROM AD_Table WHERE TableName='AD_Element') AS ad_table_id,
               'SELECT * FROM AD_Element WHERE EntityType=''REQO'' AND ColumnName=''RKR_IncludeLeadFlow''' AS sqlstatement,
               NULL::int AS ad_menu_id
        UNION ALL
        -- 20 pasta "Requests" (com os menus, janelas, forms e o processo abaixo dela)
        SELECT 20, 'M', NULL, NULL,
               (SELECT AD_Menu_ID FROM AD_Menu WHERE EntityType='REQO' AND IsSummary='Y')
        UNION ALL
        -- 30 mensagens do processo (com as traduções)
        SELECT 30, 'D', (SELECT AD_Table_ID FROM AD_Table WHERE TableName='AD_Message'),
               'SELECT * FROM AD_Message WHERE EntityType=''REQO'' AND Value LIKE ''REQO\_DF\_%''', NULL
       ) d
 WHERE p.AD_Client_ID=0 AND p.Name='org.riskora.request';

SELECT Line, Type, COALESCE(AD_Menu_ID, AD_Table_ID) AS ref, SQLStatement
  FROM AD_Package_Exp_Detail WHERE AD_Package_Exp_ID IN
       (SELECT AD_Package_Exp_ID FROM AD_Package_Exp WHERE AD_Client_ID=0 AND Name='org.riskora.request')
 ORDER BY Line;
