package org.riskora.request.ui.zk.form;

import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.adempiere.webui.apps.AEnv;
import org.compiere.model.MQuery;
import org.adempiere.webui.component.Messagebox;
import org.adempiere.webui.panel.ADForm;
import org.compiere.model.MAttachment;
import org.compiere.model.MAttachmentEntry;
import org.compiere.model.MGroup;
import org.compiere.model.MRefList;
import org.compiere.model.MRequest;
import org.compiere.model.MSysConfig;
import org.compiere.model.MRequestAction;
import org.compiere.model.MRequestCategory;
import org.compiere.model.MRequestType;
import org.compiere.model.MRequestUpdate;
import org.compiere.model.MRole;
import org.compiere.model.MStatus;
import org.compiere.model.MTable;

import org.compiere.model.MUser;
import org.compiere.model.X_R_Request;
import org.compiere.model.X_R_RequestUpdate;
import org.compiere.util.Trx;
import org.riskora.request.engine.ActionInput;
import org.riskora.request.i18n.RequestMsg;
import org.riskora.request.engine.OrchestratorEngine;
import org.riskora.request.model.MRequestEffect;
import org.riskora.request.model.MRequestTransition;
import org.riskora.request.model.X_RKR_Request_Effect;
import org.riskora.request.ui.zk.RequestUiStyles;
import org.riskora.request.service.OrchestratorService;
import org.riskora.request.service.RequestAccessService;
import org.riskora.request.service.RequestBoardConfig;
import org.riskora.request.service.RequestTaxonomyResolver;
import org.compiere.util.CLogger;
import org.compiere.util.DisplayType;
import org.compiere.util.Env;
import org.compiere.util.Msg;
import org.compiere.util.Util;
import org.zkoss.util.media.AMedia;
import org.zkoss.util.media.Media;
import org.zkoss.zk.ui.Component;
import org.zkoss.zk.ui.event.DropEvent;
import org.zkoss.zk.ui.event.Events;
import org.zkoss.zk.ui.event.UploadEvent;
import org.zkoss.zul.Borderlayout;
import org.zkoss.zul.Button;
import org.zkoss.zul.Checkbox;
import org.zkoss.zul.Center;
import org.zkoss.zul.Combobox;
import org.zkoss.zul.Comboitem;
import org.zkoss.zul.Datebox;
import org.zkoss.zul.Div;
import org.zkoss.zul.Filedownload;
import org.zkoss.zul.Html;
import org.zkoss.zul.Menuitem;
import org.zkoss.zul.Menupopup;
import org.zkoss.zul.Iframe;
import org.zkoss.zul.Hlayout;
import org.zkoss.zul.Label;
import org.zkoss.zul.North;
import org.zkoss.zul.Textbox;
import org.zkoss.zul.Vlayout;
import org.zkoss.zul.Window;
import org.zkoss.zul.West;

/**
 * Central de Solicitações — form ZK bespoke pra Todo/help-desk interno do time
 * Riskora sobre o {@code R_Request} nativo.
 *
 * <p>Master-detail: à esquerda a lista filtrável; à direita o detalhe editável,
 * a timeline de iterações ({@code R_RequestUpdate}) e os anexos — drag-and-drop
 * ({@link Dropupload}) + chips inline clicáveis, tanto na demanda quanto em cada
 * iteração. Persistência 100% via model — RequestProcessor de e-mail, fluxo de
 * status e auditoria seguem funcionando de graça.</p>
 *
 * <p><b>Combobox ZK gotcha</b>: {@code getSelectedItem()} lido depois (no Salvar)
 * fica stale — só confiável dentro do próprio onSelect. Por isso a leitura usa
 * {@code getValue()} (texto, que o ZK sincroniza sempre) revertido pra id via
 * mapas nome→id.</p>
 *
 * @author Murilo / Claude
 */
public class WRequestForm extends ADForm {

    private static final long serialVersionUID = 1L;
    private static final CLogger log = CLogger.getCLogger(WRequestForm.class);

    /** Fluxo de status (R_StatusCategory) da Central neste tenant — resolvido na abertura
     *  via {@link RequestQueryService#statusCategoryId()} (SysConfig / padrão do client). */
    private int statusCategoryId;

    /** Janela nativa "Request" (201) — alvo do zoom pra cobrir o que o form não expõe. */
    private static final int REQUEST_WINDOW_ID = 201;

    /** Janela nativa "Lead" (53153, core SFA — filtro IsSalesLead/IsVendorLead). AD_User tem
     *  a janela padrão "Usuário" (108); quando o vínculo genérico é um lead, o zoom vai pra cá. */
    private static final int LEAD_WINDOW_ID = 53153;

    /** Campos de cabeçalho rastreados no feed de atividade (log vem do R_RequestAction). */
    private static final String[] FEED_COLS = {
        "R_Status_ID", "SalesRep_ID", "AD_Role_ID", "R_Group_ID", "Priority",
        "ConfidentialType", "DateNextAction", "StartDate", "DateCompletePlan"
    };

    /** Estilo do grid "Mais detalhes" SEM o display — alternado por setAdvancedExpanded via
     *  display:none/grid. Pôr display:grid no setStyle + setVisible(false) não esconde: o ZK
     *  prefixa "display:none;" mas o "display:grid" vem depois na mesma inline e vence. */
    private static final String ADV_GRID_STYLE =
        "grid-template-columns:1fr 1fr; gap:12px 18px; margin-top:12px; border-top:1px dashed #E2E8F0; padding-top:14px;";

    /** Datas no formato do idioma da sessão (o form é criado por sessão). */
    private final SimpleDateFormat DF_DATE = DisplayType.getDateFormat(DisplayType.Date, Env.getLanguage(Env.getCtx()));
    private final SimpleDateFormat DF = new SimpleDateFormat(DF_DATE.toPattern() + " HH:mm");
    private static final int MAX_UPLOAD_KB = 102400; // 100 MB

    /**
     * Bridge de drag-and-drop pra ZK CE (que não tem o Dropupload do EE): ao soltar
     * arquivos no botão de upload, encaminha pro &lt;input type=file&gt; escondido do
     * ZK (que fica no span.z-upload logo após o botão) e dispara 'change' — o ZK
     * então faz o upload normal (dispara onUpload no servidor). Aplicado via
     * setWidgetListener("onBind", ...): roda no cliente quando o widget é montado.
     */
    private static final String DROP_WIRING =
        "var b=this.$n(); if(!b||b._rkWired) return; b._rkWired=1;"
      + "var sp=b.nextElementSibling; var inp=sp?sp.querySelector('input[type=file]'):null; if(!inp) return;"
      + "b.addEventListener('dragover',function(e){e.preventDefault();e.stopPropagation();b.style.outline='2px solid var(--reqo-color-primary, var(--zk-color-primary))';b.style.outlineOffset='-2px';});"
      + "b.addEventListener('dragleave',function(e){b.style.outline='';});"
      + "b.addEventListener('drop',function(e){e.preventDefault();e.stopPropagation();b.style.outline='';try{inp.files=e.dataTransfer.files;inp.dispatchEvent(new Event('change',{bubbles:true}));}catch(x){}});";

    /**
     * Ctrl+V de imagem + ARRASTAR-E-SOLTAR no container (onBind). Captura imagens do
     * clipboard E arquivos soltos, e os encaminha pro &lt;input type=file&gt; escondido
     * do botão Anexar daquele container (ZK sobe via onUpload). O input é resolvido no
     * MOMENTO do uso (não no bind) — robusto a elementos renderizados lazy / escondidos.
     * Usado no composer de atualização E no scroll do detalhe (campo Descrição da criação).
     * Dragover pinta um contorno tracejado = a "área de arraste".
     */
    private static final String PASTE_WIRING =
        "var c=this.$n(); if(!c||c._rkPasteWired) return; c._rkPasteWired=1;"
      + "function _inp(){ return c.querySelector('input[type=file]'); }"
      + "function _feed(files){ var inp=_inp(); if(!inp||!files||!files.length) return;"
      + "  try{ var dt=new DataTransfer();"
      + "    for(var j=0;j<files.length;j++){ var g=files[j]; var ext=((g.type||'').split('/')[1]||'png');"
      + "      var nm=(g.name&&g.name!=='image.png')?g.name:('pasted-'+Date.now()+'.'+ext);"
      + "      dt.items.add(new File([g],nm,{type:g.type})); }"
      + "    inp.files=dt.files; inp.dispatchEvent(new Event('change',{bubbles:true})); }catch(x){} }"
      + "c.addEventListener('paste',function(e){"
      + "  var it=(e.clipboardData||{}).items||[]; var imgs=[];"
      + "  for(var i=0;i<it.length;i++){ if(it[i].kind==='file' && it[i].type.indexOf('image')===0){ var f=it[i].getAsFile(); if(f) imgs.push(f); } }"
      + "  if(!imgs.length) return; e.preventDefault(); _feed(imgs);"
      + "});"
      + "c.addEventListener('dragover',function(e){e.preventDefault();e.stopPropagation();c.style.outline='2px dashed var(--reqo-color-primary, var(--zk-color-primary))';c.style.outlineOffset='-3px';});"
      + "c.addEventListener('dragleave',function(e){ if(e.target===c) c.style.outline=''; });"
      + "c.addEventListener('drop',function(e){e.preventDefault();e.stopPropagation();c.style.outline='';"
      + "  if(e.dataTransfer && e.dataTransfer.files && e.dataTransfer.files.length) _feed(e.dataTransfer.files); });";

    // ---- lookups (carregados 1x) ----
    private final List<int[]> types = new ArrayList<>();      // [id]
    private final Map<Integer, String> typeName = new HashMap<>();
    private final Map<Integer, String> typeColor = new HashMap<>();   // cor do tipo (ContentColor→Header), acento do card
    private final Map<Integer, String> statusName = new HashMap<>();
    private final Map<Integer, Boolean> statusIsOpen = new HashMap<>(); // id → IsOpen (indicador "não lido")
    private final Map<Integer, Boolean> statusIsClosed = new HashMap<>(); // id → IsClosed (coluna de fechamento no kanban)
    private final Map<Integer, String> userName = new HashMap<>();
    // reverse maps nome→id (ver gotcha acima)
    private final Map<String, Integer> typeByName = new HashMap<>();
    private final Map<String, Integer> statusByName = new HashMap<>();
    private final Map<String, Integer> categoryByName = new HashMap<>();
    private final Map<String, Integer> ownerByName = new HashMap<>();
    private final Map<String, String> priorityByLabel = new HashMap<>();
    // lookups dos campos de estado estendidos
    private final Map<Integer, String> roleName = new HashMap<>();
    private final Map<String, Integer> roleByName = new HashMap<>();
    private final Map<Integer, String> groupName = new HashMap<>();
    private final Map<String, Integer> groupByName = new HashMap<>();
    private final Map<String, String> confidentialLabelByValue = new HashMap<>();
    private final Map<String, String> confidentialValueByLabel = new HashMap<>();

    // ---- estado ----
    private static final int[] ZERO_ACTIVITY = { 0, 0 }; // {iterações, relacionadas} — fallback imutável
    /** Ícone SVG monocromático "balão de conversa" pra coluna Atividade (emoji não renderiza aqui). */
    private static final String SVG_COMMENT = "<svg viewBox=\"0 0 16 16\" width=\"12\" height=\"12\" fill=\"none\" "
            + "stroke=\"#94A3B8\" stroke-width=\"1.4\" stroke-linejoin=\"round\" style=\"vertical-align:-1px\">"
            + "<path d=\"M2.5 3.3h11v7h-6l-3 2.4v-2.4h-2z\"/></svg>";
    /** Ícone SVG monocromático "ramo/sub-item" pra relacionadas na coluna Atividade. */
    private static final String SVG_BRANCH = "<svg viewBox=\"0 0 16 16\" width=\"12\" height=\"12\" fill=\"none\" "
            + "stroke=\"#94A3B8\" stroke-width=\"1.4\" stroke-linecap=\"round\" stroke-linejoin=\"round\" style=\"vertical-align:-1px\">"
            + "<path d=\"M5 2.5v6.5h6\"/><path d=\"M8.5 6.5L11.5 9l-3 2.5\"/></svg>";
    private int currentRequestId = 0; // 0 = nova demanda
    /** Anexos da nova nota, retidos em memória até o Adicionar criar o R_RequestUpdate. */
    private final List<Media> pendingNoteMedia = new ArrayList<>();

    // ---- UI refs ----
    private Textbox searchInput;
    private Combobox filterStatus;
    private Combobox filterType;
    private Combobox scopeFilter;     // Minhas / Acompanhando / Todas (Todas só pra admin)
    private int scopeMode = 0;        // 0=Minhas (is_mine) · 1=Acompanhando (touched_me) · 2=Todas (admin)
    private boolean currentCanInteract = true; // participante da solicitação aberta (gate do composer)
    private Checkbox showClosedChk;
    // Lista em cards (substituiu o Listbox-tabela): container rolável + modelo
    // de apoio (navegador ◀▶) + mapa id→row (highlight/negrito sem Listbox).
    private Vlayout listContainer;
    private final List<MRequest> listModel = new ArrayList<>();
    private final Map<Integer, Div> rowByRequestId = new HashMap<>();

    private Label detailNo;
    private Textbox summaryBox;
    private Combobox typeCombo;
    private Combobox categoryCombo;
    private Combobox statusCombo;
    private Combobox priorityCombo;
    private Combobox ownerCombo;
    private Textbox titleBox;
    private Datebox dateNextActionBox;
    private Datebox startDateBox;
    private Datebox dateCompletePlanBox;
    private Combobox confidentialCombo;
    private Combobox roleCombo;
    private Combobox groupCombo;
    private Div advancedPanel;
    private Label advancedToggle;
    private boolean advancedExpanded = false;
    private Combobox noteConfidentialCombo;
    private Div attachSection;
    private Div reqAttachChips;
    private Vlayout iterationsBox;
    private Div noteComposer;
    private Textbox noteInput;
    private Button noteUpload;
    private Div notePendingChips;
    private Button btnSave;
    // pivot Lista ⇄ Kanban
    private West westRegion;
    private Div host;         // container do detalhe + board (reparenteia o detailWrap pro popup do kanban)
    private Div detailWrap;
    private Div detailScroll;
    private Div kanbanBoard;
    private Window detailPopup; // quando != null, o detalhe está num popup modal sobre o kanban
    private Div segLista;
    private Div segKanban;
    private boolean kanbanMode = false;
    private boolean listCollapsed = false; // esconder a lista no modo form (ganha espaço pro detalhe)
    private Div listToggle;
    // view/edit + anexos da demanda (só na criação)
    private boolean editMode = false;
    private final List<Media> pendingReqMedia = new ArrayList<>();
    private Button reqUpload;
    private Button btnCancel;
    private Div summaryView;
    private Div formPanel;
    private boolean canZoom = false;

    @Override
    protected void initForm() {
        setTitle(RequestMsg.get("REQO_RequestCenter"));
        setSizable(true);
        setMaximizable(true);
        setWidth("100%");
        setHeight("100%");

        statusCategoryId = RequestQueryService.statusCategoryId();
        if (statusCategoryId <= 0) {
            // iDempiere limpo / tenant sem fluxo: não há o que listar — orienta em vez de abrir vazio.
            Label msg = new Label(RequestMsg.get("REQO_NoStatusFlowConfigured",
                    RequestBoardConfig.SYSCONFIG_STATUSCATEGORY));
            msg.setStyle("display:block; padding:24px; font-size:14px; color:#475569;");
            appendChild(msg);
            return;
        }

        Boolean wa = MRole.getDefault().getWindowAccess(REQUEST_WINDOW_ID);
        canZoom = (wa != null);
        loadLookups();
        appendChild(buildLayout());
        reloadList();
        clearDetail(); // começa em modo "nenhuma selecionada"
    }

    // =========================================================================
    // Lookups
    // =========================================================================
    private void loadLookups() {
        List<MRequestType> ts = RequestQueryService.requestTypes();
        for (MRequestType t : ts) {
            types.add(new int[]{ t.getR_RequestType_ID() });
            typeName.put(t.getR_RequestType_ID(), t.getName());
            typeByName.put(t.getName(), t.getR_RequestType_ID());
            String cc = t.getContentColor();
            if (Util.isEmpty(cc, true)) cc = t.getHeaderColor();
            if (!Util.isEmpty(cc, true)) typeColor.put(t.getR_RequestType_ID(), cc.trim());
        }
        for (MStatus s : statuses()) {
            statusName.put(s.getR_Status_ID(), s.getName());
            statusByName.put(s.getName(), s.getR_Status_ID());
            statusIsOpen.put(s.getR_Status_ID(), Boolean.valueOf(s.isOpen()));
            statusIsClosed.put(s.getR_Status_ID(), Boolean.valueOf(s.get_ValueAsBoolean("IsClosed")));
        }
        // confidencialidade (AD_Reference 340)
        confidentialLabelByValue.put("A", RequestMsg.get("REQO_ConfidentialPublic"));
        confidentialLabelByValue.put("C", RequestMsg.get("REQO_ConfidentialPartner"));
        confidentialLabelByValue.put("I", RequestMsg.get("REQO_ConfidentialInternal"));
        for (Map.Entry<String, String> e : confidentialLabelByValue.entrySet())
            confidentialValueByLabel.put(e.getValue(), e.getKey());
        // papéis e grupos (campos de estado estendidos)
        int clientId = Env.getAD_Client_ID(Env.getCtx());
        for (MRole ro : RequestQueryService.roles(clientId)) {
            roleName.put(ro.getAD_Role_ID(), ro.getName());
            roleByName.put(ro.getName(), ro.getAD_Role_ID());
        }
        for (MGroup g : RequestQueryService.groups(clientId)) {
            groupName.put(g.getR_Group_ID(), g.getName());
            groupByName.put(g.getName(), g.getR_Group_ID());
        }
    }

    private List<MStatus> statuses() {
        return RequestQueryService.statuses();
    }

    private List<MRequestCategory> categories() {
        List<MRequestCategory> cs = RequestQueryService.categories(Env.getAD_Client_ID(Env.getCtx()));
        for (MRequestCategory c : cs) categoryByName.put(c.getName(), c.getR_Category_ID());
        return cs;
    }

    private List<MUser> owners() {
        List<MUser> us = RequestQueryService.owners(Env.getAD_Client_ID(Env.getCtx()));
        for (MUser u : us) { userName.put(u.getAD_User_ID(), u.getName()); ownerByName.put(u.getName(), u.getAD_User_ID()); }
        return us;
    }

    // =========================================================================
    // Layout
    // =========================================================================
    private Borderlayout buildLayout() {
        Borderlayout layout = new Borderlayout();
        layout.setWidth("100%");
        layout.setHeight("100%");
        layout.setStyle("background:#F1F5F9;");

        North north = new North();
        north.setBorder("none");
        // o .z-north-body do tema tem padding:16px → 32px de folga em volta da toolbar (o
        // "espaçamento entre a barra e o conteúdo"). Zera só pra ESTE North via sclass escopado.
        // (o <style> vai DENTRO do bar — North aceita só UM filho; o CSS é scoped por seletor.)
        north.setSclass("rkr-req-north");
        north.appendChild(buildToolbar());
        layout.appendChild(north);

        westRegion = new West();
        westRegion.setSize("42%");
        westRegion.setMinsize(360);
        westRegion.setSplittable(true);
        westRegion.setCollapsible(false);
        westRegion.setBorder("none");
        westRegion.setStyle("background:#FFFFFF; border-right:1px solid #E2E8F0;");
        westRegion.appendChild(buildListPanel());
        layout.appendChild(westRegion);

        Center center = new Center();
        center.setBorder("none");
        // vflex dá ao host altura em PIXELS (via ZK) — sem isso, height:100% não
        // resolve e o detailScroll (flex:1 overflow:auto) cresce com o conteúdo em
        // vez de rolar, empurrando o compositor pra fora da tela.
        host = new Div();
        host.setVflex("1");
        host.setHflex("1");
        // Lista: coluna flex [conteúdo rolável | compositor fixo no rodapé]
        detailWrap = new Div();
        detailWrap.setStyle("height:100%; max-width:900px; display:flex; flex-direction:column;");
        detailScroll = buildDetailPanel();
        detailWrap.appendChild(detailScroll);
        detailWrap.appendChild(buildComposer());
        host.appendChild(detailWrap);
        // Kanban: board full-width com scroll próprio
        kanbanBoard = new Div();
        kanbanBoard.setVisible(false);
        kanbanBoard.setStyle("height:100%; overflow:auto; padding:16px; box-sizing:border-box;");
        host.appendChild(kanbanBoard);
        center.appendChild(host);
        layout.appendChild(center);
        return layout;
    }

    /** Botão-ícone quadrado da toolbar (Atualizar / Esconder lista): compacto, flex:none. */
    private static final String ICON_BTN =
            "display:inline-flex; align-items:center; justify-content:center; flex:none; "
            + "width:34px; height:34px; border:1px solid #CBD5E1; border-radius:8px; font-size:16px; "
            + "line-height:1; color:#475569; cursor:pointer; user-select:none; background:#FFFFFF;";

