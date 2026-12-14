package org.riskora.request.ui.zk.form;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.adempiere.webui.panel.ADForm;
import org.compiere.model.MTable;
import org.compiere.model.GridField;
import org.compiere.model.GridFieldVO;
import org.compiere.util.DisplayType;
import org.adempiere.exceptions.AdempiereException;
import org.adempiere.webui.editor.WEditor;
import org.adempiere.webui.editor.WebEditorFactory;
import org.compiere.model.PO;
import org.compiere.model.Query;
import org.compiere.util.CLogger;
import org.compiere.util.DB;
import org.compiere.util.Env;
import org.compiere.util.Trx;
import org.compiere.util.Util;
import org.riskora.request.i18n.RequestMsg;
import org.riskora.request.model.MRequestEffect;
import org.riskora.request.model.MRequestTransition;
import org.riskora.request.service.RoutingGraph;
import org.riskora.request.service.RoutingGraphService;
import org.zkoss.zk.ui.event.Events;
import org.zkoss.zk.ui.util.Clients;
import org.zkoss.zul.Borderlayout;
import org.zkoss.zul.Button;
import org.zkoss.zul.Center;
import org.zkoss.zul.Checkbox;
import org.zkoss.zul.Combobox;
import org.zkoss.zul.Comboitem;
import org.zkoss.zul.Div;
import org.zkoss.zul.East;
import org.zkoss.zul.Html;
import org.zkoss.zul.Hlayout;
import org.zkoss.zul.Label;
import org.zkoss.zul.Messagebox;
import org.zkoss.zul.North;
import org.zkoss.zul.Textbox;
import org.zkoss.zk.ui.Component;
import org.zkoss.zul.Vlayout;
import org.zkoss.zul.Window;

/**
 * Editor VISUAL do roteamento (MVP Fase 1 — read-only). Desenha a máquina de estados do
 * orquestrador: nós = {@code R_Status} (colunas do kanban), arestas = transições (rótulo = ação,
 * destino do {@code SET_STATUS}). Clicar numa aresta mostra os efeitos no painel lateral; os
 * gatilhos aparecem listados. Fonte: {@link RoutingGraphService} (as mesmas tabelas do grid AD).
 * SVG renderizado server-side + {@code Html}; clique wirado por {@code onBind} → {@code echoEvent}.
 */
public class WRoutingEditorForm extends ADForm {

    private static final long serialVersionUID = 1L;
    private static final CLogger log = CLogger.getCLogger(WRoutingEditorForm.class);

    /** JS: no clique de [data-edge]/[data-trigger], envia o evento direto pro server via
     *  {@code zAu.send} (mecanismo client→server idiomático do ZK; o dado vai no evento). */
    private String graphWiring() {
        return "var h=this.$n(); var w=this; if(!h||h._rkGraphWired) return; h._rkGraphWired=1;"
          + "h.addEventListener('click',function(ev){"
          + "  var t=ev.target; while(t && t!==h && !t.getAttribute('data-edge') && !t.getAttribute('data-trigger')) t=t.parentNode;"
          + "  if(!t||t===h) return;"
          + "  if(t.getAttribute('data-edge')) zAu.send(new zk.Event(w,'onPickEdge',t.getAttribute('data-edge'),{toServer:true}));"
          + "  else if(t.getAttribute('data-trigger')) zAu.send(new zk.Event(w,'onPickTrigger',t.getAttribute('data-trigger'),{toServer:true}));"
          + "});"
          // --- drag nó→nó: arrasta de um status pro outro pra criar transição ---
          + "var drag=null;"
          + "function node(el){ while(el && el!==h && !(el.getAttribute&&el.getAttribute('data-node'))) el=el.parentNode; return (el&&el.getAttribute&&el.getAttribute('data-node'))?el:null; }"
          + "function toSvg(svg,ev){ var p=svg.createSVGPoint(); p.x=ev.clientX; p.y=ev.clientY; return p.matrixTransform(svg.getScreenCTM().inverse()); }"
          + "h.addEventListener('pointerdown',function(ev){"
          + "  var nd=node(ev.target); if(!nd) return; var svg=h.querySelector('svg'); if(!svg) return; ev.preventDefault();"
          + "  var cx=parseFloat(nd.getAttribute('data-cx')), cy=parseFloat(nd.getAttribute('data-cy'));"
          + "  var ln=document.createElementNS('http://www.w3.org/2000/svg','line');"
          + "  ln.setAttribute('x1',cx);ln.setAttribute('y1',cy);ln.setAttribute('x2',cx);ln.setAttribute('y2',cy);"
          + "  ln.style.stroke='var(--reqo-color-primary, var(--zk-color-primary))';ln.setAttribute('stroke-width','2');ln.setAttribute('stroke-dasharray','5 4');ln.setAttribute('pointer-events','none');"
          + "  svg.appendChild(ln); drag={from:nd.getAttribute('data-node'),svg:svg,ln:ln};"
          + "});"
          + "h.addEventListener('pointermove',function(ev){ if(!drag) return; var p=toSvg(drag.svg,ev); drag.ln.setAttribute('x2',p.x); drag.ln.setAttribute('y2',p.y); });"
          + "window.addEventListener('pointerup',function(ev){ if(!drag) return; var d=drag; drag=null; if(d.ln&&d.ln.parentNode) d.ln.parentNode.removeChild(d.ln);"
          + "  var tn=node(document.elementFromPoint(ev.clientX,ev.clientY));"
          + "  if(tn){ var to=tn.getAttribute('data-node'); if(to&&to!==d.from) zAu.send(new zk.Event(w,'onDrawEdge',d.from+':'+to,{toServer:true})); }"
          + "});"
          // --- scroll = zoom (só sobre o diagrama; throttle leve pra não floodar o servidor) ---
          + "h.addEventListener('wheel',function(ev){ if(!h.querySelector('svg')) return; ev.preventDefault();"
          + "  var now=Date.now(); if(w._rkWheelTs&&now-w._rkWheelTs<55) return; w._rkWheelTs=now;"
          + "  zAu.send(new zk.Event(w,'onZoomWheel',ev.deltaY<0?1:-1,{toServer:true})); },{passive:false});";
    }

    private Div graphHost;
    private Vlayout propsPanel;
    private Combobox typeCombo;
    private Checkbox inactiveChk;
    private boolean showInactive = false;
    private Div effectMapBox; // container das linhas de mapa de campos (CREATE_RECORD/UPDATE_RECORD); null fora deles
    private final Map<Integer, Integer> typeCategory = new HashMap<>(); // R_RequestType_ID -> R_StatusCategory_ID
    private int currentTypeId;           // 0 = GLOBAL (todos os tipos / R_RequestType_ID NULL)
    private int globalCategoryId;        // categoria de status usada no modo Global
    private RoutingGraph graph;
    private double zoom = 1.0;           // escala do diagrama
    private Label zoomLabel;
    private final java.util.Set<Integer> hiddenStatus = new java.util.HashSet<>(); // status ocultos da view
    private static final int AD_WINDOW_REQUEST_ROUTING = 1502327; // janela AD "Request Routing" (fallback)

    @Override
    protected void initForm() {
        setWidth("100%");
        setHeight("100%");
        Borderlayout layout = new Borderlayout();
        layout.setWidth("100%");
        layout.setHeight("100%");

        // --- North: toolbar (flex-bar alinhado; botões consistentes) ---
        North north = new North();
        north.setBorder("none");
        north.setSclass("rkr-req-north"); // zera o padding:16px do .z-north-body do tema (gap)
        // estilo ghost compartilhado — mesma altura/aparência em todos os botões secundários
        final String btnGhost = "flex:none; white-space:nowrap; background:#FFFFFF; color:#475569; "
                + "border:1px solid #CBD5E1; border-radius:8px; padding:7px 13px; font-size:12px; "
                + "font-weight:600; cursor:pointer;";
        Div bar = new Div();
        bar.setStyle("display:flex; align-items:center; flex-wrap:nowrap; gap:10px; padding:9px 16px; "
                + "overflow-x:auto; border-bottom:1px solid #E2E8F0; background:#FFFFFF;");
        bar.appendChild(new Html("<style>.rkr-req-north .z-north-body{padding:0 !important;}</style>"));

        Label title = new Label(RequestMsg.get("REQO_MapTitle"));
        title.setStyle("flex:none; white-space:nowrap; font-size:15px; font-weight:700; color:#0F172A; margin-right:6px;");
        bar.appendChild(title);
        Label tl = new Label(RequestMsg.get("REQO_MapType"));
        tl.setStyle("flex:none; font-size:12px; color:#94A3B8;");
        bar.appendChild(tl);
        typeCombo = new Combobox();
        // NÃO setReadonly(true): ValidateReadonlyComponent descarta o onSelect de combo readonly
        typeCombo.setWidth("220px");
        typeCombo.setStyle("flex:none;");
        typeCombo.addEventListener(Events.ON_SELECT, e -> onTypeSelected());
        bar.appendChild(typeCombo);

        Button btnNew = new Button(RequestMsg.get("REQO_MapNewTransitionBtn"));
        btnNew.setStyle("flex:none; white-space:nowrap; background:var(--reqo-color-primary, var(--zk-color-primary)); color:#FFFFFF; border:none; "
                + "border-radius:8px; padding:7px 14px; font-size:12px; font-weight:700; cursor:pointer;");
        btnNew.addEventListener(Events.ON_CLICK, e -> showNewTransitionModal());
        bar.appendChild(btnNew);
        Button btnRefresh = new Button(RequestMsg.get("REQO_MapRefresh"));
        btnRefresh.setStyle(btnGhost);
        btnRefresh.addEventListener(Events.ON_CLICK, e -> loadGraph());
        bar.appendChild(btnRefresh);
        Button btnStatus = new Button(RequestMsg.get("REQO_MapVisibleStatuses"));
        btnStatus.setStyle(btnGhost);
        btnStatus.addEventListener(Events.ON_CLICK, e -> showStatusFilter(btnStatus));
        bar.appendChild(btnStatus);
        inactiveChk = new Checkbox(RequestMsg.get("REQO_MapShowInactive"));
        inactiveChk.setStyle("flex:none; white-space:nowrap; font-size:12px; color:#475569; margin-left:2px;");
        inactiveChk.addEventListener(Events.ON_CHECK, e -> { showInactive = inactiveChk.isChecked(); loadGraph(); });
        bar.appendChild(inactiveChk);
        // (zoom saiu da barra → overlay flutuante sobre o diagrama, ver buildZoomOverlay)
        Div sp = new Div(); sp.setStyle("flex:1 1 auto; min-width:8px;"); bar.appendChild(sp);
        // fallback pra janela AD (ajuste/conferência) — botão-ghost à direita, não link solto
        Button btnAd = new Button(RequestMsg.get("REQO_MapOpenAdWindow"));
        btnAd.setStyle(btnGhost);
        btnAd.setTooltiptext(RequestMsg.get("REQO_MapOpenAdWindowTip"));
        btnAd.addEventListener(Events.ON_CLICK, e -> openAdWindow(AD_WINDOW_REQUEST_ROUTING));
        bar.appendChild(btnAd);
        north.appendChild(bar);
        layout.appendChild(north);

        // --- Center: grafo ---
        Center center = new Center();
        center.setBorder("none");
        // wrapper relativo: o diagrama rola por dentro e o overlay de zoom flutua por cima
        Div graphWrap = new Div();
        graphWrap.setStyle("position:relative; width:100%; height:100%; overflow:hidden;");
        graphHost = new Div();
        // fundo mais limpo: branco com um grid pontilhado bem sutil (não "flat cinza")
        graphHost.setStyle("position:absolute; inset:0; overflow:auto; padding:20px; box-sizing:border-box; "
                + "background-color:#FFFFFF; background-image:radial-gradient(#E6E9F0 1px, transparent 1px); "
                + "background-size:22px 22px;");
        graphHost.addEventListener("onPickEdge", e -> showEdge(toInt(e.getData())));
        graphHost.addEventListener("onPickTrigger", e -> showTrigger(toInt(e.getData())));
        graphHost.addEventListener("onDrawEdge", e -> onDrawEdge(String.valueOf(e.getData())));
        graphHost.addEventListener("onZoomWheel", e -> zoomBy(toInt(e.getData()) > 0 ? 0.1 : -0.1));
        graphWrap.appendChild(graphHost);
        graphWrap.appendChild(buildZoomOverlay()); // controles flutuantes discretos (bottom-right)
        center.appendChild(graphWrap);
        layout.appendChild(center);

        // --- East: propriedades (redimensionável) ---
        East east = new East();
        east.setWidth("360px");
        east.setBorder("none");
        east.setCollapsible(true);
        east.setSplittable(true);  // arrasta a divisa diagrama ⇄ painel
        east.setTitle(RequestMsg.get("REQO_MapProperties"));
        propsPanel = new Vlayout();
        propsPanel.setStyle("padding:14px; overflow:auto;");
        // os cards de gatilho vivem no painel East → wirar o clique aqui também
        propsPanel.addEventListener("onPickEdge", e -> showEdge(toInt(e.getData())));
        propsPanel.addEventListener("onPickTrigger", e -> showTrigger(toInt(e.getData())));
        east.appendChild(propsPanel);
        layout.appendChild(east);

        this.appendChild(layout);
        propsPanel.setWidgetListener("onBind", graphWiring());

        loadTypes();
        loadGraph();
    }

