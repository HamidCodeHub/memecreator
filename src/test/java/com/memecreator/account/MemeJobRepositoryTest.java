package com.memecreator.account;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The meme_job table (V6) against a real (in-memory H2) database with the Flyway migrations. */
@DataJpaTest
class MemeJobRepositoryTest {

    static final Instant T0 = Instant.parse("2026-12-03T20:00:00Z");

    @Autowired
    MemeJobRepository jobs;

    @Autowired
    JdbcTemplate jdbc;

    long account;

    @BeforeEach
    void anAccount() {
        jdbc.update("insert into user_account (email, created_at) values (?, ?)", "jobs@example.com",
                java.sql.Timestamp.from(T0));
        account = jdbc.queryForObject("select id from user_account where email = 'jobs@example.com'", Long.class);
    }

    @Test
    void aRequestIdIsUniquePerAccount() {
        jobs.saveAndFlush(new MemeJob(account, "req-00000001", MemeJob.Kind.TOPIC, "monday", T0));
        assertEquals("monday", jobs.findByAccountIdAndRequestId(account, "req-00000001").orElseThrow().getTopic());
        assertTrue(jobs.findByAccountIdAndRequestId(account + 1, "req-00000001").isEmpty());
        assertThrows(DataIntegrityViolationException.class, () ->
                jobs.saveAndFlush(new MemeJob(account, "req-00000001", MemeJob.Kind.PHOTO, null, T0)));
    }

    @Test
    void storesTheResultTheErrorAndTheTimings() {
        MemeJob done = new MemeJob(account, "req-done-01", MemeJob.Kind.TOPIC, "cats", T0);
        done.started(T0.plusSeconds(1));
        done.done("{\"topic\":\"cats\",\"memes\":[]}", T0.plusSeconds(20));
        done.timings(1000, 17_900, 19_000, "gemini/gemini-3.8-flash", "total 19.00 s | ai 17.90 s");
        MemeJob failed = new MemeJob(account, "req-failed-1", MemeJob.Kind.PHOTO, null, T0);
        failed.failed(503, "AI_UNAVAILABLE", "x".repeat(800), T0.plusSeconds(30));
        jobs.saveAndFlush(done);
        jobs.saveAndFlush(failed);

        MemeJob d = jobs.findByAccountIdAndRequestId(account, "req-done-01").orElseThrow();
        assertEquals(MemeJob.Status.DONE, d.getStatus());
        assertEquals(17_900, d.getAiMs());
        assertEquals("gemini/gemini-3.8-flash", d.getAiModel());
        assertTrue(d.getResultJson().contains("cats"));
        MemeJob f = jobs.findByAccountIdAndRequestId(account, "req-failed-1").orElseThrow();
        assertEquals(503, f.getErrorStatus());
        assertEquals(500, f.getErrorMessage().length()); // cut to the column
    }

    @Test
    void findsTheNewestFinishedSetNoPageHasShown() {
        MemeJob older = new MemeJob(account, "req-older-01", MemeJob.Kind.TOPIC, "a", T0);
        older.done("{}", T0.plusSeconds(10));
        MemeJob newer = new MemeJob(account, "req-newer-01", MemeJob.Kind.TOPIC, "b", T0);
        newer.done("{}", T0.plusSeconds(20));
        MemeJob shown = new MemeJob(account, "req-shown-01", MemeJob.Kind.TOPIC, "c", T0);
        shown.done("{}", T0.plusSeconds(30));
        shown.delivered(T0.plusSeconds(31));
        jobs.saveAllAndFlush(List.of(older, newer, shown));

        assertEquals("req-newer-01", jobs
                .findFirstByAccountIdAndStatusAndDeliveredAtIsNullAndFinishedAtAfterOrderByFinishedAtDesc(
                        account, MemeJob.Status.DONE, T0)
                .orElseThrow().getRequestId());
        assertTrue(jobs.findFirstByAccountIdAndStatusAndDeliveredAtIsNullAndFinishedAtAfterOrderByFinishedAtDesc(
                account, MemeJob.Status.DONE, T0.plusSeconds(25)).isEmpty());
    }

    @Test
    void requestsCutOffByARestartBecomeFailedAndOldOnesAreDeleted() {
        MemeJob queued = new MemeJob(account, "req-queued-1", MemeJob.Kind.TOPIC, "q", T0);
        MemeJob running = new MemeJob(account, "req-running1", MemeJob.Kind.TOPIC, "r", T0);
        running.started(T0);
        MemeJob old = new MemeJob(account, "req-old-0001", MemeJob.Kind.TOPIC, "o", T0);
        old.done("{}", T0.minusSeconds(3600 * 30));
        jobs.saveAllAndFlush(List.of(queued, running, old));

        int failed = jobs.failUnfinished(List.of(MemeJob.Status.QUEUED, MemeJob.Status.RUNNING),
                MemeJob.Status.FAILED, 503, "RESTARTED", "restarted", T0.plusSeconds(60));
        assertEquals(2, failed);
        assertEquals(1, jobs.deleteFinishedBefore(T0.minusSeconds(3600 * 24)));
        assertEquals(2, jobs.count());
        jobs.findAll().forEach(j -> {
            assertEquals(MemeJob.Status.FAILED, j.getStatus());
            assertEquals("RESTARTED", j.getErrorCode());
        });
    }

    @Test
    void goesWithTheAccount() {
        jobs.saveAndFlush(new MemeJob(account, "req-gone-001", MemeJob.Kind.TOPIC, "g", T0));
        jdbc.update("delete from user_account where id = ?", account);
        assertEquals(0, jdbc.queryForObject("select count(*) from meme_job", Integer.class));
    }
}
