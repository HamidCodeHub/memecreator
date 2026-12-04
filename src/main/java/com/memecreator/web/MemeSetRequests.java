package com.memecreator.web;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.memecreator.account.AccountService;
import com.memecreator.account.MemeJob;
import com.memecreator.account.MemeJobRepository;
import com.memecreator.account.MemeSet;
import com.memecreator.account.PromptQuota;
import com.memecreator.account.UserAccount;
import com.memecreator.ai.AiGatewayException;
import com.memecreator.security.GenerationLimiter;
import com.memecreator.security.WebProperties;
import com.memecreator.trace.GenerationTrace;
import com.memecreator.trace.GenerationTrace.Step;
import com.memecreator.web.WebAppController.WebMemeSet;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.http.HttpStatus;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;
import java.util.regex.Pattern;

/**
 * Makes the web app's meme sets in the background. Making one takes 10-30 s (mostly the AI call), and people who
 * don't see progress reload the page or try again, so:
 * <ul>
 *   <li>{@link #submit} checks the limits at once (429s come straight back), queues the set and returns its id. A
 *       few workers ({@code meme.web.jobs.workers}) make the sets, so the AI provider's rate limits aren't hit by a
 *       crowd; when the queue is full people get 503 BUSY.</li>
 *   <li><b>One set at a time per account</b>: asking again while one is being made (another tab, a reload that lost
 *       the id, a second phone) gets that set's id back, not a second set and a second prompt.</li>
 *   <li>The same request id ({@value #HEADER}) always means the same set: sent again, or looked up with
 *       {@link #find}, it never makes or counts another one. A failed set didn't count, so its id may try again.</li>
 *   <li>{@link #find} waits (long poll) until the set changes: its progress ({@link Step}) or its end.</li>
 *   <li>{@link #active} tells a freshly opened page about the set being made, or one that finished while no page was
 *       open, so it shows those instead of letting the person ask again.</li>
 * </ul>
 * The live state is in memory (one instance serves the site). Each request is also written to the meme_job table,
 * best effort (a database problem never stops a set): a finished set can still be shown after a restart, requests
 * a restart cut off are reported as RESTARTED (they never counted), and the timings are kept for a day.
 */
@Component
public class MemeSetRequests {

    private static final Logger log = LoggerFactory.getLogger(MemeSetRequests.class);

    /** The browser's id for one meme-set request. */
    public static final String HEADER = "X-Meme-Request";
    /** Finished requests stay in memory this long; after that they are looked up in the database. */
    static final Duration KEEP_IN_MEMORY = Duration.ofMinutes(30);
    /** {@link #active} offers a set that finished while no page was open, for this long. */
    static final Duration UNSEEN_FOR = Duration.ofMinutes(30);
    private static final Pattern ID = Pattern.compile("[A-Za-z0-9-]{8,64}");

    static final String RESTARTED_MESSAGE =
            "The server restarted while your memes were being made. It didn't count: please try again.";
    static final String BUSY_MESSAGE = "Lots of people are making memes right now. Please try again in a minute.";
    static final String FAILED_MESSAGE = "Something went wrong while making your memes. It didn't count: try again.";

    /** What the work hands back: the set for the browser, plus what gets recorded for the account. */
    public record Made(WebMemeSet set, String folder, String recordTopic, List<AccountService.MemeRecipe> recipes) {
    }

    /**
     * A request as the browser sees it.
     *
     * @param version        goes up with every change; pass it to {@link #find} to wait for the next one
     * @param alreadyRunning true when the person asked for a new set but this one (another request) was still being
     *                       made: the page shows it instead
     * @param set            the memes, when DONE
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record JobView(String requestId, MemeJob.Status status, MemeJob.Kind kind, String topic, Step step,
                          int done, int total, long version, boolean alreadyRunning, WebMemeSet set) {
    }

    /** Why a set failed, as the browser gets it (an HTTP status, a code for the page, a message for people). */
    public record Failure(HttpStatus status, String code, String title, String message) {
    }