    private void loadTypes() {
        typeCombo.getItems().clear();
        typeCategory.clear();
        // 1ª opção = GLOBAL (a conf base do Riskora é global/sem tipo) → vira o DEFAULT
        Comboitem gl = typeCombo.appendItem(RequestMsg.get("REQO_MapGlobalAllTypesItem"));
        gl.setValue(Integer.valueOf(0));
        List<org.compiere.model.PO> types = RoutingQueryService.requestTypes(Env.getAD_Client_ID(Env.getCtx()));
        for (org.compiere.model.PO t : types) {
            int id = t.get_ID();
            int cat = t.get_ValueAsInt("R_StatusCategory_ID");
            typeCategory.put(id, cat);
            if (globalCategoryId <= 0) globalCategoryId = cat; // categoria comum p/ o modo Global
            Comboitem it = typeCombo.appendItem(t.get_ValueAsString("Name"));
            it.setValue(id);
        }
        currentTypeId = 0;                 // default: Global
        typeCombo.setSelectedItem(gl);
    }

    private void onTypeSelected() {
        Comboitem it = typeCombo.getSelectedItem();
        if (it != null && it.getValue() != null) {
            currentTypeId = (Integer) it.getValue();
            hiddenStatus.clear();          // reset do filtro de status ao trocar de escopo
            loadGraph();
        }
    }

    private void loadGraph() {
        propsPanel.getChildren().clear();
        graphHost.getChildren().clear();
        boolean global = currentTypeId <= 0;
        int cat = global ? globalCategoryId : typeCategory.getOrDefault(currentTypeId, globalCategoryId);
        if (cat <= 0) {
            graphHost.appendChild(new Html("<div style='color:#94A3B8;padding:24px;'>" + esc(RequestMsg.get("REQO_MapNoStatusCategory")) + "</div>"));
            return;
        }
        try {
            RoutingGraph g = new RoutingGraphService().build(Env.getCtx(), cat, global ? 0 : currentTypeId, showInactive, null);
            if (global) g.edges.removeIf(e -> e.typeId != 0); // modo Global = só transições sem tipo (R_RequestType_ID NULL)
            graph = g;
        } catch (Exception ex) {
            log.warning("Failed to build the graph: " + ex.getMessage());
            graphHost.appendChild(new Html("<div style='color:#B91C1C;padding:24px;'>" + esc(RequestMsg.get("REQO_MapGraphFailed")) + "</div>"));
            return;
        }
        paintGraph();
        renderDefaultProps();
    }

    /** (Re)desenha o SVG do grafo atual com o zoom corrente — sem re-consultar o banco. */
    private void paintGraph() {
        if (graph == null) return;
        graphHost.getChildren().clear();
        graphHost.appendChild(new Html(renderSvg(graph)));
        graphHost.setWidgetListener("onBind", graphWiring());
        if (zoomLabel != null) zoomLabel.setValue(Math.round(zoom * 100) + "%");
    }

    private void zoomBy(double d) {
        zoom = Math.max(0.4, Math.min(2.0, zoom + d));
        paintGraph();
    }

    /** Controle de zoom FLUTUANTE discreto (pílula no canto inferior-direito do diagrama):
     *  [−] [100%] [+] — frosted, sombra sutil; o % clicável restaura 100%. */
    private Div buildZoomOverlay() {
        Div ov = new Div();
        ov.setStyle("position:absolute; bottom:16px; right:16px; z-index:5; display:flex; align-items:center; "
                + "gap:1px; background:rgba(255,255,255,0.92); border:1px solid #E2E8F0; border-radius:10px; "
                + "box-shadow:0 2px 10px rgba(15,23,42,0.10); padding:3px;");
        ov.appendChild(new Html("<style>.rkr-zoomchip:hover{background:#F1F5F9;}</style>"));
        ov.appendChild(zoomChip("−", RequestMsg.get("REQO_MapZoomOut"), () -> zoomBy(-0.2)));
        zoomLabel = new Label("100%");
        zoomLabel.setStyle("min-width:46px; text-align:center; font-size:12px; font-weight:700; color:#475569; "
                + "cursor:pointer; user-select:none;");
        zoomLabel.setTooltiptext(RequestMsg.get("REQO_MapZoomReset"));
        zoomLabel.addEventListener(Events.ON_CLICK, e -> { zoom = 1.0; paintGraph(); });
        ov.appendChild(zoomLabel);
        ov.appendChild(zoomChip("+", RequestMsg.get("REQO_MapZoomIn"), () -> zoomBy(0.2)));
        return ov;
    }

    private Div zoomChip(String glyph, String tip, Runnable action) {
        Div b = new Div();
        b.setSclass("rkr-zoomchip");
        b.setStyle("width:28px; height:28px; display:flex; align-items:center; justify-content:center; "
                + "border-radius:7px; font-size:17px; font-weight:700; color:#475569; cursor:pointer; "
                + "user-select:none; line-height:1;");
        b.appendChild(new Label(glyph));
        b.setTooltiptext(tip);
        b.addEventListener(Events.ON_CLICK, e -> action.run());
        return b;
    }

    /** Popup de checkboxes p/ escolher quais status aparecem (limpa a view). */
    private void showStatusFilter(Component anchor) {
        if (graph == null) return;
        org.zkoss.zul.Menupopup pop = new org.zkoss.zul.Menupopup();
        // "Todos" — reexibe tudo de uma vez (limpa o filtro)
        org.zkoss.zul.Menuitem all = new org.zkoss.zul.Menuitem(RequestMsg.get("REQO_MapAll"));
        all.setCheckmark(true);
        all.setAutocheck(true);
        all.setChecked(hiddenStatus.isEmpty());
        all.addEventListener(Events.ON_CLICK, e -> { hiddenStatus.clear(); paintGraph(); });
        pop.appendChild(all);
        pop.appendChild(new org.zkoss.zul.Menuseparator());
        for (RoutingGraph.Node n : graph.nodes) {
            final int sid = n.id;
            org.zkoss.zul.Menuitem mi = new org.zkoss.zul.Menuitem(n.label);
            mi.setCheckmark(true);
            mi.setAutocheck(true);
            mi.setChecked(!hiddenStatus.contains(sid));
            mi.addEventListener(Events.ON_CLICK, e -> {
                if (hiddenStatus.contains(sid)) hiddenStatus.remove(sid); else hiddenStatus.add(sid);
                paintGraph();
            });
            pop.appendChild(mi);
        }
        pop.setPage(getPage());
        pop.open(anchor, "after_start");
    }

    /** Abre a janela AD nativa (fallback de conferência/ajuste). */
    private void openAdWindow(int adWindowId) {
        try {
            org.adempiere.webui.session.SessionManager.getAppDesktop().openWindow(adWindowId, w -> { });
        } catch (Exception ex) {
            log.warning("openAdWindow failed: " + ex.getMessage());
            Clients.showNotification(RequestMsg.get("REQO_MapOpenAdWindowFailed"), "error", null, null, 3000);
        }
    }

    // -------------------------------------------------------- edição (Fase 2)

    private void showNewTransitionModal() { showNewTransitionModal(0, 0); }

    /** Modal "+ Nova transição": De (status) · Ação · Para (status) → cria transição + SET_STATUS.
     *  preFrom/preTo &gt; 0 pré-selecionam os combos (usado pelo drag nó→nó). */
    private void showNewTransitionModal(int preFrom, int preTo) {
        if (graph == null || graph.nodes.isEmpty()) return;
        Window dlg = new Window();
        dlg.setTitle(RequestMsg.get("REQO_MapNewTransition"));
        dlg.setWidth("420px");
        dlg.setClosable(true);
        dlg.setBorder("normal");
        Vlayout body = new Vlayout();
        body.setStyle("padding:16px; gap:2px;");
        body.appendChild(new Html("<div style='font-size:11px;color:#64748B;background:#F8FAFC;border:1px solid #E2E8F0;"
                + "border-radius:6px;padding:6px 9px;margin-bottom:6px;'>" + esc(RequestMsg.get("REQO_MapScope")) + ": <b style='color:#0F172A;'>"
                + esc(currentTypeId > 0 ? requestTypeName(currentTypeId) : RequestMsg.get("REQO_MapGlobalAllTypes"))
                + "</b></div>"));
        Combobox fromCb = statusCombo();
        selectComboId(fromCb, preFrom);
        Textbox nameTb = new Textbox();
        nameTb.setWidth("100%");
        nameTb.setPlaceholder(RequestMsg.get("REQO_MapActionPlaceholder"));
        Combobox toCb = statusCombo();
        selectComboId(toCb, preTo);
        if (preFrom > 0 && preTo > 0) nameTb.setFocus(true);
        body.appendChild(fieldLabel(RequestMsg.get("REQO_MapFromStatus")));
        body.appendChild(fromCb);
        body.appendChild(fieldLabel(RequestMsg.get("REQO_MapAction")));
        body.appendChild(nameTb);
        body.appendChild(fieldLabel(RequestMsg.get("REQO_MapToStatus")));
        body.appendChild(toCb);
        Hlayout btns = new Hlayout();
        btns.setStyle("margin-top:16px; gap:8px;");
        Button cancel = new Button(RequestMsg.get("REQO_MapCancel"));
        cancel.setStyle("background:#fff;color:#475569;border:1px solid #CBD5E1;border-radius:6px;padding:6px 14px;cursor:pointer;");
        cancel.addEventListener(Events.ON_CLICK, e -> dlg.detach());
        Button create = new Button(RequestMsg.get("REQO_MapCreate"));
        create.setStyle("background:var(--reqo-color-primary, var(--zk-color-primary));color:#fff;border:none;border-radius:6px;padding:6px 14px;font-weight:700;cursor:pointer;");
        create.addEventListener(Events.ON_CLICK, e -> {
            createTransition(comboVal(fromCb), nameTb.getValue(), comboVal(toCb));
            dlg.detach();
        });
        btns.appendChild(cancel);
        btns.appendChild(create);
        body.appendChild(btns);
        dlg.appendChild(body);
        dlg.setPage(getPage());
        dlg.doModal();
    }

