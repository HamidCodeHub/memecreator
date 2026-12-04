package com.memecreator.site;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

/**
 * The public website (home page, template pages, gallery). See README "Public website".
 *
 * @param examplesDir     where the example memes made from /admin/site are kept (never cleaned up by retention)
 * @param homeTemplates   how many templates the home page shows
 * @param galleryPageSize memes per gallery page
 * @param pageCache       Cache-Control max-age of the public pages, in seconds (Cloudflare and browsers)
 * @param social          the site's social media pages, linked in the footer
 * @param ads             Google AdSense on the public pages (not the app)
 */
@Validated
@ConfigurationProperties(prefix = "meme.site")
public record SiteProperties(
        @DefaultValue("site-examples") @NotBlank String examplesDir,
        @DefaultValue("10") @Min(0) @Max(60) int homeTemplates,
        @DefaultValue("24") @Min(6) @Max(96) int galleryPageSize,
        @DefaultValue("600") @Min(0) int pageCache,
        @DefaultValue Social social,
        @DefaultValue @Valid Ads ads
) {

    /** Profile pages of Memes for Laughs (the web app's footer has the same, in memecreator-fe src/site.ts). */
    public record Social(
            @DefaultValue("https://www.facebook.com/share/1FJS8v8pLp/") String facebook,
            @DefaultValue("https://x.com/memes4laughs_en") String x,
            @DefaultValue("https://www.instagram.com/memesforlaughs.en/") String instagram
    ) {
    }

    /**
     * Google AdSense. With no client: no ad script on the pages and no /ads.txt.
     *
     * @param client the AdSense publisher ID as AdSense writes it in its code, {@code ca-pub-} and 16 digits
     */
    public record Ads(
            @DefaultValue("") @Pattern(regexp = "^$|^ca-pub-\\d{10,20}$",
                    message = "must look like ca-pub-1234567890123456") String client
    ) {

        public boolean enabled() {
            return !client.isBlank();
        }

        /** "pub-1234567890123456", the form ads.txt uses */
        public String publisherId() {
            return client.substring("ca-".length());
        }
    }
}
