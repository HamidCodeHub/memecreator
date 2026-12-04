package com.memecreator.site;

import com.memecreator.account.AccountProperties;
import com.memecreator.account.AccountService;
import com.memecreator.security.ApiKeyStore;
import com.memecreator.security.SecurityConfig;
import com.memecreator.security.SecurityProperties;
import com.memecreator.security.WebProperties;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.Page;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;
import java.util.Optional;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.matchesRegex;
import static org.hamcrest.Matchers.not;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** The public website: open to everyone, no cookies, both languages, and the meme generator behind /app/. */
@WebMvcTest(PublicSiteController.class)
@Import({SecurityConfig.class, ApiKeyStore.class, SiteConfig.class})
@EnableConfigurationProperties({WebProperties.class, SecurityProperties.class, AccountProperties.class,
        SiteProperties.class})
@TestPropertySource(properties = {"meme.web.open-dev-apis=false",
        "meme.accounts.public-url=https://memesforlaughs.com",
        "meme.security.api-keys-file=target/test-api-keys/public-site-test.json"})
class PublicSiteControllerTest {

    static final PublicTemplate DRAKE = new PublicTemplate("181913649", "Drake Hotline Bling", "drake-hotline-bling",
            "/img/templates/drake-hotline-bling.jpg", "Rejecting one thing, approving another.", 1);

    @Autowired
    MockMvc mvc;

    @MockBean
    PublicTemplates templates;

    @MockBean
    ExampleMemeRepository examples;

    @MockBean
    Gallery gallery;

    @MockBean
    TemplatePageRepository pages;

    @MockBean
    AccountService accounts;

    @BeforeEach
    void setUp() {
        when(templates.all()).thenReturn(List.of(DRAKE));
        when(templates.popular(anyInt())).thenReturn(List.of(DRAKE));
        when(templates.bySlug(anyString())).thenReturn(Optional.empty());
        when(templates.bySlug("drake-hotline-bling")).thenReturn(Optional.of(DRAKE));
        when(templates.related(any(), anyInt())).thenReturn(List.of());
        when(gallery.page(anyInt(), anyInt())).thenReturn(Page.empty());
        when(gallery.find(anyString())).thenReturn(Optional.empty());
    }

    @Test
    void onlyTheEnglishHomeSendsItalianVisitorsToIt() throws Exception {
        // Done in the browser (saved choice or browser languages), so the page itself stays the same for everyone
        mvc.perform(get("/"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("location.replace('/it/'")));
        mvc.perform(get("/it/"))
                .andExpect(status().isOk())
                .andExpect(content().string(not(containsString("location.replace('/it/'"))));
        mvc.perform(get("/meme-templates"))
                .andExpect(status().isOk())
                .andExpect(content().string(not(containsString("location.replace('/it/'"))));
    }

    @Test
    void homeIsPublicCacheableAndSetsNoCookie() throws Exception {
        mvc.perform(get("/"))
                .andExpect(status().isOk())
                .andExpect(header().doesNotExist("Set-Cookie"))
                .andExpect(header().string("Cache-Control", containsString("public")))
                .andExpect(content().string(containsString("<title>AI Meme Generator")))
                .andExpect(content().string(containsString(
                        "rel=\"canonical\" href=\"https://memesforlaughs.com/\"")))
                .andExpect(content().string(containsString(
                        "hreflang=\"it\" href=\"https://memesforlaughs.com/it/\"")))
                .andExpect(content().string(containsString("action=\"/app/\"")))
                .andExpect(content().string(containsString("\"@type\":\"WebApplication\"")))
                .andExpect(content().string(containsString("/meme-templates/drake-hotline-bling")))
                // the web app's header and footer, with the social links from meme.site.social
                .andExpect(content().string(containsString("class=\"contact-button\"")))
                .andExpect(content().string(containsString("href=\"https://www.instagram.com/memesforlaughs.en/\"")));
    }

    @Test
    void italianPagesAreInItalian() throws Exception {
        mvc.perform(get("/it/"))
                .andExpect(status().isOk())
                .andExpect(content().string(matchesRegex("(?s).*<html[^>]*\\slang=\"it\".*")))
                .andExpect(content().string(containsString("Generatore di meme")))
                .andExpect(content().string(containsString("/it/template-meme/drake-hotline-bling")))
                .andExpect(content().string(not(containsString("??"))));
    }

    @Test
    void templatePageOffersTheTemplateToTheGenerator() throws Exception {
        mvc.perform(get("/meme-templates/drake-hotline-bling"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Drake Hotline Bling meme template")))
                .andExpect(content().string(containsString("Rejecting one thing, approving another.")))
                .andExpect(content().string(containsString("name=\"template\" value=\"181913649\"")))
                .andExpect(content().string(containsString("\"@type\":\"BreadcrumbList\"")));
        mvc.perform(get("/meme-templates/no-such-template")).andExpect(status().isNotFound());
    }

    @Test
    void textPagesRenderInBothLanguages() throws Exception {
        for (String path : List.of("/meme-templates", "/how-it-works", "/faq", "/about", "/gallery",
                "/it/template-meme", "/it/come-funziona", "/it/faq", "/it/chi-siamo", "/it/galleria")) {
            mvc.perform(get(path))
                    .andExpect(status().isOk())
                    .andExpect(header().doesNotExist("Set-Cookie"))
                    .andExpect(content().string(not(containsString("??"))));
        }
        mvc.perform(get("/faq")).andExpect(content().string(containsString("\"@type\":\"FAQPage\"")));
    }

    @Test
    void oldAppAddressesAndEmailLinksMoveToTheApp() throws Exception {
        mvc.perform(get("/?verify=abc123")).andExpect(redirectedUrl("/app/?verify=abc123"));
        mvc.perform(get("/profile")).andExpect(status().isMovedPermanently())
                .andExpect(redirectedUrl("/app/profile"));
        mvc.perform(get("/templates")).andExpect(redirectedUrl("/meme-templates"));
    }

    @Test
    void theAdminPageIsNotPublic() throws Exception {
        mvc.perform(get("/admin/site")).andExpect(status().is3xxRedirection());
    }
}