    private Combobox statusCombo() {
        Combobox cb = new Combobox();
        // NÃO setReadonly(true): o ValidateReadonlyComponent descarta o onSelect e a seleção não grava
        cb.setWidth("100%");
        for (RoutingGraph.Node n : graph.nodes) {
            Comboitem it = cb.appendItem(n.label);
            it.setValue(Integer.valueOf(n.id));
        }
        return cb;
    }

    private int comboVal(Combobox cb) {
        Comboitem it = cb.getSelectedItem();
        if (it == null) { // editável: casa pelo texto (rótulo) se não houver selectedItem
            String v = cb.getValue();
            if (!Util.isEmpty(v, true))
                for (Object o : cb.getItems()) {
                    Comboitem ci = (Comboitem) o;
                    if (v.equals(ci.getLabel())) { it = ci; break; }
                }
        }
        return (it != null && it.getValue() != null) ? (Integer) it.getValue() : 0;
    }

    private Label fieldLabel(String s) {
        Label l = new Label(s);
        l.setStyle("font-size:11px;font-weight:700;color:#64748B;margin-top:8px;");
        return l;
    }

    private void selectComboId(Combobox cb, int id) {
        if (id <= 0) return;
        for (Object o : cb.getItems()) {
            Comboitem ci = (Comboitem) o;
            if (ci.getValue() instanceof Integer && ((Integer) ci.getValue()).intValue() == id) {
                cb.setSelectedItem(ci);
                return;
            }
        }
    }

    /** Drag nó→nó: recebe "fromId:toId" do JS e abre o "+ Nova transição" pré-preenchido. */
    private void onDrawEdge(String data) {
        if (Util.isEmpty(data, true) || !data.contains(":")) return;
        String[] p = data.split(":", 2);
        int from = toInt(p[0]), to = toInt(p[1]);
        if (from > 0 && to > 0 && from != to) showNewTransitionModal(from, to);
    }

    /** Cria a transição (do status, ação, tipo em vista) + um efeito SET_STATUS pro destino. */
    private void createTransition(int fromStatus, String name, int toStatus) {
        if (fromStatus <= 0 || toStatus <= 0 || Util.isEmpty(name, true)) {
            Clients.showNotification(RequestMsg.get("REQO_MapFillFromActionTo"), "warning", null, null, 2500);
            return;
        }
        final String nm = name.trim();
        final int typeId = currentTypeId;
        final int to = toStatus, from = fromStatus;
        try {
            Trx.run(trxName -> {
                MRequestTransition t = new MRequestTransition(Env.getCtx(), 0, trxName);
                t.setAD_Org_ID(0);
                // currentTypeId==0 = GLOBAL → R_RequestType_ID NULL (vale p/ todos os tipos)
                if (typeId > 0) t.setR_RequestType_ID(typeId);
                else t.set_ValueOfColumn("R_RequestType_ID", null);
                t.setR_Status_ID(from);
                t.setName(nm);
                t.setRKR_ActionCode(actionCode(nm));
                t.setSeqNo(50);
                t.saveEx();
                MRequestEffect ef = new MRequestEffect(Env.getCtx(), 0, trxName);
                ef.setAD_Org_ID(0);
                ef.setRKR_Request_Transition_ID(t.get_ID());
                ef.setName("Status -> " + statusName(to));
                ef.setRKR_EffectType("SET_STATUS");
                ef.setRKR_TargetScope("CURRENT");
                ef.setR_Status_ID(to);
                ef.setSeqNo(10);
                ef.saveEx();
            });
            loadGraph();
            Clients.showNotification(RequestMsg.get("REQO_MapTransitionCreated"), "info", null, null, 2000);
        } catch (Exception ex) {
            log.warning("createTransition failed: " + ex.getMessage());
            Clients.showNotification(RequestMsg.get("REQO_MapCreateFailed", ex.getMessage()), "error", null, null, 3500);
        }
    }

    private static String actionCode(String name) {
        String c = name.trim().toUpperCase().replaceAll("[^A-Z0-9]+", "_").replaceAll("^_|_$", "");
        return c.isEmpty() ? "ACAO" : c;
    }

    // ------------------------------------------------------------------ SVG

    private static final int NW = 142, NH = 54, GAPX = 130, ROWY = 290, PADX = 40, SVGH = 620;

    private String renderSvg(RoutingGraph g) {
        // layout: nós em linha por SeqNo (só os VISÍVEIS — status ocultos saem da view e fecham o gap)
        List<RoutingGraph.Node> ns = new ArrayList<>();
        for (RoutingGraph.Node n : g.nodes) if (!hiddenStatus.contains(n.id)) ns.add(n);
        ns.sort((a, b) -> Integer.compare(a.seqNo, b.seqNo));
        Map<Integer, Integer> xOf = new HashMap<>();   // statusId -> x (canto esq)
        for (int i = 0; i < ns.size(); i++)
            xOf.put(ns.get(i).id, PADX + i * (NW + GAPX));
        int width = Math.max(600, PADX * 2 + ns.size() * (NW + GAPX));
        int zw = (int) Math.round(width * zoom), zh = (int) Math.round(SVGH * zoom);

        StringBuilder sb = new StringBuilder();
        sb.append("<svg width='").append(zw).append("' height='").append(zh)
          .append("' viewBox='0 0 ").append(width).append(' ').append(SVGH)
          .append("' xmlns='http://www.w3.org/2000/svg' style='font-family:Inter,Arial,sans-serif;'>");
        sb.append("<defs><marker id='arr' markerWidth='8' markerHeight='8' refX='7' refY='3' orient='auto'>"
                + "<path d='M0,0 L7,3 L0,6 Z' fill='#64748B'/></marker></defs>");

        // arestas
        int fAbove = 0, fBelow = 0;
        for (RoutingGraph.Edge e : g.edges) {
            Integer fx = xOf.get(e.fromStatus);
            Integer tx = xOf.get(e.toStatus);
            String color = e.active ? effColor(e) : "#CBD5E1"; // inativa = cinza tracejado
            if (fx == null) continue; // origem oculta/fora da categoria — pula
            // vendo um tipo específico, transição sem tipo (global) é marcada p/ não confundir
            boolean markGlobal = currentTypeId > 0 && e.typeId == 0;
            if (e.toStatus == 0 || e.toStatus == e.fromStatus) {
                // transição que não muda status: badge de auto-laço no nó
                int cx = fx + NW / 2;
                sb.append(arcSelf(cx, color, esc(nz(e.label)) + (markGlobal ? " ·" + RequestMsg.get("REQO_MapGlobalMark") : ""), e.transitionId, e.active));
                continue;
            }
            if (tx == null) continue; // destino oculto/fora da categoria → não desenha
            boolean forward = tx > fx;
            int span = Math.abs(tx - fx) / (NW + GAPX);          // nº de colunas saltadas
            int level = (forward ? fAbove++ : fBelow++) % 6;
            int lift = 48 + 30 * level + 10 * Math.max(0, span - 1); // arcos mais longos sobem mais
            sb.append(arc(fx + NW / 2, tx + NW / 2, forward, lift, color,
                    esc(actionLabel(e)) + (markGlobal ? " ·" + RequestMsg.get("REQO_MapGlobalMark") : ""), e.transitionId, e.active));
        }

        // nós (por cima das arestas) — data-node/cx/cy habilitam o drag nó→nó
        for (RoutingGraph.Node n : ns) {
            int x = xOf.get(n.id);
            int cx = x + NW / 2, cy = ROWY + NH / 2;
            String fill = n.isClosed ? "#F1F5F9" : (n.isOpen ? "color-mix(in srgb, var(--reqo-color-primary, var(--zk-color-primary)) 14%, #FFFFFF)" : "#FFFFFF");
            String stroke = n.isClosed ? "#CBD5E1" : "var(--reqo-color-primary, var(--zk-color-primary))";
            String nodeAttr = " data-node='" + n.id + "' data-cx='" + cx + "' data-cy='" + cy + "'";
            sb.append("<rect x='").append(x).append("' y='").append(ROWY).append("' rx='10' width='").append(NW)
              .append("' height='").append(NH).append("' stroke-width='1.5' style='fill:").append(fill)
              .append(";stroke:").append(stroke).append(";cursor:grab'").append(nodeAttr).append("/>");
            sb.append("<text x='").append(cx).append("' y='").append(cy + 4)
              .append("' text-anchor='middle' font-size='12' font-weight='700' fill='#0F172A' style='pointer-events:none'")
              .append(">").append(esc(trim(n.label, 20))).append("</text>");
        }
        sb.append("</svg>");
        return sb.toString();
    }

    /** aresta curva fromX→toX (acima se forward), com rótulo e marcador; clicável. Inativa = tracejada. */
    private String arc(int fromX, int toX, boolean forward, int lift, String color, String label, int transitionId, boolean active) {
        int y = ROWY + (forward ? 0 : NH);
        int ctrlY = forward ? (y - lift) : (y + lift);
        int midX = (fromX + toX) / 2;
        String path = "M " + fromX + "," + y + " Q " + midX + "," + ctrlY + " " + toX + "," + y;
        String dash = active ? "" : " stroke-dasharray='6 4'";
        StringBuilder s = new StringBuilder();
        s.append("<g data-edge='").append(transitionId).append("' style='cursor:pointer;'>");
        s.append("<path d='").append(path).append("' fill='none' stroke='").append(color)
         .append("' stroke-width='2'").append(dash).append(" marker-end='url(#arr)' opacity='")
         .append(active ? "0.85" : "0.6").append("'/>");
        int ly = (y + ctrlY) / 2;
        s.append("<text x='").append(midX).append("' y='").append(ly)
         .append("' text-anchor='middle' font-size='10.5' font-weight='700' fill='").append(color)
         .append("' style='paint-order:stroke;stroke:#F8FAFC;stroke-width:3px;'>").append(label).append("</text>");
        s.append("</g>");
        return s.toString();
    }

    /** auto-laço (transição sem mudança de status) em cima do nó. Inativa = tracejada. */
    private String arcSelf(int cx, String color, String label, int transitionId, boolean active) {
        int y = ROWY;
        String dash = active ? "" : " stroke-dasharray='6 4'";
        StringBuilder s = new StringBuilder();
        s.append("<g data-edge='").append(transitionId).append("' style='cursor:pointer;'>");
        s.append("<path d='M ").append(cx - 18).append(",").append(y).append(" C ").append(cx - 28).append(",")
         .append(y - 42).append(" ").append(cx + 28).append(",").append(y - 42).append(" ").append(cx + 18)
         .append(",").append(y).append("' fill='none' stroke='").append(color)
         .append("' stroke-width='2'").append(dash).append(" marker-end='url(#arr)' opacity='")
         .append(active ? "0.8" : "0.55").append("'/>");
        s.append("<text x='").append(cx).append("' y='").append(y - 46)
         .append("' text-anchor='middle' font-size='10' font-weight='700' fill='").append(color)
         .append("'>").append(label).append("</text></g>");
        return s.toString();
    }

