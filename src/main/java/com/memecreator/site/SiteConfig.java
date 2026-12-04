package com.memecreator.site;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.LocaleResolver;
import org.springframework.web.servlet.i18n.AcceptHeaderLocaleResolver;

import java.util.Locale;

/**
 * The public pages' language comes from their address (/it/... is Italian), never from the browser. The APIs keep
 * Spring's usual Accept-Language behavior (validation messages).
 */
@Configuration
public class SiteConfig {

    /** Named "localeResolver" so it replaces Spring Boot's Accept-Language one. */
    @Bean
    LocaleResolver localeResolver() {
        AcceptHeaderLocaleResolver apis = new AcceptHeaderLocaleResolver();
        return new LocaleResolver() {
            @Override
            public Locale resolveLocale(HttpServletRequest request) {
                String path = request.getRequestURI();
                if (path != null && path.startsWith("/api/")) {
                    return apis.resolveLocale(request);
                }
                return SiteLang.ofPath(path).locale();
            }

            @Override
            public void setLocale(HttpServletRequest request, HttpServletResponse response, Locale locale) {
                throw new UnsupportedOperationException("The language comes from the page address");
            }
        };
    }
}
