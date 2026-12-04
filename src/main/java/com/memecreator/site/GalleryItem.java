package com.memecreator.site;

import java.time.Instant;

/**
 * A shared meme in the public gallery.
 *
 * @param templateSlug the template's public page, or null when the template isn't there any more
 */
public record GalleryItem(String token, String template, String templateSlug, String caption, String imageUrl,
                          Instant approvedAt) {

    /** The texts on one line, for alt text and titles. */
    public String text() {
        return caption == null ? "" : caption.replace('\n', ' ').strip();
    }

    public String alt() {
        return template + " meme" + (text().isEmpty() ? "" : ": " + text());
    }
}