    private Div buildToolbar() {
        Div bar = new Div();
        // Mesma barra flutuante (card arredondado HEADER_BLOCK) da Central de Análises —
        // coerência de topo/espaçamento entre as duas centrais. Uma única linha sempre:
        // nowrap + overflow-x auto (rola em telas estreitas). Controles flex:none; só o espaçador cresce.
        bar.setStyle(RequestUiStyles.HEADER_BLOCK + " flex-wrap:nowrap; gap:8px; overflow-x:auto;");
        Div seg = new Div();
        seg.setStyle("display:inline-flex; flex:none; background:#F1F5F9; border-radius:9px; padding:3px; gap:2px;");
        segLista = segBtn(RequestMsg.get("REQO_ViewList"), () -> setView(false));
        segKanban = segBtn("Kanban", () -> setView(true));
        seg.appendChild(segLista);
        seg.appendChild(segKanban);
        bar.appendChild(seg);

        listToggle = new Div();
        listToggle.setStyle(ICON_BTN);
        listToggle.addEventListener(Events.ON_CLICK, e -> toggleList());
        bar.appendChild(listToggle);
        styleListToggle();

        // recarregar a vista atual (lista OU kanban) do banco — útil quando outra sessão mexeu
        Div refreshBtn = new Div();
        refreshBtn.setStyle(ICON_BTN);
        refreshBtn.setTooltiptext(RequestMsg.get("REQO_RefreshTooltip"));
        refreshBtn.appendChild(new Label("↻"));
        refreshBtn.addEventListener(Events.ON_CLICK, e -> {
            refreshCurrentView();
            if (currentRequestId > 0) onSelectRequest(currentRequestId); // detalhe também
        });
        bar.appendChild(refreshBtn);

        // filtros compartilhados (valem pra Lista E Kanban)
        searchInput = new Textbox();
        searchInput.setPlaceholder(RequestMsg.get("REQO_SearchPlaceholder"));
        searchInput.setStyle("width:150px; flex:none; padding:6px 10px; border:1px solid #CBD5E1; border-radius:8px;");
        searchInput.addEventListener(Events.ON_CHANGE, e -> refreshCurrentView());
        searchInput.addEventListener("onOK", e -> refreshCurrentView());
        bar.appendChild(searchInput);

        filterStatus = new Combobox();
        filterStatus.setStyle("width:150px; flex:none;");
        filterStatus.appendItem(RequestMsg.get("REQO_AllStatuses"));
        for (MStatus s : statuses()) filterStatus.appendItem(s.getName());
        filterStatus.setSelectedIndex(0);
        filterStatus.addEventListener(Events.ON_SELECT, e -> refreshCurrentView());
        bar.appendChild(filterStatus);

        filterType = new Combobox();
        filterType.setStyle("width:150px; flex:none;");
        filterType.appendItem(RequestMsg.get("REQO_AllTypes"));
        for (int[] t : types) filterType.appendItem(typeName.get(t[0]));
        filterType.setSelectedIndex(0);
        filterType.addEventListener(Events.ON_SELECT, e -> refreshCurrentView());
        bar.appendChild(filterType);

        // escopo: "Minhas" (participante atual) e "Acompanhando" (toquei no histórico) pra todos;
        // "Todas" (vê tudo) só pra admin interno. Combo sempre visível (antes só admin tinha).
        boolean scopeAdmin = RequestAccessService.get().isAdmin(Env.getCtx());
        scopeFilter = new Combobox();
        scopeFilter.setStyle("width:130px; flex:none;");
        scopeFilter.appendItem(RequestMsg.get("REQO_ScopeMine"));       // index 0 → rkr_request_is_mine
        scopeFilter.appendItem(RequestMsg.get("REQO_ScopeFollowing")); // index 1 → rkr_request_touched_me
        if (scopeAdmin) scopeFilter.appendItem(RequestMsg.get("REQO_ScopeAll")); // index 2 → sem filtro de escopo
        scopeFilter.setSelectedIndex(0);
        scopeFilter.addEventListener(Events.ON_SELECT, e -> {
            scopeMode = scopeFilter.getSelectedIndex();
            refreshCurrentView();
        });
        bar.appendChild(scopeFilter);

        showClosedChk = new Checkbox(RequestMsg.get("REQO_ShowClosed"));
        showClosedChk.setStyle("flex:none; white-space:nowrap; font-size:13px; color:#475569; margin-left:2px;");
        showClosedChk.setTooltiptext(RequestMsg.get("REQO_ShowClosedTooltip"));
        showClosedChk.addEventListener(Events.ON_CHECK, e -> refreshCurrentView());
        bar.appendChild(showClosedChk);

        Div sp = new Div(); sp.setStyle("flex:1 1 auto; min-width:8px;"); bar.appendChild(sp);
        Button nova = new Button(RequestMsg.get("REQO_NewButton"));
        nova.setTooltiptext(RequestMsg.get("REQO_NewRequestTooltip"));
        // "+ Nova" da FONTE ÚNICA compartilhada com a Central de Análises (mesmo estilo nas duas).
        nova.setStyle(RequestUiStyles.TOPBAR_ACTION_SECONDARY
                + " flex:none; white-space:nowrap;");
        nova.addEventListener(Events.ON_CLICK, e -> { setView(false); onNew(); });
        bar.appendChild(nova);
        // Mantém o padding:16px do .z-north-body do tema (folga barra↔conteúdo) — a barra é um
        // card flutuante (HEADER_BLOCK), igual à Central de Análises. Sem zerar como antes.
        styleToggle();
        return bar;
    }

    private void refreshCurrentView() {
        if (kanbanMode) renderKanban(); else reloadList();
    }

    /** Navegação interna do detalhe (relacionadas/breadcrumb/nav/banner): no popup do kanban só
     *  re-renderiza o detalhe no próprio popup; na lista, mostra a lista e seleciona a linha. */
    private void navigateTo(int id) {
        if (detailPopup != null) { onSelectRequest(id); return; }
        setView(false);
        selectListRow(id);
        onSelectRequest(id);
    }

    /** Abre o detalhe num POPUP modal reaproveitando o detailWrap (clique num card do kanban).
     *  Ao fechar devolve o detailWrap pro pane e atualiza o board. */
    private void openDetailPopup(int id) {
        if (detailWrap == null || detailPopup != null) { onSelectRequest(id); return; }
        Window dlg = new Window();
        detailPopup = dlg;
        dlg.setTitle(Msg.getElement(Env.getCtx(), "R_Request_ID"));
        dlg.setWidth("920px");
        dlg.setHeight("86%");
        dlg.setBorder("normal");
        dlg.setClosable(true);
        dlg.setSizable(true);
        dlg.setContentStyle("padding:0; background:#FFFFFF;");
        detailWrap.setVisible(true);
        // altura DEFINIDA em vh (não %/flex): sem isso o detailScroll (flex:1 overflow:auto) não
        // ganha altura limitada dentro do modal → não rola internamente → a barra sticky não gruda.
        detailWrap.setStyle("height:calc(86vh - 46px); max-width:none; display:flex; flex-direction:column;");
        dlg.appendChild(detailWrap);
        dlg.addEventListener(Events.ON_CLOSE, e -> restoreDetailFromPopup());
        onSelectRequest(id);
        dlg.setPage(getPage());
        dlg.doModal();
    }

    /** Devolve o detailWrap do popup pro pane e restaura o modo kanban (board atualizado). */
    private void restoreDetailFromPopup() {
        Window p = detailPopup;
        detailPopup = null;
        if (detailWrap != null && host != null)
            host.insertBefore(detailWrap, kanbanBoard); // volta pro pane, antes do board
        if (p != null) p.detach();
        setView(true); // kanbanMode + west escondida + detailWrap display:none + board + renderKanban
    }

    private void appendFilters(StringBuilder where, List<Object> params) {
        // escopo: 0=Minhas (is_mine) · 1=Acompanhando (touched_me) · 2=Todas (admin, sem filtro).
        // Mesmas funções SQL que alimentam a aba nativa e o badge (nome é literal controlado).
        if (scopeMode == 0 || scopeMode == 1) {
            String fn = scopeMode == 1 ? "rkr_request_touched_me" : "rkr_request_is_mine";
            where.append(" AND ").append(fn).append("(R_Request.R_Request_ID, ?, ?)='Y'");
            params.add(Integer.valueOf(Env.getAD_User_ID(Env.getCtx())));
            params.add(Integer.valueOf(Env.getAD_Role_ID(Env.getCtx())));
        }
        int fSt = statusByName.getOrDefault(valOf(filterStatus), 0);
        if (fSt > 0) {
            where.append(" AND R_Status_ID=?"); params.add(Integer.valueOf(fSt));
        } else if (showClosedChk == null || !showClosedChk.isChecked()) {
            // Esconde encerradas (IsClosed='Y') por padrão — salvo filtro de status explícito.
            where.append(" AND R_Status_ID NOT IN (SELECT R_Status_ID FROM R_Status WHERE IsClosed='Y')");
        }
        int fTy = typeByName.getOrDefault(valOf(filterType), 0);
        if (fTy > 0) { where.append(" AND R_RequestType_ID=?"); params.add(Integer.valueOf(fTy)); }
        String term = searchInput != null ? searchInput.getValue() : null;
        if (!Util.isEmpty(term, true)) {
            where.append(" AND (UPPER(Summary) LIKE ? OR UPPER(DocumentNo) LIKE ?)");
            String like = "%" + term.trim().toUpperCase() + "%";
            params.add(like); params.add(like);
        }
    }

    private void setView(boolean kanban) {
        kanbanMode = kanban;
        updateWestVisibility();
        if (kanbanBoard != null) kanbanBoard.setVisible(kanban);
        // Esconder o detailWrap via display:none (não setVisible): após o popup reparentear o
        // detailWrap, o setVisible(false) não vence o "display:flex" da string. Em modo Lista o
        // applyDetailWidth reescreve o style com display:flex (mostra).
        if (detailWrap != null && kanban) detailWrap.setStyle("display:none;");
        styleToggle();
        styleListToggle();
        applyDetailWidth(); // em Lista seta height/max-width/display:flex; em kanban early-return
        if (kanban) renderKanban();
    }

    /** West visível só em modo Lista E com a lista não-colapsada. */
    private void updateWestVisibility() {
        if (westRegion != null) westRegion.setVisible(!kanbanMode && !listCollapsed);
    }

    /** Mostra/esconde a lista no modo form — detalhe ganha o espaço. */
    private void toggleList() {
        listCollapsed = !listCollapsed;
        updateWestVisibility();
        styleListToggle();
        applyDetailWidth();
    }

    /** Rótulo/visibilidade do botão de esconder a lista (só no modo Lista). */
    private void styleListToggle() {
        if (listToggle == null) return;
        listToggle.setVisible(!kanbanMode);
        listToggle.getChildren().clear();
        listToggle.appendChild(new Label(listCollapsed ? "»" : "«"));
        listToggle.setTooltiptext(listCollapsed ? RequestMsg.get("REQO_ShowListTooltip")
                : RequestMsg.get("REQO_HideListTooltip"));
    }

    /** Centra o detalhe (equilibra o espaço) quando a lista está escondida. */
    private void applyDetailWidth() {
        if (detailWrap == null) return;
        // Em modo kanban o detailWrap fica escondido (setVisible(false) em setView). NÃO re-setar
        // o style aqui — o "display:flex" sobrescreveria o display:none e o detailWrap voltaria,
        // espremendo o kanbanBoard pra altura 0 (bug: kanban não aparecia).
        if (kanbanMode) return;
        String m = listCollapsed ? "margin:0 auto;" : "margin:0;";
        detailWrap.setStyle("height:100%; max-width:900px; " + m + " display:flex; flex-direction:column;");
    }

    private Div segBtn(String text, Runnable action) {
        Div d = new Div();
        d.appendChild(new Label(text));
        d.addEventListener(Events.ON_CLICK, e -> action.run());
        return d;
    }

    private void styleToggle() {
        String base = "padding:6px 20px; border-radius:7px; font-size:13px; font-weight:600; cursor:pointer; "
                + "text-align:center; user-select:none;";
        String on = base + "background:#FFFFFF; color:#0F172A; box-shadow:0 1px 2px rgba(15,23,42,.14);";
        String off = base + "background:transparent; color:#64748B;";
        if (segLista != null) segLista.setStyle(kanbanMode ? off : on);
        if (segKanban != null) segKanban.setStyle(kanbanMode ? on : off);
    }

    // =========================================================================
    // Kanban (colunas por status, drag-and-drop = muda status)
    // =========================================================================
    private void renderKanban() {
        if (kanbanBoard == null) return;
        kanbanBoard.getChildren().clear();
        Div boardRow = new Div();
        boardRow.setStyle("display:flex; gap:12px; align-items:flex-start; overflow-x:auto; padding-bottom:8px;");
        kanbanBoard.appendChild(boardRow);

        StringBuilder kw = new StringBuilder(
                "R_Status_ID IN (SELECT R_Status_ID FROM R_Status WHERE R_StatusCategory_ID=?)");
        List<Object> kp = new ArrayList<>();
        kp.add(Integer.valueOf(statusCategoryId));
        appendFilters(kw, kp);
        List<MRequest> all = RequestQueryService.searchRequests(kw.toString(), kp, "Created DESC");
        Map<Integer, List<MRequest>> byStatus = new HashMap<>();
        for (MRequest r : all) byStatus.computeIfAbsent(r.getR_Status_ID(), k -> new ArrayList<>()).add(r);

        // "Mostrar encerradas" off (e sem filtro de status explícito) → esconde as colunas de
        // status de fechamento; as demais redistribuem o espaço (flex:1 1 0).
        int fSt = statusByName.getOrDefault(valOf(filterStatus), 0);
        boolean hideClosed = fSt <= 0 && (showClosedChk == null || !showClosedChk.isChecked());

        for (MStatus s : statuses()) {
            final int statusId = s.getR_Status_ID();
            if (hideClosed && Boolean.TRUE.equals(statusIsClosed.get(statusId))) continue;
            List<MRequest> col = byStatus.getOrDefault(statusId, new ArrayList<>());
            Div column = new Div();
            column.setStyle("flex:1 1 0; min-width:160px; background:#F8FAFC; border-radius:12px; "
                    + "border-top:3px solid " + statusColor(s) + "; padding:12px; min-height:100px; outline:none;");
            column.setDroppable("true");
            column.addEventListener(Events.ON_DROP, (DropEvent de) -> {
                Component dragged = de.getDragged();
                Object rid = dragged != null ? dragged.getAttribute("reqId") : null;
                if (rid instanceof Integer) { changeStatusTo((Integer) rid, statusId); renderKanban(); }
            });
            Div hd = new Div();
            hd.setStyle("display:flex; align-items:center; gap:8px; margin-bottom:12px;");
            Div dot = new Div();
            dot.setStyle("width:8px; height:8px; border-radius:50%; flex:none; background:" + statusColor(s) + ";");
            hd.appendChild(dot);
            Label nm = new Label(s.getName());
            nm.setStyle("flex:1; font-size:12px; font-weight:700; color:#334155;");
            hd.appendChild(nm);
            Label cnt = new Label(String.valueOf(col.size()));
            cnt.setStyle("font-size:11px; font-weight:700; color:#64748B; background:#E2E8F0; "
                    + "border-radius:999px; padding:1px 9px;");
            hd.appendChild(cnt);
            column.appendChild(hd);
            Div cards = new Div();
            cards.setStyle("display:flex; flex-direction:column; gap:8px; min-height:40px;");
            for (MRequest r : col) cards.appendChild(buildKanbanCard(r));
            column.appendChild(cards);
            boardRow.appendChild(column);
        }
    }

    private Div buildKanbanCard(MRequest r) {
        Div card = new Div();
        card.setAttribute("reqId", Integer.valueOf(r.getR_Request_ID()));
        card.setDraggable("true");
        String tc = typeColorOf(r.getR_RequestType_ID());
        card.setStyle("background:#FFFFFF; border:1px solid #E2E8F0; border-top:3px solid " + tc + "; "
                + "border-radius:10px; padding:10px 12px; box-shadow:0 1px 3px rgba(15,23,42,.08); cursor:grab;");
        final int cid = r.getR_Request_ID();
        card.addEventListener(Events.ON_CLICK, e -> openDetailPopup(cid)); // kanban: detalhe em popup modal

        // card configurável por tipo/categoria/grupo (FreeMarker); senão, card padrão
        String tpl = resolveCardTemplate(r);
        if (!Util.isEmpty(tpl, true)) {
            String html = renderCardTemplate(r, tpl, tc);
            if (html != null) { card.appendChild(new Html(html)); return card; }
        }
        buildDefaultCardContent(card, r, tc);
        return card;
    }

    /** Conteúdo padrão do card (quando não há template FreeMarker configurado). */
    private void buildDefaultCardContent(Div card, MRequest r, String tc) {
        // eyebrow: TIPO · #nº (na cor do tipo)
        Label eye = new Label(typeName.getOrDefault(r.getR_RequestType_ID(), "").toUpperCase() + "  ·  #" + r.getDocumentNo());
        eye.setStyle("display:block; font-size:10px; font-weight:800; color:" + tc + "; letter-spacing:.4px; margin-bottom:4px;");
        card.appendChild(eye);

        // título + resumo curto
        String sum = nz(r.getSummary(), "");
        String title = r.get_ValueAsString("Title");
        if (!Util.isEmpty(title, true)) {
            Label head = new Label(title.trim());
            head.setStyle("display:block; font-size:13px; font-weight:700; color:#0F172A; line-height:1.3; word-break:break-word;");
            card.appendChild(head);
            if (!sum.isEmpty()) {
                Label body = new Label(ellip(sum, 70));
                body.setStyle("display:block; font-size:11.5px; color:#94A3B8; margin-top:2px; line-height:1.3;");
                card.appendChild(body);
            }
        } else {
            Label head = new Label(ellip(sum, 90));
            head.setStyle("display:block; font-size:13px; font-weight:600; color:#0F172A; line-height:1.35;");
            card.appendChild(head);
        }

        // chips: (• não-lido discreto) · prioridade · prazo (vermelho se atrasado) · subdemandas
        Div tags = new Div();
        tags.setStyle("display:flex; flex-wrap:wrap; gap:5px; align-items:center; margin-top:8px;");
        int novas = unreadUpdateCount(r.getR_Request_ID(), Env.getAD_User_ID(Env.getCtx()));
        if (novas > 0) {
            Div dot = new Div();
            dot.setStyle("width:7px; height:7px; border-radius:50%; flex:none; background:#64748B;");
            dot.setTooltiptext(novas == 1 ? RequestMsg.get("REQO_UnreadOne")
                    : RequestMsg.get("REQO_UnreadMany", novas));
            tags.appendChild(dot);
        }
        tags.appendChild(priorityPill(r.getPriority()));
        if (r.getDateNextAction() != null) tags.appendChild(nextActionPill(r.getDateNextAction()));
        int kids = childCount(r.getR_Request_ID());
        if (kids > 0) tags.appendChild(pill("⑂ " + kids, "#F1F5F9", "#E2E8F0", "#64748B"));
        card.appendChild(tags);

        // rodapé: responsável (avatar + nome)
        int ownerId = r.getSalesRep_ID();
        if (ownerId > 0) {
            Div foot = new Div();
            foot.setStyle("display:flex; align-items:center; gap:6px; margin-top:9px; padding-top:8px; border-top:1px solid #F1F5F9;");
            String owner = userName.getOrDefault(ownerId, resolveUserName(ownerId));
            foot.appendChild(avatarSmall(owner));
            Label on = new Label(ownerId == Env.getAD_User_ID(Env.getCtx()) ? RequestMsg.get("REQO_You") : owner);
            on.setStyle("font-size:11px; font-weight:600; color:#64748B; overflow:hidden; text-overflow:ellipsis; white-space:nowrap;");
            foot.appendChild(on);
            card.appendChild(foot);
        }
    }

    /** Template de card por escopo (cascata grupo → categoria → tipo; null = usa o card padrão). */
    private String resolveCardTemplate(MRequest r) {
        return RequestQueryService.cardTemplate(r.getR_Group_ID(), r.getR_Category_ID(), r.getR_RequestType_ID());
    }

