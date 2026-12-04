package com.memecreator.trace;

import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * Where the time goes while one meme set is made: each step's duration (shortlist, AI call, parse, render, save...)
 * and every AI call's model and tokens, logged as ONE line when the set is done, e.g.
 * <pre>
 * Timing web set 12 "monday meetings": total 19.84 s | queued 0.00 s, shortlist 0.01 s, ai 17.92 s,
 *   parse 0.00 s, render 1.41 s (6x, max 0.31 s), save 0.05 s | AI: auto/caption -> gemini/gemini-3.8-flash
 *   17.92 s, tokens 2410 in / 812 out (540 reasoning)
 * </pre>
 * The trace belongs to the thread that makes the set ({@link #open} binds it), so the services deep inside
 * ({@link #timed}, {@link #recordAiCall}) add to it without it being passed around; they do nothing when no trace
 * is open. Opening a trace while one is already open joins it: only the outermost one logs.
 * <p>
 * It also reports progress ({@link Step}) to an optional {@link Listener}: the web app shows it while people wait.
 */
public final class GenerationTrace implements AutoCloseable {

    private static final ThreadLocal<GenerationTrace> CURRENT = new ThreadLocal<>();

    /** What a meme set is busy with, for the progress the web app shows. */
    public enum Step {
        /** waiting for a free worker */
        QUEUED,
        /** the AI is writing the captions (or looking at the photo) */
        WRITING,
        /** drawing the memes; done/total say how far */
        DRAWING,
        /** recording the set */
        SAVING
    }

    /** Hears each progress step. Called on the thread making the set: keep it quick. */
    @FunctionalInterface
    public interface Listener {
        void onStep(Step step, int done, int total);
    }

    /** One AI call: what was asked for, who answered, how long, tokens (null when the gateway didn't say). */
    public record AiCall(String requested, String answered, long millis, Integer promptTokens,
                         Integer completionTokens, Integer reasoningTokens, int attempts) {
    }

    private static final class Timing {
        long totalNanos;
        long maxNanos;
        int count;
    }

    private final GenerationTrace root; // this, or the outer trace this one joined
    private final String label;
    private final Listener listener;
    private final long startNanos = System.nanoTime();
    private final Map<String, Timing> steps = new LinkedHashMap<>();
    private final List<AiCall> aiCalls = new ArrayList<>();
    private String failure;
    private Logger logger;

    private GenerationTrace(GenerationTrace root, String label, Listener listener) {
        this.root = root == null ? this : root;
        this.label = label;
        this.listener = listener;
    }

    /** Starts a trace on this thread, or joins the one already open (then {@link #close} does nothing). */
    public static GenerationTrace open(String label) {
        return open(label, null);
    }

    /** @param listener hears the progress steps; ignored when joining an outer trace (the outer one's is used) */
    public static GenerationTrace open(String label, Listener listener) {
        GenerationTrace outer = CURRENT.get();
        if (outer != null) {
            return new GenerationTrace(outer, label, null);
        }
        GenerationTrace t = new GenerationTrace(null, label, listener);
        CURRENT.set(t);
        return t;
    }

    /** The trace open on this thread, if any. */
    public static Optional<GenerationTrace> current() {
        return Optional.ofNullable(CURRENT.get());
    }

    /** Runs {@code work} as a step of the current trace (just runs it when there is none). */
    public static <T> T timed(String step, Supplier<T> work) {
        GenerationTrace t = CURRENT.get();
        return t == null ? work.get() : t.time(step, work);
    }

    /** Reports progress to the current trace's listener, if any. */
    public static void progress(Step step, int done, int total) {
        GenerationTrace t = CURRENT.get();
        if (t != null) {
            t.step(step, done, total);
        }
    }

    /** Adds an AI call to the current trace (and its time to the "ai" step); nothing when there is none. */
    public static void recordAiCall(AiCall call) {
        GenerationTrace t = CURRENT.get();
        if (t != null) {
            t.root.aiCalls.add(call);
            t.root.add("ai", call.millis() * 1_000_000L);
        }
    }

    /** Runs {@code work}, adding its time to {@code step} (steps run several times are summed, e.g. "render"). */
    public <T> T time(String step, Supplier<T> work) {
        long start = System.nanoTime();
        try {
            return work.get();
        } finally {
            root.add(step, System.nanoTime() - start);
        }
    }

    /** Adds time measured elsewhere, e.g. how long the set waited in the queue. */
    public void addMillis(String step, long millis) {
        root.add(step, millis * 1_000_000L);
    }

    public void step(Step step, int done, int total) {
        if (root.listener != null) {
            root.listener.onStep(step, done, total);
        }
    }

    /** Marks the set as failed: the summary says so. */
    public void fail(Throwable e) {
        if (root.failure == null) {
            root.failure = e.getClass().getSimpleName() + ": " + e.getMessage();
        }
    }

    /** Where the summary is logged; the default is this class's logger. Only the outermost trace logs. */
    public GenerationTrace logTo(Logger logger) {
        if (root == this) {
            this.logger = logger;
        }
        return this;
    }

    public long elapsedMillis() {
        return (System.nanoTime() - root.startNanos) / 1_000_000L;
    }

    /** Total milliseconds of one step so far (0 if it never ran). */
    public long millisOf(String step) {
        Timing t = root.steps.get(step);
        return t == null ? 0 : t.totalNanos / 1_000_000L;
    }

    /** The AI calls made so far. */
    public List<AiCall> aiCalls() {
        return List.copyOf(root.aiCalls);
    }

    /** The last AI call's answering model, or null when no AI call was made. */
    public String answeringModel() {
        return root.aiCalls.isEmpty() ? null : root.aiCalls.get(root.aiCalls.size() - 1).answered();
    }

    private void add(String step, long nanos) {
        Timing t = steps.computeIfAbsent(step, k -> new Timing());
        t.totalNanos += nanos;
        t.maxNanos = Math.max(t.maxNanos, nanos);
        t.count++;
    }

    /** The one-line summary (without the "Timing" prefix and label). */
    public String summary() {
        GenerationTrace r = root;
        StringBuilder sb = new StringBuilder("total ").append(seconds(System.nanoTime() - r.startNanos));
        if (!r.steps.isEmpty()) {
            sb.append(" | ");
            boolean first = true;
            for (Map.Entry<String, Timing> e : r.steps.entrySet()) {
                if (!first) {
                    sb.append(", ");
                }
                first = false;
                Timing t = e.getValue();
                sb.append(e.getKey()).append(' ').append(seconds(t.totalNanos));
                if (t.count > 1) {
                    sb.append(" (").append(t.count).append("x, max ").append(seconds(t.maxNanos)).append(')');
                }
            }
        }
        for (AiCall c : r.aiCalls) {
            sb.append(" | AI: ").append(c.requested());
            if (c.answered() != null && !c.answered().equals(c.requested())) {
                sb.append(" -> ").append(c.answered());
            }
            sb.append(' ').append(seconds(c.millis() * 1_000_000L));
            if (c.attempts() > 1) {
                sb.append(" after ").append(c.attempts()).append(" attempts");
            }
            if (c.promptTokens() != null || c.completionTokens() != null) {
                sb.append(", tokens ").append(orQ(c.promptTokens())).append(" in / ")
                        .append(orQ(c.completionTokens())).append(" out");
                if (c.reasoningTokens() != null) {
                    sb.append(" (").append(c.reasoningTokens()).append(" reasoning)");
                }
            }
        }
        if (r.failure != null) {
            sb.append(" | FAILED ").append(r.failure);
        }
        return sb.toString();
    }

    /** Logs the summary (outermost trace only) and unbinds it from the thread. */
    @Override
    public void close() {
        if (root != this) {
            return;
        }
        try {
            Logger out = logger != null ? logger : org.slf4j.LoggerFactory.getLogger(GenerationTrace.class);
            out.info("Timing {}: {}", label, summary());
        } finally {
            if (CURRENT.get() == this) {
                CURRENT.remove();
            }
        }
    }

    private static String orQ(Integer n) {
        return n == null ? "?" : n.toString();
    }

    private static String seconds(long nanos) {
        return String.format(Locale.ROOT, "%.2f s", nanos / 1e9);
    }
}