    private String actionLabel(RoutingGraph.Edge e) {
        return !Util.isEmpty(e.label, true) ? e.label : nz(e.action);
    }

    /** cor da aresta conforme o efeito "mais forte" (reatribui/cria/valida/muda). */
    private String effColor(RoutingGraph.Edge e) {
        boolean hasReassign = false, hasCreate = false, hasValidate = false;
        for (RoutingGraph.Eff ef : e.effects) {
            if ("REASSIGN".equals(ef.type)) hasReassign = true;
            else if (ef.type != null && ef.type.startsWith("CREATE")) hasCreate = true;
            else if ("VALIDATE".equals(ef.type)) hasValidate = true;
        }
        if (hasValidate) return "#B45309";   // âmbar (guard)
        if (hasCreate) return "#0E7490";      // teal (cria)
        if (hasReassign) return "#7C3AED";    // roxo (reatribui)
        return "#64748B";                     // cinza (muda status)
    }

    // ------------------------------------------------------------- props panel

    private void renderDefaultProps() {
        propsPanel.getChildren().clear();
        propsPanel.appendChild(hint(RequestMsg.get("REQO_MapClickArrowHint")));
        propsPanel.appendChild(sectionTitle(RequestMsg.get("REQO_MapTriggersCount", (graph != null ? graph.triggers.size() : 0))));
        if (graph != null) for (RoutingGraph.Trig t : graph.triggers) {
            Html h = new Html("<div data-trigger='" + t.id + "' style='cursor:pointer;border:1px solid #E2E8F0;"
                    + "border-radius:8px;padding:8px 10px;margin-bottom:6px;background:#fff;'>"
                    + "<div style='font-size:12px;font-weight:700;color:#0F172A;'>" + esc(nz(t.name)) + "</div>"
                    + "<div style='font-size:10.5px;color:#64748B;margin-top:2px;'>" + esc(t.event) + " · "
                    + esc(nz(t.tableName)) + "</div></div>");
            propsPanel.appendChild(h);
        }
        propsPanel.appendChild(editBtn(RequestMsg.get("REQO_MapNewTriggerBtn"), "#fff", "#0E7490", "#A5F3FC", e -> showTriggerModal(0)));
    }

    /** link "← Visão geral" no topo do painel de detalhe → volta pra lista de gatilhos. */
    private void addBackLink() {
        Label back = new Label(RequestMsg.get("REQO_MapOverview"));
        back.setStyle("font-size:11px; font-weight:700; color:var(--reqo-color-primary, var(--zk-color-primary)); cursor:pointer; margin-bottom:8px;");
        back.addEventListener(Events.ON_CLICK, e -> renderDefaultProps());
        propsPanel.appendChild(back);
    }

    private void showEdge(int transitionId) {
        if (graph == null) return;
        RoutingGraph.Edge edge = null;
        for (RoutingGraph.Edge e : graph.edges) if (e.transitionId == transitionId) { edge = e; break; }
        if (edge == null) return;
        final RoutingGraph.Edge fedge = edge;
        propsPanel.getChildren().clear();
        addBackLink();
        propsPanel.appendChild(sectionTitle(nz(actionLabel(edge))));
        if (!edge.active)
            propsPanel.appendChild(new Html("<div style='display:inline-block;font-size:10px;font-weight:800;"
                    + "color:#64748B;background:#F1F5F9;border:1px solid #E2E8F0;border-radius:999px;"
                    + "padding:1px 8px;margin-bottom:6px;'>" + esc(RequestMsg.get("REQO_MapInactive")) + "</div>"));
        propsPanel.appendChild(kv(RequestMsg.get("REQO_MapCode"), nz(edge.action)));
        propsPanel.appendChild(kv(RequestMsg.get("REQO_MapScope"), edge.typeId > 0 ? requestTypeName(edge.typeId) : RequestMsg.get("REQO_MapGlobalAllTypes")));
        if (edge.toStatus > 0) propsPanel.appendChild(kv(RequestMsg.get("REQO_MapTarget"), statusName(edge.toStatus)));
        if (!Util.isEmpty(edge.confirmPrompt, true)) propsPanel.appendChild(kv(RequestMsg.get("REQO_MapConfirmation"), edge.confirmPrompt));
        if (!Util.isEmpty(edge.availableLogic, true)) propsPanel.appendChild(kv(RequestMsg.get("REQO_MapAvailableWhen"), edge.availableLogic));
        propsPanel.appendChild(sectionTitle(RequestMsg.get("REQO_MapEffectsCount", edge.effects.size())));
        if (edge.effects.isEmpty()) propsPanel.appendChild(hint(RequestMsg.get("REQO_MapNoEffects")));
        for (RoutingGraph.Eff ef : edge.effects) {
            final int efId = ef.id;
            final String efType = nz(ef.type);
            Div card = new Div();
            card.setStyle("margin-bottom:6px;");
            StringBuilder d = new StringBuilder();
            d.append("<div style='border-left:3px solid ").append(effTypeColor(ef.type))
             .append(";padding:6px 10px;background:#fff;border-radius:4px 4px 0 0;'>");
            d.append("<div style='font-size:12px;font-weight:700;color:#0F172A;'>").append(esc(efType));
            if (!Util.isEmpty(ef.scope, true)) d.append(" <span style='font-weight:600;color:#94A3B8;'>· ").append(esc(ef.scope)).append("</span>");
            d.append("</div>");
            if (ef.targetStatus > 0) d.append(detail(RequestMsg.get("REQO_MapDetailStatus"), statusName(ef.targetStatus)));
            if (ef.targetTableId > 0) d.append(detail(RequestMsg.get("REQO_MapDetailTable"), tableName(ef.targetTableId) + (Util.isEmpty(ef.linkMode, true) ? "" : " · " + ef.linkMode)));
            if (ef.type != null && (ef.type.startsWith("CREATE") || ef.type.startsWith("UPDATE"))) {
                int nMap = RoutingQueryService.fieldMapCount(ef.id);
                if (nMap > 0) d.append(detail(RequestMsg.get("REQO_MapDetailFields"), RequestMsg.get("REQO_MapFieldsMapped", nMap)));
            }
            if (!Util.isEmpty(ef.validateRule, true)) d.append(detail(RequestMsg.get("REQO_MapDetailRule"), ef.validateRule));
            if (!Util.isEmpty(ef.message, true)) d.append(detail(RequestMsg.get("REQO_MapDetailMsg"), ef.message));
            d.append("</div>");
            card.appendChild(new Html(d.toString()));
            Hlayout efActions = new Hlayout();
            efActions.setStyle("gap:12px; padding:3px 10px; background:#F8FAFC; border-radius:0 0 4px 4px; border-left:3px solid " + effTypeColor(ef.type) + ";");
            efActions.appendChild(linkLabel(RequestMsg.get("REQO_MapEditLink"), "var(--reqo-color-primary, var(--zk-color-primary))", e -> showEffectModal(transitionId, efId)));
            efActions.appendChild(linkLabel(RequestMsg.get("REQO_MapRemoveLink"), "#B91C1C", e -> confirmDeleteEffect(efId, efType)));
            card.appendChild(efActions);
            propsPanel.appendChild(card);
        }
        propsPanel.appendChild(editBtn(RequestMsg.get("REQO_MapAddEffect"), "#fff", "#0E7490", "#A5F3FC",
                e -> showEffectModal(transitionId, 0)));

        // --- ações da transição (Fase 2) ---
        propsPanel.appendChild(sectionTitle(RequestMsg.get("REQO_MapTransition")));
        Hlayout actions = new Hlayout();
        actions.setStyle("gap:6px; flex-wrap:wrap; margin-top:2px;");
        actions.appendChild(editBtn(RequestMsg.get("REQO_MapEditTarget"), "var(--reqo-color-primary, var(--zk-color-primary))", "#fff", "var(--reqo-color-primary, var(--zk-color-primary))",
                e -> showEditTargetModal(fedge)));
        actions.appendChild(editBtn(fedge.active ? RequestMsg.get("REQO_MapDeactivate") : RequestMsg.get("REQO_MapActivate"), "#fff", "#475569", "#CBD5E1",
                e -> toggleTransition(fedge.transitionId, !fedge.active)));
        actions.appendChild(editBtn(RequestMsg.get("REQO_MapRemove"), "#fff", "#B91C1C", "#FCA5A5",
                e -> confirmDeleteTransition(fedge)));
        propsPanel.appendChild(actions);
    }

    /** Link-texto clicável compacto (editar/remover de efeito). */
    private Label linkLabel(String text, String color,
            org.zkoss.zk.ui.event.EventListener<org.zkoss.zk.ui.event.Event> onClick) {
        Label l = new Label(text);
        l.setStyle("font-size:11px; font-weight:700; color:" + color + "; cursor:pointer;");
        l.addEventListener(Events.ON_CLICK, onClick);
        return l;
    }

    /** Botãozinho do painel de edição (cores custom). */
    private Button editBtn(String label, String bg, String fg, String border,
            org.zkoss.zk.ui.event.EventListener<org.zkoss.zk.ui.event.Event> onClick) {
        Button b = new Button(label);
        b.setStyle("background:" + bg + "; color:" + fg + "; border:1px solid " + border
                + "; border-radius:6px; padding:5px 10px; font-size:11px; font-weight:700; cursor:pointer;");
        b.addEventListener(Events.ON_CLICK, onClick);
        return b;
    }

    /** Modal "Editar destino": troca o status-alvo do efeito SET_STATUS da transição. */
    private void showEditTargetModal(RoutingGraph.Edge edge) {
        if (graph == null || graph.nodes.isEmpty()) return;
        Window dlg = new Window();
        dlg.setTitle(RequestMsg.get("REQO_MapEditTargetTitle", nz(actionLabel(edge))));
        dlg.setWidth("420px");
        dlg.setClosable(true);
        dlg.setBorder("normal");
        Vlayout body = new Vlayout();
        body.setStyle("padding:16px; gap:2px;");
        Combobox toCb = statusCombo();
        // pré-seleciona o destino atual
        for (Object o : toCb.getItems()) {
            Comboitem ci = (Comboitem) o;
            if (ci.getValue() != null && ((Integer) ci.getValue()).intValue() == edge.toStatus) { toCb.setSelectedItem(ci); break; }
        }
        body.appendChild(fieldLabel(RequestMsg.get("REQO_MapNewTarget")));
        body.appendChild(toCb);
        Hlayout btns = new Hlayout();
        btns.setStyle("gap:8px; margin-top:14px;");
        Button cancel = new Button(RequestMsg.get("REQO_MapCancel"));
        cancel.setStyle("background:#fff;color:#475569;border:1px solid #CBD5E1;border-radius:6px;padding:6px 12px;cursor:pointer;");
        cancel.addEventListener(Events.ON_CLICK, e -> dlg.detach());
        Button save = new Button(RequestMsg.get("REQO_MapSave"));
        save.setStyle("background:var(--reqo-color-primary, var(--zk-color-primary));color:#fff;border:none;border-radius:6px;padding:6px 12px;font-weight:700;cursor:pointer;");
        save.addEventListener(Events.ON_CLICK, e -> { retargetTransition(edge, comboVal(toCb)); dlg.detach(); });
        btns.appendChild(cancel);
        btns.appendChild(save);
        body.appendChild(btns);
        dlg.appendChild(body);
        dlg.setPage(getPage());
        dlg.doModal();
    }

