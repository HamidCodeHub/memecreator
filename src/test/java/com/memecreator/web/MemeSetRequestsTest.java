package com.memecreator.web;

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
import com.memecreator.web.MemeSetRequests.Made;
import com.memecreator.web.MemeSetRequests.Ticket;
import com.memecreator.web.WebAppController.WebMeme;
import com.memecreator.web.WebAppController.WebMemeSet;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class MemeSetRequestsTest {

    static final String ID = "3f1c2a7e-0b9d-4c8e-9a11-5d2f6e7a8b90";
    static final String ID2 = "9a9a9a9a-0b9d-4c8e-9a11-5d2f6e7a8b90";
    static final WebMemeSet SET = new WebMemeSet("cats", "English", List.of(new WebMeme("x", List.of("a"), "/g/1.jpg")));
    static final Made MADE = new Made(SET, "E:/out/20261203_cats", "cats",
            List.of(new AccountService.MemeRecipe("/generated/20261203_cats/01.jpg", "x", null, List.of("a"))));
    static final Duration WAIT = Duration.ofSeconds(5);

    PromptQuota quota = mock(PromptQuota.class);
    GenerationLimiter limiter = mock(GenerationLimiter.class);
    AccountService accounts = mock(AccountService.class);
    MemeJobRepository store = mock(MemeJobRepository.class);
    ObjectMapper mapper = new ObjectMapper().findAndRegisterModules();
    MemeSetRequests requests;

    @BeforeEach
    void setUp() {
        when(quota.acquire(anyLong(), any())).thenReturn(
                new PromptQuota.Usage(UserAccount.Plan.FREE, 10, 4, Instant.parse("2026-12-04T23:00:00Z")));
        when(store.save(any())).thenAnswer(i -> i.getArgument(0));
        requests = requests(2, 5);
    }

    MemeSetRequests requests(int workers, int queue) {
        return new MemeSetRequests(quota, limiter, accounts, store, mapper,
                new WebProperties.Jobs(workers, queue, Duration.ofHours(24), Duration.ofSeconds(10)),
                Clock.systemUTC());
    }

    @AfterEach
    void stop() throws InterruptedException {
        requests.stop();
    }

    Ticket submit(long account, String id, Supplier<Made> make) {
        return requests.submit(account, UserAccount.Plan.FREE, id, MemeJob.Kind.TOPIC, "cats", make);
    }

    @Test
    void makesTheSetInTheBackgroundAndRecordsIt() {
        Ticket t = submit(1, ID, () -> MADE);
        assertEquals(ID, t.requestId());
        assertFalse(t.view().alreadyRunning());

        WebMemeSet set = requests.awaitSet(1, ID).orElseThrow();
        assertEquals("/g/1.jpg", set.memes().get(0).url());
        assertEquals(6, set.promptsLeft()); // limit 10, 4 used with this one
        verify(accounts).recordMemeSet(1L, "E:/out/20261203_cats", "cats", MemeSet.Source.WEB);
        verify(accounts).recordMemes(1L, MADE.recipes());
        verify(quota).release(1L);
        verify(limiter, never()).release(any());

        MemeSetRequests.Lookup found = requests.find(1, ID, null, Duration.ZERO).orElseThrow();
        assertEquals(MemeJob.Status.DONE, found.view().status());
        assertEquals(set, found.view().set());
    }

    @Test
    void theSameIdNeverMakesASecondSet() {
        AtomicInteger made = new AtomicInteger();
        submit(1, ID, () -> { made.incrementAndGet(); return MADE; });
        requests.awaitSet(1, ID).orElseThrow();
        Ticket again = submit(1, ID, () -> { made.incrementAndGet(); return MADE; });

        assertEquals(MemeJob.Status.DONE, again.view().status());
        assertEquals(1, made.get());
        verify(quota, times(1)).acquire(anyLong(), any());
        assertTrue(requests.find(2, ID, null, Duration.ZERO).isEmpty()); // someone else's id
    }

    @Test
    void oneSetAtATimePerAccount() throws Exception {
        CountDownLatch started = new CountDownLatch(1);
        CountDownLatch finish = new CountDownLatch(1);
        submit(1, ID, () -> { started.countDown(); await(finish); return MADE; });
        assertTrue(started.await(5, TimeUnit.SECONDS));

        AtomicInteger second = new AtomicInteger();
        Ticket other = submit(1, ID2, () -> { second.incrementAndGet(); return MADE; });
        assertEquals(ID, other.requestId()); // the running one, not a new one
        assertTrue(other.view().alreadyRunning());
        assertEquals(MemeJob.Status.RUNNING, requests.active(1).orElseThrow().status());
        submit(2, ID2, () -> MADE); // another account isn't held up
        verify(quota, times(2)).acquire(anyLong(), any());

        finish.countDown();
        requests.awaitSet(1, ID).orElseThrow();
        assertEquals(0, second.get());
        Ticket next = submit(1, ID2, () -> MADE); // free again
        assertFalse(next.view().alreadyRunning());
        assertEquals(ID2, next.requestId());
    }

    @Test
    void aWaitingPageHearsTheProgress() throws Exception {
        CountDownLatch drawing = new CountDownLatch(1);
        CountDownLatch finish = new CountDownLatch(1);
        submit(1, ID, () -> {
            GenerationTrace.progress(Step.WRITING, 0, 6);
            GenerationTrace.progress(Step.DRAWING, 2, 6);
            drawing.countDown();
            await(finish);
            return MADE;
        });
        assertTrue(drawing.await(5, TimeUnit.SECONDS));
        MemeSetRequests.JobView v = requests.find(1, ID, 0L, WAIT).orElseThrow().view();
        assertEquals(MemeJob.Status.RUNNING, v.status());
        assertEquals(Step.DRAWING, v.step());
        assertEquals(2, v.done());
        assertEquals(6, v.total());
        assertNull(v.set());

        long start = System.nanoTime();
        MemeSetRequests.JobView same = requests.find(1, ID, v.version(), Duration.ofMillis(200)).orElseThrow().view();
        assertTrue(System.nanoTime() - start >= Duration.ofMillis(150).toNanos()); // nothing new: waited
        assertEquals(v.version(), same.version());

        finish.countDown();
        assertEquals(MemeJob.Status.DONE, requests.find(1, ID, null, WAIT).orElseThrow().view().status());
    }

    @Test
    void aFailedSetGivesTheLimitsBackAndItsIdMayTryAgain() {
        submit(1, ID, () -> { throw new AiGatewayException("Groq said no"); });

        MemeSetRequests.JobFailedException e = assertThrows(MemeSetRequests.JobFailedException.class,
                () -> requests.awaitSet(1, ID));
        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, e.failure().status());
        assertEquals("AI_UNAVAILABLE", e.failure().code());
        assertEquals(ApiExceptionHandler.AI_UNAVAILABLE_MESSAGE, e.failure().message()); // no technical details
        verify(limiter).release("account:1");
        verify(quota).release(1L);
        verify(accounts, never()).recordMemeSet(anyLong(), any(), any(), any());
        assertEquals("AI_UNAVAILABLE", requests.find(1, ID, null, Duration.ZERO).orElseThrow().failure().code());

        submit(1, ID, () -> MADE);
        assertEquals(SET.memes(), requests.awaitSet(1, ID).orElseThrow().memes());
    }

    @Test
    void anUnexpectedErrorIsAPlainMessage() {
        submit(1, ID, () -> { throw new IllegalStateException("disk full at E:/secret"); });
        MemeSetRequests.JobFailedException e = assertThrows(MemeSetRequests.JobFailedException.class,
                () -> requests.awaitSet(1, ID));
        assertEquals(HttpStatus.INTERNAL_SERVER_ERROR, e.failure().status());
        assertEquals(MemeSetRequests.FAILED_MESSAGE, e.failure().message());
    }

    @Test
    void aFullQueueIsBusyAndCostsNothing() throws Exception {
        requests.stop();
        requests = requests(1, 1);
        CountDownLatch started = new CountDownLatch(1);
        CountDownLatch finish = new CountDownLatch(1);
        submit(1, ID, () -> { started.countDown(); await(finish); return MADE; }); // the one worker
        assertTrue(started.await(5, TimeUnit.SECONDS));
        Ticket waiting = submit(2, ID, () -> MADE); // the one queue place
        assertEquals(MemeJob.Status.QUEUED, waiting.view().status());

        assertThrows(MemeSetRequests.BusyException.class, () -> submit(3, ID, () -> MADE));
        verify(limiter).release("account:3");
        verify(quota).release(3L);
        assertTrue(requests.active(3).isEmpty());

        finish.countDown();
        requests.awaitSet(2, ID).orElseThrow();
    }

    @Test
    void aPageThatOpensLaterGetsTheSetNobodySawOnce() {
        submit(5, ID, () -> MADE);
        // no page asks for it; a page that opens later calls active(): RUNNING while it's made, then DONE once
        MemeSetRequests.JobView seen = null;
        long deadline = System.nanoTime() + WAIT.toNanos();
        while (seen == null && System.nanoTime() < deadline) {
            seen = requests.active(5).filter(v -> v.status() == MemeJob.Status.DONE).orElse(null);
        }
        assertTrue(seen != null);
        assertEquals(SET.memes(), seen.set().memes());
        assertTrue(requests.active(5).isEmpty()); // shown now
        assertTrue(requests.active(9).isEmpty());

        submit(6, ID, () -> MADE);
        assertEquals(MemeJob.Status.DONE, requests.find(6, ID, null, WAIT).orElseThrow().view().status());
        assertTrue(requests.active(6).isEmpty()); // the page that made it saw it
    }

    @Test
    void aSetCutOffByARestartIsReportedAndOneFinishedBeforeItIsStillThere() throws Exception {
        MemeJob cut = new MemeJob(1, ID, MemeJob.Kind.TOPIC, "cats", Instant.now());
        cut.started(Instant.now());
        when(store.findByAccountIdAndRequestId(1L, ID)).thenReturn(Optional.of(cut));
        MemeSetRequests.Lookup lost = requests.find(1, ID, null, Duration.ZERO).orElseThrow();
        assertEquals("RESTARTED", lost.failure().code());

        MemeJob done = new MemeJob(1, ID2, MemeJob.Kind.TOPIC, "cats", Instant.now());
        done.done(mapper.writeValueAsString(new WebMemeSet("cats", "English", SET.memes(), 3)), Instant.now());
        when(store.findByAccountIdAndRequestId(1L, ID2)).thenReturn(Optional.of(done));
        MemeSetRequests.JobView v = requests.find(1, ID2, null, Duration.ZERO).orElseThrow().view();
        assertEquals(MemeJob.Status.DONE, v.status());
        assertEquals(3, v.set().promptsLeft());
        assertEquals(SET.memes(), v.set().memes());
    }

    @Test
    void storesEachRequestWithItsTimings() {
        AtomicReference<MemeJob> row = new AtomicReference<>();
        when(store.save(any())).thenAnswer(i -> {
            MemeJob saved = i.getArgument(0);
            if (saved.getId() == null) {
                ReflectionTestUtils.setField(saved, "id", 42L); // as the database would
            }
            row.set(saved);
            return saved;
        });
        when(store.findById(any())).thenAnswer(i -> Optional.ofNullable(row.get()));
        submit(1, ID, () -> {
            GenerationTrace.recordAiCall(new GenerationTrace.AiCall("auto/caption", "groq/x", 1234, 900, 300, 120, 2));
            return MADE;
        });
        requests.awaitSet(1, ID).orElseThrow();
        long deadline = System.nanoTime() + WAIT.toNanos(); // the row is updated just after the page is answered
        while (row.get().getStatus() != MemeJob.Status.DONE && System.nanoTime() < deadline) {
            Thread.onSpinWait();
        }
        MemeJob r = row.get();
        assertEquals(MemeJob.Status.DONE, r.getStatus());
        assertEquals(1234, r.getAiMs());
        assertEquals("groq/x", r.getAiModel());
        assertTrue(r.getTimings().contains("after 2 attempts"), r.getTimings());
        assertTrue(r.getTimings().contains("(120 reasoning)"), r.getTimings());
        assertTrue(r.getResultJson().contains("/g/1.jpg"));
        assertTrue(r.getStartedAt() != null && r.getFinishedAt() != null);
    }

    @Test
    void aBadIdIsRejected() {
        assertThrows(IllegalArgumentException.class, () -> submit(1, "no spaces allowed", () -> MADE));
        assertThrows(IllegalArgumentException.class, () -> requests.find(1, "x", null, Duration.ZERO));
        Ticket noId = submit(1, null, () -> MADE); // the server makes one
        assertTrue(noId.requestId().length() >= 32);
    }

    private static void await(CountDownLatch latch) {
        try {
            assertTrue(latch.await(5, TimeUnit.SECONDS));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }
}