    /** A failed set, reported to the browser like the error it would have got from a synchronous request. */
    public static final class JobFailedException extends RuntimeException {
        private final Failure failure;

        JobFailedException(Failure failure) {
            super(failure.message());
            this.failure = failure;
        }

        public Failure failure() {
            return failure;
        }
    }

    /** The queue is full. */
    public static final class BusyException extends RuntimeException {
        BusyException() {
            super(BUSY_MESSAGE);
        }
    }

    /** What {@link #find} knows: the request, or its failure. */
    public record Lookup(JobView view, Failure failure) {
    }

    /** One request's live state. Its monitor guards the fields and wakes the pages waiting in {@link #find}. */
    private static final class Job {
        final long accountId;
        final String requestId;
        final MemeJob.Kind kind;
        final String topic;
        final Instant created;
        Integer promptsLeft;
        Long dbId;
        MemeJob.Status status = MemeJob.Status.QUEUED;
        Step step = Step.QUEUED;
        int done;
        int total;
        long version;
        WebMemeSet set;
        Failure failure;
        Instant finished;
        boolean delivered;

        Job(long accountId, String requestId, MemeJob.Kind kind, String topic, Instant created) {
            this.accountId = accountId;
            this.requestId = requestId;
            this.kind = kind;
            this.topic = topic;
            this.created = created;
        }

        synchronized void progress(Step step, int done, int total) {
            if (status == MemeJob.Status.QUEUED) {
                status = MemeJob.Status.RUNNING;
            }
            this.step = step;
            this.done = done;
            this.total = total;
            changed();
        }

        synchronized void finish(WebMemeSet set, Instant at) {
            status = MemeJob.Status.DONE;
            this.set = set;
            finished = at;
            changed();
        }

        synchronized void fail(Failure failure, Instant at) {
            status = MemeJob.Status.FAILED;
            this.failure = failure;
            finished = at;
            changed();
        }

        synchronized boolean isFinished() {
            return status == MemeJob.Status.DONE || status == MemeJob.Status.FAILED;
        }

        synchronized boolean finishedBefore(Instant cutoff) {
            return finished != null && finished.isBefore(cutoff);
        }

        /** Waits until the version passes {@code since} (null: until the end) or the request ends, or the time is up. */
        synchronized void awaitChange(Long since, Duration wait) throws InterruptedException {
            long deadline = System.nanoTime() + wait.toNanos();
            while (!isFinished() && (since == null || version <= since)) {
                long left = deadline - System.nanoTime();
                if (left <= 0) {
                    return;
                }
                TimeUnit.NANOSECONDS.timedWait(this, left);
            }
        }

        synchronized JobView view(boolean alreadyRunning) {
            return new JobView(requestId, status, kind, topic, step, done, total, version, alreadyRunning,
                    status == MemeJob.Status.DONE ? set : null);
        }

        private void changed() {
            version++;
            notifyAll();
        }
    }

    private final Map<String, Job> jobs = new ConcurrentHashMap<>();
    /** The request each account is making right now (one at a time). Guarded by {@code this}. */
    private final Map<Long, Job> active = new ConcurrentHashMap<>();
    private final PromptQuota quota;
    private final GenerationLimiter limiter;
    private final AccountService accounts;
    private final MemeJobRepository store;
    private final ObjectMapper mapper;
    private final WebProperties.Jobs settings;
    private final Clock clock;
    private final ExecutorService workers;

    @Autowired
    public MemeSetRequests(PromptQuota quota, GenerationLimiter limiter, AccountService accounts,
                           MemeJobRepository store, ObjectMapper mapper, WebProperties props) {
        this(quota, limiter, accounts, store, mapper, props.jobs(), Clock.systemUTC());
    }