    /** Troca o status-alvo do SET_STATUS (cria o efeito se não existir). */
    private void retargetTransition(RoutingGraph.Edge edge, int newStatus) {
        if (edge == null || newStatus <= 0) {
            Clients.showNotification(RequestMsg.get("REQO_MapChooseTarget"), "warning", null, null, 2500);
            return;
        }
        int effId = 0;
        for (RoutingGraph.Eff ef : edge.effects)
            if ("SET_STATUS".equals(ef.type) && (Util.isEmpty(ef.scope, true) || "CURRENT".equals(ef.scope))) { effId = ef.id; break; }
        final int fEffId = effId, tid = edge.transitionId, to = newStatus;
        try {
            Trx.run(trxName -> {
                MRequestEffect ef = fEffId > 0 ? new MRequestEffect(Env.getCtx(), fEffId, trxName)
                                               : new MRequestEffect(Env.getCtx(), 0, trxName);
                if (fEffId <= 0) {
                    ef.setAD_Org_ID(0);
                    ef.setRKR_Request_Transition_ID(tid);
                    ef.setRKR_EffectType("SET_STATUS");
                    ef.setRKR_TargetScope("CURRENT");
                    ef.setSeqNo(10);
                }
                ef.setName("Status -> " + statusName(to));
                ef.setR_Status_ID(to);
                ef.saveEx();
            });
            loadGraph();
            Clients.showNotification(RequestMsg.get("REQO_MapTargetUpdated"), "info", null, null, 2000);
        } catch (Exception ex) {
            log.warning("retargetTransition failed: " + ex.getMessage());
            Clients.showNotification(RequestMsg.get("REQO_MapEditTargetFailed", ex.getMessage()), "error", null, null, 3500);
        }
    }

    /** Ativa/desativa a transição (IsActive). Reflete no grafo (tracejada quando inativa + visível). */
    private void toggleTransition(int transitionId, boolean active) {
        if (transitionId <= 0) return;
        try {
            Trx.run(trxName -> {
                MRequestTransition t = new MRequestTransition(Env.getCtx(), transitionId, trxName);
                t.setIsActive(active);
                t.saveEx();
            });
            if (!active && !showInactive) { showInactive = true; inactiveChk.setChecked(true); } // não some ao desativar
            loadGraph();
            Clients.showNotification(active ? RequestMsg.get("REQO_MapTransitionActivated") : RequestMsg.get("REQO_MapTransitionDeactivated"), "info", null, null, 2000);
        } catch (Exception ex) {
            log.warning("toggleTransition failed: " + ex.getMessage());
            Clients.showNotification(RequestMsg.get("REQO_MapToggleFailed", ex.getMessage()), "error", null, null, 3500);
        }
    }

    private void confirmDeleteTransition(RoutingGraph.Edge edge) {
        if (edge == null) return;
        Messagebox.show(RequestMsg.get("REQO_MapRemoveTransitionConfirm", nz(actionLabel(edge))),
                RequestMsg.get("REQO_MapRemoveTransition"), Messagebox.OK | Messagebox.CANCEL, Messagebox.QUESTION,
                e -> { if (Messagebox.ON_OK.equals(e.getName())) deleteTransition(edge.transitionId); });
    }

    /** Remove a transição + seus efeitos (hard delete; config, sem histórico). */
    private void deleteTransition(int transitionId) {
        if (transitionId <= 0) return;
        try {
            Trx.run(trxName -> {
                // mapas dos efeitos primeiro (FK no-action), depois efeitos, depois a transição
                DB.executeUpdateEx("DELETE FROM RKR_Effect_FieldMap WHERE RKR_Request_Effect_ID IN "
                        + "(SELECT RKR_Request_Effect_ID FROM RKR_Request_Effect WHERE RKR_Request_Transition_ID=?)",
                        new Object[] { transitionId }, trxName);
                for (MRequestEffect ef : new Query(Env.getCtx(), MRequestEffect.Table_Name,
                        "RKR_Request_Transition_ID=?", trxName).setParameters(transitionId).<MRequestEffect>list())
                    ef.deleteEx(true);
                new MRequestTransition(Env.getCtx(), transitionId, trxName).deleteEx(true);
            });
            renderDefaultProps();
            loadGraph();
            Clients.showNotification(RequestMsg.get("REQO_MapTransitionRemoved"), "info", null, null, 2000);
        } catch (Exception ex) {
            log.warning("deleteTransition failed: " + ex.getMessage());
            Clients.showNotification(RequestMsg.get("REQO_MapRemoveFailed", ex.getMessage()), "error", null, null, 3500);
        }
    }

    private void showTrigger(int triggerId) {
        if (graph == null) return;
        RoutingGraph.Trig t = null;
        for (RoutingGraph.Trig x : graph.triggers) if (x.id == triggerId) { t = x; break; }
        if (t == null) return;
        final RoutingGraph.Trig ft = t;
        propsPanel.getChildren().clear();
        addBackLink();
        propsPanel.appendChild(sectionTitle(nz(t.name)));
        propsPanel.appendChild(kv(RequestMsg.get("REQO_MapEvent"), eventLabel(t.event)));
        propsPanel.appendChild(kv(RequestMsg.get("REQO_MapTable"), nz(t.tableName)));
        if (!Util.isEmpty(t.watchColumns, true)) propsPanel.appendChild(kv(RequestMsg.get("REQO_MapWatchesColumns"), t.watchColumns));
        if (!Util.isEmpty(t.condition, true)) propsPanel.appendChild(kv(RequestMsg.get("REQO_MapCondition"), t.condition));
        propsPanel.appendChild(kv(RequestMsg.get("REQO_MapFires"), t.effectId > 0 ? RequestMsg.get("REQO_MapEffect") : (t.transitionId > 0 ? RequestMsg.get("REQO_MapTransition") : "—")));
        // ações de edição — Div flex-wrap (Hlayout não quebra linha; no East de 360px os 3 botões
        // estouravam e o "Remover" ficava clipado/fora da área clicável)
        propsPanel.appendChild(sectionTitle(RequestMsg.get("REQO_MapEdit")));
        Div acts = new Div();
        acts.setStyle("display:flex; flex-wrap:wrap; gap:6px; margin-top:2px;");
        acts.appendChild(editBtn(RequestMsg.get("REQO_MapEditTrigger"), "var(--reqo-color-primary, var(--zk-color-primary))", "#fff", "var(--reqo-color-primary, var(--zk-color-primary))", e -> showTriggerModal(ft.id)));
        if (ft.effectId > 0)
            acts.appendChild(editBtn(RequestMsg.get("REQO_MapEditFiredEffect"), "#fff", "#0E7490", "#A5F3FC",
                    e -> showEffectModal(0, ft.effectId, ft.id)));
        acts.appendChild(editBtn(RequestMsg.get("REQO_MapRemove"), "#fff", "#B91C1C", "#FCA5A5", e -> confirmDeleteTrigger(ft)));
        propsPanel.appendChild(acts);
    }

    private String eventLabel(String evt) {
        if ("BEFORE_NEW".equals(evt)) return RequestMsg.get("REQO_MapEventBeforeNew");
        if ("AFTER_NEW".equals(evt)) return RequestMsg.get("REQO_MapEventAfterNew");
        if ("BEFORE_CHANGE".equals(evt)) return RequestMsg.get("REQO_MapEventBeforeChange");
        if ("AFTER_CHANGE".equals(evt)) return RequestMsg.get("REQO_MapEventAfterChange");
        return nz(evt);
    }

    /** Modal de gatilho (novo se triggerId<=0): evento + tabela observada + condição.
     *  Ao criar, já cria um efeito VALIDATE placeholder linkado (configura depois em "Editar efeito disparado"). */
    private void showTriggerModal(int triggerId) {
        String curName = "", curEvent = "AFTER_NEW", curWatch = "", curCond = "";
        int curTable = 417; // R_Request default
        if (triggerId > 0) {
            PO tr = RoutingQueryService.loadTrigger(triggerId);
            if (tr != null) {
                curName = nz(tr.get_ValueAsString("Name"));
                curEvent = nz(tr.get_ValueAsString("RKR_TriggerEvent"));
                curWatch = nz(tr.get_ValueAsString("RKR_WatchColumns"));
                curCond = nz(tr.get_ValueAsString("RKR_Condition"));
                curTable = tr.get_ValueAsInt("AD_Table_ID");
            }
        }
        Window dlg = new Window();
        dlg.setTitle(triggerId > 0 ? RequestMsg.get("REQO_MapEditTrigger") : RequestMsg.get("REQO_MapNewTrigger"));
        dlg.setWidth("460px");
        dlg.setClosable(true);
        dlg.setBorder("normal");
        Vlayout body = new Vlayout();
        body.setStyle("padding:16px; gap:2px; max-height:74vh; overflow:auto;");
        body.appendChild(fieldLabel(RequestMsg.get("REQO_MapName")));
        Textbox nameTb = new Textbox(); nameTb.setWidth("100%"); nameTb.setValue(curName);
        body.appendChild(nameTb);
        body.appendChild(fieldLabel(RequestMsg.get("REQO_MapEvent")));
        Combobox evCb = enumCombo("RKR_TriggerEvent", curEvent);
        body.appendChild(evCb);
        body.appendChild(fieldLabel(RequestMsg.get("REQO_MapWatchedTable")));
        final WEditor tblEd = createLookupEditor("AD_Table_ID", RequestMsg.get("REQO_MapWatchedTable"));
        try { tblEd.setValue(Integer.valueOf(curTable > 0 ? curTable : 417)); } catch (Exception ignored) {}
        body.appendChild(tblEd.getComponent());
        body.appendChild(fieldLabel(RequestMsg.get("REQO_MapWatchColumnsLabel")));
        Textbox watchTb = new Textbox(); watchTb.setWidth("100%"); watchTb.setValue(curWatch);
        watchTb.setPlaceholder(RequestMsg.get("REQO_MapWatchColumnsPlaceholder"));
        body.appendChild(watchTb);
        body.appendChild(fieldLabel(RequestMsg.get("REQO_MapConditionLabel")));
        Textbox condTb = new Textbox(); condTb.setWidth("100%"); condTb.setMultiline(true); condTb.setRows(3);
        condTb.setValue(curCond);
        body.appendChild(condTb);
        if (triggerId <= 0)
            body.appendChild(hint(RequestMsg.get("REQO_MapNewTriggerHint")));
        Hlayout btns = new Hlayout();
        btns.setStyle("gap:8px; margin-top:14px;");
        Button cancel = new Button(RequestMsg.get("REQO_MapCancel")); cancel.setStyle(SECONDARY_BTN);
        cancel.addEventListener(Events.ON_CLICK, e -> dlg.detach());
        Button save = new Button(RequestMsg.get("REQO_MapSave")); save.setStyle(PRIMARY_BTN);
        final int ftid = triggerId;
        save.addEventListener(Events.ON_CLICK, e -> {
            Object tv = tblEd.getValue();
            int tblId = (tv instanceof Number) ? ((Number) tv).intValue() : 0;
            String tblArg = tblId > 0 ? tableName(tblId) : "";
            if (saveTrigger(ftid, nameTb.getValue(), comboCode(evCb), tblArg, watchTb.getValue(), condTb.getValue()))
                dlg.detach();
        });
        btns.appendChild(cancel); btns.appendChild(save);
        body.appendChild(btns);
        dlg.appendChild(body);
        dlg.setPage(getPage());
        dlg.doModal();
    }

