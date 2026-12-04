package com.memecreator.site;

import java.util.Locale;

/** The public site's languages. English pages live at the root, Italian ones under /it/. */
public enum SiteLang {
    EN("en", "", Locale.ENGLISH, "English"),
    IT("it", "/it", Locale.ITALIAN, "Italian");

    private final String code;
    private final String prefix;
    private final Locale locale;
    /** The caption language the meme generator expects. */
    private final String captionLanguage;

    SiteLang(String code, String prefix, Locale locale, String captionLanguage) {
        this.code = code;
        this.prefix = prefix;
        this.locale = locale;
        this.captionLanguage = captionLanguage;
    }

    public String code() {
        return code;
    }

    /** "" or "/it" */
    public String prefix() {
        return prefix;
    }

    public Locale locale() {
        return locale;
    }

    public String captionLanguage() {
        return captionLanguage;
    }

    /** The language of a request path: /it and /it/... are Italian, everything else English. */
    public static SiteLang ofPath(String path) {
        return path != null && (path.equals("/it") || path.startsWith("/it/")) ? IT : EN;
    }

    /** "en" or "it"; anything else is English. */
    public static SiteLang ofCode(String code) {
        return "it".equalsIgnoreCase(code == null ? "" : code.strip()) ? IT : EN;
    }
}
