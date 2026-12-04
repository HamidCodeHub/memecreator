package com.memecreator.site;

/**
 * The public site's fixed pages and their address in each language. Pages with a slug (one template, one gallery
 * meme) add it after these.
 */
public enum SitePage {
    HOME("/", "/it/"),
    TEMPLATES("/meme-templates", "/it/template-meme"),
    HOW_IT_WORKS("/how-it-works", "/it/come-funziona"),
    FAQ("/faq", "/it/faq"),
    ABOUT("/about", "/it/chi-siamo"),
    GALLERY("/gallery", "/it/galleria");

    private final String en;
    private final String it;

    SitePage(String en, String it) {
        this.en = en;
        this.it = it;
    }

    public String path(SiteLang lang) {
        return lang == SiteLang.IT ? it : en;
    }

    /** The address of one item below this page, e.g. /meme-templates/drake-hotline-bling. */
    public String path(SiteLang lang, String slug) {
        return path(lang) + "/" + slug;
    }
}
