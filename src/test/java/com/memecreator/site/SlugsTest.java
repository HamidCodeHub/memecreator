package com.memecreator.site;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class SlugsTest {

    @Test
    void makesShortReadableAddresses() {
        assertEquals("drake-hotline-bling", Slugs.of("Drake Hotline Bling"));
        assertEquals("grus-plan", Slugs.of("Gru's Plan"));
        assertEquals("grus-plan", Slugs.of("Gru’s Plan"));
        assertEquals("cosi-e-la-vita", Slugs.of("Così è la vita!"));
        assertEquals("tom-and-jerry", Slugs.of("Tom & Jerry"));
        assertEquals("meme", Slugs.of("???"));
        assertEquals("meme", Slugs.of(null));
    }

    @Test
    void cutsVeryLongNames() {
        String slug = Slugs.of("a ".repeat(100));
        assertEquals(true, slug.length() <= 80);
        assertEquals(false, slug.endsWith("-"));
    }
}
