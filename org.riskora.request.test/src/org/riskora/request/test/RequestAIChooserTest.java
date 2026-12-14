package org.riskora.request.test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.util.LinkedHashMap;
import java.util.Properties;

import org.junit.Test;
import org.riskora.request.ai.AIJson;
import org.riskora.request.ai.RequestAIChooser;
import org.riskora.request.spi.IRequestAIChooser;
import org.riskora.request.spi.IRequestLLM;

/**
 * AI choice with a fake {@link IRequestLLM}: prompt/schema passed to the LLM, reply parsing
 * (including code fences), confidence threshold, the "id must be a candidate" guardrail and the
 * no-decision paths (no LLM, LLM disabled, error, garbage). No database needed.
 */
public class RequestAIChooserTest {

    /** Chooser with injected LLM and threshold (no Service.locator or SysConfig). */
    private static final class Chooser extends RequestAIChooser {
        final IRequestLLM llm;
        final double min;
        Chooser(IRequestLLM llm, double min) { this.llm = llm; this.min = min; }
        @Override protected IRequestLLM locateLLM() { return llm; }
        @Override protected double minConfidence(String featureTag, Properties ctx) { return min; }
    }

    /** Fake LLM: returns a fixed text and records its inputs. */
    private static final class FakeLLM implements IRequestLLM {
        final String answer;
        String system, user, schema, feature;
        FakeLLM(String answer) { this.answer = answer; }
        @Override public Reply complete(String system, String user, String schema, String featureTag, Properties ctx) {
            this.system = system; this.user = user; this.schema = schema; this.feature = featureTag;
            return answer == null ? null : new Reply(answer, "fake-model", 10, 5);
        }
    }

    private static LinkedHashMap<Integer, String> options() {
        LinkedHashMap<Integer, String> o = new LinkedHashMap<>();
        o.put(101, "Ana · 2 abertas");
        o.put(102, "Bruno · 5 abertas");
        return o;
    }

    @Test
    public void picksWhenConfidentAndPassesPromptToLLM() {
        FakeLLM llm = new FakeLLM("```json\n{\"chosen_id\": 102, \"confidence\": 0.9, \"reason\": \"assunto fiscal\"}\n```");
        IRequestAIChooser.Result r = new Chooser(llm, 0.8).choose(options(), "Equilibre a carga", "NF-e rejeitada", "ROUTING", new Properties());
        assertEquals(102, r.id);
        assertEquals(0.9, r.confidence, 1e-9);
        assertEquals("assunto fiscal", r.reason);
        assertEquals("ROUTING", llm.feature);
        assertTrue(llm.system.contains("Guidance:\nEquilibre a carga"));
        assertTrue(llm.user.contains("REQUEST:\nNF-e rejeitada"));
        assertTrue(llm.user.contains("- id=101 Ana · 2 abertas\n- id=102 Bruno · 5 abertas\n"));
        assertTrue(llm.schema.contains("\"chosen_id\""));
    }

    @Test
    public void belowThresholdOrOutsideOptionsIsNoDecision() {
        assertEquals(0, new Chooser(new FakeLLM("{\"chosen_id\": 101, \"confidence\": 0.79}"), 0.8)
                .choose(options(), null, "x", "ROUTING", new Properties()).id);
        assertEquals(0, new Chooser(new FakeLLM("{\"chosen_id\": 999, \"confidence\": 0.99}"), 0.8)
                .choose(options(), null, "x", "ROUTING", new Properties()).id);
    }

    @Test
    public void noLLMOffOrGarbageIsNoDecision() {
        assertEquals(0, new Chooser(null, 0.5).choose(options(), null, "x", "CLASSIFY", new Properties()).id);
        assertEquals(0, new Chooser(new FakeLLM(null), 0.5).choose(options(), null, "x", "CLASSIFY", new Properties()).id);
        assertEquals(0, new Chooser(new FakeLLM("não sei"), 0.5).choose(options(), null, "x", "CLASSIFY", new Properties()).id);
        IRequestLLM boom = (s, u, sc, f, c) -> { throw new IllegalStateException("timeout"); };
        assertEquals(0, new Chooser(boom, 0.5).choose(options(), null, "x", "CLASSIFY", new Properties()).id);
        assertEquals(0, new Chooser(new FakeLLM("{}"), 0.5).choose(new LinkedHashMap<>(), null, "x", "CLASSIFY", new Properties()).id);
    }

    @Test
    public void sanitizeKeepsInnerFencesAndCutsSurroundingText() {
        assertEquals("{\"a\":\"```x```\"}", AIJson.sanitize("```json\n{\"a\":\"```x```\"}\n```"));
        assertEquals("{\"a\":1}", AIJson.sanitize("Claro: {\"a\":1} pronto"));
    }
}
