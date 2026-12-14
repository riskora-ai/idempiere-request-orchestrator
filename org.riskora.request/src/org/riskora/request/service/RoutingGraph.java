package org.riskora.request.service;

import java.util.ArrayList;
import java.util.List;

/**
 * POJO model of the orchestrator state machine, ready to serialize (JSON) and draw in the
 * visual editor: nodes = statuses, edges = transitions (target comes from the
 * {@code SET_STATUS} effect), plus triggers. No JSON dependency here (the UI serializes).
 * Built from the same tables as the standard windows; the editor is just another view.
 */
public class RoutingGraph {

    public List<Node> nodes = new ArrayList<>();
    public List<Edge> edges = new ArrayList<>();
    public List<Trig> triggers = new ArrayList<>();

    /** Node = R_Status (board column). */
    public static class Node {
        public int id;            // R_Status_ID
        public String value;      // R_Status.Value
        public String label;      // R_Status.Name
        public int seqNo;         // order (layered layout)
        public boolean isOpen;
        public boolean isClosed;
    }

    /** Edge = RKR_Request_Transition (source R_Status_ID → SET_STATUS target). */
    public static class Edge {
        public int transitionId;
        public String action;         // RKR_ActionCode
        public String label;          // button name
        public int fromStatus;        // source R_Status_ID (0 = any)
        public int toStatus;          // target (SET_STATUS scope CURRENT; 0 = status unchanged)
        public int typeId;            // R_RequestType_ID (0 = any)
        public boolean active = true; // transition IsActive (the editor may include inactive ones, dashed)
        public String confirmPrompt;
        public String availableLogic;
        public List<Eff> effects = new ArrayList<>();
    }

    /** Effect (edge property). */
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

    /** Event trigger (inbound). */
    public static class Trig {
        public int id;
        public String name;
        public String event;          // RKR_TriggerEvent
        public int tableId;           // watched AD_Table
        public String tableName;
        public String watchColumns;
        public String condition;
        public int effectId;
        public int transitionId;
    }
}