    /** Renderiza o template FreeMarker com o modelo do card; null se falhar (→ card padrão). */
    private String renderCardTemplate(MRequest r, String tpl, String tc) {
        try {
            Map<String, Object> m = new HashMap<>();
            m.put("doc", r.getDocumentNo());
            m.put("tipo", typeName.getOrDefault(r.getR_RequestType_ID(), ""));
            String title = r.get_ValueAsString("Title");
            m.put("titulo", Util.isEmpty(title, true) ? "" : title.trim());
            m.put("resumo", nz(r.getSummary(), ""));
            MStatus st = MStatus.get(Env.getCtx(), r.getR_Status_ID());
            m.put("status", st != null ? st.getName() : "");
            m.put("statusCor", st != null ? statusColor(st) : "#94A3B8");
            m.put("cor", tc);
            m.put("prioridade", priorityLabelOf(r.getPriority()));
            int oid = r.getSalesRep_ID();
            m.put("responsavel", oid > 0 ? userName.getOrDefault(oid, resolveUserName(oid)) : "");
            Timestamp na = r.getDateNextAction();
            m.put("prazo", na != null ? DF_DATE.format(na) : "");
            m.put("atrasado", isOverdue(na));
            int rel = childCount(r.getR_Request_ID());
            m.put("relacionadas", rel);                                              // total de relacionadas
            m.put("relacionadasPendentes", openChildCount(r.getR_Request_ID()));     // relacionadas ainda abertas (regra do card "pendente")
            m.put("numeroAnexos", attachmentCount(MRequest.Table_ID, r.getR_Request_ID())); // nº de anexos (peso/visual decidido no template)
            m.put("iteracoes", RequestQueryService.iterationCount(r.getR_Request_ID())); // total de iterações
            m.put("novas", unreadUpdateCount(r.getR_Request_ID(), Env.getAD_User_ID(Env.getCtx())));  // iterações não-vistas pelo usuário (caixa de e-mail)
            m.put("subdemandas", rel);                                               // alias deprecado (compat c/ templates antigos)
            return CardTemplateRenderer.render(tpl, m);
        } catch (Exception ex) {
            log.warning("Card template rendering failed (#" + r.getDocumentNo() + "): " + ex.getMessage());
            return null;
        }
    }

    /** Cor do tipo (ContentColor→HeaderColor) pro acento do card; cinza se não configurada. */
    private String typeColorOf(int typeId) {
        return typeColor.getOrDefault(typeId, "#CBD5E1");
    }

    /** Contagem de relacionadas (filhas) — query leve pro badge do card. */
    private int childCount(int reqId) {
        return RequestQueryService.childCount(reqId);
    }

    /** Contagem de relacionadas (filhas) em status ainda ABERTO — pro card (regra "pendente/cinza enquanto houver filha aberta"). */
    private int openChildCount(int reqId) {
        return RequestQueryService.openChildCount(reqId);
    }

    /** Iterações não-vistas pelo usuário (Created > z_LastReadDate do ledger, ou todas se nunca abriu) —
     *  pro card do kanban (per-card, como {@link #childCount}/{@link #attachmentCount}). Mesma semântica
     *  do badge "novas" da lista; sai do MESMO timestamp do ledger, sem tabela por-update. */
    private int unreadUpdateCount(int reqId, int userId) {
        return RequestQueryService.unreadUpdateCount(reqId, userId);
    }

    private String ellip(String s, int max) {
        if (s == null) return "";
        s = s.trim();
        return s.length() > max ? s.substring(0, max - 1) + "…" : s;
    }

    private Label pill(String text, String bg, String border, String fg) {
        Label l = new Label(text);
        l.setStyle("display:inline-block; padding:2px 8px; border-radius:999px; font-size:10px; font-weight:700; "
                + "background:" + bg + "; border:1px solid " + border + "; color:" + fg + ";");
        return l;
    }


    /** Tira o negrito de "não-lida" da linha da lista imediatamente (otimista; o ledger já foi gravado). */
    private void clearRowBold(int id) {
        Div row = rowByRequestId.get(Integer.valueOf(id));
        if (row == null) return;
        Object no = row.getAttribute("noLbl");
        Object ti = row.getAttribute("titleLbl");
        if (no instanceof Label) ((Label) no).setStyle("font-size:12px; font-weight:400; color:#1E293B;");
        if (ti instanceof Label) {
            String s = ((Label) ti).getStyle();
            if (s != null) ((Label) ti).setStyle(s.replace(" font-weight:700;", ""));
        }
    }

