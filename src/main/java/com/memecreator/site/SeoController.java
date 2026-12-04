package com.memecreator.site;

import com.memecreator.account.AccountProperties;
import io.swagger.v3.oas.annotations.Hidden;
import org.springframework.data.domain.Page;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.util.HtmlUtils;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

/** /sitemap.xml and /robots.txt for search engines, /ads.txt for advertisers. */
@Hidden
@RestController
public class SeoController {

    /** Gallery memes listed in the sitemap at most (a sitemap file holds up to 50,000 addresses). */
    static final int MAX_GALLERY = 10_000;

    private final PublicTemplates templates;
    private final Gallery gallery;
    private final AccountProperties accounts;
    private final SiteProperties site;

    public SeoController(PublicTemplates templates, Gallery gallery, AccountProperties accounts, SiteProperties site) {
        this.templates = templates;
        this.gallery = gallery;
        this.accounts = accounts;
        this.site = site;
    }

    /**
     * Who may sell ads on this site (IAB ads.txt): Google AdSense, with our publisher ID. 404 while AdSense is not
     * set up. f08c47fec0942fa0 is Google's own ID in the IAB list, the same for every AdSense site.
     */
    @GetMapping(value = "/ads.txt", produces = MediaType.TEXT_PLAIN_VALUE)
    public ResponseEntity<String> adsTxt() {
        SiteProperties.Ads ads = site.ads();
        if (ads == null || !ads.enabled()) {
            return ResponseEntity.notFound().build();
        }
        String body = "google.com, " + ads.publisherId() + ", DIRECT, f08c47fec0942fa0\n";
        return ResponseEntity.ok().cacheControl(CacheControl.maxAge(Duration.ofHours(6)).cachePublic()).body(body);
    }

    @GetMapping(value = "/robots.txt", produces = MediaType.TEXT_PLAIN_VALUE)
    public ResponseEntity<String> robots() {
        String body = """
                User-agent: *
                Disallow: /app/
                Disallow: /api/
                Disallow: /generated/
                Disallow: /admin/
                Disallow: /oauth2/
                Disallow: /login

                Sitemap: %s/sitemap.xml
                """.formatted(base());
        return ResponseEntity.ok().cacheControl(CacheControl.maxAge(Duration.ofHours(6)).cachePublic()).body(body);
    }

    @GetMapping(value = "/sitemap.xml", produces = MediaType.APPLICATION_XML_VALUE)
    public ResponseEntity<String> sitemap() {
        return ResponseEntity.ok().cacheControl(CacheControl.maxAge(Duration.ofHours(1)).cachePublic())
                .body(sitemapXml());
    }

    /** One &lt;url&gt; per page and language, each naming its other-language version. */
    String sitemapXml() {
        List<String[]> pairs = new ArrayList<>(); // {english path, italian path}
        for (SitePage p : SitePage.values()) {
            pairs.add(new String[]{p.path(SiteLang.EN), p.path(SiteLang.IT)});
        }
        for (PublicTemplate t : templates.all()) {
            pairs.add(new String[]{SitePage.TEMPLATES.path(SiteLang.EN, t.slug()),
                    SitePage.TEMPLATES.path(SiteLang.IT, t.slug())});
        }
        int pageNo = 0;
        int listed = 0;
        Page<GalleryItem> page;
        do {
            page = gallery.page(pageNo++, 500);
            for (GalleryItem g : page.getContent()) {
                if (listed++ >= MAX_GALLERY) {
                    break;
                }
                pairs.add(new String[]{SitePage.GALLERY.path(SiteLang.EN, g.token()),
                        SitePage.GALLERY.path(SiteLang.IT, g.token())});
            }
        } while (page.hasNext() && listed < MAX_GALLERY);

        StringBuilder xml = new StringBuilder(64 * pairs.size() * 2 + 200);
        xml.append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n")
                .append("<urlset xmlns=\"http://www.sitemaps.org/schemas/sitemap/0.9\" ")
                .append("xmlns:xhtml=\"http://www.w3.org/1999/xhtml\">\n");
        for (String[] pair : pairs) {
            url(xml, pair[0], pair);
            url(xml, pair[1], pair);
        }
        return xml.append("</urlset>\n").toString();
    }

    private void url(StringBuilder xml, String path, String[] pair) {
        xml.append("  <url>\n    <loc>").append(esc(base() + path)).append("</loc>\n");
        xml.append("    <xhtml:link rel=\"alternate\" hreflang=\"en\" href=\"").append(esc(base() + pair[0]))
                .append("\"/>\n");
        xml.append("    <xhtml:link rel=\"alternate\" hreflang=\"it\" href=\"").append(esc(base() + pair[1]))
                .append("\"/>\n");
        xml.append("    <xhtml:link rel=\"alternate\" hreflang=\"x-default\" href=\"").append(esc(base() + pair[0]))
                .append("\"/>\n");
        xml.append("  </url>\n");
    }

    private String base() {
        String url = accounts.publicUrl();
        return url.endsWith("/") ? url.substring(0, url.length() - 1) : url;
    }

    private static String esc(String s) {
        return HtmlUtils.htmlEscape(s, "UTF-8");
    }
}
