package com.memecreator.site;

import java.text.Normalizer;
import java.util.Locale;

/** URL slugs: "Drake Hotline Bling" becomes "drake-hotline-bling". */
public final class Slugs {

    private Slugs() {
    }

    /** Lower-case ASCII letters and digits joined by single dashes; "meme" when nothing is left. */
    public static String of(String text) {
        if (text == null) {
            return "meme";
        }
        String ascii = Normalizer.normalize(text, Normalizer.Form.NFD).replaceAll("\\p{M}+", "");
        String slug = ascii.toLowerCase(Locale.ROOT)
                .replace("'", "")
                .replace("’", "")
                .replace("&", " and ")
                .replaceAll("[^a-z0-9]+", "-")
                .replaceAll("^-+|-+$", "");
        if (slug.length() > 80) {
            slug = slug.substring(0, 80).replaceAll("-+$", "");
        }
        return slug.isEmpty() ? "meme" : slug;
    }
}
