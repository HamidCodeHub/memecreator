package com.memecreator.web;

import com.memecreator.account.AccountProperties;
import com.memecreator.account.AccountService;
import com.memecreator.account.GeneratedImages;
import com.memecreator.account.MemeSet;
import com.memecreator.account.MemeSetRepository;
import com.memecreator.config.MemeProperties;
import com.memecreator.security.ApiKeyStore;
import com.memecreator.security.SecurityConfig;
import com.memecreator.security.SecurityProperties;
import com.memecreator.security.UserApiKeyAuthenticator.ApiUser;
import com.memecreator.security.WebProperties;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static com.memecreator.web.TestAccounts.signedIn;
import static org.hamcrest.Matchers.containsString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** /generated/...: each caller sees only their own sets; everything else is a 404. */
@WebMvcTest(GeneratedImageController.class)
@Import({SecurityConfig.class, ApiKeyStore.class, GeneratedImages.class})
@EnableConfigurationProperties({MemeProperties.class, WebProperties.class, SecurityProperties.class,
        AccountProperties.class})
@TestPropertySource(properties = {"meme.web.open-dev-apis=false",
        "meme.security.api-keys-file=target/test-api-keys/generated-test.json"})
class GeneratedImageControllerTest {

    static final Path OUT = Path.of("target/test-generated").toAbsolutePath();
    static final String MINE = "20261204-021500_mondays_k3f9x2q8mzab";
    static final String PROGRAMS = "20261204-021500_football_p0p0p0p0p0p0";
    static final byte[] JPEG = {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, 1, 2, 3};

    @DynamicPropertySource
    static void outputDir(DynamicPropertyRegistry registry) {
        registry.add("meme.output-dir", OUT::toString);
    }

    @BeforeAll
    static void images() throws IOException {
        for (String folder : List.of(MINE, PROGRAMS)) {
            Files.createDirectories(OUT.resolve(folder));
            Files.write(OUT.resolve(folder).resolve("00_upload.jpg"), JPEG);
            Files.write(OUT.resolve(folder).resolve("01_drake.jpg"), JPEG);
        }
    }

    @Autowired
    MockMvc mvc;

    @MockBean
    MemeSetRepository memeSets;

    @MockBean
    AccountService accounts;

    @BeforeEach
    void owners() {
        MemeSet set = mock(MemeSet.class);
        when(set.getAccountId()).thenReturn(7L);
        when(memeSets.findByFolder(MINE)).thenReturn(List.of(set));
        when(memeSets.findByFolder(PROGRAMS)).thenReturn(List.of());
    }

    @Test
    void notSignedInIsTurnedAway() throws Exception {
        mvc.perform(get("/generated/" + MINE + "/01_drake.jpg")).andExpect(status().isUnauthorized());
    }

    @Test
    void theOwnerGetsTheImageAndTheirPhotoPrivately() throws Exception {
        mvc.perform(get("/generated/" + MINE + "/01_drake.jpg").with(signedIn(7, "USER")))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Type", "image/jpeg"))
                .andExpect(header().string("Cache-Control", containsString("private")))
                .andExpect(content().bytes(JPEG));
        mvc.perform(get("/generated/" + MINE + "/00_upload.jpg").with(signedIn(7, "USER")))
                .andExpect(status().isOk());
    }

    @Test
    void someoneElseGetsA404LikeForAMissingFile() throws Exception {
        mvc.perform(get("/generated/" + MINE + "/01_drake.jpg").with(signedIn(8, "USER")))
                .andExpect(status().isNotFound());
        mvc.perform(get("/generated/" + MINE + "/00_upload.jpg").with(signedIn(8, "USER")))
                .andExpect(status().isNotFound());
        mvc.perform(get("/generated/" + PROGRAMS + "/01_drake.jpg").with(signedIn(8, "USER")))
                .andExpect(status().isNotFound());
        mvc.perform(get("/generated/" + MINE + "/99_nothing.jpg").with(signedIn(7, "USER")))
                .andExpect(status().isNotFound());
    }

    @Test
    void personalApiKeysSeeTheirAccountsSets() throws Exception {
        var mine = UsernamePasswordAuthenticationToken.authenticated(new ApiUser(7, 1), null,
                List.of(new SimpleGrantedAuthority("ROLE_" + SecurityConfig.API_USER)));
        var theirs = UsernamePasswordAuthenticationToken.authenticated(new ApiUser(8, 2), null,
                List.of(new SimpleGrantedAuthority("ROLE_" + SecurityConfig.API_USER)));
        mvc.perform(get("/generated/" + MINE + "/01_drake.jpg").with(authentication(mine)))
                .andExpect(status().isOk());
        mvc.perform(get("/generated/" + MINE + "/01_drake.jpg").with(authentication(theirs)))
                .andExpect(status().isNotFound());
    }

    @Test
    void programsSeeTheirSetsButNotPeoplesPhotos() throws Exception {
        var program = UsernamePasswordAuthenticationToken.authenticated("footballmeme", null,
                List.of(new SimpleGrantedAuthority("ROLE_" + SecurityConfig.SERVICE)));
        mvc.perform(get("/generated/" + PROGRAMS + "/01_drake.jpg").with(authentication(program)))
                .andExpect(status().isOk());
        mvc.perform(get("/generated/" + MINE + "/00_upload.jpg").with(authentication(program)))
                .andExpect(status().isNotFound());
    }

    @Test
    void adminsSeeEverything() throws Exception {
        mvc.perform(get("/generated/" + MINE + "/00_upload.jpg").with(signedIn(9, "USER", "ADMIN")))
                .andExpect(status().isOk());
        mvc.perform(get("/generated/" + PROGRAMS + "/01_drake.jpg").with(signedIn(9, "USER", "ADMIN")))
                .andExpect(status().isOk());
    }
}
