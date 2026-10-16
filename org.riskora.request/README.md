# org.riskora.request — Orquestrador de Solicitações

Motor **neutro** (só depende de `org.adempiere.base` / `org.adempiere.plugin.utils` /
`org.brerp.base`) que transforma o modelo declarativo do kanban de solicitações
(o "norris") em **dados interpretados em runtime** sobre o `R_Request` nativo do
iDempiere — em vez de dezenas de processos "executar comando" compilados à mão.

Riskora-owned (prefixo `RKR_`), mas dependency-neutral: deployável em qualquer
install dev&Co ERP **sem** arrastar o resto do `org.riskora.*`.

## Princípios

- O **registro operacional é o `R_Request` nativo** — não há entidade paralela.
  Reusa `R_RequestType` (kanban/fluxo), `R_StatusCategory`/`R_Status` (colunas),
  `R_Group`/`R_Category` (tema/equipe), `R_RequestUpdate`/`R_RequestAction`
  (timeline), e o render de kanban do `kdb_idempiere` (`docKanbanCardTemplate`).
- As tabelas `RKR_Request_*` são **só o ruleset declarativo + a fila de notificação**.
- **Link solicitação → documento satélite é nativo**: `R_Request.AD_Table_ID` +
  `R_Request.Record_ID` (os campos "Tabela / ID do Registro"). Nada novo aqui.
- **Link solicitação → solicitação (pai/filha)** usa o campo NATIVO
  `R_Request.R_RequestRelated_ID` ("Related Request / Master Issue"):
  `filha.R_RequestRelated_ID = pai` (mesma direção do helper nativo "criar a partir de").
- Vocabulário de efeitos **fechado** (não é mini-BPM; não reimplementa AD_Workflow).

## Modelo de dados

Todas as tabelas carregam as colunas padrão iDempiere
(`<Tabela>_ID`, `<Tabela>_UU`, `AD_Client_ID`, `AD_Org_ID`, `IsActive`,
`Created`, `CreatedBy`, `Updated`, `UpdatedBy`) — omitidas abaixo.

IDs de dicionário (AD_Table/AD_Column/AD_Element/AD_Reference) vêm do
**centralizador brerp** via `scripts/fetch-request-orchestrator-ids.sh`
(EntityType custom). Tabelas/colunas físicas via migration
`YYYYMMDDHHMM_RISKORA-REQUEST-ORCHESTRATOR-FOUNDATION.sql` (basename ≤ 60 chars,
termina com `SELECT register_migration_script(...)`).

### Vínculo pai/filha em R_Request (campo nativo)

| Campo | Tipo | Nota |
|---|---|---|
| `R_RequestRelated_ID` (nativo) | self-FK → R_Request | Solicitação pai (ticket de origem / "Master Issue"). NULL = raiz. Reusa o campo nativo — sem coluna custom (o antigo `RKR_Parent_Request_ID` foi dropado na migration `202610161000`). |

### RKR_Request_Transition — de-para (status × ação disponível)

Uma linha = uma "ação de saída" disponível a partir de uma coluna do kanban.

| Coluna | Tipo / Ref | Nota |
|---|---|---|
| `Name` | String | Rótulo do botão ("Finalizar", "Aguardando Terceiros") |
| `R_RequestType_ID` | TableDir (nullable) | Escopa ao tipo/kanban; NULL = qualquer tipo |
| `R_Status_ID` | TableDir (nullable) | Status/coluna de origem; NULL = qualquer status |
| `RKR_ActionCode` | String | Código estável: `FINALIZAR`, `FINALIZAR_PENDENCIA`, `AGUARDAR_TERCEIROS`, `ENCAMINHAR`, `ATUALIZAR`, `CANCELAR` ou custom |
| `SeqNo` | Integer | Ordem dos botões |
| `RKR_AvailableLogic` | Text (nullable) | Condição opcional de disponibilidade (p.ex. papel/campo setado) |
| `RKR_ConfirmPrompt` | String (nullable) | Texto pedido antes de executar (p.ex. "Motivo do cancelamento") |
| `Description`, `Help` | Text | |

Tem N `RKR_Request_Effect` (filhos ordenados).

### RKR_Request_Effect — efeitos por transição (vocabulário fechado)

