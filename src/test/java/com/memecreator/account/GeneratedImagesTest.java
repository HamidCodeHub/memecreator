package com.memecreator.account;

import com.memecreator.account.GeneratedImages.Viewer;
import com.memecreator.config.MemeProperties;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** Who may see which image in meme.output-dir. */
class GeneratedImagesTest {

    static final String OWNED = "20261204-021500_photo_mondays_k3f9x2q8mzab";
    static final String UNOWNED = "20261204-021500_football_p0p0p0p0p0p0";

    @TempDir
    Path out;

    MemeSetRepository memeSets = mock(MemeSetRepository.class);
    GeneratedImages images;

    @BeforeEach
    void setUp() throws IOException {
        MemeProperties props = mock(MemeProperties.class);
        when(props.outputDir()).thenReturn(out.toString());
        images = new GeneratedImages(memeSets, props);
        for (String folder : List.of(OWNED, UNOWNED)) {
            Files.createDirectories(out.resolve(folder));
            Files.write(out.resolve(folder).resolve("00_upload.jpg"), new byte[] {1});
            Files.write(out.resolve(folder).resolve("01_top-bottom.jpg"), new byte[] {2});
            Files.writeString(out.resolve(folder).resolve("keep-clear.json"), "[]");
        }
        MemeSet set = mock(MemeSet.class);
        when(set.getAccountId()).thenReturn(7L);
        when(memeSets.findByFolder(OWNED)).thenReturn(List.of(set));
        when(memeSets.findByFolder(UNOWNED)).thenReturn(List.of());
    }

    static Viewer account(long id) {
        return new Viewer(id, false, false);
    }

    @Test
    void theOwnerSeesTheirMemesAndTheirPhoto() {
        assertEquals(out.resolve(OWNED).resolve("01_top-bottom.jpg"),
                images.find(OWNED, "01_top-bottom.jpg", account(7)).orElseThrow());
        assertTrue(images.find(OWNED, "00_upload.jpg", account(7)).isPresent());
    }

    @Test
    void anotherAccountSeesNothing() {
        assertTrue(images.find(OWNED, "01_top-bottom.jpg", account(8)).isEmpty());
        assertTrue(images.find(OWNED, "00_upload.jpg", account(8)).isEmpty());
        assertTrue(images.find(UNOWNED, "01_top-bottom.jpg", account(8)).isEmpty(), "programs' sets: not for people");
    }

    @Test
    void programsSeeOnlySetsNoAccountMade() {
        Viewer program = new Viewer(null, false, true);
        assertTrue(images.find(UNOWNED, "01_top-bottom.jpg", program).isPresent());
        assertTrue(images.find(OWNED, "00_upload.jpg", program).isEmpty(), "people's photos: not for programs");
    }

    @Test
    void adminsSeeEverything() {
        Viewer admin = new Viewer(9L, true, false);
        assertTrue(images.find(OWNED, "00_upload.jpg", admin).isPresent());
        assertTrue(images.find(UNOWNED, "01_top-bottom.jpg", admin).isPresent());
    }

    @Test
    void onlyImagesInsideTheOutputFolderAndNothingElse() {
        Viewer admin = new Viewer(9L, true, false);
        assertTrue(images.find(OWNED, "keep-clear.json", admin).isEmpty(), "not an image");
        assertTrue(images.find(OWNED, "02_missing.jpg", admin).isEmpty());
        assertTrue(images.find("..", "01_top-bottom.jpg", admin).isEmpty());
        assertTrue(images.find(OWNED + "/..", "01_top-bottom.jpg", admin).isEmpty());
        assertTrue(images.find(OWNED, "../" + UNOWNED + "/01_top-bottom.jpg", admin).isEmpty());
        assertTrue(images.find(OWNED, "01_top-bottom.jpg", null).isEmpty());
    }
}
