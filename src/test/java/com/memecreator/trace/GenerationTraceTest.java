package com.memecreator.trace;

import com.memecreator.trace.GenerationTrace.AiCall;
import com.memecreator.trace.GenerationTrace.Step;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GenerationTraceTest {

    @Test
    void sumsStepsAndListsTheAiCallsInOneLine() {
        try (GenerationTrace t = GenerationTrace.open("set \"cats\"")) {
            t.addMillis("queued", 1500);
            GenerationTrace.timed("shortlist", () -> 1);
            GenerationTrace.recordAiCall(new AiCall("auto/caption", "gemini/gemini-3.8-flash", 17_920, 2410, 812, 540, 1));
            t.addMillis("render", 200);
            t.addMillis("render", 310);

            String s = t.summary();
            assertTrue(s.startsWith("total "), s);
            assertTrue(s.contains("queued 1.50 s"), s);
            assertTrue(s.contains("shortlist 0.0"), s);
            assertTrue(s.contains("ai 17.92 s"), s);
            assertTrue(s.contains("render 0.51 s (2x, max 0.31 s)"), s);
            assertTrue(s.contains("AI: auto/caption -> gemini/gemini-3.8-flash 17.92 s, tokens 2410 in / 812 out "
                    + "(540 reasoning)"), s);
            assertEquals(17_920, t.millisOf("ai"));
            assertEquals("gemini/gemini-3.8-flash", t.answeringModel());
        }
        assertTrue(GenerationTrace.current().isEmpty()); // closed: unbound from the thread
    }

    @Test
    void anInnerTraceJoinsTheOuterOneAndOnlyTheOuterOneEnds() {
        List<String> steps = new ArrayList<>();
        try (GenerationTrace outer = GenerationTrace.open("web set", (s, d, n) -> steps.add(s + " " + d + "/" + n))) {
            try (GenerationTrace inner = GenerationTrace.open("set for \"cats\"")) {
                inner.step(Step.DRAWING, 1, 6);
                inner.addMillis("render", 100);
                inner.fail(new IllegalStateException("boom"));
            }
            assertTrue(GenerationTrace.current().isPresent()); // the inner close didn't end it
            GenerationTrace.progress(Step.SAVING, 6, 6);
            assertEquals(100, outer.millisOf("render"));
            assertTrue(outer.summary().contains("FAILED IllegalStateException: boom"));
        }
        assertEquals(List.of("DRAWING 1/6", "SAVING 6/6"), steps);
        assertTrue(GenerationTrace.current().isEmpty());
    }

    @Test
    void withoutATraceTheHelpersJustRun() {
        assertEquals(7, GenerationTrace.timed("x", () -> 7));
        GenerationTrace.progress(Step.WRITING, 0, 1);
        GenerationTrace.recordAiCall(new AiCall("m", "m", 1, null, null, null, 1));
        assertFalse(GenerationTrace.current().isPresent());
    }

    @Test
    void failedAndRetriedCallsShowUp() {
        try (GenerationTrace t = GenerationTrace.open("x")) {
            GenerationTrace.recordAiCall(new AiCall("auto/caption", "failed (HTTP 503)", 4000, null, null, null, 1));
            GenerationTrace.recordAiCall(new AiCall("auto/caption", "groq/openai/gpt-oss-120b", 3000, 10, 5, null, 3));
            String s = t.summary();
            assertTrue(s.contains("ai 7.00 s (2x, max 4.00 s)"), s);
            assertTrue(s.contains("-> failed (HTTP 503) 4.00 s"), s);
            assertTrue(s.contains("after 3 attempts, tokens 10 in / 5 out"), s);
        }
    }
}