    MemeSetRequests(PromptQuota quota, GenerationLimiter limiter, AccountService accounts, MemeJobRepository store,
                    ObjectMapper mapper, WebProperties.Jobs settings, Clock clock) {
        this.quota = quota;
        this.limiter = limiter;
        this.accounts = accounts;
        this.store = store;
        this.mapper = mapper;
        this.settings = settings;
        this.clock = clock;
        AtomicInteger n = new AtomicInteger();
        this.workers = new ThreadPoolExecutor(settings.workers(), settings.workers(), 0, TimeUnit.MILLISECONDS,
                new ArrayBlockingQueue<>(settings.queueCapacity()), r -> {
                    Thread t = new Thread(r, "meme-set-" + n.incrementAndGet());
                    t.setDaemon(true);
                    return t;
                });
    }

    /** What {@link #submit} did: started this request, or found it (or the account's running one) already there. */
    public record Ticket(String requestId, JobView view) {
    }

    /**
     * Queues a set, unless this request id is already known (then that request) or the account is already making
     * one (then that one, with alreadyRunning). Takes a prompt from today's allowance and one from the hourly limit
     * first: their 429s are thrown here. Both are given back if the set fails.
     *
     * @param requestId the browser's id; null makes one
     * @param make      makes the set (runs on a worker thread, with no request or security context)
     * @throws IllegalArgumentException when the id is malformed (400)
     * @throws BusyException            when the queue is full (503)
     */
    public Ticket submit(long accountId, UserAccount.Plan plan, String requestId, MemeJob.Kind kind, String topic,
                         Supplier<Made> make) {
        String id = requestId == null || requestId.isBlank() ? UUID.randomUUID().toString() : checked(requestId);
        String key = key(accountId, id);
        String userId = "account:" + accountId;
        synchronized (this) {
            Job same = known(accountId, id);
            if (same != null && same.view(false).status() != MemeJob.Status.FAILED) {
                return new Ticket(id, same.view(false));
            }
            if (same != null) { // it failed and didn't count: this id may try again
                jobs.remove(key, same);
                forgetStored(accountId, id);
            }
            Job running = active.get(accountId);
            if (running != null) {
                return new Ticket(running.requestId, running.view(true));
            }
            PromptQuota.Usage usage = quota.acquire(accountId, plan); // 429 DAILY_LIMIT
            try {
                limiter.acquire(userId); // 429 hourly limit
            } catch (RuntimeException e) {
                quota.release(accountId);
                throw e;
            }
            Job job = new Job(accountId, id, kind, topic, clock.instant());
            job.promptsLeft = usage.remaining();
            jobs.put(key, job);
            active.put(accountId, job);
            job.dbId = storeNew(job);
            try {
                workers.execute(() -> run(job, make));
            } catch (RejectedExecutionException full) {
                jobs.remove(key, job);
                active.remove(accountId, job);
                limiter.release(userId);
                quota.release(accountId);
                Failure busy = new Failure(HttpStatus.SERVICE_UNAVAILABLE, "BUSY", "Busy", BUSY_MESSAGE);
                storeFailed(job, busy, null);
                log.warn("Meme set queue is full ({} waiting): turned away account {}", settings.queueCapacity(),
                        accountId);
                throw new BusyException();
            }
            return new Ticket(id, job.view(false));
        }
    }

    /**
     * For a browser that waits for its set (no background mode): waits up to meme.web.jobs.max-wait.
     *
     * @return the set, or empty when it took longer (the page can still look it up)
     * @throws JobFailedException when it failed
     */
    public Optional<WebMemeSet> awaitSet(long accountId, String requestId) {
        Job job = jobs.get(key(accountId, requestId));
        if (job == null) {
            return Optional.empty();
        }
        try {
            job.awaitChange(null, settings.maxWait());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return Optional.empty();
        }
        return Optional.ofNullable(result(job));
    }

