package com.memecreator.account;

import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SharedMemeGalleryTest {

    SharedMeme share() {
        return new SharedMeme("tok12345", 7L, new MemeLibrary.MemeRef("f", "01.jpg"), "Drake", "a", Instant.EPOCH);
    }

    @Test
    void inTheGalleryOnlyOnceApproved() {
        SharedMeme s = share();
        assertFalse(s.isInPublicGallery());
        s.setInGallery(true);
        assertFalse(s.isInPublicGallery(), "waiting for an admin");
        s.moderate(true, Instant.EPOCH);
        assertTrue(s.isInPublicGallery());
    }

    @Test
    void takingItOutDropsTheApproval() {
        SharedMeme s = share();
        s.setInGallery(true);
        s.moderate(true, Instant.EPOCH);
        s.setInGallery(false);
        assertFalse(s.isInPublicGallery());
        assertNull(s.getApprovedAt());
        s.setInGallery(true);
        assertFalse(s.isInPublicGallery(), "asking again needs a new approval");
    }

    @Test
    void refusingTakesItOut() {
        SharedMeme s = share();
        s.setInGallery(true);
        s.moderate(false, Instant.EPOCH);
        assertFalse(s.isInGallery());
    }
}
