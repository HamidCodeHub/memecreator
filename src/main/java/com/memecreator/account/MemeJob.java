package com.memecreator.account;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;

/**
 * One web meme-set request made in the background (see MemeSetRequests). While it runs, the live state is in memory;
 * this row records it so the result survives a reload or a restart, and keeps the timings.
 */
@Entity
@Table(name = "meme_job")
public class MemeJob {

    public enum Kind { TOPIC, PHOTO }

    public enum Status { QUEUED, RUNNING, DONE, FAILED }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "account_id")
    private Long accountId;

    @Column(name = "request_id")
    private String requestId;

    @Enumerated(EnumType.STRING)
    private Kind kind;

    private String topic;

    @Enumerated(EnumType.STRING)
    private Status status;

    @Column(name = "result_json")
    private String resultJson;

    @Column(name = "error_status")
    private Integer errorStatus;

    @Column(name = "error_code")
    private String errorCode;

    @Column(name = "error_message")
    private String errorMessage;

    @Column(name = "queued_ms")
    private Integer queuedMs;

    @Column(name = "ai_ms")
    private Integer aiMs;

    @Column(name = "total_ms")
    private Integer totalMs;

    @Column(name = "ai_model")
    private String aiModel;

    private String timings;

    @Column(name = "created_at")
    private Instant createdAt;

    @Column(name = "started_at")
    private Instant startedAt;

    @Column(name = "finished_at")
    private Instant finishedAt;

    @Column(name = "delivered_at")
    private Instant deliveredAt;

    protected MemeJob() {
    }

    public MemeJob(long accountId, String requestId, Kind kind, String topic, Instant createdAt) {
        this.accountId = accountId;
        this.requestId = requestId;
        this.kind = kind;
        this.topic = cut(topic, 300);
        this.status = Status.QUEUED;
        this.createdAt = createdAt;
    }

    public void started(Instant at) {
        status = Status.RUNNING;
        startedAt = at;
    }

    public void done(String resultJson, Instant at) {
        status = Status.DONE;
        this.resultJson = resultJson;
        finishedAt = at;
    }

    public void failed(int httpStatus, String code, String message, Instant at) {
        status = Status.FAILED;
        errorStatus = httpStatus;
        errorCode = code;
        errorMessage = cut(message, 500);
        finishedAt = at;
    }

    /** @param aiModel the model that answered the last AI call; null when none was made */
    public void timings(long queuedMs, long aiMs, long totalMs, String aiModel, String summary) {
        this.queuedMs = clampInt(queuedMs);
        this.aiMs = clampInt(aiMs);
        this.totalMs = clampInt(totalMs);
        this.aiModel = cut(aiModel, 200);
        this.timings = cut(summary, 2000);
    }

    public void delivered(Instant at) {
        if (deliveredAt == null) {
            deliveredAt = at;
        }
    }

    private static String cut(String s, int max) {
        return s == null || s.length() <= max ? s : s.substring(0, max);
    }

    private static int clampInt(long v) {
        return (int) Math.max(0, Math.min(Integer.MAX_VALUE, v));
    }

    public Long getId() {
        return id;
    }

    public Long getAccountId() {
        return accountId;
    }

    public String getRequestId() {
        return requestId;
    }

    public Kind getKind() {
        return kind;
    }

    public String getTopic() {
        return topic;
    }

    public Status getStatus() {
        return status;
    }

    public String getResultJson() {
        return resultJson;
    }

    public Integer getErrorStatus() {
        return errorStatus;
    }

    public String getErrorCode() {
        return errorCode;
    }

    public String getErrorMessage() {
        return errorMessage;
    }

    public Integer getQueuedMs() {
        return queuedMs;
    }

    public Integer getAiMs() {
        return aiMs;
    }

    public Integer getTotalMs() {
        return totalMs;
    }

    public String getAiModel() {
        return aiModel;
    }

    public String getTimings() {
        return timings;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getStartedAt() {
        return startedAt;
    }

    public Instant getFinishedAt() {
        return finishedAt;
    }

    public Instant getDeliveredAt() {
        return deliveredAt;
    }
}
