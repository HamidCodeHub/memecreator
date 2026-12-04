package com.memecreator.security;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

import java.time.Duration;

/**
 * The signed-in web app (the memecreator-fe repository): sign-in with Google or Meta, then POST /api/web/memes.
 */
@Validated
@ConfigurationProperties(prefix = "meme.web")
public record WebProperties(
        /** Memes per request from the web app. */
        @DefaultValue("6") @Min(1) @Max(12) int memesPerSet,
        /** Per signed-in user, sliding one-hour window. Each set is one or two AI calls. */
        @DefaultValue("20") @Min(1) int maxSetsPerHour,
        /**
         * Prompts (meme sets from a topic or a photo) a FREE account can make per day in the web app; the day resets
         * at midnight in meme.api.quota-zone. 0 = no daily limit. Set it in config/application.yml or with
         * MEME_WEB_FREEPROMPTSPERDAY.
         */
        @DefaultValue("10") @Min(0) int freePromptsPerDay,
        /** The same for PREMIUM accounts. 0 = no daily limit. */
        @DefaultValue("0") @Min(0) int premiumPromptsPerDay,
        /**
         * false (default): every API needs a signed-in person or an API key, per role (see SecurityConfig.rules).
         * true: the old development mode, where only /api/web and /api/admin are protected.
         */
        @DefaultValue("false") boolean openDevApis,
        /**
         * Where the browser lands after signing in (relative = same host the sign-in started from): the web app,
         * which is served under /app/ (the public website has the root).
         */
        @DefaultValue("/app/") @NotBlank String afterLoginUrl,
        /** How meme sets are made in the background (see MemeSetRequests). */
        @DefaultValue @Valid Jobs jobs
) {

    /**
     * @param workers        sets made at the same time; the rest wait in the queue. Each is one or two AI calls, so
     *                       keep it low on free AI plans (they limit tokens per minute)
     * @param queueCapacity  sets waiting for a worker; when full, people get 503 BUSY ("try again in a minute")
     * @param keepFor        finished requests stay in the meme_job table this long (results, errors, timings)
     * @param maxWait        a browser that doesn't ask for the background mode (no "Prefer: respond-async") waits
     *                       this long for its set
     */
    public record Jobs(
            @DefaultValue("3") @Min(1) @Max(32) int workers,
            @DefaultValue("20") @Min(1) int queueCapacity,
            @DefaultValue("24h") Duration keepFor,
            @DefaultValue("3m") Duration maxWait) {
    }
}
