package com.memecreator.web;

import com.memecreator.web.WebAppController.WebMemeSet;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Supplier;
import java.util.regex.Pattern;

/**
 * Keeps the answer to each web meme-set request for a while, under the id the browser sends in
 * {@value #HEADER}. A phone that switches to another app while a set is being made often loses the response
 * (the page is suspended or reloaded), but the set is already made and counted as a prompt. With the id the page
 * asks again ({@link #find}) or sends the same request again ({@link #run}) and gets the same set, without
 * making and counting a new one.
 * <p>
 * Failed sets are forgotten at once (they don't count, so making them again is right). Finished ones are kept for
 * {@link #KEEP}, less than the time unfavorited memes stay on disk. In memory: one instance serves the site.
 */
@Component
public class MemeSetRequests {

    /** The browser's id for one meme-set request. */
    public static final String HEADER = "X-Meme-Request";
    static final Duration KEEP = Duration.ofMinutes(30);
    private static final Pattern ID = Pattern.compile("[A-Za-z0-9-]{8,64}");

    /** What {@link #find} knows about a request. */
    public enum Status { DONE, RUNNING, UNKNOWN }

    /** @param set the memes when {@link Status#DONE}, otherwise null */
    public record Lookup(Status status, WebMemeSet set) {
    }

    private record Entry(CompletableFuture<WebMemeSet> result, Instant created) {
    }

    private final Map<String, Entry> entries = new ConcurrentHashMap<>();
    private final Clock clock;

    @Autowired
    public MemeSetRequests() {
        this(Clock.systemUTC());
    }

    MemeSetRequests(Clock clock) {
        this.clock = clock;
    }

    /**
     * Makes the set, or, when this account already sent this request id, returns that request's set (waiting
     * for it while it's still being made). Without an id the set is simply made.
     *
     * @param make makes the set: takes the prompt from the quota, calls the AI, records the set
     * @throws IllegalArgumentException when the id is malformed (400)
     */
    public WebMemeSet run(long accountId, String requestId, Supplier<WebMemeSet> make) {
        if (requestId == null || requestId.isBlank()) {
            return make.get();
        }
        String key = key(accountId, requestId);
        Entry mine = new Entry(new CompletableFuture<>(), clock.instant());
        Entry existing = entries.putIfAbsent(key, mine);
        if (existing != null) {
            return await(existing.result());
        }
        try {
            WebMemeSet set = make.get();
            mine.result().complete(set);
            return set;
        } catch (RuntimeException e) {
            entries.remove(key, mine); // a failed set didn't count: the same id may try again
            mine.result().completeExceptionally(e);
            throw e;
        }
    }

    /**
     * The set this account's request made, waiting up to {@code wait} while it's still being made.
     * UNKNOWN: the request never reached the server, failed, or is too old.
     */
    public Lookup find(long accountId, String requestId, Duration wait) {
        Entry e = entries.get(key(accountId, requestId));
        if (e == null) {
            return new Lookup(Status.UNKNOWN, null);
        }
        try {
            return new Lookup(Status.DONE, e.result().get(wait.toMillis(), TimeUnit.MILLISECONDS));
        } catch (TimeoutException stillRunning) {
            return new Lookup(Status.RUNNING, null);
        } catch (ExecutionException failed) {
            return new Lookup(Status.UNKNOWN, null);
        } catch (InterruptedException ie) {
            Thread.currentThread().interrupt();
            return new Lookup(Status.RUNNING, null);
        }
    }

    /** Forgets finished requests older than {@link #KEEP}. */
    @Scheduled(fixedDelay = 5, timeUnit = TimeUnit.MINUTES)
    void forgetOld() {
        Instant cutoff = clock.instant().minus(KEEP);
        entries.values().removeIf(e -> e.result().isDone() && e.created().isBefore(cutoff));
    }

    int size() {
        return entries.size();
    }

    private static String key(long accountId, String requestId) {
        if (requestId == null || !ID.matcher(requestId).matches()) {
            throw new IllegalArgumentException("Invalid request id.");
        }
        return accountId + ":" + requestId;
    }

    private static WebMemeSet await(CompletableFuture<WebMemeSet> f) {
        try {
            return f.get();
        } catch (ExecutionException e) {
            if (e.getCause() instanceof RuntimeException r) {
                throw r; // the same error the first request got
            }
            throw new IllegalStateException("Making the memes failed", e.getCause());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while waiting for the memes", e);
        }
    }
}