    private boolean saveTrigger(int triggerId, String name, String event, String tableName, String watch, String condition) {
        if (Util.isEmpty(name, true) || Util.isEmpty(event, true)) {
            Clients.showNotification(RequestMsg.get("REQO_MapFillNameEvent"), "warning", null, null, 2500);
            return false;
        }
        final int tableId = resolveTableId(tableName);
        if (tableId <= 0) {
            Clients.showNotification(RequestMsg.get("REQO_MapTableNotFound", nz(tableName)), "warning", null, null, 3000);
            return false;
        }
        final String nm = name.trim(), ev = event, w = Util.isEmpty(watch, true) ? null : watch.trim(),
                cond = Util.isEmpty(condition, true) ? null : condition.trim();
        final int[] newTrigId = { triggerId };
        try {
            Trx.run(trxName -> {
                PO tr = triggerId > 0
                        ? new Query(Env.getCtx(), "RKR_Request_Trigger", "RKR_Request_Trigger_ID=?", trxName).setParameters(triggerId).first()
                        : MTable.get(Env.getCtx(), 1506092).getPO(0, trxName);
                if (triggerId <= 0) { tr.set_ValueOfColumn("AD_Org_ID", Integer.valueOf(0)); tr.set_ValueOfColumn("SeqNo", Integer.valueOf(50)); }
                tr.set_ValueOfColumn("Name", nm);
                tr.set_ValueOfColumn("RKR_TriggerEvent", ev);
                tr.set_ValueOfColumn("AD_Table_ID", Integer.valueOf(tableId));
                tr.set_ValueOfColumn("RKR_WatchColumns", w);
                tr.set_ValueOfColumn("RKR_Condition", cond);
                if (triggerId <= 0) {
                    // efeito VALIDATE placeholder linkado (o user configura depois)
                    MRequestEffect ef = new MRequestEffect(Env.getCtx(), 0, trxName);
                    ef.setAD_Org_ID(0);
                    ef.set_ValueOfColumn("RKR_Request_Transition_ID", null);
                    ef.setRKR_EffectType("VALIDATE");
                    ef.setName(RequestMsg.get("REQO_MapTriggerEffectName", nm));
                    ef.setSeqNo(10);
                    ef.saveEx();
                    tr.set_ValueOfColumn("RKR_Request_Effect_ID", Integer.valueOf(ef.get_ID()));
                }
                tr.saveEx();
                newTrigId[0] = tr.get_ID();
            });
            loadGraph();
            showTrigger(newTrigId[0]);
            Clients.showNotification(RequestMsg.get("REQO_MapTriggerSaved"), "info", null, null, 2000);
            return true;
        } catch (Exception ex) {
            log.warning("saveTrigger failed: " + ex.getMessage());
            Clients.showNotification(RequestMsg.get("REQO_MapSaveTriggerFailed", ex.getMessage()), "error", null, null, 3800);
            return false;
        }
    }

    private void confirmDeleteTrigger(RoutingGraph.Trig t) {
        Messagebox.show(RequestMsg.get("REQO_MapRemoveTriggerConfirm", nz(t.name)), RequestMsg.get("REQO_MapRemoveTrigger"),
                Messagebox.OK | Messagebox.CANCEL, Messagebox.QUESTION,
                e -> { if (Messagebox.ON_OK.equals(e.getName())) deleteTrigger(t.id, t.effectId); });
    }

    private void deleteTrigger(int triggerId, int effectId) {
        if (triggerId <= 0) return;
        try {
            Trx.run(trxName -> {
                DB.executeUpdateEx("DELETE FROM RKR_Request_Trigger WHERE RKR_Request_Trigger_ID=?", new Object[] { triggerId }, trxName);
                if (effectId > 0) {
                    DB.executeUpdateEx("DELETE FROM RKR_Effect_FieldMap WHERE RKR_Request_Effect_ID=?", new Object[] { effectId }, trxName);
                    DB.executeUpdateEx("DELETE FROM RKR_Request_Effect WHERE RKR_Request_Effect_ID=?", new Object[] { effectId }, trxName);
                }
            });
            loadGraph();
            renderDefaultProps();
            Clients.showNotification(RequestMsg.get("REQO_MapTriggerRemoved"), "info", null, null, 2000);
        } catch (Exception ex) {
            log.warning("deleteTrigger failed: " + ex.getMessage());
            Clients.showNotification(RequestMsg.get("REQO_MapRemoveTriggerFailed", ex.getMessage()), "error", null, null, 3500);
        }
    }

    // ---------------------------------------------------- editor de efeitos (Fase 2)

    /** Colunas editáveis de um efeito (limpas antes de aplicar as do tipo escolhido). */
    private static final String[] EFFECT_EDIT_COLS = {
        "RKR_TargetScope", "R_Status_ID", "RKR_RoutingMode", "AD_Role_ID", "R_Group_ID",
        "RKR_NotifyChannel", "RKR_NotifyRecipient", "RKR_Message", "RKR_ValidateRule",
        "RKR_ValidateMessage", "RKR_ColumnName", "RKR_NewValue", "RKR_Target_Table_ID",
        "RKR_LinkMode", "RKR_LinkColumnName", "RKR_TargetLocator",
        "R_RequestType_ID", "RKR_RelationType", "RKR_InheritRecord", "RKR_TargetActionCode"
    };
    private static final String PRIMARY_BTN = "background:var(--reqo-color-primary, var(--zk-color-primary));color:#fff;border:none;border-radius:6px;padding:6px 12px;font-weight:700;cursor:pointer;";
    private static final String SECONDARY_BTN = "background:#fff;color:#475569;border:1px solid #CBD5E1;border-radius:6px;padding:6px 12px;cursor:pointer;";

    private void showEffectModal(int transitionId, int effectId) { showEffectModal(transitionId, effectId, 0); }

    /** Modal de efeito (novo se effectId<=0). Campos dinâmicos conforme o Tipo.
     *  triggerId&gt;0 = efeito disparado por um gatilho (standalone, transição NULL). */
    private void showEffectModal(int transitionId, int effectId, int triggerId) {
        final Map<String, Object> cur = new HashMap<>();
        String curType = "SET_STATUS", curName = "";
        if (effectId > 0) {
            MRequestEffect ef = new MRequestEffect(Env.getCtx(), effectId, null);
            if (ef.get_ID() == effectId) {
                curType = nz(ef.get_ValueAsString("RKR_EffectType"));
                if (Util.isEmpty(curType, true)) curType = "SET_STATUS";
                curName = nz(ef.getName());
                for (String c : EFFECT_EDIT_COLS) cur.put(c, ef.get_Value(c));
            }
        }
        Window dlg = new Window();
        dlg.setTitle(effectId > 0 ? RequestMsg.get("REQO_MapEditEffect") : RequestMsg.get("REQO_MapNewEffect"));
        dlg.setWidth("470px");
        dlg.setClosable(true);
        dlg.setBorder("normal");
        Vlayout body = new Vlayout();
        body.setStyle("padding:16px; gap:2px; max-height:74vh; overflow:auto;");
        body.appendChild(fieldLabel(RequestMsg.get("REQO_MapNameOptional")));
        Textbox nameTb = new Textbox();
        nameTb.setWidth("100%");
        nameTb.setValue(curName);
        body.appendChild(nameTb);
        body.appendChild(fieldLabel(RequestMsg.get("REQO_MapType")));
        Combobox typeCb = enumCombo("RKR_EffectType", curType);
        body.appendChild(typeCb);
        Div fieldsBox = new Div();
        fieldsBox.setStyle("margin-top:4px;");
        body.appendChild(fieldsBox);
        final Map<String, Component> fw = new LinkedHashMap<>();
        buildEffectFields(curType, fieldsBox, fw, cur, effectId);
        typeCb.addEventListener(Events.ON_SELECT, e -> buildEffectFields(comboCode(typeCb), fieldsBox, fw, cur, effectId));
        Hlayout btns = new Hlayout();
        btns.setStyle("gap:8px; margin-top:14px;");
        Button cancel = new Button(RequestMsg.get("REQO_MapCancel"));
        cancel.setStyle(SECONDARY_BTN);
        cancel.addEventListener(Events.ON_CLICK, e -> dlg.detach());
        Button save = new Button(RequestMsg.get("REQO_MapSave"));
        save.setStyle(PRIMARY_BTN);
        save.addEventListener(Events.ON_CLICK, e -> {
            if (saveEffect(transitionId, effectId, triggerId, comboCode(typeCb), nameTb.getValue(), fw)) dlg.detach();
        });
        btns.appendChild(cancel);
        btns.appendChild(save);
        body.appendChild(btns);
        dlg.appendChild(body);
        dlg.setPage(getPage());
        dlg.doModal();
    }

