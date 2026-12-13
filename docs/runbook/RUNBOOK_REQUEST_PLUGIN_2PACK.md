# Runbook — dicionário do plugin de solicitações (2Pack)

O dicionário do plugin de solicitações (EntityType `REQO`: tabelas `RKR_Request*`, colunas
`RKR_*` nas tabelas de request do core, janelas, forms, menus, processo, referências,
mensagens `REQO_*`, SysConfig de System e os objetos de banco das funções de acesso e índices)
tem **uma fonte só: o 2Pack do bundle `org.riskora.request`**
(`META-INF/2Pack_<versão>.zip`), aplicado pelo `Incremental2PackActivator` no boot do servidor.

Não há migration SQL para o dicionário REQO. Migration do riskora é só para **dados da
Riskora** (fluxo "Riskora — Demandas" do client 1000010, gatilhos de Lead e roteamento da
plataforma, SysConfig do client etc.).

## Deploy

1. `dbsync` das migrations do riskora (como sempre).
2. Instalar/atualizar as features pelo p2 director.
3. **Boot do servidor**: o activator aplica as versões de 2Pack ainda não registradas em
   `AD_Package_Imp` (`Name='org.riskora.request'`), em ordem. Conferir no log:
   `Incremental2PackActivator.packIn: org.riskora.request /META-INF/2Pack_<v>.zip installed`.

### O director não instala o 2Pack

O p2 director sobe o runtime inteiro do iDempiere (`Adempiere.startup`), e o activator padrão do
iDempiere instalaria o 2Pack ali dentro: em paralelo com a troca dos bundles, num processo que é
encerrado logo depois, e já houve caso de os blocos `SQLMandatory` (funções
`rkr_request_is_mine`/`rkr_request_touched_me`, `RKR_Request_Read`, índices) não rodarem e a
versão ficar registrada como instalada. Por isso o bundle usa o `RequestPackActivator`, que não
faz nada quando a aplicação é o `org.eclipse.equinox.p2.director` (log: `running inside the p2
director, 2Pack install deferred to the next server start`). Quem instala é sempre o boot.

**Atenção na primeira atualização para esta versão:** o director executa os bundles que já
estavam instalados. Se a instalação anterior ainda tinha o activator padrão, ele ainda pode
aplicar o 2Pack dentro do director uma última vez. Se `AD_Package_Imp` ganhou uma versão nova
logo depois do director, apague o registro do pacote e suba o servidor para o boot reaplicar tudo
(o 2Pack é idempotente):

```sql
DELETE FROM AD_Package_Imp_Detail WHERE AD_Package_Imp_ID IN (SELECT AD_Package_Imp_ID FROM AD_Package_Imp WHERE Name='org.riskora.request');
DELETE FROM AD_Package_Imp_Backup WHERE AD_Package_Imp_ID IN (SELECT AD_Package_Imp_ID FROM AD_Package_Imp WHERE Name='org.riskora.request');
DELETE FROM AD_Package_Imp WHERE Name='org.riskora.request';
```

Conferência rápida depois do boot: `SELECT proname FROM pg_proc WHERE proname LIKE 'rkr_request_%'`
deve trazer as duas funções.

## Mudança no dicionário do plugin

1. Fazer a mudança numa base de desenvolvimento (janela do dicionário ou SQL), com
   `EntityType='REQO'`, textos em inglês e tradução pt_BR.
2. Criar a definição do Pack Out da versão nova (modelo: `scripts/reqo-packout-definition-1.0.1.sql`
   — só o que mudou; uma pasta de menu arrasta os menus, janelas, forms e processos abaixo dela).
3. Pack Out logado como System (`Export Package`, formato XML). O arquivo sai em
   `/tmp/packout<AD_Package_Exp_ID>/org.riskora.request.zip`.
4. Copiar para `org.riskora.request/META-INF/2Pack_<versão nova>.zip` (versão maior que a
   última; não reescrever um 2Pack já instalado em produção).

## Validação de referência (13/12/2026)

Cópia de produção (`mht_1112`) sem nenhuma migration REQO + boot com o plugin (2Pack 1.0.0 e
1.0.1) comparada com a base que recebeu as migrations (`mht_1112_b`): dicionário REQO idêntico
registro a registro por UUID (elementos, referências e listas, tabelas e colunas, janelas,
abas e campos, forms, menus e posição na árvore, processo, 365 mensagens, traduções pt_BR,
índices e objetos de banco). Única diferença: `AD_Process.IsServerProcess` nulo em vez de `N`
(o Pack Out não exporta a coluna; nulo é tratado como `N`).

## Validação do activator (13/12/2026)

Na `mht_1112_c`, com o registro do pacote apagado e o índice `rkr_request_read_user_idx`
removido, rodou o director (`-uninstallIU`/`-installIU org.riskora.server.feature.feature.group`):

- **Com o bundle antigo instalado:** o activator padrão aplicou 1.0.0 e 1.0.1 dentro do director.
- **Com o `RequestPackActivator` instalado:** o director registrou o adiamento, sem nenhum
  `AD_Package_Imp` e sem índice.
- **Boot do servidor em seguida:** instalou 1.0.0 e 1.0.1 e recriou o índice e as duas funções.