    /**
     * The request with this id: waits up to {@code wait} for a change, i.e. until its version passes {@code since}
     * (null: until it ends). Never makes or counts a set. Empty when the request never arrived or is too old.
     *
     * @throws IllegalArgumentException when the id is malformed (400)
     */
    public Optional<Lookup> find(long accountId, String requestId, Long since, Duration wait) {
        Job job = known(accountId, checked(requestId));
        if (job == null) {
            return Optional.empty();
        }
        try {
            job.awaitChange(since, wait);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        JobView view = job.view(false);
        if (view.status() == MemeJob.Status.DONE) {
            delivered(job);
        }
        Failure failure;
        synchronized (job) {
            failure = job.failure;
        }
        return Optional.of(new Lookup(view, failure));
    }

    /**
     * What a page that just opened should show: the set this account is making now, or else the newest one that
     * finished in the last {@link #UNSEEN_FOR} with no page there to show it (it is then marked as shown).
     */
    public Optional<JobView> active(long accountId) {
        Job running = active.get(accountId);
        if (running != null) {
            return Optional.of(running.view(false));
        }
        Instant since = clock.instant().minus(UNSEEN_FOR);
        Optional<Job> unseen = jobs.values().stream()
                .filter(j -> j.accountId == accountId)
                .filter(j -> {
                    synchronized (j) {
                        return j.status == MemeJob.Status.DONE && !j.delivered && j.finished.isAfter(since);
                    }
                })
                .max(Comparator.comparing(j -> j.finished));
        if (unseen.isEmpty()) {
            unseen = loadStored(() -> store.findFirstByAccountIdAndStatusAndDeliveredAtIsNullAndFinishedAtAfterOrderByFinishedAtDesc(
                    accountId, MemeJob.Status.DONE, since));
        }
        unseen.ifPresent(this::delivered);
        return unseen.map(j -> j.view(false));
    }

    // ---- the work ----------------------------------------------------------------------------------------------

    private void run(Job job, Supplier<Made> make) {
        String userId = "account:" + job.accountId;
        long queuedMs = Duration.between(job.created, clock.instant()).toMillis();
        try (GenerationTrace trace = GenerationTrace.open("web " + job.kind.name().toLowerCase() + " set "
                + job.requestId + (job.topic == null || job.topic.isBlank() ? "" : " \"" + job.topic + "\""),
                job::progress).logTo(log)) {
            trace.addMillis("queued", queuedMs);
            storeStarted(job);
            WebMemeSet set;
            try {
                Made made = make.get();
                int n = made.set().memes().size();
                trace.step(Step.SAVING, n, n);
                trace.time("save", () -> {
                    accounts.recordMemeSet(job.accountId, made.folder(), made.recordTopic(), MemeSet.Source.WEB);
                    accounts.recordMemes(job.accountId, made.recipes());
                    return null;
                });
                set = new WebMemeSet(made.set().topic(), made.set().language(), made.set().memes(), job.promptsLeft);
            } catch (Throwable e) {
                trace.fail(e);
                limiter.release(userId); // a failed set doesn't count
                Failure failure = failureOf(e, job);
                end(job, () -> job.fail(failure, clock.instant()));
                storeFailed(job, failure, trace);
                if (e instanceof Error err) {
                    throw err;
                }
                return;
            }
            end(job, () -> job.finish(set, clock.instant()));
            storeDone(job, set, trace);
        }
    }

    /** Frees the account for its next set BEFORE waking the waiting pages, so they can ask for one at once. */
    private void end(Job job, Runnable finish) {
        quota.release(job.accountId); // a recorded set is now counted from the database
        synchronized (this) {
            active.remove(job.accountId, job);
        }
        finish.run();
    }

    private static Failure failureOf(Throwable e, Job job) {
        if (e instanceof AiGatewayException) {
            log.warn("AI gateway problem making set {}: {}", job.requestId, e.getMessage());
            return new Failure(HttpStatus.SERVICE_UNAVAILABLE, "AI_UNAVAILABLE", "Not responding",
                    ApiExceptionHandler.AI_UNAVAILABLE_MESSAGE);
        }
        if (e instanceof IllegalArgumentException) {
            return new Failure(HttpStatus.BAD_REQUEST, "BAD_REQUEST", "Bad request", e.getMessage());
        }
        log.error("Making meme set {} failed", job.requestId, e);
        return new Failure(HttpStatus.INTERNAL_SERVER_ERROR, "FAILED", "Server error", FAILED_MESSAGE);
    }

    /** The set, or throws its failure; null while it's still being made. */
    private WebMemeSet result(Job job) {
        Failure failure;
        WebMemeSet set;
        synchronized (job) {
            failure = job.failure;
            set = job.set;
        }
        if (failure != null) {
            throw new JobFailedException(failure);
        }
        if (set != null) {
            delivered(job);
        }
        return set;
    }

    // ---- lookups -----------------------------------------------------------------------------------------------

    /** In memory, or else from the database (a set finished before a restart, or more than 30 minutes ago). */
    private Job known(long accountId, String requestId) {
        Job job = jobs.get(key(accountId, requestId));
        if (job != null) {
            return job;
        }
        return loadStored(() -> store.findByAccountIdAndRequestId(accountId, requestId)).orElse(null);
    }

    /** A finished request from the database as a Job (kept in memory again for a while). */
    private Optional<Job> loadStored(Supplier<Optional<MemeJob>> query) {
        Optional<MemeJob> row;
        try {
            row = query.get();
        } catch (RuntimeException e) {
            log.warn("Could not read meme_job: {}", e.toString());
            return Optional.empty();
        }
        if (row == null || row.isEmpty()) {
            return Optional.empty();
        }
        MemeJob r = row.get();
        Job job = new Job(r.getAccountId(), r.getRequestId(), r.getKind(), r.getTopic(), r.getCreatedAt());
        job.dbId = r.getId();
        job.delivered = r.getDeliveredAt() != null;
        Instant finished = r.getFinishedAt() != null ? r.getFinishedAt() : clock.instant();
        if (r.getStatus() == MemeJob.Status.DONE && r.getResultJson() != null) {
            try {
                Stored stored = mapper.readValue(r.getResultJson(), Stored.class);
                job.finish(new WebMemeSet(stored.topic(), stored.language(),
                        stored.memes() == null ? List.of() : stored.memes(), stored.promptsLeft()), finished);
            } catch (JsonProcessingException e) {
                log.warn("Unreadable result of meme set {}: {}", r.getRequestId(), e.getOriginalMessage());
                return Optional.empty();
            }
        } else if (r.getStatus() == MemeJob.Status.FAILED) {
            HttpStatus status = HttpStatus.resolve(r.getErrorStatus() == null ? 500 : r.getErrorStatus());
            job.fail(new Failure(status == null ? HttpStatus.INTERNAL_SERVER_ERROR : status,
                    r.getErrorCode() == null ? "FAILED" : r.getErrorCode(), "Failed",
                    r.getErrorMessage() == null ? FAILED_MESSAGE : r.getErrorMessage()), finished);
        } else {
            // still QUEUED/RUNNING in the database but not in memory: a restart cut it off
            job.fail(restarted(), finished);
        }
        jobs.putIfAbsent(key(job.accountId, job.requestId), job);
        return Optional.of(jobs.get(key(job.accountId, job.requestId)));
    }

    /** A stored result (WebMemeSet has two constructors; this record has one, so Jackson can't pick wrong). */
    record Stored(String topic, String language, List<WebAppController.WebMeme> memes, Integer promptsLeft) {
    }

    private static Failure restarted() {
        return new Failure(HttpStatus.SERVICE_UNAVAILABLE, "RESTARTED", "Restarted", RESTARTED_MESSAGE);
    }

    private void delivered(Job job) {
        synchronized (job) {
            if (job.delivered) {
                return;
            }
            job.delivered = true;
        }
        update(job, row -> row.delivered(clock.instant()));
    }

    // ---- housekeeping ------------------------------------------------------------------------------------------

    /** At startup: requests a restart cut off can't finish any more; pages asking about them are told so. */
    @EventListener(ApplicationReadyEvent.class)
    public void failLeftovers() {
        try {
            Failure f = restarted();
            int n = store.failUnfinished(List.of(MemeJob.Status.QUEUED, MemeJob.Status.RUNNING),
                    MemeJob.Status.FAILED, f.status().value(), f.code(), f.message(), clock.instant());
            if (n > 0) {
                log.warn("{} meme set(s) were cut off by the last shutdown; marked RESTARTED (not counted)", n);
            }
        } catch (RuntimeException e) {
            log.warn("Could not check meme_job for requests cut off by a restart: {}", e.toString());
        }
    }

    /** Forgets finished requests: from memory after 30 minutes, from the database after meme.web.jobs.keep-for. */
    @Scheduled(fixedDelay = 5, timeUnit = TimeUnit.MINUTES)
    void forgetOld() {
        Instant now = clock.instant();
        Instant memoryCutoff = now.minus(KEEP_IN_MEMORY);
        jobs.values().removeIf(j -> j.finishedBefore(memoryCutoff));
        try {
            int n = store.deleteFinishedBefore(now.minus(settings.keepFor()));
            if (n > 0) {
                log.debug("Deleted {} old meme_job rows", n);
            }
        } catch (RuntimeException e) {
            log.warn("Could not delete old meme_job rows: {}", e.toString());
        }
    }

    /** Lets the sets being made finish (up to 30 s) when the app stops; the rest are RESTARTED at the next start. */
    @PreDestroy
    void stop() {
        workers.shutdown();
        try {
            if (!workers.awaitTermination(30, TimeUnit.SECONDS)) {
                workers.shutdownNow();
            }
        } catch (InterruptedException e) {
            workers.shutdownNow();
            Thread.currentThread().interrupt();
        }
    }

    int inMemory() {
        return jobs.size();
    }

    // ---- the meme_job table (best effort: a database problem must never stop a set) ---------------------------------

    private Long storeNew(Job job) {
        try {
            return store.save(new MemeJob(job.accountId, job.requestId, job.kind, job.topic, job.created)).getId();
        } catch (RuntimeException e) {
            log.warn("Could not record meme set {} in meme_job: {}", job.requestId, e.toString());
            return null;
        }
    }

    private void storeStarted(Job job) {
        update(job, row -> row.started(clock.instant()));
    }

    private void storeDone(Job job, WebMemeSet set, GenerationTrace trace) {
        update(job, row -> {
            try {
                row.done(mapper.writeValueAsString(set), clock.instant());
            } catch (JsonProcessingException e) {
                throw new IllegalStateException(e);
            }
            timings(row, trace);
        });
    }

    private void storeFailed(Job job, Failure failure, GenerationTrace trace) {
        update(job, row -> {
            row.failed(failure.status().value(), failure.code(), failure.message(), clock.instant());
            if (trace != null) {
                timings(row, trace);
            }
        });
    }

    private static void timings(MemeJob row, GenerationTrace trace) {
        row.timings(trace.millisOf("queued"), trace.millisOf("ai"),
                trace.elapsedMillis(), trace.answeringModel(), trace.summary());
    }

    private void update(Job job, java.util.function.Consumer<MemeJob> change) {
        if (job.dbId == null) {
            return;
        }
        try {
            store.findById(job.dbId).ifPresent(row -> {
                change.accept(row);
                store.save(row);
            });
        } catch (RuntimeException e) {
            log.warn("Could not update meme set {} in meme_job: {}", job.requestId, e.toString());
        }
    }

    private void forgetStored(long accountId, String requestId) {
        try {
            store.findByAccountIdAndRequestId(accountId, requestId).ifPresent(store::delete);
        } catch (RuntimeException e) {
            log.warn("Could not delete failed meme set {} from meme_job: {}", requestId, e.toString());
        }
    }

    private static String checked(String requestId) {
        if (requestId == null || !ID.matcher(requestId).matches()) {
            throw new IllegalArgumentException("Invalid request id.");
        }
        return requestId;
    }

    private static String key(long accountId, String requestId) {
        return accountId + ":" + requestId;
    }
}