    /** Monta os campos do efeito conforme o tipo, pré-preenchendo com os valores atuais. */
    private void buildEffectFields(String type, Div box, Map<String, Component> fw, Map<String, Object> cur, int effectId) {
        box.getChildren().clear();
        fw.clear();
        effectMapBox = null; // só CREATE_RECORD/UPDATE_RECORD reabilitam
        if ("SET_STATUS".equals(type)) {
            addEnum(box, fw, "RKR_TargetScope", RequestMsg.get("REQO_MapScope"), cur, "CURRENT");
            addStatus(box, fw, "R_Status_ID", RequestMsg.get("REQO_MapTargetStatus"), cur);
        } else if ("REASSIGN".equals(type)) {
            addEnum(box, fw, "RKR_RoutingMode", RequestMsg.get("REQO_MapRoutingMode"), cur, "FIXED");
            addRole(box, fw, "AD_Role_ID", RequestMsg.get("REQO_MapTargetRole"), cur);
            addArea(box, fw, "RKR_Message", RequestMsg.get("REQO_MapMessageOptional"), cur);
        } else if ("NOTIFY".equals(type)) {
            addEnum(box, fw, "RKR_NotifyChannel", RequestMsg.get("REQO_MapChannel"), cur, "INT");
            addEnum(box, fw, "RKR_NotifyRecipient", RequestMsg.get("REQO_MapRecipient"), cur, "RESPONSIBLE");
            addRole(box, fw, "AD_Role_ID", RequestMsg.get("REQO_MapRoleIfRecipientRole"), cur);
            addGroup(box, fw, "R_Group_ID", RequestMsg.get("REQO_MapGroupIfRecipientGroup"), cur);
            addArea(box, fw, "RKR_Message", RequestMsg.get("REQO_MapMessage"), cur);
        } else if ("VALIDATE".equals(type)) {
            addArea(box, fw, "RKR_ValidateRule", RequestMsg.get("REQO_MapValidateRuleLabel"), cur);
            addText(box, fw, "RKR_ValidateMessage", RequestMsg.get("REQO_MapBlockMessage"), cur);
        } else if ("UPDATE_FIELD".equals(type)) {
            addEnum(box, fw, "RKR_TargetScope", RequestMsg.get("REQO_MapScope"), cur, "CURRENT");
            addText(box, fw, "RKR_ColumnName", RequestMsg.get("REQO_MapColumn"), cur);
            addText(box, fw, "RKR_NewValue", RequestMsg.get("REQO_MapNewValue"), cur);
        } else if ("CREATE_RECORD".equals(type) || "UPDATE_RECORD".equals(type)) {
            addTable(box, fw, "RKR_Target_Table_ID", RequestMsg.get("REQO_MapTargetTableName"), cur);
            if ("UPDATE_RECORD".equals(type))
                addText(box, fw, "RKR_TargetLocator", RequestMsg.get("REQO_MapLocatorLabel"), cur);
            addEnum(box, fw, "RKR_LinkMode", RequestMsg.get("REQO_MapLinkMode"), cur, "NONE");
            addText(box, fw, "RKR_LinkColumnName", RequestMsg.get("REQO_MapLinkColumn"), cur);
            if ("CREATE_RECORD".equals(type))
                addEnum(box, fw, "RKR_RelationType", RequestMsg.get("REQO_MapRelationIfRelated"), cur, "B");
            addFieldMapEditor(box, effectId);
        } else if ("CREATE_CHILD".equals(type)) {
            box.appendChild(hint(RequestMsg.get("REQO_MapCreateChildHint")));
            addIdCombo(box, fw, "R_RequestType_ID", "R_RequestType", RequestMsg.get("REQO_MapChildType"), cur);
            addEnum(box, fw, "RKR_RelationType", RequestMsg.get("REQO_MapRelation"), cur, "B");
            addStatus(box, fw, "R_Status_ID", RequestMsg.get("REQO_MapInitialStatus"), cur);
            addCheck(box, fw, "RKR_InheritRecord", RequestMsg.get("REQO_MapInheritRecord"), cur);
            addFieldMapEditor(box, effectId);
        } else if ("RUN_ACTION".equals(type)) {
            box.appendChild(hint(RequestMsg.get("REQO_MapRunActionHint")));
            addEnum(box, fw, "RKR_TargetScope", RequestMsg.get("REQO_MapTargetScope"), cur, "PARENT");
            addText(box, fw, "RKR_TargetActionCode", RequestMsg.get("REQO_MapTargetActionCode"), cur);
            addText(box, fw, "RKR_TargetLocator", RequestMsg.get("REQO_MapRunActionLocator"), cur);
        }
    }

    /** Mini-editor do mapa de campos (X→Y): linhas [coluna alvo · origem · valor · ✕] + "+ campo". */
    private void addFieldMapEditor(Div box, int effectId) {
        box.appendChild(new Html("<div style='font-size:10px;font-weight:800;letter-spacing:.06em;text-transform:uppercase;"
                + "color:#0E7490;margin:12px 0 4px;'>" + esc(RequestMsg.get("REQO_MapFieldMapTitle")) + "</div>"));
        box.appendChild(hint(RequestMsg.get("REQO_MapFieldMapHint")));
        Div mapBox = new Div();
        mapBox.setStyle("margin-top:4px;");
        effectMapBox = mapBox;
        if (effectId > 0)
            for (PO m : RoutingQueryService.fieldMaps(effectId))
                mapBox.appendChild(fieldMapRow(m.get_ValueAsString("RKR_TargetColumnName"),
                        m.get_ValueAsString("RKR_SourceKind"), m.get_ValueAsString("RKR_SourceValue")));
        box.appendChild(mapBox);
        Button add = new Button(RequestMsg.get("REQO_MapAddField"));
        add.setStyle("background:#fff;color:#0E7490;border:1px solid #A5F3FC;border-radius:6px;padding:4px 10px;font-size:11px;font-weight:700;cursor:pointer;margin-top:4px;");
        add.addEventListener(Events.ON_CLICK, e -> mapBox.appendChild(fieldMapRow("", "SOURCE_COLUMN", "")));
        box.appendChild(add);
    }

    private Hlayout fieldMapRow(String tgt, String kind, String val) {
        Hlayout row = new Hlayout();
        row.setStyle("gap:5px; align-items:center; margin-bottom:5px;");
        Textbox t = new Textbox();
        t.setWidth("118px");
        t.setValue(nz(tgt));
        t.setPlaceholder(RequestMsg.get("REQO_MapTargetColumnPlaceholder"));
        Combobox k = enumCombo("RKR_SourceKind", Util.isEmpty(kind, true) ? "SOURCE_COLUMN" : kind);
        k.setWidth("122px");
        Textbox v = new Textbox();
        v.setWidth("118px");
        v.setValue(nz(val));
        v.setPlaceholder(RequestMsg.get("REQO_MapValuePlaceholder"));
        Label x = new Label("✕");
        x.setStyle("color:#B91C1C; cursor:pointer; font-weight:800; flex:none; padding:0 2px;");
        x.addEventListener(Events.ON_CLICK, e -> row.detach());
        row.appendChild(t);
        row.appendChild(k);
        row.appendChild(v);
        row.appendChild(x);
        return row;
    }

    /** Lê as linhas do mini-editor de mapa (ignora linhas sem coluna alvo). */
    private List<String[]> collectFieldMaps() {
        List<String[]> out = new ArrayList<>();
        if (effectMapBox == null) return out;
        for (Component row : effectMapBox.getChildren()) {
            List<Component> cs = row.getChildren();
            if (cs.size() < 3) continue;
            String tgt = ((Textbox) cs.get(0)).getValue();
            if (Util.isEmpty(tgt, true)) continue;
            String kind = comboCode((Combobox) cs.get(1));
            String val = ((Textbox) cs.get(2)).getValue();
            out.add(new String[] { tgt.trim(), Util.isEmpty(kind, true) ? "SOURCE_COLUMN" : kind, val == null ? "" : val.trim() });
        }
        return out;
    }

    /** Substitui o mapa do efeito: apaga os existentes e insere os informados (SeqNo 10,20,...). */
    private void saveFieldMaps(int effectId, List<String[]> maps, String trxName) {
        if (effectId <= 0) return;
        DB.executeUpdateEx("DELETE FROM RKR_Effect_FieldMap WHERE RKR_Request_Effect_ID=?", new Object[] { effectId }, trxName);
        MTable tbl = MTable.get(Env.getCtx(), 1506093); // RKR_Effect_FieldMap
        int seq = 10;
        for (String[] m : maps) {
            PO fm = tbl.getPO(0, trxName);
            fm.set_ValueOfColumn("AD_Org_ID", Integer.valueOf(0));
            fm.set_ValueOfColumn("RKR_Request_Effect_ID", Integer.valueOf(effectId));
            fm.set_ValueOfColumn("SeqNo", Integer.valueOf(seq));
            fm.set_ValueOfColumn("RKR_TargetColumnName", m[0]);
            fm.set_ValueOfColumn("RKR_SourceKind", m[1]);
            fm.set_ValueOfColumn("RKR_SourceValue", m[2]);
            fm.saveEx();
            seq += 10;
        }
    }

    private boolean saveEffect(int transitionId, int effectId, int triggerId, String type, String name, Map<String, Component> fw) {
        if (Util.isEmpty(type, true)) {
            Clients.showNotification(RequestMsg.get("REQO_MapChooseEffectType"), "warning", null, null, 2500);
            return false;
        }
        try {
            final Map<String, Object> vals = new LinkedHashMap<>();
            for (Map.Entry<String, Component> en : fw.entrySet())
                vals.put(en.getKey(), readWidget(en.getKey(), en.getValue())); // pode lançar (tabela inexistente)
            final List<String[]> maps = collectFieldMaps(); // {targetCol, kind, value}
            final String nm = Util.isEmpty(name, true) ? defaultEffectName(type, vals) : name.trim();
            final String ty = type;
            final boolean standalone = triggerId > 0; // efeito disparado por gatilho: transição NULL
            Trx.run(trxName -> {
                MRequestEffect ef = effectId > 0 ? new MRequestEffect(Env.getCtx(), effectId, trxName)
                                                 : new MRequestEffect(Env.getCtx(), 0, trxName);
                if (effectId <= 0) {
                    ef.setAD_Org_ID(0);
                    if (standalone) ef.set_ValueOfColumn("RKR_Request_Transition_ID", null);
                    else ef.setRKR_Request_Transition_ID(transitionId);
                    ef.setSeqNo(standalone ? 10 : nextEffectSeq(transitionId, trxName));
                }
                ef.setRKR_EffectType(ty);
                ef.setName(nm);
                for (String c : EFFECT_EDIT_COLS) ef.set_ValueOfColumn(c, null); // zera stale (troca de tipo)
                for (Map.Entry<String, Object> en : vals.entrySet())
                    if (en.getValue() != null) ef.set_ValueOfColumn(en.getKey(), en.getValue());
                ef.saveEx();
                saveFieldMaps(ef.get_ID(), maps, trxName); // substitui o mapa do efeito (delete+insert)
                if (standalone && effectId <= 0) // novo efeito de gatilho → linka no gatilho
                    DB.executeUpdateEx("UPDATE RKR_Request_Trigger SET RKR_Request_Effect_ID=? WHERE RKR_Request_Trigger_ID=?",
                            new Object[] { ef.get_ID(), triggerId }, trxName);
            });
            loadGraph();
            if (triggerId > 0) showTrigger(triggerId); else showEdge(transitionId);
            Clients.showNotification(RequestMsg.get("REQO_MapEffectSaved"), "info", null, null, 2000);
            return true;
        } catch (Exception ex) {
            log.warning("saveEffect failed: " + ex.getMessage());
            Clients.showNotification(RequestMsg.get("REQO_MapSaveEffectFailed", ex.getMessage()), "error", null, null, 3800);
            return false;
        }
    }

    private void confirmDeleteEffect(int effectId, String type) {
        Messagebox.show(RequestMsg.get("REQO_MapRemoveEffectConfirm", type), RequestMsg.get("REQO_MapRemoveEffect"),
                Messagebox.OK | Messagebox.CANCEL, Messagebox.QUESTION,
                e -> { if (Messagebox.ON_OK.equals(e.getName())) deleteEffect(effectId); });
    }

    private void deleteEffect(int effectId) {
        if (effectId <= 0) return;
        int tid = RoutingQueryService.transitionOfEffect(effectId);
        try {
            Trx.run(trxName -> {
                DB.executeUpdateEx("DELETE FROM RKR_Effect_FieldMap WHERE RKR_Request_Effect_ID=?", new Object[] { effectId }, trxName);
                new MRequestEffect(Env.getCtx(), effectId, trxName).deleteEx(true);
            });
            loadGraph();
            if (tid > 0) showEdge(tid);
            Clients.showNotification(RequestMsg.get("REQO_MapEffectRemoved"), "info", null, null, 2000);
        } catch (Exception ex) {
            log.warning("deleteEffect failed: " + ex.getMessage());
            Clients.showNotification(RequestMsg.get("REQO_MapRemoveEffectFailed", ex.getMessage()), "error", null, null, 3500);
        }
    }

