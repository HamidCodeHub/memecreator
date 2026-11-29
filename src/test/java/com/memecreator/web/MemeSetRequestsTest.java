package com.memecreator.web;

import com.memecreator.web.WebAppController.WebMeme;
import com.memecreator.web.WebAppController.WebMemeSet;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MemeSetRequestsTest {

    static final String ID = "3f1c2a7e-0b9d-4c8e-9a11-5d2f6e7a8b90";
    static final WebMemeSet SET = new WebMemeSet("t", "English", List.of(new WebMeme("x", List.of("a"), "/g/1.jpg")), 3);

    @Test
    void aSecondRequestWhileTheFirstIsRunningWaitsForItsSet() throws Exception {
        MemeSetRequests requests = new MemeSetRequests();
        AtomicInteger made = new AtomicInteger();
        CountDownLatch started = new CountDownLatch(1);
        CountDownLatch finish = new CountDownLatch(1);

        CompletableFuture<WebMemeSet> first = CompletableFuture.supplyAsync(() -> requests.run(1, ID, () -> {
            made.incrementAndGet();
            started.countDown();
            await(finish);
            return SET;
        }));
        assertTrue(started.await(5, TimeUnit.SECONDS));
        assertEquals(MemeSetRequests.Status.RUNNING, requests.find(1, ID, Duration.ofMillis(50)).status());

        CompletableFuture<WebMemeSet> second = CompletableFuture.supplyAsync(() -> requests.run(1, ID, () -> {
            made.incrementAndGet();
            return SET;
        }));
        finish.countDown();
        assertSame(SET, first.get(5, TimeUnit.SECONDS));
        assertSame(SET, second.get(5, TimeUnit.SECONDS));
        assertEquals(1, made.get());
        assertSame(SET, requests.find(1, ID, Duration.ZERO).set());
    }

    @Test
    void aFailedSetIsForgottenSoTheSameIdCanTryAgain() {
        MemeSetRequests requests = new MemeSetRequests();
        assertThrows(IllegalStateException.class, () -> requests.run(1, ID, () -> {
            throw new IllegalStateException("AI down");
        }));
        assertEquals(MemeSetRequests.Status.UNKNOWN, requests.find(1, ID, Duration.ZERO).status());
        assertSame(SET, requests.run(1, ID, () -> SET));
    }

    @Test
    void withoutAnIdEverySetIsMadeAndNothingIsKept() {
        MemeSetRequests requests = new MemeSetRequests();
        AtomicInteger made = new AtomicInteger();
        requests.run(1, null, () -> { made.incrementAndGet(); return SET; });
        requests.run(1, null, () -> { made.incrementAndGet(); return SET; });
        assertEquals(2, made.get());
        assertEquals(0, requests.size());
        assertThrows(IllegalArgumentException.class, () -> requests.run(1, "no spaces allowed", () -> SET));
    }

    @Test
    void finishedRequestsAreForgottenAfterHalfAnHour() {
        MovingClock clock = new MovingClock(Instant.parse("2026-11-28T22:00:00Z"));
        MemeSetRequests requests = new MemeSetRequests(clock);
        requests.run(1, ID, () -> SET);
        clock.now = clock.now.plus(Duration.ofMinutes(29));
        requests.forgetOld();
        assertEquals(1, requests.size());
        clock.now = clock.now.plus(Duration.ofMinutes(2));
        requests.forgetOld();
        assertEquals(0, requests.size());
    }

    static final class MovingClock extends Clock {
        Instant now;

        MovingClock(Instant now) {
            this.now = now;
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }
    }

    private static void await(CountDownLatch l) {
        try {
            l.await(5, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
