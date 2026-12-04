package com.memecreator.site;

import org.springframework.security.web.util.matcher.AntPathRequestMatcher;
import org.springframework.security.web.util.matcher.OrRequestMatcher;
import org.springframework.security.web.util.matcher.RequestMatcher;

import java.util.List;

/**
 * The addresses of the public website. They get their own security filter chain: open to everyone, no session, no
 * cookies (so Cloudflare can cache them). Only GET and HEAD; everything else goes through the normal chains.
 */
public final class PublicSite {

    /** Ant patterns of the public pages and their images, stylesheets and SEO files. */
    public static final List<String> PATHS = List.of(
            "/", "/it", "/it/**",
            "/meme-templates", "/meme-templates/**",
            "/how-it-works", "/faq", "/about",
            "/gallery", "/gallery/**",
            "/img/**", "/site/**", "/favicon.svg",
            "/sitemap.xml", "/robots.txt", "/ads.txt",
            // old addresses of the app's pages: redirects
            "/profile", "/premium", "/contact", "/templates");

    private PublicSite() {
    }

    public static RequestMatcher matcher() {
        List<RequestMatcher> matchers = PATHS.stream()
                .<RequestMatcher>mapMulti((path, out) -> {
                    out.accept(new AntPathRequestMatcher(path, "GET"));
                    out.accept(new AntPathRequestMatcher(path, "HEAD"));
                })
                .toList();
        return new OrRequestMatcher(matchers);
    }
}
