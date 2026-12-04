package com.memecreator.site;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class SiteLangTest {

    @Test
    void italianPagesLiveUnderIt() {
        assertEquals(SiteLang.IT, SiteLang.ofPath("/it"));
        assertEquals(SiteLang.IT, SiteLang.ofPath("/it/template-meme/drake"));
        assertEquals(SiteLang.EN, SiteLang.ofPath("/"));
        assertEquals(SiteLang.EN, SiteLang.ofPath("/item"));
        assertEquals(SiteLang.EN, SiteLang.ofPath(null));
        assertEquals(SiteLang.IT, SiteLang.ofCode("IT"));
        assertEquals(SiteLang.EN, SiteLang.ofCode("de"));
    }

    @Test
    void everyPageHasBothAddresses() {
        assertEquals("/meme-templates/drake", SitePage.TEMPLATES.path(SiteLang.EN, "drake"));
        assertEquals("/it/template-meme/drake", SitePage.TEMPLATES.path(SiteLang.IT, "drake"));
        assertEquals("/it/", SitePage.HOME.path(SiteLang.IT));
        for (SitePage p : SitePage.values()) {
            assertEquals(true, p.path(SiteLang.IT).startsWith("/it/"), p.name());
            assertEquals(SiteLang.IT, SiteLang.ofPath(p.path(SiteLang.IT)), p.name());
            assertEquals(SiteLang.EN, SiteLang.ofPath(p.path(SiteLang.EN)), p.name());
        }
    }
}