| Coluna | Tipo / Ref | Nota |
|---|---|---|
| `RKR_Request_Transition_ID` | TableDir (parent) | |
| `SeqNo` | Integer | Ordem de execução |
| `Name` | String | |
| `RKR_EffectType` | List | `SET_STATUS` / `REASSIGN` / `CREATE_CHILD` / `NOTIFY` / `GENERATE_DOC` / `VALIDATE` / `UPDATE_FIELD` |
| `RKR_TargetScope` | List | `CURRENT` / `PARENT` / `CHILD` — a qual solicitação o efeito se aplica (ex.: finalizar filha → `SET_STATUS` scope=PARENT status=RV) |
| `RKR_Target_Status_ID` | TableDir → R_Status (nullable) | SET_STATUS / status inicial da filha |
| `RKR_RoutingMode` | List (nullable) | `FIXED` / `PROMPT` — roteamento (REASSIGN/CREATE_CHILD). PROMPT = engine pede unidade/área/responsável destino em runtime |
| `AD_Org_ID` (target), `R_Group_ID`, `R_Category_ID`, `AD_Role_ID`, `SalesRep_ID` (AD_User) | FK (nullable) | Alvos FIXOS de roteamento (quando RoutingMode=FIXED) |
| `RKR_NotifyChannel` | List (nullable) | `EMA` / `WPP` / `INT` (Fase 3) |
| `RKR_NotifyRecipient` | List (nullable) | `RESPONSIBLE` / `GROUP` / `ROLE` / `CREATOR` / `PARTNER` (Fase 3) |
| `R_MailText_ID` | TableDir (nullable) | Template de e-mail nativo (Fase 3) |
| `RKR_Message` | Text (nullable) | Template de mensagem c/ `{{var}}` (WPP/INT, Fase 3) |
| `RKR_DocGeneratorKey` | String (nullable) | Chave do `ISatelliteDocGenerator` (GENERATE_DOC, Fase 4; ex.: "RNC") |
| `RKR_ValidateRule` | Text (nullable) | Condição que deve valer (VALIDATE); ex.: dedup "não há outra aberta do mesmo tipo p/ mesma OV", campo obrigatório |
| `RKR_ValidateMessage` | String (nullable) | Mensagem quando VALIDATE falha (aborta a ação) |
| `RKR_ColumnName`, `RKR_NewValue` | String (nullable) | UPDATE_FIELD |
| `Description`, `Help` | Text | |

### RKR_Request_Trigger — inbound (documento satélite → solicitação)

A tabela "6.2" do documento Udiaço. Um `ModelValidator` registra
`addModelChange(<AD_Table>, this)` em runtime para cada linha ativa.

| Coluna | Tipo / Ref | Nota |
|---|---|---|
| `Name` | String | |
| `AD_Table_ID` | TableDir | Tabela satélite observada (C_Order, R_Request, Lead…) |
| `RKR_EventType` | List | `AFTER_NEW` / `AFTER_CHANGE` / `AFTER_DELETE` / `DOC_COMPLETE` / `DOC_CLOSE` |
| `RKR_Condition` | Text (nullable) | Condição sobre o registro alterado (ex.: `DocStatus == 'CO'`) |
| `RKR_LinkMode` | List | `NATIVE_RECORD` (default: acha a solicitação por `R_Request.AD_Table_ID`+`Record_ID`) / `BY_COLUMN` |
| `RKR_LinkColumn` | String (nullable) | Coluna do satélite que guarda `R_Request_ID` (quando BY_COLUMN) |
| `RKR_TargetActionCode` | String (nullable) | Aplica essa ação (transição) na solicitação achada — reusa o motor outbound |
| `RKR_Target_Status_ID` | TableDir → R_Status (nullable) | Alternativa simples: só seta o status |
| `Description`, `Help` | Text | |

### RKR_Request_Notification — fila outbound (Fase 3)

Padrão colhido do `Z_Eval_Notification` (PE→SE/FA, retry exponencial,
advisory lock, scheduler ~10min).

| Coluna | Tipo / Ref | Nota |
|---|---|---|
| `R_Request_ID` | TableDir | Solicitação de origem |
| `RKR_NotifyStatus` | List | `PE` / `SE` / `FA` / `CA` |
| `RKR_NotifyChannel` | List | `EMA` / `WPP` / `INT` |
| `AD_User_ID` | TableDir (nullable) | Destinatário resolvido |
| `RKR_RecipientEmail`, `RKR_RecipientPhone` | String (nullable) | Cache do destino resolvido |
| `Subject` | String (nullable) | |
| `RKR_Message` | Text | Mensagem (pós substituição de `{{var}}`) |
| `RKR_NextRetry` | Timestamp (nullable) | Backoff exponencial |
| `RKR_RetryCount` | Integer | |
| `RKR_ProviderResponse`, `RKR_ErrorDetail` | Text (nullable) | Auditoria de envio |
| `Description` | Text | |

## Runtime (resumo)

- **Dispatcher outbound**: `OrchestratorEngine.executeAction(request, actionCode, input)`
  → resolve a transição, roda guards (VALIDATE), aplica efeitos, loga na timeline.
  UM `AD_Process` genérico "Executar Ação da Solicitação" na janela nativa de
  R_Request chama isto (colapsa a pilha de "executar comando").
- **Invariantes de R_Request**: `@EventTopicDelegate @ModelEventTopic(R_Request)`
  em `org.riskora.request.component`.
- **Triggers inbound**: `ModelValidator` clássico, `addModelChange(tabela, this)`
  por linha de `RKR_Request_Trigger`.
- **Notificações**: fila `RKR_Request_Notification` + scheduler + `MessagingGateway`
  (Email via core `MClient`; WhatsApp via `org.brerp.whatsapp.base`).
- **Doc satélite client-specific** (RNC): SPI `org.riskora.request.spi.ISatelliteDocGenerator`.

## Faseamento

0. **Fundação** (este esqueleto): bundle + migration das `RKR_Request_*` +
   vínculo pai/filha via `R_Request.R_RequestRelated_ID` nativo + models + "criar filha".
1. **Motor de ação**: engine/service + guards/efeitos SET/REASSIGN/CREATE_CHILD +
   o 1 processo genérico + delegate de invariantes. Piloto: migrar a Central de
   Solicitações do Riskora (6 status lineares já existentes).
2. **Triggers inbound** + SPI de doc satélite + guard de dedup.
3. **Notificações** (Email → WhatsApp).
4. **GENERATE_DOC** real (30_Encerrado → RNC) + janelas AD de config.