    private int nextEffectSeq(int transitionId, String trxName) {
        int mx = DB.getSQLValueEx(trxName, "SELECT COALESCE(MAX(SeqNo),0) FROM RKR_Request_Effect WHERE RKR_Request_Transition_ID=?", transitionId);
        return (mx < 0 ? 0 : mx) + 10;
    }

    private String defaultEffectName(String type, Map<String, Object> vals) {
        if ("SET_STATUS".equals(type)) return "Status -> " + statusName(asInt(vals.get("R_Status_ID")));
        if ("RUN_ACTION".equals(type) && vals.get("RKR_TargetActionCode") != null)
            return RequestMsg.get("REQO_MapRunActionEffectName", vals.get("RKR_TargetActionCode"), asStr(vals.get("RKR_TargetScope")));
        return type;
    }

    /** Lê o valor do widget pro column dado (combo de id → Integer, combo enum → código, textbox → String; tabela resolve nome→id). */
    private Object readWidget(String col, Component w) {
        boolean idCol = "R_Status_ID".equals(col) || "AD_Role_ID".equals(col) || "R_Group_ID".equals(col)
                || "R_RequestType_ID".equals(col);
        if (w instanceof Checkbox)
            return Boolean.valueOf(((Checkbox) w).isChecked());
        if (w instanceof Combobox) {
            if (idCol) { int id = comboId((Combobox) w); return id > 0 ? Integer.valueOf(id) : null; }
            String code = comboCode((Combobox) w);
            return Util.isEmpty(code, true) ? null : code;
        }
        if (w instanceof Textbox) {
            String s = ((Textbox) w).getValue();
            if ("RKR_Target_Table_ID".equals(col)) {
                if (Util.isEmpty(s, true)) return null;
                int id = resolveTableId(s);
                if (id <= 0) throw new org.adempiere.exceptions.AdempiereException(RequestMsg.get("REQO_MapTableNotFound", s.trim()));
                return Integer.valueOf(id);
            }
            return Util.isEmpty(s, true) ? null : s.trim();
        }
        return null;
    }

    // --- builders de campo ---
    private void addEnum(Div box, Map<String, Component> fw, String col, String label, Map<String, Object> cur, String def) {
        String current = asStr(cur.get(col));
        if (Util.isEmpty(current, true)) current = def;
        Combobox cb = enumCombo(col, current);
        box.appendChild(fieldLabel(label));
        box.appendChild(cb);
        fw.put(col, cb);
    }
    private void addStatus(Div box, Map<String, Component> fw, String col, String label, Map<String, Object> cur) {
        Combobox cb = statusComboVal(asInt(cur.get(col)));
        box.appendChild(fieldLabel(label));
        box.appendChild(cb);
        fw.put(col, cb);
    }
    private void addRole(Div box, Map<String, Component> fw, String col, String label, Map<String, Object> cur) {
        Combobox cb = idCombo("AD_Role", "AD_Role_ID", asInt(cur.get(col)));
        box.appendChild(fieldLabel(label));
        box.appendChild(cb);
        fw.put(col, cb);
    }
    private void addGroup(Div box, Map<String, Component> fw, String col, String label, Map<String, Object> cur) {
        Combobox cb = idCombo("R_Group", "R_Group_ID", asInt(cur.get(col)));
        box.appendChild(fieldLabel(label));
        box.appendChild(cb);
        fw.put(col, cb);
    }
    private void addIdCombo(Div box, Map<String, Component> fw, String col, String table, String label, Map<String, Object> cur) {
        Combobox cb = idCombo(table, col, asInt(cur.get(col)));
        box.appendChild(fieldLabel(label));
        box.appendChild(cb);
        fw.put(col, cb);
    }
    private void addCheck(Div box, Map<String, Component> fw, String col, String label, Map<String, Object> cur) {
        Object v = cur.get(col);
        Checkbox ck = new Checkbox(label);
        ck.setChecked(Boolean.TRUE.equals(v) || "Y".equals(v));
        ck.setStyle("display:block;margin-top:8px;");
        box.appendChild(ck);
        fw.put(col, ck);
    }
    private void addText(Div box, Map<String, Component> fw, String col, String label, Map<String, Object> cur) {
        Textbox tb = new Textbox();
        tb.setWidth("100%");
        tb.setValue(asStr(cur.get(col)));
        box.appendChild(fieldLabel(label));
        box.appendChild(tb);
        fw.put(col, tb);
    }
    private void addArea(Div box, Map<String, Component> fw, String col, String label, Map<String, Object> cur) {
        Textbox tb = new Textbox();
        tb.setWidth("100%");
        tb.setMultiline(true);
        tb.setRows(3);
        tb.setValue(asStr(cur.get(col)));
        box.appendChild(fieldLabel(label));
        box.appendChild(tb);
        fw.put(col, tb);
    }
    private void addTable(Div box, Map<String, Component> fw, String col, String label, Map<String, Object> cur) {
        Textbox tb = new Textbox();
        tb.setWidth("100%");
        int cid = asInt(cur.get(col));
        tb.setValue(cid > 0 ? tableName(cid) : "");
        tb.setPlaceholder(RequestMsg.get("REQO_MapTablePlaceholder"));
        box.appendChild(fieldLabel(label));
        box.appendChild(tb);
        fw.put(col, tb);
    }

    // --- combos de apoio ---
    /** Combobox a partir da lista (AD_Ref_List) da coluna; value = código. */
    private Combobox enumCombo(String columnName, String current) {
        Combobox cb = new Combobox();
        cb.setWidth("100%");
        for (String[] vn : enumItems(columnName)) {
            Comboitem it = cb.appendItem(vn[1]);
            it.setValue(vn[0]);
            if (vn[0].equals(current)) cb.setSelectedItem(it);
        }
        return cb;
    }
    private Combobox statusComboVal(int current) {
        Combobox cb = new Combobox();
        cb.setWidth("100%");
        if (graph != null) for (RoutingGraph.Node n : graph.nodes) {
            Comboitem it = cb.appendItem(n.label);
            it.setValue(Integer.valueOf(n.id));
            if (n.id == current) cb.setSelectedItem(it);
        }
        return cb;
    }
    /** Combo genérico id→Name de uma tabela (bounded: AD_Role / R_Group), com opção vazia. */
    /** Editor TableDir nativo do iDempiere (autocomplete + zoom) pra um lookup por ColumnName
     *  (ex.: AD_Table_ID → busca em AD_Table) — à prova de typo, substitui o campo de texto livre.
     *  Mesmo padrão dos forms Criar Análise / Consulta Avulsa (GridFieldVO + WebEditorFactory). */
    private WEditor createLookupEditor(String columnName, String label) {
        GridFieldVO vo = GridFieldVO.createParameter(Env.getCtx(), 0, 0, 0, 0,
                columnName, label, DisplayType.TableDir, 0, false, false, null);
        GridField field = new GridField(vo);
        WEditor editor = WebEditorFactory.getEditor(field, false);
        if (editor == null) throw new AdempiereException(RequestMsg.get("REQO_MapEditorFailed", columnName));
        field.addPropertyChangeListener(editor);
        editor.fillHorizontal();
        return editor;
    }

    private Combobox idCombo(String tableName, String idCol, int current) {
        Combobox cb = new Combobox();
        cb.setWidth("100%");
        cb.appendItem(RequestMsg.get("REQO_MapNone")).setValue(Integer.valueOf(0));
        List<org.compiere.model.PO> rows = RoutingQueryService.activeRecords(tableName, Env.getAD_Client_ID(Env.getCtx()));
        for (org.compiere.model.PO r : rows) {
            Comboitem it = cb.appendItem(r.get_ValueAsString("Name"));
            it.setValue(Integer.valueOf(r.get_ID()));
            if (r.get_ID() == current) cb.setSelectedItem(it);
        }
        if (cb.getSelectedItem() == null) cb.setSelectedIndex(0);
        return cb;
    }
    private List<String[]> enumItems(String columnName) {
        return RoutingQueryService.enumItems(columnName);
    }
    private int resolveTableId(String tableName) {
        return RoutingQueryService.tableId(tableName);
    }
    private String comboCode(Combobox cb) {
        Comboitem it = cb.getSelectedItem();
        Object v = (it != null) ? it.getValue() : null; // Object intermediário: Comboitem.getValue() é <T> T e
        return v != null ? v.toString() : "";           // String.valueOf infere char[] → CCE. Usar toString().
    }
    private int comboId(Combobox cb) {
        Comboitem it = cb.getSelectedItem();
        return (it != null && it.getValue() instanceof Integer) ? (Integer) it.getValue() : 0;
    }
    private static int asInt(Object o) {
        if (o instanceof Number) return ((Number) o).intValue();
        try { return o == null ? 0 : Integer.parseInt(String.valueOf(o).trim()); } catch (Exception e) { return 0; }
    }
    private static String asStr(Object o) { return o == null ? "" : String.valueOf(o); }

    // -------------------------------------------------------------- helpers UI

    private Html sectionTitle(String s) {
        return new Html("<div style='font-size:10px;font-weight:800;letter-spacing:.06em;text-transform:uppercase;"
                + "color:var(--reqo-color-primary, var(--zk-color-primary));margin:10px 0 7px;'>" + esc(s) + "</div>");
    }
    private Html kv(String k, String v) {
        return new Html("<div style='margin-bottom:7px;'><div style='font-size:10px;color:#94A3B8;font-weight:700;'>"
                + esc(k) + "</div><div style='font-size:12px;color:#0F172A;'>" + esc(v) + "</div></div>");
    }
    private String detail(String k, String v) {
        return "<div style='font-size:11px;color:#475569;margin-top:3px;'><b style='color:#94A3B8;'>" + esc(k) + ":</b> " + esc(v) + "</div>";
    }
    private Html hint(String s) {
        return new Html("<div style='font-size:12px;color:#94A3B8;'>" + esc(s) + "</div>");
    }

    private String statusName(int id) {
        if (graph != null) for (RoutingGraph.Node n : graph.nodes) if (n.id == id) return n.label;
        return "#" + id;
    }
    private String tableName(int tableId) {
        String n = RoutingQueryService.tableName(tableId);
        return n != null ? n : "#" + tableId;
    }
    private String requestTypeName(int typeId) {
        if (typeId <= 0) return "Global";
        String n = RoutingQueryService.requestTypeName(typeId);
        return n != null ? n : "#" + typeId;
    }
    private static String effTypeColor(String type) {
        if (type == null) return "#64748B";
        if (type.startsWith("CREATE")) return "#0E7490";
        if (type.startsWith("UPDATE")) return "#2563EB";
        if ("REASSIGN".equals(type)) return "#7C3AED";
        if ("VALIDATE".equals(type)) return "#B45309";
        if ("NOTIFY".equals(type)) return "#059669";
        return "#64748B";
    }

    private static int toInt(Object o) {
        try { return o == null ? 0 : Integer.parseInt(String.valueOf(o).trim()); } catch (Exception e) { return 0; }
    }
    private static String nz(String s) { return s == null ? "" : s; }
    private static String trim(String s, int max) {
        s = nz(s); return s.length() > max ? s.substring(0, max - 1) + "…" : s;
    }
    private static String esc(String s) {
        if (s == null) return "";
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("'", "&#39;").replace("\"", "&quot;");
    }
}
