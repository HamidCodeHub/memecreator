package com.memecreator.site;

import com.memecreator.account.AccountProperties;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;

import java.time.Duration;
import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class SeoControllerTest {

    final PublicTemplates templates = mock(PublicTemplates.class);
    final Gallery gallery = mock(Gallery.class);
    final AccountProperties accounts = new AccountProperties("https://memesforlaughs.com/", "x <x@x>",
            Duration.ofHours(24), Duration.ofHours(1), 10, "2026-11-22", Duration.ofDays(7));
    final SeoController seo = new SeoController(templates, gallery, accounts, site(""));

    static SiteProperties site(String adsClient) {
        return new SiteProperties("site-examples", 10, 24, 600,
                new SiteProperties.Social("https://facebook.com/x", "https://x.com/x", "https://instagram.com/x"),
                new SiteProperties.Ads(adsClient));
    }

    @Test
    void sitemapListsEveryPageInBothLanguages() {
        when(templates.all()).thenReturn(List.of(new PublicTemplate("181913649", "Drake Hotline Bling",
                "drake-hotline-bling", "/img/templates/drake-hotline-bling.jpg", "", 1)));
        Page<GalleryItem> one = new PageImpl<>(List.of(new GalleryItem("tok12345", "Drake Hotline Bling",
                "drake-hotline-bling", "a\nb", "/s/tok12345.jpg", Instant.EPOCH)), PageRequest.of(0, 500), 1);
        when(gallery.page(anyInt(), anyInt())).thenReturn(one);

        String xml = seo.sitemapXml();
        assertTrue(xml.contains("<loc>https://memesforlaughs.com/</loc>"));
        assertTrue(xml.contains("<loc>https://memesforlaughs.com/it/</loc>"));
        assertTrue(xml.contains("<loc>https://memesforlaughs.com/meme-templates/drake-hotline-bling</loc>"));
        assertTrue(xml.contains("<loc>https://memesforlaughs.com/it/template-meme/drake-hotline-bling</loc>"));
        assertTrue(xml.contains("<loc>https://memesforlaughs.com/gallery/tok12345</loc>"));
        assertTrue(xml.contains("hreflang=\"x-default\" href=\"https://memesforlaughs.com/faq\""));
        assertFalse(xml.contains("/app/"));
    }

    @Test
    void robotsKeepsTheAppAndApisOut() {
        String robots = seo.robots().getBody();
        assertTrue(robots.contains("Disallow: /app/"));
        assertTrue(robots.contains("Disallow: /api/"));
        assertTrue(robots.contains("Sitemap: https://memesforlaughs.com/sitemap.xml"));
    }

    @Test
    void adsTxtNamesOurAdSensePublisher() {
        SeoController withAds = new SeoController(templates, gallery, accounts, site("ca-pub-1234567890123456"));
        assertEquals("google.com, pub-1234567890123456, DIRECT, f08c47fec0942fa0\n", withAds.adsTxt().getBody());
    }

    @Test
    void noAdsTxtWithoutAdSense() {
        assertEquals(404, seo.adsTxt().getStatusCode().value());
    }
}