    /** Escape mínimo de HTML pra fragmentos renderizados via Html (meta da lista). */
    private String escapeHtml(String s) {
        if (s == null) return "";
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    /** Marca a solicitação como lida pelo usuário atual (upsert no ledger RKR_Request_Read). */
    private void markRead(int reqId) {
        RequestQueryService.markRead(reqId, Env.getAD_User_ID(Env.getCtx()));
    }

    /** Dentre os IDs dados, quais NÃO foram lidos pelo usuário. Uma query só (delegada ao serviço). */
    private Set<Integer> unreadIds(List<Integer> ids, int userId) {
        return RequestQueryService.unreadIds(ids, userId);
    }

    /** Contagens em lote pra lista: iterações + relacionadas por solicitação (delegado ao serviço). */
    private Map<Integer, int[]> activityCounts(List<Integer> ids) {
        return RequestQueryService.activityCounts(ids);
    }

    /** Fragmento HTML "ícone nº" (cinza) pra atividade (iterações/relacionadas). */
    private String activityStat(String svg, int n, String tip) {
        return "<span title=\"" + tip + "\" style=\"display:inline-flex;align-items:center;gap:3px;"
                + "color:#64748B;font-size:11px;font-weight:600;\">" + svg + n + "</span>";
    }

    private Label priorityPill(String prio) {
        String bg, bd, fg;
        if (X_R_Request.PRIORITY_Urgent.equals(prio)) { bg = "#FEE2E2"; bd = "#FCA5A5"; fg = "#B91C1C"; }
        else if (X_R_Request.PRIORITY_High.equals(prio)) { bg = "#FFEDD5"; bd = "#FDBA74"; fg = "#C2410C"; }
        else if (X_R_Request.PRIORITY_Low.equals(prio)) { bg = "#F1F5F9"; bd = "#CBD5E1"; fg = "#475569"; }
        else { bg = "#DBEAFE"; bd = "#93C5FD"; fg = "#1D4ED8"; }
        return pill(priorityLabelOf(prio), bg, bd, fg);
    }

    /** Pílula de "próxima ação" — vermelha quando a data já passou. */
    private Label nextActionPill(Timestamp ts) {
        boolean overdue = isOverdue(ts);
        String bg = overdue ? "#FEE2E2" : "#ECFDF5";
        String bd = overdue ? "#FCA5A5" : "#A7F3D0";
        String fg = overdue ? "#B91C1C" : "#047857";
        return pill(DF_DATE.format(ts), bg, bd, fg);
    }

    /** True se a data (só o dia) é anterior a hoje. */
    private boolean isOverdue(Timestamp ts) {
        if (ts == null) return false;
        java.util.Calendar c = java.util.Calendar.getInstance();
        c.set(java.util.Calendar.HOUR_OF_DAY, 0);
        c.set(java.util.Calendar.MINUTE, 0);
        c.set(java.util.Calendar.SECOND, 0);
        c.set(java.util.Calendar.MILLISECOND, 0);
        return ts.getTime() < c.getTimeInMillis();
    }

    /** Cor da barra lateral de prioridade na linha da lista (R_Request.Priority). */
    private String priorityColor(String prio) {
        if (X_R_Request.PRIORITY_Urgent.equals(prio)) return "#DC2626";   // vermelho
        if (X_R_Request.PRIORITY_High.equals(prio)) return "#EA580C";     // laranja
        if (X_R_Request.PRIORITY_Low.equals(prio)) return "#94A3B8";      // cinza
        if (X_R_Request.PRIORITY_Minor.equals(prio)) return "#CBD5E1";    // cinza claro
        return "#F59E0B";                                                 // âmbar (Média/default)
    }

    /** Paleta dos status sem cor própria, pela posição na categoria. */
    private static final String[] STATUS_PALETTE = { "#2563EB", "#D97706", "#7C3AED", "#EA580C", "#0E7490", "#DB2777", "#65A30D" };

    /**
     * Cor do status: R_Status.RKR_Color; senão a do fluxo padrão pelo Value; senão cinza no
     * status padrão, verde no fechado e a paleta pela posição nos demais.
     */
    private String statusColor(MStatus s) {
        if (s.get_ColumnIndex(RequestBoardConfig.COLUMNNAME_RKR_Color) >= 0) {
            String c = s.get_ValueAsString(RequestBoardConfig.COLUMNNAME_RKR_Color);
            if (c != null && c.matches("#[0-9A-Fa-f]{6}"))
                return c;
        }
        String c = RequestBoardConfig.defaultStatusColor(s.getValue());
        if (c != null)
            return c;
        if (s.isDefault())
            return "#94A3B8";
        if (s.isClosed())
            return "#16A34A";
        int idx = 0;
        for (MStatus o : statuses()) {
            if (o.getR_Status_ID() == s.getR_Status_ID())
                break;
            idx++;
        }
        return STATUS_PALETTE[idx % STATUS_PALETTE.length];
    }

    private void changeStatusTo(int reqId, int statusId) {
        try {
            MRequest r = new MRequest(Env.getCtx(), reqId, null);
            if (r.get_ID() != reqId) return;
            r.setR_Status_ID(statusId);
            r.saveEx();
            reloadList();
        } catch (Exception ex) {
            log.severe("Failed to move request: " + ex.getMessage());
            Messagebox.showDialog(RequestMsg.get("REQO_MoveFailed", ex.getMessage()), Msg.getMsg(Env.getCtx(), "Error"),
                    Messagebox.OK, Messagebox.ERROR);
        }
    }

    private Vlayout buildListPanel() {
        Vlayout panel = new Vlayout();
        panel.setVflex("1");
        panel.setSpacing("0");
        panel.setStyle("height:100%;");

        // Lista em cards clicáveis (não mais Listbox-tabela): borda-esquerda =
        // prioridade, pill = status, título ellipsado, meta (tipo + atividade).
        listContainer = new Vlayout();
        listContainer.setVflex("1");
        listContainer.setSpacing("0");
        listContainer.setStyle("overflow:auto; box-sizing:border-box;");
        panel.appendChild(listContainer);
        return panel;
    }

    private Div buildDetailPanel() {
        Div scroll = new Div();
        // scroll ÚNICO natural: resumo + detalhes + ações + iterações fluem juntos; composer fixo.
        scroll.setStyle("padding:14px 24px 10px 24px; box-sizing:border-box; flex:1; overflow:auto;");
        // Ctrl+V / arrastar no form da criação/edição → anexa na solicitação (acha o input do reqUpload)
        scroll.setWidgetListener("onBind", PASTE_WIRING);

        // ==== VIEW (resumo tipo "início da conversa") — populado em renderSummaryView ====
        summaryView = new Div();
        summaryView.setVisible(false);
        scroll.appendChild(summaryView);

        // ==== FORM (criar/editar) ====
        formPanel = new Div();
        detailNo = new Label(RequestMsg.get("REQO_NewRequest"));
        detailNo.setStyle("display:block; font-size:13px; font-weight:700; color:#64748B; letter-spacing:.5px;");
        formPanel.appendChild(detailNo);

        titleBox = new Textbox();
        titleBox.setPlaceholder(RequestMsg.get("REQO_TitleOptional"));
        titleBox.setStyle("width:100%; margin-top:8px; padding:9px 12px; border:1px solid #CBD5E1; "
                + "border-radius:10px; font-size:15px; font-weight:600; box-sizing:border-box;");
        formPanel.appendChild(titleBox);

        summaryBox = new Textbox();
        summaryBox.setMultiline(true);
        summaryBox.setRows(3);
        summaryBox.setPlaceholder(RequestMsg.get("REQO_DescribeRequest"));
        summaryBox.setStyle("width:100%; margin-top:8px; padding:10px 12px; border:1px solid #CBD5E1; "
                + "border-radius:10px; font-size:15px; box-sizing:border-box;");
        formPanel.appendChild(summaryBox);

        Div grid = new Div();
        grid.setStyle("display:grid; grid-template-columns:1fr 1fr; gap:12px 18px; margin-top:16px;");
        typeCombo = fieldCombo(grid, RequestMsg.get("REQO_Type"));
        categoryCombo = fieldCombo(grid, Msg.getElement(Env.getCtx(), "R_Category_ID"));
        statusCombo = fieldCombo(grid, Msg.getElement(Env.getCtx(), "R_Status_ID"));
        priorityCombo = fieldCombo(grid, Msg.getElement(Env.getCtx(), "Priority"));
        ownerCombo = fieldCombo(grid, RequestMsg.get("REQO_Responsible"), true); // ocupa a linha inteira (era meia, desperdiçava)
        formPanel.appendChild(grid);

        for (int[] t : types) typeCombo.appendItem(typeName.get(t[0]));
        for (MRequestCategory c : categories()) categoryCombo.appendItem(c.getName());
        for (MStatus s : statuses()) statusCombo.appendItem(s.getName());
        // rótulos da lista nativa de prioridade (AD_Reference 154), já traduzidos pelo core
        for (String p : new String[]{ X_R_Request.PRIORITY_Urgent, X_R_Request.PRIORITY_High,
                X_R_Request.PRIORITY_Medium, X_R_Request.PRIORITY_Low, X_R_Request.PRIORITY_Minor }) {
            String lbl = MRefList.getListName(Env.getCtx(), X_R_Request.PRIORITY_AD_Reference_ID, p);
            priorityCombo.appendItem(lbl); priorityByLabel.put(lbl, p);
        }
        for (MUser u : owners()) ownerCombo.appendItem(u.getName());

        formPanel.appendChild(buildAdvancedSection());

        // Cascata da taxonomia (Tipo → Categoria → Grupo) via RequestTaxonomyResolver.
        // Seleção programática (clearDetail/onSelectRequest) não dispara ON_SELECT → esses
        // caminhos chamam rebuild*Combo direto.
        typeCombo.addEventListener(Events.ON_SELECT, e -> onTypeChanged());
        categoryCombo.addEventListener(Events.ON_SELECT, e -> onCategoryChanged());

        Hlayout actions = new Hlayout();
        actions.setSpacing("10px");
        actions.setStyle("margin-top:18px;");
        btnSave = new Button(RequestMsg.get("REQO_Save"));
        btnSave.setStyle("background:#0F172A; color:#FFFFFF; border:none; border-radius:8px; "
                + "padding:8px 20px; font-weight:600; cursor:pointer;");
        btnSave.addEventListener(Events.ON_CLICK, e -> onSave());
        actions.appendChild(btnSave);
        btnCancel = new Button(RequestMsg.get("REQO_Cancel"));
        btnCancel.setStyle("background:#FFFFFF; color:#0F172A; border:1px solid #CBD5E1; border-radius:8px; "
                + "padding:8px 18px; font-weight:600; cursor:pointer;");
        btnCancel.addEventListener(Events.ON_CLICK, e -> onCancelEdit());
        actions.appendChild(btnCancel);
        formPanel.appendChild(actions);
        scroll.appendChild(formPanel);

        // ---- Anexos (só anexa à demanda na criação; depois vai pra iteração) ----
        attachSection = new Div();
        attachSection.setStyle("margin-top:16px; border-top:1px solid #E2E8F0; padding-top:12px;");
        Label axLbl = new Label(RequestMsg.get("REQO_Attachments"));
        axLbl.setStyle("display:block; font-size:13px; font-weight:700; color:#0F172A; margin-bottom:8px;");
        attachSection.appendChild(axLbl);
        reqUpload = new Button(RequestMsg.get("REQO_DropFilesHere"));
        reqUpload.setUpload("true,multiple=true,maxsize=" + MAX_UPLOAD_KB);
        reqUpload.setWidth("100%");
        reqUpload.setStyle("padding:14px; border:2px dashed color-mix(in srgb, " + RequestUiStyles.ACTION_COLOR + " 30%, #FFFFFF);"
                + " border-radius:10px; background:color-mix(in srgb, " + RequestUiStyles.ACTION_COLOR + " 4%, #FFFFFF);"
                + " color:" + RequestUiStyles.ACTION_COLOR + "; text-align:center; cursor:pointer; font-size:13px; font-weight:600;");
        reqUpload.addEventListener(Events.ON_UPLOAD, (UploadEvent ue) -> onUploadToRequest(ue));
        reqUpload.setWidgetListener("onBind", DROP_WIRING);
        attachSection.appendChild(reqUpload);
        reqAttachChips = new Div();
        attachSection.appendChild(reqAttachChips);
        scroll.appendChild(attachSection);

        // ---- Iterações (no mesmo scroll, após as ações) ----
        Label itLbl = new Label(RequestMsg.get("REQO_Interactions"));
        itLbl.setStyle("display:block; margin-top:16px; font-size:13px; font-weight:700; color:#0F172A; "
                + "border-top:1px solid #E2E8F0; padding-top:12px;");
        scroll.appendChild(itLbl);

        iterationsBox = new Vlayout();
        iterationsBox.setSpacing("0");
        iterationsBox.setStyle("margin-top:10px;");
        scroll.appendChild(iterationsBox);

        return scroll;
    }

    /** "Conversar": compositor de ATUALIZAÇÃO (R_RequestUpdate), fixo no rodapé.
     *  Append-only, NÃO muda estado (isso é das AÇÕES). Textarea multiline destacado. */
    private Div buildComposer() {
        Div composer = new Div();
        noteComposer = composer;
        composer.setStyle("flex:none; background:#FFFFFF; border-top:1px solid #E2E8F0; padding:9px 24px 10px 24px;");
        composer.setWidgetListener("onBind", PASTE_WIRING); // Ctrl+V de imagem → anexo da atualização
        Label hd = new Label(RequestMsg.get("REQO_UpdatesHeader"));
        hd.setStyle("display:block; font-size:11px; font-weight:800; color:#94A3B8; letter-spacing:1px; margin-bottom:5px;");
        composer.appendChild(hd);
        notePendingChips = new Div();
        notePendingChips.setStyle("margin-bottom:6px;");
        composer.appendChild(notePendingChips);
        noteInput = new Textbox();
        noteInput.setMultiline(true);
        noteInput.setRows(2);
        noteInput.setWidth("100%");
        noteInput.setPlaceholder(RequestMsg.get("REQO_WriteUpdatePlaceholder"));
        noteInput.setStyle("padding:10px 12px; border:1px solid #CBD5E1; border-radius:10px; "
                + "box-sizing:border-box; font-size:14px; resize:vertical;");
        composer.appendChild(noteInput);
        Div bar = new Div();
        bar.setStyle("display:flex; align-items:center; gap:10px; margin-top:8px;");
        noteUpload = new Button(RequestMsg.get("REQO_Attach"));
        noteUpload.setUpload("true,multiple=true,maxsize=" + MAX_UPLOAD_KB);
        noteUpload.setTooltiptext(RequestMsg.get("REQO_AttachTooltip"));
        noteUpload.setStyle("background:#FFFFFF !important; border:1px solid #CBD5E1 !important; border-radius:8px; "
                + "padding:7px 14px; font-size:12px; font-weight:600; color:#64748B !important; cursor:pointer;");
        noteUpload.addEventListener(Events.ON_UPLOAD, (UploadEvent ue) -> onUploadToNote(ue));
        noteUpload.setWidgetListener("onBind", DROP_WIRING);
        bar.appendChild(noteUpload);
        noteConfidentialCombo = new Combobox();
        noteConfidentialCombo.setWidth("132px");
        noteConfidentialCombo.setTooltiptext(RequestMsg.get("REQO_UpdateVisibilityTooltip"));
        for (String v : new String[]{"A", "C", "I"}) noteConfidentialCombo.appendItem(confidentialLabelByValue.get(v));
        selectComboByLabel(noteConfidentialCombo, confidentialLabelByValue.get("A"));
        bar.appendChild(noteConfidentialCombo);
        Div sp = new Div(); sp.setStyle("flex:1;"); bar.appendChild(sp);
        Button btnNote = new Button(RequestMsg.get("REQO_Send"));
        btnNote.setStyle("background:var(--reqo-color-primary, var(--zk-color-primary)) !important; color:#FFFFFF !important; border:none !important; border-radius:8px; "
                + "padding:9px 22px; font-weight:700; cursor:pointer;");
        btnNote.addEventListener(Events.ON_CLICK, e -> onAddNote());
        bar.appendChild(btnNote);
        composer.appendChild(bar);
        return composer;
    }

    /** Cria um bloco rótulo+combo dentro da grade e devolve o combo. */
    private Combobox fieldCombo(Div grid, String label) {
        return fieldCombo(grid, label, false);
    }

    /** {@code full=true} faz a célula ocupar as 2 colunas do grid (evita meia-linha vazia). */
    private Combobox fieldCombo(Div grid, String label, boolean full) {
        Div cell = new Div();
        if (full) cell.setStyle("grid-column:1 / -1;");
        Label l = new Label(label);
        l.setStyle("display:block; font-size:12px; font-weight:600; color:#64748B; margin-bottom:4px;");
        cell.appendChild(l);
        Combobox cb = new Combobox();
        // NÃO usar setReadonly(true): o guard ValidateReadonlyComponent do iDempiere
        // descarta onChange/onSelect de componentes readonly, matando a seleção no
        // servidor. Combo editável (autocomplete+dropdown); leitura via getValue()
        // reverse-map trata texto fora da lista.
        cb.setWidth("100%");
        cb.addEventListener(Events.ON_SELECT, e -> { });
        cell.appendChild(cb);
        grid.appendChild(cell);
        return cb;
    }

    /** Cria um bloco rótulo+datebox dentro da grade e devolve o datebox. */
    private Datebox fieldDate(Div grid, String label) {
        Div cell = new Div();
        Label l = new Label(label);
        l.setStyle("display:block; font-size:12px; font-weight:600; color:#64748B; margin-bottom:4px;");
        cell.appendChild(l);
        Datebox db = new Datebox();
        db.setFormat(DF_DATE.toPattern());
        db.setWidth("100%");
        cell.appendChild(db);
        grid.appendChild(cell);
        return db;
    }

    /** Seção "Mais detalhes" recolhível: campos de estado secundários (não poluem o topo). */
    private Div buildAdvancedSection() {
        Div wrap = new Div();
        wrap.setStyle("margin-top:14px;");
        advancedToggle = new Label(RequestMsg.get("REQO_MoreDetails") + " ▾");
        advancedToggle.setStyle("display:inline-block; font-size:12px; font-weight:700; color:var(--reqo-color-primary, var(--zk-color-primary)); "
                + "cursor:pointer; user-select:none;");
        advancedToggle.addEventListener(Events.ON_CLICK, e -> toggleAdvanced());
        wrap.appendChild(advancedToggle);

        advancedPanel = new Div();
        advancedExpanded = false;
        advancedPanel.setStyle("display:none; " + ADV_GRID_STYLE);
        dateNextActionBox = fieldDate(advancedPanel, RequestMsg.get("REQO_NextAction"));
        startDateBox = fieldDate(advancedPanel, RequestMsg.get("REQO_StartDate"));
        dateCompletePlanBox = fieldDate(advancedPanel, RequestMsg.get("REQO_PlannedCompletion"));
        confidentialCombo = fieldCombo(advancedPanel, RequestMsg.get("REQO_Confidentiality"));
        roleCombo = fieldCombo(advancedPanel, RequestMsg.get("REQO_ResponsibleRole"));
        groupCombo = fieldCombo(advancedPanel, Msg.getElement(Env.getCtx(), "R_Group_ID"));
        for (String v : new String[]{"A", "C", "I"}) confidentialCombo.appendItem(confidentialLabelByValue.get(v));
        List<String> rNames = new ArrayList<>(roleByName.keySet()); rNames.sort(null);
        for (String n : rNames) roleCombo.appendItem(n);
        List<String> gNames = new ArrayList<>(groupByName.keySet()); gNames.sort(null);
        for (String n : gNames) groupCombo.appendItem(n);
        wrap.appendChild(advancedPanel);
        return wrap;
    }

    private void toggleAdvanced() {
        setAdvancedExpanded(!advancedExpanded);
    }

    /** Alterna o grid via display (não setVisible — ver ADV_GRID_STYLE). */
    private void setAdvancedExpanded(boolean expanded) {
        advancedExpanded = expanded;
        if (advancedPanel != null)
            advancedPanel.setStyle("display:" + (expanded ? "grid" : "none") + "; " + ADV_GRID_STYLE);
        if (advancedToggle != null)
            advancedToggle.setValue(RequestMsg.get("REQO_MoreDetails") + (expanded ? " ▴" : " ▾"));
    }

    // =========================================================================
    // Lista
    // =========================================================================
    private void reloadList() {
        listContainer.getChildren().clear();
        listModel.clear();
        rowByRequestId.clear();

        StringBuilder where = new StringBuilder(
                "R_Status_ID IN (SELECT R_Status_ID FROM R_Status WHERE R_StatusCategory_ID=?)");
        List<Object> params = new ArrayList<>();
        params.add(Integer.valueOf(statusCategoryId));
        appendFilters(where, params);

        List<MRequest> list = RequestQueryService.searchRequests(where.toString(), params, "Created DESC");
        listModel.addAll(list);

        // não-lidas (estilo e-mail): negrito nas que mudaram depois da minha última leitura
        List<Integer> ids = new ArrayList<>();
        for (MRequest r : list) ids.add(Integer.valueOf(r.getR_Request_ID()));
        int meUser = Env.getAD_User_ID(Env.getCtx());
        Set<Integer> unread = unreadIds(ids, meUser);
        Map<Integer, int[]> activity = activityCounts(ids); // iterações + relacionadas, em lote
        // cor de status por id (pill), resolvida 1x do catálogo de R_Status
        Map<Integer, String> statusColorById = new HashMap<>();
        for (MStatus s : statuses()) statusColorById.put(s.getR_Status_ID(), statusColor(s));

        if (list.isEmpty()) {
            Div empty = new Div();
            empty.setStyle("padding:24px 14px; color:#94A3B8; font-size:12px; text-align:center;");
            empty.appendChild(new Label(RequestMsg.get("REQO_NoRequestsForFilter")));
            listContainer.appendChild(empty);
            return;
        }

        for (MRequest r : list) {
            boolean isUnread = unread.contains(Integer.valueOf(r.getR_Request_ID()));
            int[] ac = activity.getOrDefault(Integer.valueOf(r.getR_Request_ID()), ZERO_ACTIVITY);
            listContainer.appendChild(buildRequestRow(r, isUnread, ac, statusColorById));
        }
        highlightCurrentRow(); // mantém o registro aberto destacado após recarregar
    }

    /** Linha em card: borda-esquerda = prioridade (cue preservado), pill = status,
     *  título ellipsado (negrito se não-lida), meta = tipo + atividade. Clique abre. */
    private Div buildRequestRow(MRequest r, boolean isUnread, int[] ac, Map<Integer, String> statusColorById) {
        final int id = r.getR_Request_ID();
        // Mesma linha de navegador da Central de Análises (FONTE ÚNICA CockpitStyles):
        // borda-fina de acento à esquerda (aqui a prioridade), #Nº em negrito, status em
        // texto colorido (sem pílula), tokens de texto compartilhados. Highlight índigo.
        String accent = priorityColor(r.getPriority());

        Div row = new Div();
        row.setAttribute("rowaccent", accent);
        row.setStyle(RequestUiStyles.listRowStyle(accent, false));
        row.setTooltiptext(RequestMsg.get("REQO_RowTooltip", r.getDocumentNo(), priorityLabelOf(r.getPriority())));
        row.addEventListener(Events.ON_CLICK, e -> onSelectRequest(id));

        // Header: #Nº (negrito) + status à direita (texto colorido, igual ao navegador da Análise)
        Hlayout headRow = new Hlayout();
        headRow.setValign("middle");
        headRow.setWidth("100%");
        headRow.setSpacing("6px");
        Label noLbl = new Label("#" + r.getDocumentNo());
        noLbl.setStyle("font-size:12.5px; font-weight:700; color:" + RequestUiStyles.LIST_TEXT + "; letter-spacing:-.01em;");
        headRow.appendChild(noLbl);
        Div hs = new Div(); hs.setHflex("1"); headRow.appendChild(hs);
        String stColor = statusColorById.getOrDefault(r.getR_Status_ID(), "#94A3B8");
        Label stLbl = new Label(statusName.getOrDefault(r.getR_Status_ID(), ""));
        stLbl.setStyle("font-size:10.5px; font-weight:600; color:" + stColor + "; white-space:nowrap;");
        headRow.appendChild(stLbl);
        row.appendChild(headRow);

        // Título (Title > Summary), ellipsado; "!" se próxima ação vencida
        String sum = r.getSummary() != null ? r.getSummary() : "";
        String title = r.get_ValueAsString("Title");
        String primary = !Util.isEmpty(title, true) ? title.trim() : sum;
        if (isOverdue(r.getDateNextAction())) primary = "! " + primary;
        Label titleLbl = new Label(Util.isEmpty(primary, true) ? "—" : primary);
        titleLbl.setStyle("display:block; font-size:12.5px; color:" + RequestUiStyles.LIST_TEXT2 + "; white-space:nowrap;"
                + " overflow:hidden; text-overflow:ellipsis; max-width:100%; margin-top:3px;"
                + (isUnread ? " font-weight:700;" : ""));
        titleLbl.setTooltiptext(sum);
        row.appendChild(titleLbl);

        // Meta: tipo + atividade (iterações · relacionadas) em cinza
        String typeTxt = typeName.getOrDefault(r.getR_RequestType_ID(), "");
        StringBuilder meta = new StringBuilder("<span style=\"display:inline-flex;align-items:center;gap:9px;"
                + "font-size:10.5px;color:" + RequestUiStyles.LIST_TEXT3 + ";\">");
        if (!Util.isEmpty(typeTxt, true)) meta.append("<span>").append(escapeHtml(typeTxt)).append("</span>");
        if (ac[0] > 0) meta.append(activityStat(SVG_COMMENT, ac[0], ac[0] == 1 ? RequestMsg.get("REQO_InteractionOne") : RequestMsg.get("REQO_InteractionMany", ac[0])));
        if (ac[1] > 0) meta.append(activityStat(SVG_BRANCH, ac[1], ac[1] == 1 ? RequestMsg.get("REQO_RelatedOne") : RequestMsg.get("REQO_RelatedMany", ac[1])));
        meta.append("</span>");
        Div metaWrap = new Div();
        metaWrap.setStyle("margin-top:3px;");
        metaWrap.appendChild(new Html(meta.toString()));
        row.appendChild(metaWrap);

        row.setAttribute("noLbl", noLbl);
        row.setAttribute("titleLbl", titleLbl);
        rowByRequestId.put(Integer.valueOf(id), row);
        return row;
    }

    /** Destaca a linha do registro aberto (fundo índigo-fraco) preservando a borda de prioridade. */
    private void highlightCurrentRow() {
        for (Map.Entry<Integer, Div> e : rowByRequestId.entrySet()) {
            boolean cur = currentRequestId > 0 && e.getKey().intValue() == currentRequestId;
            Div row = e.getValue();
            String accent = (String) row.getAttribute("rowaccent");
            if (accent == null) accent = RequestUiStyles.LIST_BORDER;
            row.setStyle(RequestUiStyles.listRowStyle(accent, cur));
        }
    }

    // =========================================================================
    // Detalhe
    // =========================================================================
    private void onNew() {
        currentRequestId = 0;
        highlightCurrentRow(); // nenhum row casa 0 → limpa o destaque
        clearDetail();
        detailNo.setValue(RequestMsg.get("REQO_NewRequest"));
        summaryBox.setFocus(true);
    }

    private void clearDetail() {
        summaryBox.setValue("");
        typeCombo.setSelectedIndex(types.isEmpty() ? -1 : 0);
        int cascTypeId = types.isEmpty() ? 0 : types.get(0)[0];
        rebuildCategoryCombo(cascTypeId, 0);
        categoryCombo.setSelectedIndex(-1);
        selectComboByLabel(statusCombo, statusName.get(defaultStatusId()));
        selectComboByLabel(priorityCombo, priorityLabelOf(X_R_Request.PRIORITY_Medium));
        selectComboByLabel(ownerCombo, userName.get(Env.getAD_User_ID(Env.getCtx())));
        if (titleBox != null) titleBox.setValue("");
        if (dateNextActionBox != null) dateNextActionBox.setValue(null);
        if (startDateBox != null) startDateBox.setValue(null);
        if (dateCompletePlanBox != null) dateCompletePlanBox.setValue(null);
        selectComboByLabel(confidentialCombo, confidentialLabelByValue.get("A"));
        selectComboByLabel(roleCombo, null);
        rebuildGroupCombo(cascTypeId, 0, 0);
        selectComboByLabel(groupCombo, null);
        setAdvancedExpanded(false);
        if (noteConfidentialCombo != null) selectComboByLabel(noteConfidentialCombo, confidentialLabelByValue.get("A"));
        iterationsBox.getChildren().clear();
        pendingNoteMedia.clear();
        pendingReqMedia.clear();
        if (notePendingChips != null) notePendingChips.getChildren().clear();
        if (noteInput != null) noteInput.setValue("");
        editMode = false;
        applyMode();
        refreshReqChips();
    }

    /**
     * Estados do detalhe:
     *  - criando (id=0): campos habilitados; drop-zone da demanda visível (coleta pendente);
     *    iteração desabilitada; botão Salvar.
     *  - salva/view (id>0, !editMode): campos desabilitados; sem drop-zone da demanda (anexo
     *    novo vai pra iteração); iteração habilitada; botão Editar.
     *  - editando (id>0, editMode): campos habilitados; Salvar+Cancelar; drop-zone da demanda
     *    segue oculto (pós-criação anexo vai pra iteração).
     */
    private void applyMode() {
        boolean isNew = currentRequestId == 0;
        boolean editing = isNew || editMode;
        if (formPanel != null) formPanel.setVisible(editing);
        if (summaryView != null) summaryView.setVisible(!editing);
        if (btnCancel != null) btnCancel.setVisible(editing && !isNew);
        if (reqUpload != null) reqUpload.setVisible(isNew || editMode); // criar OU editar a demanda
        if (noteComposer != null) noteComposer.setVisible(!isNew && currentCanInteract); // conversar = só participante
    }

    private void onEdit() {
        if (currentRequestId <= 0) return;
        editMode = true;
        applyMode();
        refreshReqChips(); // reavalia drop-zone/chips (agora com delete) no modo edição
    }

    private void onCancelEdit() {
        if (currentRequestId > 0) onSelectRequest(currentRequestId); // recarrega, descarta edição
    }

    private void onSelectRequest(int id) {
        MRequest r = new MRequest(Env.getCtx(), id, null);
        if (r.get_ID() != id) return;
        currentRequestId = id;
        markRead(id);     // abriu = leu (ledger p/ indicador de não-lidas)
        clearRowBold(id); // tira o negrito da linha NA HORA (sem esperar reload)
        detailNo.setValue(RequestMsg.get("REQO_RequestNo", r.getDocumentNo()));
        summaryBox.setValue(r.getSummary());
        selectComboByLabel(typeCombo, typeName.get(r.getR_RequestType_ID()));
        rebuildCategoryCombo(r.getR_RequestType_ID(), r.getR_Category_ID()); // união: não orfana categoria fora da cascata
        selectComboByLabel(categoryCombo, r.getR_Category_ID() > 0 ? categoryNameOf(r.getR_Category_ID()) : null);
        selectComboByLabel(statusCombo, statusName.get(r.getR_Status_ID()));
        selectComboByLabel(priorityCombo, priorityLabelOf(r.getPriority()));
        selectComboByLabel(ownerCombo, r.getSalesRep_ID() > 0 ? userName.get(r.getSalesRep_ID()) : null);
        titleBox.setValue(r.get_ValueAsString("Title"));
        dateNextActionBox.setValue(r.getDateNextAction());
        startDateBox.setValue(r.getStartDate());
        dateCompletePlanBox.setValue(r.getDateCompletePlan());
        selectComboByLabel(confidentialCombo, confidentialLabelByValue.get(r.getConfidentialType()));
        selectComboByLabel(roleCombo, r.getAD_Role_ID() > 0 ? roleName.get(r.getAD_Role_ID()) : null);
        rebuildGroupCombo(r.getR_RequestType_ID(), r.getR_Category_ID(), r.getR_Group_ID()); // união do grupo atual
        selectComboByLabel(groupCombo, r.getR_Group_ID() > 0 ? groupName.get(r.getR_Group_ID()) : null);
        setAdvancedExpanded(false);
        if (noteConfidentialCombo != null) selectComboByLabel(noteConfidentialCombo, confidentialLabelByValue.get("A"));
        pendingNoteMedia.clear();
        pendingReqMedia.clear();
        if (notePendingChips != null) notePendingChips.getChildren().clear();
        if (noteInput != null) noteInput.setValue("");
        editMode = false;
        renderSummaryView(r);
        applyMode();
        refreshReqChips();
        loadIterations(r);
        highlightCurrentRow(); // registro aberto fica destacado no grid
    }

    /** View do detalhe estilo "task" — eyebrow + título + card de 4 colunas +
     *  banner de espera + Informações + barra de ações. */
    private void renderSummaryView(MRequest r) {
        if (summaryView == null) return;
        summaryView.getChildren().clear();

        // capacidades do usuário sobre esta solicitação (modelo de acesso)
        final boolean canEditR = RequestAccessService.get().canEdit(r.getR_Request_ID(), Env.getCtx());
        final boolean canInteractR = RequestAccessService.get().canInteract(r.getR_Request_ID(), Env.getCtx());
        currentCanInteract = canInteractR; // applyMode() (roda depois) respeita isto no composer

        // ações do orquestrador: forward (barra sticky) vs secundárias/destrutivas (kebab ⋯)
        List<MRequestTransition> primaryActions = new ArrayList<>();
        List<MRequestTransition> secondaryActions = new ArrayList<>();
        if (canInteractR)
            for (MRequestTransition tr : OrchestratorService.get().getAvailableActions(r, null)) {
                if (isSecondaryAction(tr.getRKR_ActionCode())) secondaryActions.add(tr);
                else primaryActions.add(tr);
            }

        // navegador ◀ pos ▶ (anterior/próxima na lista filtrada) + eyebrow (tipo · nº) + ações de janela
        Div top = new Div();
        top.setStyle("display:flex; align-items:center; gap:8px; margin-bottom:6px;");
        top.appendChild(buildRecordNav());
        Label eyebrow = new Label(typeName.getOrDefault(r.getR_RequestType_ID(), Msg.getElement(Env.getCtx(), "R_Request_ID")).toUpperCase()
                + "  ·  #" + r.getDocumentNo());
        eyebrow.setStyle("flex:1; font-size:11px; font-weight:800; color:#94A3B8; letter-spacing:1px;");
        top.appendChild(eyebrow);
        if (canEditR) top.appendChild(iconBtn(RequestMsg.get("REQO_Edit"), RequestMsg.get("REQO_EditTooltip"), this::onEdit));
        // Assumir: quem tem edição pode tomar a responsabilidade (impulsivo + justificativa no histórico)
        if (canEditR && r.getSalesRep_ID() != Env.getAD_User_ID(Env.getCtx()))
            top.appendChild(iconBtn(RequestMsg.get("REQO_Assume"), RequestMsg.get("REQO_AssumeTooltip"),
                    () -> showAssumeModal(r)));
        // kebab ⋯ : abrir na janela nativa + ações secundárias/destrutivas (Cancelar/Reabrir)
        Component kebab = buildKebab(r, secondaryActions);
        if (kebab != null) top.appendChild(kebab);
        summaryView.appendChild(top);

        // breadcrumb: quando esta solicitação é uma subdemanda, link ↑ pra mãe
        int parentId = r.getR_RequestRelated_ID();
        if (parentId > 0) {
            MRequest parent = new MRequest(Env.getCtx(), parentId, null);
            String pt = parent.get_ValueAsString("Title");
            if (Util.isEmpty(pt, true)) pt = parent.getSummary();
            String pn = nz(pt, "");
            if (pn.length() > 48) pn = pn.substring(0, 47) + "…";
            Button up = new Button(RequestMsg.get("REQO_RelatedToParent", parent.getDocumentNo()) + (pn.isEmpty() ? "" : " · " + pn));
            up.setStyle("background:#F1F5F9 !important; color:#475569 !important; border:none !important; border-radius:8px; padding:4px 10px; "
                    + "font-size:11px; font-weight:700; cursor:pointer; margin-bottom:8px;");
            up.setTooltiptext(RequestMsg.get("REQO_OpenParentTooltip"));
            final int pid = parentId;
            up.addEventListener(Events.ON_CLICK, e -> navigateTo(pid));
            summaryView.appendChild(up);
        }

        // título grande + subtítulo (descrição)
        String title = r.get_ValueAsString("Title");
        boolean hasTitle = !Util.isEmpty(title, true);
        Label h = new Label(hasTitle ? title.trim() : nz(r.getSummary(), RequestMsg.get("REQO_NoTitle")));
        h.setStyle("display:block; font-size:22px; font-weight:800; color:#0F172A; line-height:1.2; "
                + "word-break:break-word; margin-bottom:4px;");
        summaryView.appendChild(h);
        String desc = hasTitle ? r.getSummary() : null;
        Label sub = new Label(!Util.isEmpty(desc, true) ? desc.trim() : RequestMsg.get("REQO_NoDescription"));
        sub.setStyle("display:block; font-size:14px; color:#94A3B8; line-height:1.5; "
                + "white-space:pre-wrap; word-break:break-word; margin-bottom:16px;");
        summaryView.appendChild(sub);

        // card de 4 colunas: Situação | Responsável | Próxima ação | Prazo final
        MStatus st = MStatus.get(Env.getCtx(), r.getR_Status_ID());
        String sc = st != null ? statusColor(st) : "#94A3B8";
        Div sitVal = new Div();
        sitVal.setStyle("display:inline-flex; align-items:center; gap:7px;");
        Div sdot = new Div();
        sdot.setStyle("width:9px; height:9px; border-radius:50%; flex:none; background:" + sc + ";");
        sitVal.appendChild(sdot);
        Label sName = new Label(st != null ? st.getName() : "—");
        sName.setStyle("font-size:15px; font-weight:700; color:" + sc + ";");
        sitVal.appendChild(sName);

        Div respVal = new Div();
        respVal.setStyle("display:inline-flex; align-items:center; gap:7px;");
        int ownerId = r.getSalesRep_ID();
        if (ownerId > 0) {
            String owner = userName.getOrDefault(ownerId, resolveUserName(ownerId));
            respVal.appendChild(avatarSmall(owner));
            Label on = new Label(ownerId == Env.getAD_User_ID(Env.getCtx()) ? RequestMsg.get("REQO_You") : owner);
            on.setStyle("font-size:15px; font-weight:700; color:#0F172A;");
            respVal.appendChild(on);
        } else {
            respVal.appendChild(bigValue("—", "#94A3B8"));
        }

        Timestamp na = r.getDateNextAction();
        boolean od = isOverdue(na);
        Div naVal = bigValue(na != null ? DF_DATE.format(na) : "—", na != null ? (od ? "#B91C1C" : "#0F172A") : "#94A3B8");
        Timestamp dc = r.getDateCompletePlan();
        Div prVal = bigValue(dc != null ? DF_DATE.format(dc) : "—", dc != null ? "#0F172A" : "#94A3B8");

        Div card = new Div();
        card.setStyle("display:grid; grid-template-columns:repeat(4,1fr); border:1px solid #E2E8F0; "
                + "border-radius:12px; overflow:hidden; margin-bottom:16px; background:#FFFFFF;");
        card.appendChild(cardCell(RequestMsg.get("REQO_Situation").toUpperCase(), sitVal, false));
        card.appendChild(cardCell(RequestMsg.get("REQO_Responsible").toUpperCase(), respVal, true));
        card.appendChild(cardCell(RequestMsg.get("REQO_NextAction").toUpperCase(), naVal, true));
        card.appendChild(cardCell(RequestMsg.get("REQO_Deadline").toUpperCase(), prVal, true));
        summaryView.appendChild(card);

        renderRelatedLinks(r);

        // banner âmbar quando Em Espera (status WAITING): nomeia quem/o quê espera + clicável (abre a relacionada)
        if (st != null && RequestBoardConfig.STATUS_Waiting.equals(st.getValue())) {
            List<MRequest> kids = childrenOf(r.get_ID());
            final MRequest waiting = kids.isEmpty() ? null : kids.get(kids.size() - 1); // a relacionada mais recente
            Div banner = new Div();
            banner.setStyle("display:flex; align-items:center; gap:8px; background:#FFFBEB; border:1px solid #FDE68A; "
                    + "border-radius:10px; padding:10px 14px; margin-bottom:16px; color:#92400E; font-size:13px; font-weight:600;"
                    + (waiting != null ? " cursor:pointer;" : ""));
            Div wdot = new Div(); // indicador âmbar de "espera" (glyph de ampulheta virava tofu na fonte)
            wdot.setStyle("width:8px; height:8px; border-radius:50%; background:#D97706; flex:none;");
            banner.appendChild(wdot);
            StringBuilder txt = new StringBuilder();
            if (waiting != null) {
                String who = waiting.getSalesRep_ID() > 0
                        ? userName.getOrDefault(waiting.getSalesRep_ID(), resolveUserName(waiting.getSalesRep_ID())) : RequestMsg.get("REQO_WaitingReply");
                String wt = waiting.get_ValueAsString("Title");
                if (Util.isEmpty(wt, true)) wt = waiting.getSummary();
                txt.append(RequestMsg.get("REQO_WaitingFor", who));
                if (!Util.isEmpty(wt, true)) txt.append(" · ").append(ellip(wt, 40));
            } else {
                txt.append(RequestMsg.get("REQO_OnHold"));
            }
            if (na != null) txt.append(" · ").append(RequestMsg.get("REQO_UntilDate", DF_DATE.format(na)));
            Label bl = new Label(txt.toString());
            bl.setStyle("flex:1;");
            banner.appendChild(bl);
            if (waiting != null) {
                Label chev = new Label("›");
                chev.setStyle("font-size:16px; font-weight:800;");
                banner.appendChild(chev);
                final int wid = waiting.get_ID();
                banner.addEventListener(Events.ON_CLICK, e -> navigateTo(wid));
            }
            summaryView.appendChild(banner);
        }

        // Arquivos do projeto: URL externa (Drive/SharePoint) + anexos nativos
        renderProjectFolder(r, canEditR);

        // Informações (label/valor)
        Label infoHd = new Label(RequestMsg.get("REQO_InfoHeader"));
        infoHd.setStyle("display:block; font-size:11px; font-weight:800; color:#94A3B8; letter-spacing:1px; margin-bottom:8px;");
        summaryView.appendChild(infoHd);
        Div info = new Div();
        info.setStyle("display:grid; grid-template-columns:auto 1fr; gap:6px 18px;");
        // Projeto = Tipo (+ Categoria) ; Frente = Grupo
        String projeto = typeName.getOrDefault(r.getR_RequestType_ID(), "—");
        if (r.getR_Category_ID() > 0) projeto += "  ·  " + categoryNameOf(r.getR_Category_ID());
        infoRow(info, RequestMsg.get("REQO_Project"), projeto);
        infoRow(info, Msg.getElement(Env.getCtx(), "Priority"), priorityLabelOf(r.getPriority()));
        if (r.getR_Group_ID() > 0) infoRow(info, RequestMsg.get("REQO_Workstream"), groupName.getOrDefault(r.getR_Group_ID(), "—"));
        if (r.getAD_Role_ID() > 0) infoRow(info, Msg.getElement(Env.getCtx(), "AD_Role_ID"), roleName.getOrDefault(r.getAD_Role_ID(), "—"));
        infoRow(info, RequestMsg.get("REQO_VisibleTo"), confidentialDescriptive(r.getConfidentialType()));
        if (r.getStartDate() != null) infoRow(info, RequestMsg.get("REQO_StartDate"), DF_DATE.format(r.getStartDate()));
        infoRow(info, RequestMsg.get("REQO_Created"), resolveUserName(r.getCreatedBy())
                + (r.getCreated() != null ? " · " + DF_DATE.format(r.getCreated()) : ""));
        summaryView.appendChild(info);

        renderReadReceipt(r);
        renderSubdemands(r, canInteractR);
        if (canInteractR) renderActionBar(primaryActions); // agir = só participante
    }

    /** Recibo de leitura: entre os ENVOLVIDOS (responsável + quem interagiu via iterações), quem já
     *  viu a solicitação e quando — estilo "visto por". Gated por SysConfig RISKORA_REQUEST_READ_RECEIPT
     *  (default Y; admin desliga pondo N). "Visto" = z_LastReadDate >= última mudança; senão "há novidades". */
    private void renderReadReceipt(MRequest r) {
        if (!MSysConfig.getBooleanValue("RISKORA_REQUEST_READ_RECEIPT", true, Env.getAD_Client_ID(Env.getCtx())))
            return;
        RequestQueryService.ReadReceipt rc = RequestQueryService.readReceipt(r.get_ID());
        List<int[]> involved = new ArrayList<>();   // [userId, readEpochSec or 0]
        Map<Integer, String> names = new HashMap<>();
        long lastChange = rc == null ? 0 : rc.lastChange;
        if (rc != null) for (RequestQueryService.ReadReceipt.Row rrow : rc.rows) {
            names.put(Integer.valueOf(rrow.uid), rrow.name);
            involved.add(new int[] { rrow.uid, (int) rrow.readEpoch });
        }
        if (involved.isEmpty()) return;

        Label hd = new Label(RequestMsg.get("REQO_SeenBy"));
        hd.setStyle("display:block; font-size:11px; font-weight:800; color:#94A3B8; letter-spacing:1px; margin:16px 0 8px;");
        summaryView.appendChild(hd);
        for (int[] iv : involved) {
            int uid = iv[0];
            long readS = iv[1]; // epoch seconds (0 = nunca leu; cabe em int até 2038)
            Div row = new Div();
            row.setStyle("display:flex; align-items:center; gap:8px; margin-bottom:6px;");
            row.appendChild(avatarSmall(names.getOrDefault(Integer.valueOf(uid), "?")));
            Label nm = new Label(uid == Env.getAD_User_ID(Env.getCtx()) ? RequestMsg.get("REQO_You") : nz(names.get(Integer.valueOf(uid)), "?"));
            nm.setStyle("font-size:12.5px; font-weight:600; color:#334155; flex:1;");
            row.appendChild(nm);
            String txt; String bg, fg;
            if (readS <= 0) { txt = RequestMsg.get("REQO_NotSeen"); bg = "#F1F5F9"; fg = "#64748B"; }
            else if (readS >= lastChange) { txt = RequestMsg.get("REQO_Seen"); bg = "#ECFDF5"; fg = "#047857"; }
            else { txt = RequestMsg.get("REQO_HasNews"); bg = "#FEF3C7"; fg = "#92400E"; }
            Label badge = new Label(txt);
            badge.setStyle("font-size:10.5px; font-weight:700; padding:1px 8px; border-radius:999px; background:" + bg + "; color:" + fg + ";");
            badge.setTooltiptext(readS > 0 ? RequestMsg.get("REQO_SeenOn", DF_DATE.format(new java.sql.Timestamp(readS * 1000L)))
                    : RequestMsg.get("REQO_NotOpenedYet"));
            row.appendChild(badge);
            summaryView.appendChild(row);
        }
    }

    /** Ações que vão pro kebab ⋯ (secundárias/destrutivas) em vez da barra forward. */
    private boolean isSecondaryAction(String code) {
        return MRequestTransition.ACTIONCODE_Cancel.equals(code) || MRequestTransition.ACTIONCODE_Reopen.equals(code);
    }

    /** Kebab ⋯ do cabeçalho: "abrir na janela nativa" + ações secundárias (Cancelar/Reabrir).
     *  Retorna null quando não há nada a oferecer. */
    private Component buildKebab(MRequest r, List<MRequestTransition> secondary) {
        if (!canZoom && secondary.isEmpty()) return null;
        final int id = r.getR_Request_ID();
        Menupopup pop = new Menupopup();
        if (canZoom) {
            Menuitem z = new Menuitem(RequestMsg.get("REQO_OpenInNativeWindow"));
            z.addEventListener(Events.ON_CLICK, e -> AEnv.zoom(MRequest.Table_ID, id));
            pop.appendChild(z);
        }
        for (MRequestTransition tr : secondary) {
            Menuitem mi = new Menuitem(tr.getName());
            if (!Util.isEmpty(tr.getDescription(), true)) mi.setTooltiptext(tr.getDescription());
            if (MRequestTransition.ACTIONCODE_Cancel.equals(tr.getRKR_ActionCode()))
                mi.setStyle("color:#B91C1C;");
            final MRequestTransition ftr = tr;
            mi.addEventListener(Events.ON_CLICK, e -> onExecuteAction(ftr));
            pop.appendChild(mi);
        }
        Button b = new Button("⋯");
        b.setStyle("background:#FFFFFF !important; color:#64748B !important; border:1px solid #E2E8F0 !important; border-radius:8px; "
                + "padding:5px 12px; font-weight:800; cursor:pointer; font-size:14px; line-height:1;");
        b.setTooltiptext(RequestMsg.get("REQO_MoreActions"));
        b.addEventListener(Events.ON_CLICK, e -> pop.open(b, "after_end"));
        // Button ZK é folha (não aceita filhos) — o Menupopup mora no wrapper Div, ao lado do botão
        Div wrap = new Div();
        wrap.setStyle("display:inline-flex; flex:none;");
        wrap.appendChild(b);
        wrap.appendChild(pop);
        return wrap;
    }

    /** Card "Arquivos do projeto": links pras PASTAS EXTERNAS (URL em Drive/SharePoint — arquivos
     *  grandes) do TIPO (projeto) E/OU da SOLICITAÇÃO — se as duas existem, **se complementam**
     *  (dois links), não se excluem — + os ANEXOS NATIVOS da solicitação (chips com preview).
     *  "Trocar/Vincular" (só com edição) grava a URL no nível da solicitação. */
    private void renderProjectFolder(MRequest r, boolean canEdit) {
        String reqUrl = r.get_ValueAsString("RKR_FolderUrl");
        String typeUrl = typeFolderUrl(r.getR_RequestType_ID());
        boolean hasReq = !Util.isEmpty(reqUrl, true);
        boolean hasType = !Util.isEmpty(typeUrl, true);
        boolean hasUrl = hasReq || hasType;
        int attCount = attachmentCount(MRequest.Table_ID, r.get_ID());

        Div card = new Div();
        card.setStyle("border:1px solid #E2E8F0; border-radius:12px; padding:12px 14px; margin-bottom:16px; "
                + "background:#FFFFFF; display:flex; flex-direction:column; gap:8px;");

        Div top = new Div();
        top.setStyle("display:flex; align-items:center; gap:12px; flex-wrap:wrap;");
        Div icon = new Div();
        icon.setStyle("width:38px; height:38px; border-radius:9px; background:#FEF3C7; color:#92400E; "
                + "display:flex; align-items:center; justify-content:center; font-size:16px; font-weight:800; flex:none;");
        icon.appendChild(new Label("▤"));
        top.appendChild(icon);

        Div txt = new Div();
        txt.setStyle("flex:1; min-width:0;");
        Label tl = new Label(RequestMsg.get("REQO_FilesAndLinks"));
        tl.setStyle("display:block; font-size:14px; font-weight:700; color:#0F172A;");
        txt.appendChild(tl);
        StringBuilder sub = new StringBuilder();
        if (hasType && hasReq) sub.append(RequestMsg.get("REQO_FolderProjectAndRequest"));
        else if (hasType) sub.append(RequestMsg.get("REQO_FolderProject"));
        else if (hasReq) sub.append(RequestMsg.get("REQO_FolderRequest"));
        else sub.append(RequestMsg.get("REQO_NoFolderLinked"));
        sub.append("  ·  ").append(attCount == 0 ? RequestMsg.get("REQO_NoAttachments")
                : attCount == 1 ? RequestMsg.get("REQO_AttachmentOne") : RequestMsg.get("REQO_AttachmentMany", attCount));
        Label sl = new Label(sub.toString());
        sl.setStyle("display:block; font-size:12px; color:#94A3B8; margin-top:2px; overflow:hidden; text-overflow:ellipsis; white-space:nowrap;");
        txt.appendChild(sl);
        top.appendChild(txt);

        // Pasta do PROJETO (tipo) e da SOLICITAÇÃO coexistem — um link cada quando existem.
        if (hasType) {
            final String openType = typeUrl.trim();
            top.appendChild(folderLink(RequestMsg.get("REQO_FolderProject") + " ↗", RequestMsg.get("REQO_OpenProjectFolderTooltip"),
                    () -> openFolderUrl(openType)));
        }
        if (hasReq) {
            final String openReq = reqUrl.trim();
            top.appendChild(folderLink(RequestMsg.get("REQO_FolderRequest") + " ↗", RequestMsg.get("REQO_OpenRequestFolderTooltip"),
                    () -> openFolderUrl(openReq)));
        }
        if (canEdit)
            top.appendChild(folderLink(hasReq ? RequestMsg.get("REQO_ChangeFolder") : RequestMsg.get("REQO_LinkFolder"),
                    RequestMsg.get("REQO_LinkFolderTooltip"),
                    () -> showFolderModal(r, reqUrl)));
        card.appendChild(top);

        // anexos nativos do request (chips clicáveis com preview; sem delete aqui)
        if (attCount > 0) {
            Div chips = new Div();
            chips.setStyle("display:flex; flex-wrap:wrap; gap:6px;");
            renderChips(chips, MRequest.Table_ID, r.get_ID(), false);
            card.appendChild(chips);
        }
        summaryView.appendChild(card);
    }

    /** Link textual compacto (estilo do card da ref) com ação. */
    private Label folderLink(String label, String tip, Runnable action) {
        Label a = new Label(label);
        a.setStyle("flex:none; font-size:13px; font-weight:700; color:#B45309; cursor:pointer; margin-left:12px; white-space:nowrap;");
        a.setTooltiptext(tip);
        a.addEventListener(Events.ON_CLICK, e -> action.run());
        return a;
    }

    /** URL da pasta padrão do Tipo (projeto). */
    private String typeFolderUrl(int typeId) {
        return RequestQueryService.typeFolderUrl(typeId);
    }

    private int attachmentCount(int tableId, int recordId) {
        MAttachment att = MAttachment.get(Env.getCtx(), tableId, recordId);
        return att == null ? 0 : att.getEntries().length;
    }

    /** Abre a URL externa em nova aba (window.open — URL pode ser cross-origin). */
    private void openFolderUrl(String url) {
        String u = url.trim();
        if (!u.matches("(?i)^[a-z][a-z0-9+.-]*://.*")) u = "https://" + u; // tolera URL sem esquema
        String js = u.replace("\\", "\\\\").replace("'", "\\'");
        org.zkoss.zk.ui.util.Clients.evalJavaScript("window.open('" + js + "','_blank','noopener')");
    }

    /** Modal "Vincular/Trocar pasta": edita a URL externa no nível da solicitação. */
    private void showFolderModal(MRequest r, String current) {
        Window dlg = new Window();
        dlg.setTitle(RequestMsg.get("REQO_ExternalFolderOf", r.getDocumentNo()));
        dlg.setWidth("480px");
        dlg.setBorder("normal");
        dlg.setClosable(true);
        dlg.setSizable(false);

        Div body = new Div();
        body.setStyle("padding:16px 18px; display:flex; flex-direction:column; gap:10px;");
        Label hint = new Label(RequestMsg.get("REQO_FolderUrlHint"));
        hint.setStyle("font-size:13px; color:#475569; line-height:1.4;");
        body.appendChild(hint);
        Textbox urlBox = new Textbox();
        urlBox.setValue(current);
        urlBox.setWidth("100%");
        urlBox.setPlaceholder("https://drive.google.com/…");
        urlBox.setStyle("padding:9px 11px; border:1px solid #CBD5E1; border-radius:8px; box-sizing:border-box;");
        body.appendChild(urlBox);

        Div btns = new Div();
        btns.setStyle("display:flex; justify-content:space-between; align-items:center; margin-top:8px;");
        Label clear = new Label(RequestMsg.get("REQO_Unlink"));
        clear.setStyle("font-size:13px; color:#B91C1C; cursor:pointer;");
        clear.setVisible(!Util.isEmpty(current, true));
        clear.addEventListener(Events.ON_CLICK, e -> { dlg.detach(); saveFolderUrl(r.get_ID(), null); });
        btns.appendChild(clear);
        Div right = new Div();
        right.setStyle("display:flex; gap:8px;");
        Button cancel = new Button(RequestMsg.get("REQO_Cancel"));
        cancel.setStyle("background:#FFFFFF; color:#334155; border:1px solid #CBD5E1; border-radius:8px; padding:8px 16px; cursor:pointer;");
        cancel.addEventListener(Events.ON_CLICK, e -> dlg.detach());
        right.appendChild(cancel);
        Button ok = new Button(RequestMsg.get("REQO_Save"));
        ok.setStyle("background:var(--reqo-color-primary, var(--zk-color-primary)); color:#FFFFFF; border:none; border-radius:8px; padding:8px 18px; font-weight:700; cursor:pointer;");
        ok.addEventListener(Events.ON_CLICK, e -> {
            String v = urlBox.getValue();
            dlg.detach();
            saveFolderUrl(r.get_ID(), Util.isEmpty(v, true) ? null : v.trim());
        });
        right.appendChild(ok);
        btns.appendChild(right);
        body.appendChild(btns);

        dlg.appendChild(body);
        dlg.setPage(getPage());
        dlg.doModal();
    }

    private void saveFolderUrl(int reqId, String url) {
        try {
            MRequest r = new MRequest(Env.getCtx(), reqId, null);
            if (r.get_ID() != reqId) return;
            r.set_ValueOfColumn("RKR_FolderUrl", url);
            r.saveEx();
            onSelectRequest(reqId); // recarrega o card
        } catch (Exception ex) {
            log.severe("Failed to save project folder: " + ex.getMessage());
            Messagebox.showDialog(RequestMsg.get("REQO_FolderSaveFailed", ex.getMessage()), Msg.getMsg(Env.getCtx(), "Error"),
                    Messagebox.OK, Messagebox.ERROR);
        }
    }

    /** "Solicitações relacionadas" (filhas via R_RequestRelated_ID nativo): lista as
     *  relacionadas + botão "Nova relacionada" (abre modal atribuindo a uma pessoa ou perfil). */
    private void renderSubdemands(MRequest r, boolean canInteract) {
        List<MRequest> kids = childrenOf(r.get_ID());
        Div head = new Div();
        head.setStyle("display:flex; align-items:center; gap:8px; margin-top:18px; margin-bottom:8px;");

        // título clicável (chevron + contador) → colapsa/expande a lista (seção "detalhes" da ref)
        Div titlePart = new Div();
        titlePart.setStyle("flex:1; display:flex; align-items:center; gap:6px;"
                + (kids.isEmpty() ? "" : " cursor:pointer; user-select:none;"));
        final Label chev = new Label(kids.isEmpty() ? "" : "▾");
        chev.setStyle("font-size:10px; color:#94A3B8; flex:none; width:10px;");
        titlePart.appendChild(chev);
        String count = kids.isEmpty() ? "" : "  ·  " + (kids.size() == 1 ? RequestMsg.get("REQO_ItemOne")
                : RequestMsg.get("REQO_ItemMany", kids.size()));
        Label hd = new Label(RequestMsg.get("REQO_RelatedHeader") + count);
        hd.setStyle("font-size:11px; font-weight:800; color:#94A3B8; letter-spacing:1px;");
        titlePart.appendChild(hd);
        head.appendChild(titlePart);
        if (canInteract) // criar relacionada = ação sobre a solicitação
            head.appendChild(iconBtn(RequestMsg.get("REQO_NewRelated"), RequestMsg.get("REQO_NewRelatedTooltip"),
                    () -> showNewSubdemandModal(r)));
        summaryView.appendChild(head);

        if (kids.isEmpty()) {
            Label empty = new Label(RequestMsg.get("REQO_NoRelated"));
            empty.setStyle("display:block; font-size:13px; color:#94A3B8; font-style:italic;");
            summaryView.appendChild(empty);
            return;
        }
        Div list = new Div();
        list.setStyle("display:flex; flex-direction:column; gap:6px;");
        for (MRequest k : kids) list.appendChild(subdemandRow(k));
        summaryView.appendChild(list);
        titlePart.addEventListener(Events.ON_CLICK, e -> {
            boolean vis = !list.isVisible();
            list.setVisible(vis);
            chev.setValue(vis ? "▾" : "▸");
        });
    }

    /** Uma linha de solicitação relacionada: dot de status, #nº + título, status, responsável — clicável abre. */
    private Div subdemandRow(MRequest k) {
        final int kid = k.get_ID();
        MStatus kst = MStatus.get(Env.getCtx(), k.getR_Status_ID());
        String kc = kst != null ? statusColor(kst) : "#94A3B8";
        Div row = new Div();
        row.setStyle("display:flex; align-items:center; gap:10px; border:1px solid #E2E8F0; border-left:3px solid " + kc
                + "; border-radius:10px; padding:9px 12px; background:#FFFFFF; cursor:pointer;");
        row.setTooltiptext(RequestMsg.get("REQO_OpenRequestNo", k.getDocumentNo()));
        Div dot = new Div();
        dot.setStyle("width:8px; height:8px; border-radius:50%; flex:none; background:" + kc + ";");
        row.appendChild(dot);
        String ktitle = k.get_ValueAsString("Title");
        if (Util.isEmpty(ktitle, true)) ktitle = k.getSummary();
        Div txt = new Div();
        txt.setStyle("flex:1; min-width:0; overflow:hidden; text-overflow:ellipsis; white-space:nowrap;");
        Label num = new Label("#" + k.getDocumentNo() + "  ");
        num.setStyle("font-size:11px; font-weight:700; color:#94A3B8;");
        Label tl = new Label(nz(ktitle, RequestMsg.get("REQO_NoTitle")));
        tl.setStyle("font-size:13px; font-weight:600; color:#0F172A;");
        txt.appendChild(num);
        txt.appendChild(tl);
        row.appendChild(txt);
        // próxima ação / prazo (vermelho se atrasado) — espelha a coluna "hoje" do print
        Timestamp kna = k.getDateNextAction();
        if (kna != null) {
            Label dt = new Label(isOverdue(kna) ? "! " + DF_DATE.format(kna) : DF_DATE.format(kna));
            dt.setStyle("font-size:11px; font-weight:700; flex:none; color:" + (isOverdue(kna) ? "#DC2626" : "#94A3B8") + ";");
            row.appendChild(dt);
        }
        Label stl = new Label(kst != null ? kst.getName() : "—");
        stl.setStyle("font-size:11px; font-weight:700; color:" + kc + "; flex:none;");
        row.appendChild(stl);
        int kowner = k.getSalesRep_ID();
        if (kowner > 0) {
            row.appendChild(avatarSmall(userName.getOrDefault(kowner, resolveUserName(kowner))));
        } else if (k.getAD_Role_ID() > 0) {
            Label rl = new Label(roleName.getOrDefault(k.getAD_Role_ID(), Msg.getElement(Env.getCtx(), "AD_Role_ID")));
            rl.setStyle("font-size:11px; color:#64748B; flex:none;");
            row.appendChild(rl);
        }
        row.addEventListener(Events.ON_CLICK, e -> navigateTo(kid));
        return row;
    }

    /** Filhas de uma solicitação pelo vínculo nativo R_RequestRelated_ID (mais recentes por último). */
    private List<MRequest> childrenOf(int parentId) {
        return RequestQueryService.childrenOf(parentId);
    }

    /** Modal "Nova solicitação relacionada": título + descrição + atribuição (pessoa OU perfil).
     *  Cria uma relacionada ligada por R_RequestRelated_ID, herdando tipo/org da origem. */
    private void showNewSubdemandModal(MRequest parent) {
        Window dlg = new Window();
        dlg.setTitle(RequestMsg.get("REQO_NewRelatedTitle", parent.getDocumentNo()));
        dlg.setWidth("460px");
        dlg.setBorder("normal");
        dlg.setClosable(true);
        dlg.setSizable(false);

        Div body = new Div();
        body.setStyle("padding:16px 18px; display:flex; flex-direction:column; gap:10px;");

        Label tl = new Label(Msg.getElement(Env.getCtx(), "Title"));
        tl.setStyle("font-size:13px; font-weight:600; color:#334155;");
        body.appendChild(tl);
        Textbox title = new Textbox();
        title.setWidth("100%");
        title.setStyle("padding:9px 11px; border:1px solid #CBD5E1; border-radius:8px; box-sizing:border-box;");
        body.appendChild(title);

        Label dl = new Label(Msg.getElement(Env.getCtx(), "Description"));
        dl.setStyle("font-size:13px; font-weight:600; color:#334155; margin-top:4px;");
        body.appendChild(dl);
        Textbox descr = new Textbox();
        descr.setMultiline(true);
        descr.setRows(3);
        descr.setWidth("100%");
        descr.setStyle("padding:9px 11px; border:1px solid #CBD5E1; border-radius:8px; box-sizing:border-box;");
        body.appendChild(descr);

        Label al = new Label(RequestMsg.get("REQO_AssignToPersonOrRole"));
        al.setStyle("font-size:13px; font-weight:600; color:#334155; margin-top:4px;");
        body.appendChild(al);
        Div assignRow = new Div();
        assignRow.setStyle("display:flex; gap:8px;");
        Combobox personCb = new Combobox();
        personCb.setPlaceholder(RequestMsg.get("REQO_PersonPlaceholder"));
        personCb.setStyle("flex:1;");
        for (MUser u : owners()) personCb.appendItem(u.getName());
        assignRow.appendChild(personCb);
        Combobox roleCb = new Combobox();
        roleCb.setPlaceholder(RequestMsg.get("REQO_RolePlaceholder"));
        roleCb.setStyle("flex:1;");
        for (Map.Entry<Integer, String> e : roleName.entrySet()) roleCb.appendItem(e.getValue());
        assignRow.appendChild(roleCb);
        body.appendChild(assignRow);

        Div btns = new Div();
        btns.setStyle("display:flex; justify-content:flex-end; gap:8px; margin-top:8px;");
        Button cancel = new Button(RequestMsg.get("REQO_Cancel"));
        cancel.setStyle("background:#FFFFFF; color:#334155; border:1px solid #CBD5E1; border-radius:8px; padding:8px 16px; cursor:pointer;");
        cancel.addEventListener(Events.ON_CLICK, e -> dlg.detach());
        btns.appendChild(cancel);
        Button ok = new Button(RequestMsg.get("REQO_CreateRelated"));
        ok.setStyle("background:var(--reqo-color-primary, var(--zk-color-primary)); color:#FFFFFF; border:none; border-radius:8px; padding:8px 18px; font-weight:700; cursor:pointer;");
        ok.addEventListener(Events.ON_CLICK, e -> {
            String t = title.getValue();
            if (Util.isEmpty(t, true)) { title.setFocus(true); return; }
            int userId = ownerByName.getOrDefault(valOf(personCb), 0);
            int roleId = roleByName.getOrDefault(valOf(roleCb), 0);
            dlg.detach();
            createSubdemand(parent, t.trim(), descr.getValue(), userId, roleId);
        });
        btns.appendChild(ok);
        body.appendChild(btns);

        dlg.appendChild(body);
        dlg.setPage(getPage());
        dlg.doModal();
    }

    /** Persiste a filha (herda tipo/org/prioridade da mãe, status default) e recarrega o detalhe. */
    private void createSubdemand(MRequest parent, String title, String descr, int userId, int roleId) {
        try {
            MRequest child = new MRequest(Env.getCtx(), 0, null);
            child.setAD_Org_ID(parent.getAD_Org_ID());
            child.setR_RequestType_ID(parent.getR_RequestType_ID());
            child.set_ValueOfColumn("Title", title);
            child.setSummary(Util.isEmpty(descr, true) ? title : descr.trim());
            int stId = defaultStatusId();
            if (stId > 0) child.setR_Status_ID(stId);
            child.setPriority(parent.getPriority() != null ? parent.getPriority() : X_R_Request.PRIORITY_Medium);
            // SalesRep_ID é NOT NULL no R_Request: pessoa escolhida, senão o criador (igual onSave)
            child.setSalesRep_ID(userId > 0 ? userId : Env.getAD_User_ID(Env.getCtx()));
            if (roleId > 0) child.setAD_Role_ID(roleId);
            child.setR_RequestRelated_ID(parent.get_ID());
            child.saveEx();
            refreshCurrentView();
            onSelectRequest(parent.get_ID()); // recarrega mãe → a nova filha aparece na lista
        } catch (Exception ex) {
            log.severe("Failed to create related request: " + ex.getMessage());
            Messagebox.showDialog(RequestMsg.get("REQO_CreateRelatedFailed", ex.getMessage()), Msg.getMsg(Env.getCtx(), "Error"),
                    Messagebox.OK, Messagebox.ERROR);
        }
    }

    /** Modal "Assumir": impulsivo (qualquer um com edição) mas exige justificativa — que fica
     *  no histórico pro responsável anterior enxergar quem tomou e por quê. */
    private void showAssumeModal(MRequest r) {
        int prevOwner = r.getSalesRep_ID();
        String prevName = prevOwner > 0 ? userName.getOrDefault(prevOwner, resolveUserName(prevOwner)) : RequestMsg.get("REQO_Nobody");

        Window dlg = new Window();
        dlg.setTitle(RequestMsg.get("REQO_AssumeTitle", r.getDocumentNo()));
        dlg.setWidth("460px");
        dlg.setBorder("normal");
        dlg.setClosable(true);
        dlg.setSizable(false);

        Div body = new Div();
        body.setStyle("padding:16px 18px; display:flex; flex-direction:column; gap:10px;");

        Label ctx = new Label(RequestMsg.get("REQO_AssumeContext", prevName));
        ctx.setStyle("font-size:13px; color:#475569; line-height:1.4;");
        body.appendChild(ctx);

        Label jl = new Label(RequestMsg.get("REQO_Justification"));
        jl.setStyle("font-size:13px; font-weight:600; color:#334155; margin-top:4px;");
        body.appendChild(jl);
        Textbox reason = new Textbox();
        reason.setMultiline(true);
        reason.setRows(3);
        reason.setWidth("100%");
        reason.setPlaceholder(RequestMsg.get("REQO_AssumeReasonPlaceholder"));
        reason.setStyle("padding:9px 11px; border:1px solid #CBD5E1; border-radius:8px; box-sizing:border-box;");
        body.appendChild(reason);

        Div btns = new Div();
        btns.setStyle("display:flex; justify-content:flex-end; gap:8px; margin-top:8px;");
        Button cancel = new Button(RequestMsg.get("REQO_Cancel"));
        cancel.setStyle("background:#FFFFFF; color:#334155; border:1px solid #CBD5E1; border-radius:8px; padding:8px 16px; cursor:pointer;");
        cancel.addEventListener(Events.ON_CLICK, e -> dlg.detach());
        btns.appendChild(cancel);
        Button ok = new Button(RequestMsg.get("REQO_Assume"));
        ok.setStyle("background:var(--reqo-color-primary, var(--zk-color-primary)); color:#FFFFFF; border:none; border-radius:8px; padding:8px 18px; font-weight:700; cursor:pointer;");
        ok.addEventListener(Events.ON_CLICK, e -> {
            String j = reason.getValue();
            if (Util.isEmpty(j, true)) { reason.setFocus(true); return; }
            dlg.detach();
            assumeRequest(r, j.trim(), prevName);
        });
        btns.appendChild(ok);
        body.appendChild(btns);

        dlg.appendChild(body);
        dlg.setPage(getPage());
        dlg.doModal();
    }

    /** Troca o responsável pra o usuário logado + registra a troca no histórico (visível pro
     *  responsável anterior) + recarrega o detalhe. */
    private void assumeRequest(MRequest r, String justification, String prevName) {
        try {
            MRequest fresh = loadCurrentRequest();
            if (fresh == null) return; // removida por outra sessão
            int me = Env.getAD_User_ID(Env.getCtx());
            fresh.setSalesRep_ID(me);
            fresh.saveEx();
            MRequestUpdate u = new MRequestUpdate(fresh);
            u.setResult(RequestMsg.get("REQO_AssumedNote", prevName, justification));
            u.saveEx();
            refreshCurrentView();            // responsável mudou → reflete na lista/board
            onSelectRequest(fresh.get_ID()); // recarrega detalhe + timeline
        } catch (Exception ex) {
            log.severe("Failed to take over request: " + ex.getMessage());
            Messagebox.showDialog(RequestMsg.get("REQO_AssumeFailed", ex.getMessage()), Msg.getMsg(Env.getCtx(), "Error"),
                    Messagebox.OK, Messagebox.ERROR);
        }
    }

    /** Barra de ações do orquestrador — botões vêm de getAvailableActions
     *  (config declarativa RKR_Request_Transition por tipo+status). Vazio = sem barra. */
    private void renderActionBar(List<MRequestTransition> actions) {
        if (actions == null || actions.isEmpty()) return;
        Div bar = new Div();
        // barra de ações FLUI naturalmente após os detalhes (NÃO sticky — sticky no bottom
        // cobria a descrição/detalhes que ainda não rolaram). Scroll único, nada escondido.
        bar.setStyle("display:flex; flex-wrap:wrap; gap:8px; margin-top:16px; padding:14px 0 10px 0; "
                + "border-top:1px solid #E2E8F0; background:#FFFFFF;");
        for (MRequestTransition tr : actions) {
            boolean primary = MRequestTransition.ACTIONCODE_Complete.equals(tr.getRKR_ActionCode());
            Button b = new Button(tr.getName());
            b.setStyle(primary
                    ? "background:var(--reqo-color-primary, var(--zk-color-primary)) !important; color:#FFFFFF !important; border:none !important; border-radius:8px; padding:8px 16px; font-weight:700; cursor:pointer; font-size:13px;"
                    : "background:#FFFFFF !important; color:#334155 !important; border:1px solid #CBD5E1 !important; border-radius:8px; padding:8px 14px; font-weight:600; cursor:pointer; font-size:13px;");
            if (!Util.isEmpty(tr.getDescription(), true)) b.setTooltiptext(tr.getDescription());
            final MRequestTransition ftr = tr;
            b.addEventListener(Events.ON_CLICK, e -> onExecuteAction(ftr));
            bar.appendChild(b);
        }
        summaryView.appendChild(bar);
    }

    /** Navegador de registros: ◀ posição ▶ sobre a lista filtrada atual (listbox).
     *  Some do contexto se a solicitação aberta não está na lista (ex.: subdemanda avulsa). */
    private Component buildRecordNav() {
        int size = listModel.size(), idx = -1;
        for (int i = 0; i < size; i++)
            if (listModel.get(i).getR_Request_ID() == currentRequestId) { idx = i; break; }
        Div nav = new Div();
        nav.setStyle("display:inline-flex; align-items:center; gap:4px; flex:none;");
        final int fidx = idx;
        nav.appendChild(navArrow("◀", RequestMsg.get("REQO_PreviousInList"), idx > 0, () -> gotoListIndex(fidx - 1)));
        Label pos = new Label(idx >= 0 ? (idx + 1) + " / " + size : "—");
        pos.setStyle("font-size:11px; font-weight:700; color:#94A3B8; min-width:40px; text-align:center;");
        nav.appendChild(pos);
        nav.appendChild(navArrow("▶", RequestMsg.get("REQO_NextInList"), idx >= 0 && idx < size - 1, () -> gotoListIndex(fidx + 1)));
        return nav;
    }

    private Button navArrow(String glyph, String tip, boolean enabled, Runnable action) {
        Button b = new Button(glyph);
        b.setStyle("background:#FFFFFF !important; color:" + (enabled ? "#64748B" : "#CBD5E1") + " !important; border:1px solid #E2E8F0 !important; "
                + "border-radius:7px; padding:3px 9px; font-size:12px; cursor:" + (enabled ? "pointer" : "default") + ";");
        b.setTooltiptext(tip);
        if (enabled) b.addEventListener(Events.ON_CLICK, e -> action.run());
        else b.setDisabled(true);
        return b;
    }

    /** Pula pro registro de índice i na lista filtrada (mesmo caminho do clique na linha). */
    private void gotoListIndex(int i) {
        if (i < 0 || i >= listModel.size()) return;
        navigateTo(listModel.get(i).getR_Request_ID());
    }

    /** Botão discreto (zoom/editar) do cabeçalho do detalhe. */
    private Button iconBtn(String label, String tip, Runnable action) {
        Button b = new Button(label);
        // !important vence a regra do tema que pinta todo botão de Window modal de roxo
        // (.z-window-modal .z-button → var(--rk-color-primary) !important), aplicada no popup do kanban.
        b.setStyle("background:#FFFFFF !important; color:#64748B !important; border:1px solid #E2E8F0 !important; "
                + "border-radius:8px; padding:5px 12px; font-weight:600; cursor:pointer; font-size:12px;");
        b.setTooltiptext(tip);
        b.addEventListener(Events.ON_CLICK, e -> action.run());
        return b;
    }

    /** Célula do card de 4 colunas: rótulo em caixa-alta + valor. */
    private Div cardCell(String label, Component value, boolean leftBorder) {
        Div cell = new Div();
        cell.setStyle("padding:12px 14px;" + (leftBorder ? " border-left:1px solid #E2E8F0;" : ""));
        Label l = new Label(label);
        l.setStyle("display:block; font-size:10px; font-weight:800; color:#94A3B8; letter-spacing:.8px; margin-bottom:6px;");
        cell.appendChild(l);
        cell.appendChild(value);
        return cell;
    }

    private Div bigValue(String text, String color) {
        Div d = new Div();
        d.setStyle("display:inline-flex; align-items:center;");
        Label l = new Label(text);
        l.setStyle("font-size:15px; font-weight:700; color:" + color + ";");
        d.appendChild(l);
        return d;
    }

    private Div avatarSmall(String name) {
        Div a = new Div();
        a.setStyle("width:24px; height:24px; border-radius:50%; flex:none; background:var(--reqo-color-primary, var(--zk-color-primary)); color:#FFFFFF; "
                + "display:inline-flex; align-items:center; justify-content:center; font-size:10px; font-weight:700;");
        a.appendChild(new Label(initials(name)));
        return a;
    }

    /** Linha label/valor da seção Informações (grid 2 colunas). */
    private void infoRow(Div grid, String label, String value) {
        Label l = new Label(label);
        l.setStyle("font-size:13px; color:#94A3B8;");
        grid.appendChild(l);
        Label v = new Label(value != null ? value : "—");
        v.setStyle("font-size:13px; color:#334155; font-weight:600;");
        grid.appendChild(v);
    }

    private String nz(String s, String def) {
        return Util.isEmpty(s, true) ? def : s.trim();
    }

    /** "Quem vê": nível de confidencialidade nativo (A/C/I/P) + o que significa — hoje A/C/I viravam
     *  só um rótulo solto ("Interno") sem dizer o alcance. Alinha com o modelo de acesso. */
    private String confidentialDescriptive(String ct) {
        if (Util.isEmpty(ct, true)) ct = "A";
        switch (ct) {
            case "A": return RequestMsg.get("REQO_VisibilityPublic");
            case "C": return RequestMsg.get("REQO_VisibilityPartner");
            case "I": return RequestMsg.get("REQO_VisibilityInternal");
            case "P": return RequestMsg.get("REQO_VisibilityPrivate");
            default:  return confidentialLabelByValue.getOrDefault(ct, RequestMsg.get("REQO_ConfidentialPublic"));
        }
    }

    /** Acesso rápido aos registros relacionados: FKs nativas de R_Request (parceiro,
     *  pedido, projeto, fatura, etc.) + o par genérico AD_Table_ID/Record_ID. Cada chip
     *  dá zoom na janela nativa do registro (AEnv.zoom). Só mostra os que estão setados. */
    private void renderRelatedLinks(MRequest r) {
        List<int[]> links = new ArrayList<>();            // {tableId, recordId}
        List<String> labels = new ArrayList<>();
        // rótulo = nome do elemento da FK no core (já traduzido)
        for (String fk : new String[]{ "C_BPartner_ID", "AD_User_ID", "C_Project_ID", "C_Order_ID", "C_Invoice_ID",
                "C_Payment_ID", "M_InOut_ID", "M_Product_ID", "A_Asset_ID", "C_Activity_ID", "C_Campaign_ID" })
            relAdd(links, labels, Msg.getElement(Env.getCtx(), fk), fk.substring(0, fk.length() - 3), r.get_ValueAsInt(fk));
        // par genérico Tabela / ID do Registro
        int gTableId = r.get_ValueAsInt("AD_Table_ID"), gRecId = r.get_ValueAsInt("Record_ID");
        if (gTableId > 0 && gRecId > 0) {
            MTable gt = MTable.get(Env.getCtx(), gTableId);
            links.add(new int[]{ gTableId, gRecId });
            String recLbl = RequestMsg.get("REQO_Record");
            labels.add(relLabel(recLbl, gt != null ? gt.getTableName() : null, gRecId, recLbl));
        }
        if (links.isEmpty()) return;

        Label hd = new Label(RequestMsg.get("REQO_LinkedRecordsHeader"));
        hd.setStyle("display:block; font-size:11px; font-weight:800; color:#94A3B8; letter-spacing:1px; margin:4px 0 8px;");
        summaryView.appendChild(hd);
        Div row = new Div();
        row.setStyle("display:flex; flex-wrap:wrap; gap:8px; margin-bottom:16px;");
        for (int i = 0; i < links.size(); i++) {
            final int tableId = links.get(i)[0], recId = links.get(i)[1];
            if (tableId <= 0 || recId <= 0) continue;
            Button chip = new Button(labels.get(i));
            chip.setStyle("background:#F8FAFC; color:#334155; border:1px solid #E2E8F0; border-radius:999px; "
                    + "padding:5px 13px; font-size:12px; font-weight:600; cursor:pointer;");
            chip.setTooltiptext(RequestMsg.get("REQO_OpenInNativeWindow"));
            chip.addEventListener(Events.ON_CLICK, e -> smartZoom(tableId, recId));
            row.appendChild(chip);
        }
        summaryView.appendChild(row);
    }

    private void relAdd(List<int[]> links, List<String> labels, String label, String tableName, int recordId) {
        if (recordId <= 0) return;
        int tableId = MTable.getTable_ID(tableName);
        if (tableId <= 0) return;
        links.add(new int[]{ tableId, recordId });
        labels.add(relLabel(label, tableName, recordId, label));
    }

    /** "<rótulo> · <identificador>" quando dá pra resolver barato (Name/DocumentNo/Value); senão só o rótulo. */
    private String relLabel(String label, String tableName, int recordId, String fallback) {
        String id = resolveRecordIdentifier(tableName, recordId);
        return Util.isEmpty(id, true) ? fallback : label + " · " + id;
    }

    /** Identificador curto do registro via a coluna de nome usual da tabela (1 query leve). */
    private String resolveRecordIdentifier(String tableName, int recordId) {
        return RequestQueryService.recordIdentifier(tableName, recordId);
    }

    /** Zoom pro registro vinculado. AD_User tem a janela padrão "Usuário" (108); se o registro
     *  for um lead (IsSalesLead/IsVendorLead), manda pra janela "Lead" (53153) quando o papel
     *  tem acesso. Demais casos (e lead sem acesso à janela): zoom nativo padrão da tabela. */
    private void smartZoom(int tableId, int recId) {
        if (recId > 0 && tableId == MTable.getTable_ID("AD_User") && isLead(recId)
                && MRole.getDefault().getWindowAccess(LEAD_WINDOW_ID) != null) {
            MQuery q = new MQuery("AD_User");
            q.addRestriction("AD_User_ID", MQuery.EQUAL, recId);
            q.setRecordCount(1);
            AEnv.zoom(LEAD_WINDOW_ID, q);
            return;
        }
        AEnv.zoom(tableId, recId);
    }

    /** Registro AD_User é um lead (sales ou vendor)? 1 query leve. */
    private boolean isLead(int userId) {
        return RequestQueryService.isLead(userId);
    }

    /** A AÇÃO exige o que precisa: se roteia (REASSIGN/CREATE_CHILD) ou pede
     *  ConfirmPrompt, abre modal coletando destino + observação; senão executa direto. */
    private void onExecuteAction(MRequestTransition tr) {
        if (currentRequestId <= 0) return;
        boolean needsRouting = false, createsChild = false;
        for (MRequestEffect ef : OrchestratorService.get().getEffects(tr, null)) {
            String t = ef.getRKR_EffectType();
            if (X_RKR_Request_Effect.RKR_EFFECTTYPE_CreateChild.equals(t)) {
                createsChild = true; needsRouting = true;
            } else if (X_RKR_Request_Effect.RKR_EFFECTTYPE_Reassign.equals(t)
                    && !X_RKR_Request_Effect.RKR_ROUTINGMODE_Fixed.equals(ef.getRKR_RoutingMode())) {
                needsRouting = true;
            }
        }
        String prompt = tr.getRKR_ConfirmPrompt();
        if (!needsRouting && Util.isEmpty(prompt, true))
            runAction(tr, new ActionInput()); // ação simples (ex.: Iniciar/Concluir): executa direto
        else
            showActionModal(tr, prompt, needsRouting, createsChild);
    }

    /** Modal que coleta o que a ação exige: motivo/descrição + responsável destino. */
    private void showActionModal(MRequestTransition tr, String prompt, boolean needsRouting, boolean createsChild) {
        Window dlg = new Window();
        dlg.setTitle(tr.getName());
        dlg.setWidth("440px");
        dlg.setBorder("normal");
        dlg.setClosable(true);
        dlg.setSizable(false);

        Div body = new Div();
        body.setStyle("padding:16px 18px; display:flex; flex-direction:column; gap:10px;");
        boolean reasonRequired = !Util.isEmpty(prompt, true);
        Label rl = new Label(reasonRequired ? prompt : (createsChild ? RequestMsg.get("REQO_WhatWillBeAsked") : RequestMsg.get("REQO_NoteOptional")));
        rl.setStyle("font-size:13px; font-weight:600; color:#334155;");
        body.appendChild(rl);
        Textbox reason = new Textbox();
        reason.setMultiline(true);
        reason.setRows(3);
        reason.setWidth("100%");
        reason.setStyle("padding:9px 11px; border:1px solid #CBD5E1; border-radius:8px; box-sizing:border-box;");
        body.appendChild(reason);

        final Combobox respCombo;
        if (needsRouting) {
            Label dl = new Label(createsChild ? RequestMsg.get("REQO_AssignRelatedTo") : RequestMsg.get("REQO_NewResponsible"));
            dl.setStyle("font-size:13px; font-weight:600; color:#334155; margin-top:4px;");
            body.appendChild(dl);
            respCombo = new Combobox();
            respCombo.setWidth("100%");
            for (MUser u : owners()) respCombo.appendItem(u.getName());
            body.appendChild(respCombo);
        } else {
            respCombo = null;
        }

        Div btns = new Div();
        btns.setStyle("display:flex; justify-content:flex-end; gap:8px; margin-top:8px;");
        Button cancel = new Button(RequestMsg.get("REQO_Cancel"));
        cancel.setStyle("background:#FFFFFF; color:#334155; border:1px solid #CBD5E1; border-radius:8px; padding:8px 16px; cursor:pointer;");
        cancel.addEventListener(Events.ON_CLICK, e -> dlg.detach());
        btns.appendChild(cancel);
        Button ok = new Button(RequestMsg.get("REQO_Confirm"));
        ok.setStyle("background:var(--reqo-color-primary, var(--zk-color-primary)); color:#FFFFFF; border:none; border-radius:8px; padding:8px 18px; font-weight:700; cursor:pointer;");
        ok.addEventListener(Events.ON_CLICK, e -> {
            String note = reason.getValue();
            if (reasonRequired && Util.isEmpty(note, true)) { reason.setFocus(true); return; }
            int userId = respCombo != null ? ownerByName.getOrDefault(valOf(respCombo), 0) : 0;
            if (needsRouting && userId <= 0) { respCombo.setFocus(true); return; }
            dlg.detach();
            runAction(tr, new ActionInput().setNote(note).setRouteUserId(userId));
        });
        btns.appendChild(ok);
        body.appendChild(btns);

        dlg.appendChild(body);
        dlg.setPage(getPage());
        dlg.doModal();
    }

    /** Executa a ação pelo motor em transação própria (atômica) + recarrega. */
    private void runAction(MRequestTransition tr, ActionInput input) {
        final int reqId = currentRequestId;
        final String code = tr.getRKR_ActionCode();
        final org.riskora.request.engine.ActionResult[] res = { null };
        try {
            Trx.run(trxName -> res[0] = new OrchestratorEngine(Env.getCtx(), trxName).executeAction(reqId, code, input));
            onSelectRequest(reqId); // recarrega detalhe + timeline + status
            refreshCurrentView();   // status pode ter mudado (ex.: encerrou → some da lista/board)
            offerOpenCreated(res[0]); // Fase D: se a ação criou um registro, oferece abri-lo
        } catch (Exception ex) {
            Messagebox.showDialog(RequestMsg.get("REQO_ActionFailed", ex.getMessage()),
                    Msg.getMsg(Env.getCtx(), "Error"), Messagebox.OK, Messagebox.ERROR);
        }
    }

    /** Fase D (navegação): após uma ação que cria um registro (CREATE_RECORD/CREATE_CHILD),
     *  oferece abri-lo na janela nativa (AEnv.zoom ao novo PK). Afordance opcional, não intrusivo. */
    private void offerOpenCreated(org.riskora.request.engine.ActionResult r) {
        if (r == null || !r.hasCreatedRecord()) return;
        final int tid = r.getCreatedTableId(), rid = r.getCreatedRecordId();
        org.zkoss.zul.Messagebox.show(RequestMsg.get("REQO_OpenCreatedRecord"), RequestMsg.get("REQO_RecordCreated"),
                org.zkoss.zul.Messagebox.OK | org.zkoss.zul.Messagebox.CANCEL, org.zkoss.zul.Messagebox.INFORMATION,
                (org.zkoss.zk.ui.event.EventListener<org.zkoss.zk.ui.event.Event>) e -> {
                    if (org.zkoss.zul.Messagebox.ON_OK.equals(e.getName())) AEnv.zoom(tid, rid);
                });
    }

    private Div statusChip(MStatus s) {
        Div d = new Div();
        d.setStyle("display:inline-flex; align-items:center; gap:6px; padding:4px 10px; background:#F1F5F9; "
                + "border:1px solid #E2E8F0; border-radius:8px; font-size:12px;");
        Div dot = new Div();
        dot.setStyle("width:8px; height:8px; border-radius:50%; flex:none; background:"
                + (s != null ? statusColor(s) : "#94A3B8") + ";");
        d.appendChild(dot);
        Label v = new Label(s != null ? s.getName() : "—");
        v.setStyle("color:#0F172A; font-weight:600;");
        d.appendChild(v);
        return d;
    }

    /** Feed de atividade: notas (R_RequestUpdate) + mudanças de estado (R_RequestAction)
     *  intercaladas em ordem cronológica (mais antigo em cima). */
    private void loadIterations(MRequest r) {
        iterationsBox.getChildren().clear();
        List<FeedEntry> feed = new ArrayList<>();
        MRequestUpdate[] ups = r.getUpdates(null);
        if (ups != null) for (MRequestUpdate u : ups) feed.add(FeedEntry.note(u));
        feed.addAll(buildChangeEntries(r));
        feed.sort((a, b) -> {
            long ta = a.time != null ? a.time.getTime() : 0L;
            long tb = b.time != null ? b.time.getTime() : 0L;
            return Long.compare(ta, tb);
        });
        if (feed.isEmpty()) {
            Label empty = new Label(RequestMsg.get("REQO_NoActivityYet"));
            empty.setStyle("color:#94A3B8; font-size:13px;");
            iterationsBox.appendChild(empty);
            return;
        }
        for (int k = 0; k < feed.size(); k++) {
            FeedEntry fe = feed.get(k);
            boolean last = (k == feed.size() - 1);
            iterationsBox.appendChild(fe.isNote ? renderNoteEntry(fe.note, last) : renderChangeEntry(fe, last));
        }
    }

    /** Balão de nota (R_RequestUpdate): avatar + autor/data + badge de visibilidade + texto + anexos. */
    private Div renderNoteEntry(MRequestUpdate u, boolean last) {
        Timestamp ts = u.getCreated();
        String who = resolveUserName(u.getCreatedBy());
        Div item = new Div();
        item.setStyle("position:relative; margin-left:14px; padding:0 0 " + (last ? "2px" : "18px") + " 30px; "
                + "border-left:2px solid " + (last ? "transparent" : "#E2E8F0") + ";");
        Div avatar = new Div();
        avatar.setStyle("position:absolute; left:-15px; top:0; width:28px; height:28px; border-radius:50%; "
                + "background:var(--reqo-color-primary, var(--zk-color-primary)); color:#FFFFFF; display:flex; align-items:center; justify-content:center; "
                + "font-size:11px; font-weight:700; border:2px solid #FFFFFF;");
        avatar.appendChild(new Label(initials(who)));
        item.appendChild(avatar);
        Div hdr = new Div();
        hdr.setStyle("display:flex; align-items:baseline; gap:8px; margin-bottom:4px; padding-top:5px;");
        Label nm = new Label(who);
        nm.setStyle("font-size:12px; font-weight:700; color:#0F172A;");
        hdr.appendChild(nm);
        Label tm = new Label(ts != null ? DF.format(ts) : "");
        tm.setStyle("font-size:11px; color:#94A3B8;");
        hdr.appendChild(tm);
        String conf = u.getConfidentialTypeEntry();
        if (conf != null && !"A".equals(conf)) {
            Label cb = new Label(confidentialLabelByValue.getOrDefault(conf, conf));
            cb.setStyle("font-size:10px; font-weight:700; color:#92400E; background:#FEF3C7; "
                    + "border:1px solid #FDE68A; border-radius:999px; padding:1px 8px;");
            hdr.appendChild(cb);
        }
        // Zoom pra aba de Atualização da janela nativa (gated por acesso à AD_Window 201).
        if (canZoom) {
            Div zsp = new Div(); zsp.setStyle("flex:1;"); hdr.appendChild(zsp);
            final int updId = u.getR_RequestUpdate_ID();
            Label zoomUpd = new Label(RequestMsg.get("REQO_OpenLink"));
            zoomUpd.setStyle("font-size:10px; font-weight:700; color:#64748B; cursor:pointer;");
            zoomUpd.setTooltiptext(RequestMsg.get("REQO_OpenUpdateTooltip"));
            zoomUpd.addEventListener(Events.ON_CLICK, e -> AEnv.zoom(X_R_RequestUpdate.Table_ID, updId));
            hdr.appendChild(zoomUpd);
        }
        item.appendChild(hdr);
        Div bubble = new Div();
        bubble.setStyle("background:#F8FAFC; border:1px solid #E2E8F0; border-radius:10px; padding:8px 12px;");
        Label body = new Label(u.getResult());
        body.setStyle("display:block; font-size:13px; color:#0F172A; white-space:pre-wrap; word-break:break-word;");
        bubble.appendChild(body);
        Div chips = new Div();
        bubble.appendChild(chips);
        renderChips(chips, X_R_RequestUpdate.Table_ID, u.getR_RequestUpdate_ID(), false);
        item.appendChild(bubble);
        return item;
    }

    /** Linha de mudança de estado (R_RequestAction): discreta, "campo: de → para". */
    private Div renderChangeEntry(FeedEntry fe, boolean last) {
        Div item = new Div();
        item.setStyle("position:relative; margin-left:14px; padding:0 0 " + (last ? "2px" : "18px") + " 30px; "
                + "border-left:2px solid " + (last ? "transparent" : "#E2E8F0") + ";");
        Div icon = new Div();
        icon.setStyle("position:absolute; left:-11px; top:2px; width:20px; height:20px; border-radius:50%; "
                + "background:#E2E8F0; color:#64748B; display:flex; align-items:center; justify-content:center; "
                + "font-size:11px; font-weight:700; border:2px solid #FFFFFF;");
        icon.appendChild(new Label("⟳"));
        item.appendChild(icon);
        Div hdr = new Div();
        hdr.setStyle("display:flex; align-items:baseline; gap:8px; padding-top:2px;");
        Label nm = new Label(resolveUserName(fe.byUser));
        nm.setStyle("font-size:11px; font-weight:700; color:#64748B;");
        hdr.appendChild(nm);
        Label tm = new Label(fe.time != null ? DF.format(fe.time) : "");
        tm.setStyle("font-size:11px; color:#94A3B8;");
        hdr.appendChild(tm);
        item.appendChild(hdr);
        Div lines = new Div();
        lines.setStyle("margin-top:2px;");
        for (String[] ch : fe.changes) {
            Div line = new Div();
            line.setStyle("font-size:12px; line-height:1.5;");
            Label lbl = new Label(ch[0] + ": ");
            lbl.setStyle("font-weight:700; color:#334155;");
            Label from = new Label(ch[1]);
            from.setStyle("color:#94A3B8; text-decoration:line-through;");
            Label arrow = new Label(" → ");
            arrow.setStyle("color:#94A3B8;");
            Label to = new Label(ch[2]);
            to.setStyle("color:#0F172A; font-weight:600;");
            line.appendChild(lbl); line.appendChild(from); line.appendChild(arrow); line.appendChild(to);
            lines.appendChild(line);
        }
        item.appendChild(lines);
        return item;
    }

    /** Reconstrói eventos "de → para" a partir do R_RequestAction (log esparso de valores antigos). */
    private List<FeedEntry> buildChangeEntries(MRequest r) {
        List<FeedEntry> result = new ArrayList<>();
        MRequestAction[] actions = r.getActions(); // Created DESC (mais novo primeiro)
        if (actions == null || actions.length == 0) return result;
        Map<String, Object> current = new HashMap<>();
        for (String col : FEED_COLS) current.put(col, r.get_Value(col));
        // DESC → caminha do mais novo pro mais antigo, "rebobinando" o valor a cada evento
        for (MRequestAction a : actions) {
            Set<String> nulls = new HashSet<>();
            String nc = a.get_ValueAsString("NullColumns");
            if (nc != null && !nc.isEmpty()) nulls.addAll(Arrays.asList(nc.split(";")));
            List<String[]> changes = new ArrayList<>();
            for (String col : FEED_COLS) {
                boolean changed = nulls.contains(col) || a.get_Value(col) != null;
                if (!changed) continue;
                Object oldVal = nulls.contains(col) ? null : a.get_Value(col);
                Object newVal = current.get(col);
                changes.add(new String[]{ feedLabel(col), formatFeedValue(col, oldVal), formatFeedValue(col, newVal) });
                current.put(col, oldVal); // rebobina
            }
            if (!changes.isEmpty()) result.add(FeedEntry.change(a.getCreated(), a.getCreatedBy(), changes));
        }
        return result;
    }

    private String feedLabel(String col) {
        switch (col) {
            case "R_Status_ID":
            case "AD_Role_ID":
            case "R_Group_ID":
            case "Priority": return Msg.getElement(Env.getCtx(), col);
            case "SalesRep_ID": return RequestMsg.get("REQO_Responsible");
            case "ConfidentialType": return RequestMsg.get("REQO_Confidentiality");
            case "DateNextAction": return RequestMsg.get("REQO_NextAction");
            case "StartDate": return RequestMsg.get("REQO_StartDate");
            case "DateCompletePlan": return RequestMsg.get("REQO_PlannedCompletion");
            default: return col;
        }
    }

    private String formatFeedValue(String col, Object val) {
        if (val == null) return "—";
        switch (col) {
            case "R_Status_ID": return statusName.getOrDefault(asInt(val), "—");
            case "SalesRep_ID": return resolveUserName(asInt(val));
            case "AD_Role_ID": return roleName.getOrDefault(asInt(val), "—");
            case "R_Group_ID": return groupName.getOrDefault(asInt(val), "—");
            case "Priority": return priorityLabelOf(String.valueOf(val));
            case "ConfidentialType": return confidentialLabelByValue.getOrDefault(String.valueOf(val), String.valueOf(val));
            case "DateNextAction":
            case "StartDate":
            case "DateCompletePlan":
                return (val instanceof Date) ? DF_DATE.format((Date) val) : String.valueOf(val);
            default: return String.valueOf(val);
        }
    }

    private int asInt(Object val) {
        if (val instanceof Number) return ((Number) val).intValue();
        try { return Integer.parseInt(String.valueOf(val)); } catch (Exception e) { return 0; }
    }

    private String resolveUserName(int userId) {
        if (userId <= 0) return "—";
        String n = userName.get(userId);
        if (n != null) return n;
        MUser u = MUser.get(Env.getCtx(), userId);
        if (u != null && u.getName() != null) { userName.put(userId, u.getName()); return u.getName(); }
        return "—";
    }

    /** Entrada do feed: nota (R_RequestUpdate) OU mudança de estado (lista de [campo, de, para]). */
    private static final class FeedEntry {
        final Timestamp time;
        final boolean isNote;
        final MRequestUpdate note;
        final int byUser;
        final List<String[]> changes;
        private FeedEntry(Timestamp time, boolean isNote, MRequestUpdate note, int byUser, List<String[]> changes) {
            this.time = time; this.isNote = isNote; this.note = note; this.byUser = byUser; this.changes = changes;
        }
        static FeedEntry note(MRequestUpdate u) { return new FeedEntry(u.getCreated(), true, u, u.getCreatedBy(), null); }
        static FeedEntry change(Timestamp t, int by, List<String[]> ch) { return new FeedEntry(t, false, null, by, ch); }
    }

    private String initials(String name) {
        if (name == null || name.trim().isEmpty()) return "?";
        String[] p = name.trim().split("\\s+");
        if (p.length == 1) return p[0].substring(0, Math.min(2, p[0].length())).toUpperCase();
        return ("" + p[0].charAt(0) + p[p.length - 1].charAt(0)).toUpperCase();
    }

    /** Carrega a demanda atual; se sumiu (removida por outra sessão), avisa, limpa o
     *  estado e retorna null — evita PO stale (Record_ID=0/AD_Client_ID=0 → cross-tenant no saveEx). */
    private MRequest loadCurrentRequest() {
        MRequest r = new MRequest(Env.getCtx(), currentRequestId, null);
        if (r.get_ID() != currentRequestId) {
            Messagebox.showDialog(RequestMsg.get("REQO_RequestNoLongerExists"),
                    RequestMsg.get("REQO_RequestUnavailable"), Messagebox.OK, Messagebox.EXCLAMATION);
            currentRequestId = 0;
            reloadList();
            onNew();
            return null;
        }
        return r;
    }

    private void onSave() {
        String summary = summaryBox.getValue();
        if (Util.isEmpty(summary, true)) {
            Messagebox.showDialog(RequestMsg.get("REQO_DescribeBeforeSave"), RequestMsg.get("REQO_RequiredField"),
                    Messagebox.OK, Messagebox.EXCLAMATION);
            return;
        }
        int typeId = typeByName.getOrDefault(valOf(typeCombo), 0);
        if (typeId <= 0) {
            Messagebox.showDialog(RequestMsg.get("REQO_SelectRequestType"), RequestMsg.get("REQO_RequiredField"),
                    Messagebox.OK, Messagebox.EXCLAMATION);
            return;
        }
        try {
            boolean wasNew = currentRequestId == 0;
            MRequest r;
            if (wasNew) {
                r = new MRequest(Env.getCtx(), 0, null);
                r.setAD_Org_ID(0);
            } else {
                r = loadCurrentRequest();
                if (r == null) return; // demanda removida — já avisou e limpou
            }
            r.setSummary(summary.trim());
            r.setR_RequestType_ID(typeId);
            int catId = categoryByName.getOrDefault(valOf(categoryCombo), 0);
            if (catId > 0) r.setR_Category_ID(catId);
            int stId = statusByName.getOrDefault(valOf(statusCombo), 0);
            if (stId > 0) r.setR_Status_ID(stId);
            r.setPriority(priorityByLabel.getOrDefault(valOf(priorityCombo), X_R_Request.PRIORITY_Medium));
            int ownerId = ownerByName.getOrDefault(valOf(ownerCombo), 0);
            r.setSalesRep_ID(ownerId > 0 ? ownerId : Env.getAD_User_ID(Env.getCtx()));
            String title = titleBox.getValue();
            r.set_ValueOfColumn("Title", Util.isEmpty(title, true) ? null : title.trim());
            r.setDateNextAction(toTs(dateNextActionBox));
            r.setStartDate(toTs(startDateBox));
            r.setDateCompletePlan(toTs(dateCompletePlanBox));
            String conf = confidentialValueByLabel.get(valOf(confidentialCombo));
            if (conf != null) r.setConfidentialType(conf);
            r.setAD_Role_ID(roleByName.getOrDefault(valOf(roleCombo), 0));
            r.setR_Group_ID(groupByName.getOrDefault(valOf(groupCombo), 0));
            r.saveEx();
            currentRequestId = r.getR_Request_ID();
            if (wasNew && !pendingReqMedia.isEmpty()) {
                for (Media m : pendingReqMedia)
                    attachMediaTo(MRequest.Table_ID, currentRequestId, r.get_UUID(), m);
                pendingReqMedia.clear();
            }
            refreshCurrentView(); // refresca lista OU kanban (antes só lista — board ficava velho)
            selectListRow(currentRequestId);
            onSelectRequest(currentRequestId);
            Messagebox.showDialog(RequestMsg.get("REQO_RequestSaved"), "OK", Messagebox.OK, Messagebox.INFORMATION);
        } catch (Exception ex) {
            log.severe("Failed to save request: " + ex.getMessage());
            Messagebox.showDialog(RequestMsg.get("REQO_SaveFailed", ex.getMessage()), Msg.getMsg(Env.getCtx(), "Error"),
                    Messagebox.OK, Messagebox.ERROR);
        }
    }

    private void onAddNote() {
        if (currentRequestId <= 0) return;
        String note = noteInput.getValue();
        if (Util.isEmpty(note, true) && pendingNoteMedia.isEmpty()) return;
        try {
            MRequest r = loadCurrentRequest();
            if (r == null) return; // demanda removida
            MRequestUpdate u = new MRequestUpdate(r);
            u.setResult(Util.isEmpty(note, true) ? RequestMsg.get("REQO_AttachmentsOnlyNote") : note.trim());
            String conf = confidentialValueByLabel.get(valOf(noteConfidentialCombo));
            if (conf != null) u.setConfidentialTypeEntry(conf);
            u.saveEx();
            for (Media m : pendingNoteMedia)
                attachMediaTo(X_R_RequestUpdate.Table_ID, u.getR_RequestUpdate_ID(), u.get_UUID(), m);
            pendingNoteMedia.clear();
            renderPendingNoteChips();
            noteInput.setValue("");
            loadIterations(new MRequest(Env.getCtx(), currentRequestId, null));
        } catch (Exception ex) {
            log.severe("Failed to add note: " + ex.getMessage());
            Messagebox.showDialog(RequestMsg.get("REQO_AddNoteFailed", ex.getMessage()), Msg.getMsg(Env.getCtx(), "Error"),
                    Messagebox.OK, Messagebox.ERROR);
        }
    }

    // =========================================================================
    // Anexos
    // =========================================================================
    /** Criando: acumula pendente (anexa no Save). Editando demanda existente: anexa
     *  direto no R_Request. (No modo view/conversa o drop-zone fica oculto → anexo vai pra iteração.) */
    private void onUploadToRequest(UploadEvent ue) {
        if (currentRequestId > 0) {
            try {
                MRequest r = loadCurrentRequest();
                if (r == null) return;
                for (Media m : mediasOf(ue)) attachMediaTo(MRequest.Table_ID, currentRequestId, r.get_UUID(), m);
                refreshReqChips();
            } catch (Exception ex) {
                log.severe("Failed to attach to request: " + ex.getMessage());
                Messagebox.showDialog(RequestMsg.get("REQO_AttachFailed", ex.getMessage()), Msg.getMsg(Env.getCtx(), "Error"), Messagebox.OK, Messagebox.ERROR);
            }
        } else {
            for (Media m : mediasOf(ue)) pendingReqMedia.add(m);
            refreshReqChips();
        }
    }

    private void renderReqPendingChips() {
        for (int i = 0; i < pendingReqMedia.size(); i++) {
            final int idx = i;
            Media m = pendingReqMedia.get(i);
            Div chip = new Div();
            chip.setStyle("display:inline-flex; align-items:center; gap:6px; padding:4px 10px; margin:6px 6px 0 0; "
                    + "background:#FEF9C3; border:1px solid #FDE68A; border-radius:999px; font-size:12px;");
            chip.appendChild(new Label(m.getName()));
            Label x = new Label("✕");
            x.setStyle("color:#94A3B8; font-weight:700; cursor:pointer;");
            x.addEventListener(Events.ON_CLICK, e -> { pendingReqMedia.remove(idx); refreshReqChips(); });
            chip.appendChild(x);
            reqAttachChips.appendChild(chip);
        }
    }

    private void onUploadToNote(UploadEvent ue) {
        for (Media m : mediasOf(ue)) pendingNoteMedia.add(m);
        renderPendingNoteChips();
    }

    private Media[] mediasOf(UploadEvent ue) {
        Media[] ms = ue.getMedias();
        if (ms == null || ms.length == 0) {
            Media one = ue.getMedia();
            ms = one != null ? new Media[]{ one } : new Media[0];
        }
        return ms;
    }

    private void attachMediaTo(int tableId, int recordId, String uuid, Media m) throws Exception {
        MAttachment att = MAttachment.get(Env.getCtx(), tableId, recordId);
        if (att == null) att = new MAttachment(Env.getCtx(), tableId, recordId, uuid, null);
        byte[] data = m.isBinary() ? m.getByteData() : m.getStringData().getBytes(StandardCharsets.UTF_8);
        att.addEntry(m.getName(), data);
        att.saveEx();
    }

    private void refreshReqChips() {
        if (reqAttachChips == null) return;
        reqAttachChips.getChildren().clear();
        boolean isNew = currentRequestId == 0;
        int count;
        if (isNew) {
            renderReqPendingChips();
            count = pendingReqMedia.size();
        } else {
            renderChips(reqAttachChips, MRequest.Table_ID, currentRequestId, editMode); // delete só em edição
            MAttachment att = MAttachment.get(Env.getCtx(), MRequest.Table_ID, currentRequestId);
            count = att != null ? att.getEntryCount() : 0;
        }
        // seção visível se criando, editando, ou se há anexos — evita espaço em branco
        if (attachSection != null) attachSection.setVisible(isNew || editMode || count > 0);
    }

    /** Renderiza chips clicáveis dos anexos de (tableId, recordId). */
    private void renderChips(Div container, int tableId, int recordId, boolean allowDelete) {
        MAttachment att = MAttachment.get(Env.getCtx(), tableId, recordId);
        if (att == null || att.getEntryCount() == 0) return;
        MAttachmentEntry[] entries = att.getEntries();
        for (int i = 0; i < entries.length; i++) {
            final MAttachmentEntry entry = entries[i];
            final int idx = i;
            Div chip = new Div();
            chip.setStyle("display:inline-flex; align-items:center; gap:6px; padding:4px 10px; margin:6px 6px 0 0; "
                    + "background:color-mix(in srgb, " + RequestUiStyles.ACTION_COLOR + " 8%, #FFFFFF); border:1px solid color-mix(in srgb, " + RequestUiStyles.ACTION_COLOR + " 30%, #FFFFFF); border-radius:999px; font-size:12px;");
            Label name = new Label(entry.getName());
            name.setStyle("color:" + RequestUiStyles.ACTION_COLOR + "; cursor:pointer; text-decoration:underline;");
            name.setTooltiptext(RequestMsg.get("REQO_PreviewFile", entry.getName()));
            name.addEventListener(Events.ON_CLICK, e -> openAttachmentPreview(tableId, recordId, idx));
            chip.appendChild(name);
            if (allowDelete) {
                Label x = new Label("✕");
                x.setStyle("color:#94A3B8; font-weight:700; cursor:pointer;");
                x.setTooltiptext(RequestMsg.get("REQO_Remove"));
                x.addEventListener(Events.ON_CLICK, e -> deleteAttachment(tableId, recordId, idx));
                chip.appendChild(x);
            }
            container.appendChild(chip);
        }
    }

    private void renderPendingNoteChips() {
        if (notePendingChips == null) return;
        notePendingChips.getChildren().clear();
        for (int i = 0; i < pendingNoteMedia.size(); i++) {
            final int idx = i;
            Media m = pendingNoteMedia.get(i);
            Div chip = new Div();
            chip.setStyle("display:inline-flex; align-items:center; gap:6px; padding:4px 10px; margin:4px 6px 0 0; "
                    + "background:#FEF9C3; border:1px solid #FDE68A; border-radius:999px; font-size:12px;");
            chip.appendChild(new Label(m.getName()));
            Label x = new Label("✕");
            x.setStyle("color:#94A3B8; font-weight:700; cursor:pointer;");
            x.addEventListener(Events.ON_CLICK, e -> { pendingNoteMedia.remove(idx); renderPendingNoteChips(); });
            chip.appendChild(x);
            notePendingChips.appendChild(chip);
        }
    }

    private void downloadEntry(MAttachmentEntry entry) {
        try {
            String ctype = entry.getContentType();
            if (Util.isEmpty(ctype, true)) ctype = "application/octet-stream";
            AMedia media = new AMedia(entry.getName(), null, ctype, entry.getData());
            Filedownload.save(media);
        } catch (Exception ex) {
            log.severe("Failed to open attachment: " + ex.getMessage());
            Messagebox.showDialog(RequestMsg.get("REQO_OpenAttachmentFailed", ex.getMessage()), Msg.getMsg(Env.getCtx(), "Error"), Messagebox.OK, Messagebox.ERROR);
        }
    }

    /** Pré-visualização/galeria inline dos anexos de (tableId, recordId): imagem/PDF
     *  renderizam no próprio modal (Iframe), ◀▶ navega entre os anexos do registro,
     *  "Baixar" pro arquivo atual. Tipos sem preview mostram fallback + baixar. */
    private void openAttachmentPreview(int tableId, int recordId, int startIdx) {
        MAttachment att = MAttachment.get(Env.getCtx(), tableId, recordId);
        if (att == null || att.getEntryCount() == 0) return;
        final MAttachmentEntry[] entries = att.getEntries();
        final int[] cur = { Math.max(0, Math.min(startIdx, entries.length - 1)) };

        Window dlg = new Window();
        dlg.setWidth("780px");
        dlg.setHeight("660px");
        dlg.setBorder("normal");
        dlg.setClosable(true);
        dlg.setSizable(true);
        dlg.setTitle(RequestMsg.get("REQO_Attachment"));

        Div wrap = new Div();
        wrap.setStyle("display:flex; flex-direction:column; height:100%; box-sizing:border-box;");
        Div bar = new Div();
        bar.setStyle("display:flex; align-items:center; gap:10px; padding:10px 14px; border-bottom:1px solid #E2E8F0;");
        final Label title = new Label();
        title.setStyle("flex:1; font-size:13px; font-weight:700; color:#0F172A; overflow:hidden; text-overflow:ellipsis; white-space:nowrap;");
        bar.appendChild(title);
        final String arrowStyle = "background:#FFFFFF; color:#334155; border:1px solid #E2E8F0; "
                + "border-radius:7px; padding:4px 10px; font-size:12px; cursor:pointer;";
        final Button prev = new Button("◀"); prev.setStyle(arrowStyle); prev.setTooltiptext(RequestMsg.get("REQO_Previous"));
        final Label count = new Label();
        count.setStyle("font-size:11px; font-weight:700; color:#94A3B8; min-width:42px; text-align:center;");
        final Button next = new Button("▶"); next.setStyle(arrowStyle); next.setTooltiptext(RequestMsg.get("REQO_Next"));
        final Button dl = new Button(RequestMsg.get("REQO_Download"));
        dl.setStyle("background:#FFFFFF; color:#334155; border:1px solid #CBD5E1; border-radius:8px; padding:5px 14px; font-size:12px; font-weight:600; cursor:pointer;");
        dl.addEventListener(Events.ON_CLICK, e -> downloadEntry(entries[cur[0]]));
        if (entries.length > 1) { bar.appendChild(prev); bar.appendChild(count); bar.appendChild(next); }
        bar.appendChild(dl);
        wrap.appendChild(bar);

        final Div stage = new Div();
        stage.setStyle("flex:1; display:flex; align-items:center; justify-content:center; background:#0F172A; overflow:auto;");
        wrap.appendChild(stage);

        final Runnable render = () -> {
            MAttachmentEntry en = entries[cur[0]];
            title.setValue(en.getName());
            count.setValue((cur[0] + 1) + " / " + entries.length);
            prev.setDisabled(cur[0] <= 0);
            next.setDisabled(cur[0] >= entries.length - 1);
            stage.getChildren().clear();
            String ct = en.getContentType();
            if (ct == null) ct = "";
            if (ct.startsWith("image/") || "application/pdf".equals(ct)) {
                Iframe ifr = new Iframe();
                ifr.setStyle("width:100%; height:100%; border:none;");
                ifr.setContent(new AMedia(en.getName(), null, ct, en.getData()));
                stage.appendChild(ifr);
            } else {
                Div fb = new Div();
                fb.setStyle("color:#CBD5E1; text-align:center; padding:30px; font-size:13px;");
                fb.appendChild(new Label(RequestMsg.get("REQO_NoPreview", RequestMsg.get("REQO_Download"))));
                stage.appendChild(fb);
            }
        };
        prev.addEventListener(Events.ON_CLICK, e -> { if (cur[0] > 0) { cur[0]--; render.run(); } });
        next.addEventListener(Events.ON_CLICK, e -> { if (cur[0] < entries.length - 1) { cur[0]++; render.run(); } });
        render.run();

        dlg.appendChild(wrap);
        dlg.setPage(getPage());
        dlg.doModal();
    }

    private void deleteAttachment(int tableId, int recordId, int idx) {
        try {
            MAttachment att = MAttachment.get(Env.getCtx(), tableId, recordId);
            if (att == null) return;
            att.deleteEntry(idx);
            att.saveEx();
            if (tableId == MRequest.Table_ID) refreshReqChips();
            else loadIterations(new MRequest(Env.getCtx(), currentRequestId, null));
        } catch (Exception ex) {
            log.severe("Failed to remove attachment: " + ex.getMessage());
            Messagebox.showDialog(RequestMsg.get("REQO_RemoveAttachmentFailed", ex.getMessage()), Msg.getMsg(Env.getCtx(), "Error"), Messagebox.OK, Messagebox.ERROR);
        }
    }

    // =========================================================================
    // Helpers
    // =========================================================================
    private String valOf(Combobox cb) {
        String v = cb != null ? cb.getValue() : null;
        return v != null ? v.trim() : "";
    }

    private Timestamp toTs(Datebox db) {
        Date d = db != null ? db.getValue() : null;
        return d != null ? new Timestamp(d.getTime()) : null;
    }

    private void selectComboByLabel(Combobox cb, String label) {
        if (cb == null) return;
        if (label == null) { cb.setValue(""); cb.setSelectedItem(null); return; }
        for (Comboitem it : cb.getItems()) {
            if (label.equals(it.getLabel())) { cb.setSelectedItem(it); return; }
        }
        cb.setValue("");
        cb.setSelectedItem(null);
    }

    private String categoryNameOf(int id) {
        for (Map.Entry<String, Integer> e : categoryByName.entrySet())
            if (e.getValue() == id) return e.getKey();
        return null;
    }

    // ---- Cascata da taxonomia (Tipo → Categoria → Grupo) via RequestTaxonomyResolver ----

    /** Repopula os ITENS do combo de Categoria para o tipo (reverse-maps full ficam intactos).
     *  {@code keepCategoryId>0} entra por UNIÃO — preserva a categoria do registro ao editar,
     *  mesmo fora da cascata (não orfana dado legado/prod). A seleção fica a cargo do caller. */
    private void rebuildCategoryCombo(int typeId, int keepCategoryId) {
        if (categoryCombo == null) return;
        categoryCombo.getItems().clear();
        java.util.LinkedHashSet<Integer> ids = new java.util.LinkedHashSet<>(
                RequestTaxonomyResolver.get().categoriesForType(Env.getCtx(), typeId, null));
        if (keepCategoryId > 0) ids.add(keepCategoryId);
        for (int id : ids) {
            String nm = categoryNameOf(id);
            if (nm != null) categoryCombo.appendItem(nm);
        }
    }

    /** Idem para Grupo, dado (tipo, categoria). {@code keepGroupId>0} entra por união. */
    private void rebuildGroupCombo(int typeId, int categoryId, int keepGroupId) {
        if (groupCombo == null) return;
        groupCombo.getItems().clear();
        java.util.LinkedHashSet<Integer> ids = new java.util.LinkedHashSet<>(
                RequestTaxonomyResolver.get().groupsForType(Env.getCtx(), typeId, categoryId, null));
        if (keepGroupId > 0) ids.add(keepGroupId);
        for (int id : ids) {
            String nm = groupName.get(id);
            if (nm != null) groupCombo.appendItem(nm);
        }
    }

    /** Tipo mudou (ON_SELECT do usuário): refiltra Categoria e Grupo, resetando as seleções à jusante. */
    private void onTypeChanged() {
        int typeId = typeByName.getOrDefault(valOf(typeCombo), 0);
        rebuildCategoryCombo(typeId, 0);
        categoryCombo.setValue(""); categoryCombo.setSelectedItem(null);
        rebuildGroupCombo(typeId, 0, 0);
        groupCombo.setValue(""); groupCombo.setSelectedItem(null);
    }

    /** Categoria mudou (ON_SELECT): refiltra Grupo pela co-relação (tipo, categoria). */
    private void onCategoryChanged() {
        int typeId = typeByName.getOrDefault(valOf(typeCombo), 0);
        int catId = categoryByName.getOrDefault(valOf(categoryCombo), 0);
        rebuildGroupCombo(typeId, catId, 0);
        groupCombo.setValue(""); groupCombo.setSelectedItem(null);
    }

    private String priorityLabelOf(String value) {
        for (Map.Entry<String, String> e : priorityByLabel.entrySet())
            if (e.getValue().equals(value)) return e.getKey();
        return MRefList.getListName(Env.getCtx(), X_R_Request.PRIORITY_AD_Reference_ID, X_R_Request.PRIORITY_Medium);
    }

    private void selectListRow(int requestId) {
        // O destaque da linha é aplicado por highlightCurrentRow() (chamado em
        // onSelectRequest, que sempre segue estes call sites). No-op preservado
        // pra não mexer nos chamadores.
    }

    private int defaultStatusId() {
        for (MStatus s : statuses()) if (s.isDefault()) return s.getR_Status_ID();
        return 0;
    }
}
