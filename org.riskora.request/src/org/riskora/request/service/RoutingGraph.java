package org.riskora.request.service;

import java.util.ArrayList;
import java.util.List;

/**
 * Modelo (POJO) da máquina de estados do orquestrador, pronto pra serializar (JSON) e
 * desenhar no editor visual: nós = status, arestas = transições (destino vem do efeito
 * {@code SET_STATUS}), + gatilhos. Sem dependência de JSON aqui (a UI serializa) — mantém
 * o bundle {@code org.riskora.request} neutro. Fonte única: as mesmas tabelas RKR_/R_Status
 * que o grid AD; o editor é só outra vista.
 */
public class RoutingGraph {

    public List<Node> nodes = new ArrayList<>();
    public List<Edge> edges = new ArrayList<>();
    public List<Trig> triggers = new ArrayList<>();

    /** Nó = R_Status (coluna do kanban). */
    public static class Node {
        public int id;            // R_Status_ID
        public String value;      // R_Status.Value (ex.: 10_Em Aberto)
        public String label;      // R_Status.Name
        public int seqNo;         // ordem (layout em camadas)
        public boolean isOpen;
        public boolean isClosed;
    }

    /** Aresta = RKR_Request_Transition (origem R_Status_ID → destino do SET_STATUS). */
    public static class Edge {
        public int transitionId;
        public String action;         // RKR_ActionCode
        public String label;          // Name do botão
        public int fromStatus;        // R_Status_ID origem (0 = qualquer)
        public int toStatus;          // destino (SET_STATUS scope CURRENT; 0 = não muda status)
        public int typeId;            // R_RequestType_ID (0 = qualquer)
        public boolean active = true; // IsActive da transição (editor pode incluir inativas tracejadas)
        public String confirmPrompt;
        public String availableLogic;
        public List<Eff> effects = new ArrayList<>();
    }

    /** Efeito (propriedade da aresta). */
    public static class Eff {
        public int id;
        public int seqNo;
        public String type;           // RKR_EffectType
        public String scope;          // RKR_TargetScope
        public String label;          // Name
        public int targetStatus;      // R_Status_ID (SET_STATUS)
        public int targetTableId;     // CREATE_RECORD/UPDATE_RECORD
        public String linkMode;
        public String message;
        public String validateRule;
    }

    /** Gatilho por evento (inbound). */
    public static class Trig {
        public int id;
        public String name;
        public String event;          // RKR_TriggerEvent
        public int tableId;           // AD_Table observada
        public String tableName;
        public String watchColumns;
        public String condition;
        public int effectId;
        public int transitionId;
    }
}
