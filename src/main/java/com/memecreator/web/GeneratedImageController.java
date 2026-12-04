package com.memecreator.web;

import com.memecreator.account.AccountPrincipal;
import com.memecreator.account.GeneratedImages;
import com.memecreator.account.GeneratedImages.Viewer;
import com.memecreator.security.SecurityConfig;
import com.memecreator.security.UserApiKeyAuthenticator.ApiUser;
import io.swagger.v3.oas.annotations.Hidden;
import org.springframework.core.io.FileSystemResource;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.MediaTypeFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

import java.time.Duration;

/**
 * The rendered memes, /generated/&lt;folder&gt;/&lt;file&gt;: each person sees only the sets they made (and their uploaded
 * photo), admins see everything, programs see the sets no account made. Anything else is a plain 404. Signing in is
 * required before this runs (SecurityConfig). Shared memes are public through /s/&lt;token&gt;.jpg instead.
 */
@Hidden
@RestController
public class GeneratedImageController {

    private static final String ADMIN = "ROLE_" + SecurityConfig.ADMIN;
    private static final String SERVICE = "ROLE_" + SecurityConfig.SERVICE;

    private final GeneratedImages images;

    public GeneratedImageController(GeneratedImages images) {
        this.images = images;
    }

    @GetMapping("/generated/{folder}/{file}")
    public ResponseEntity<FileSystemResource> image(@PathVariable String folder, @PathVariable String file,
                                                    Authentication auth) {
        return images.find(folder, file, viewer(auth))
                .map(path -> ResponseEntity.ok()
                        .contentType(MediaTypeFactory.getMediaType(path.getFileName().toString())
                                .orElse(MediaType.IMAGE_JPEG))
                        // private: the browser may keep it, Cloudflare and other shared caches must not
                        .cacheControl(CacheControl.maxAge(Duration.ofDays(1)).cachePrivate())
                        .body(new FileSystemResource(path)))
                .orElseGet(() -> ResponseEntity.notFound().build());
    }

    static Viewer viewer(Authentication auth) {
        if (auth == null || !auth.isAuthenticated()) {
            return new Viewer(null, false, false);
        }
        Long accountId = null;
        if (auth.getPrincipal() instanceof AccountPrincipal p) {
            accountId = p.accountId();
        } else if (auth.getPrincipal() instanceof ApiUser u) {
            accountId = u.accountId();
        }
        boolean admin = false;
        boolean service = false;
        for (GrantedAuthority a : auth.getAuthorities()) {
            admin |= ADMIN.equals(a.getAuthority());
            service |= SERVICE.equals(a.getAuthority());
        }
        return new Viewer(accountId, admin, service);
    }
}
