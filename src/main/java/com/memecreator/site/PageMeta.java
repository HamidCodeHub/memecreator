package com.memecreator.site;

/**
 * What the shared &lt;head&gt; and header of a public page need (templates/site/fragments.html).
 *
 * @param lang        the page's language
 * @param page        the menu entry to highlight, or null
 * @param title       &lt;title&gt;, without the site name
 * @param description meta description (also Open Graph)
 * @param canonical   this page's absolute address
 * @param enUrl       the English version's absolute address, or null
 * @param itUrl       the Italian version's absolute address, or null
 * @param switchUrl   the other language's version (relative), for the language switch
 * @param image       absolute address of the preview image (Open Graph, X)
 * @param jsonLd      structured data (JSON), or null
 * @param noindex     keep search engines from listing it
 */
public record PageMeta(SiteLang lang, SitePage page, String title, String description, String canonical,
                       String enUrl, String itUrl, String switchUrl, String image, String jsonLd, boolean noindex) {

    public boolean italian() {
        return lang == SiteLang.IT;
    }

    /** Whether this page belongs to that menu entry, e.g. {@code meta.current('TEMPLATES')}. */
    public boolean current(String page) {
        return this.page != null && this.page.name().equals(page);
    }

    /** The address of a fixed page in this page's language, e.g. {@code meta.href('TEMPLATES')}. */
    public String href(String page) {
        return SitePage.valueOf(page).path(lang);
    }

    /** The address of one item below a fixed page, e.g. a template page. */
    public String href(String page, String slug) {
        return SitePage.valueOf(page).path(lang, slug);
    }

    /** The meme generator in this language, e.g. for "Make memes" buttons. */
    public String appUrl() {
        return "/app/?lang=" + lang.code();
    }
}
