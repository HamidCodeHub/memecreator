package com.memecreator.site;

import com.memecreator.account.MemeLibrary;
import com.memecreator.account.SharedMeme;
import com.memecreator.account.SharedMemeRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.List;
import java.util.Optional;

/**
 * The public gallery: shared memes whose owner asked to show them there and that an admin approved. Memes whose
 * image is gone (account deleted) drop out on their own.
 */
@Service
public class Gallery {

    private final SharedMemeRepository shares;
    private final MemeLibrary library;
    private final PublicTemplates templates;
    private final Clock clock = Clock.systemUTC();

    public Gallery(SharedMemeRepository shares, MemeLibrary library, PublicTemplates templates) {
        this.shares = shares;
        this.library = library;
        this.templates = templates;
    }

    /** One page of the gallery (0-based), newest first. */
    @Transactional(readOnly = true)
    public Page<GalleryItem> page(int page, int size) {
        return shares.findByInGalleryTrueAndApprovedAtIsNotNullOrderByApprovedAtDesc(
                        PageRequest.of(Math.max(0, page), size))
                .map(this::item);
    }

    /** A gallery meme by its token, if it is in the gallery and its image still exists. */
    @Transactional(readOnly = true)
    public Optional<GalleryItem> find(String token) {
        return library.findShare(token).filter(SharedMeme::isInPublicGallery).map(this::item);
    }

    /** Gallery memes made with one template, newest first. */
    @Transactional(readOnly = true)
    public List<GalleryItem> forTemplate(String templateName) {
        return shares.findTop8ByInGalleryTrueAndApprovedAtIsNotNullAndTemplateOrderByApprovedAtDesc(templateName)
                .stream()
                .filter(this::hasImage)
                .map(this::item)
                .toList();
    }

    /** Waiting for an admin. */
    @Transactional(readOnly = true)
    public List<GalleryItem> pending() {
        return shares.findByInGalleryTrueAndApprovedAtIsNullOrderByCreatedAtAsc().stream()
                .filter(this::hasImage)
                .map(this::item)
                .toList();
    }

    /** An admin approves a meme for the gallery, or refuses it (it leaves the gallery). */
    @Transactional
    public void moderate(String token, boolean approved) {
        shares.findById(token).filter(SharedMeme::isInGallery).ifPresent(s -> {
            s.moderate(approved, clock.instant());
            shares.save(s);
        });
    }

    private boolean hasImage(SharedMeme s) {
        return library.imagePath(s.getFolder(), s.getFile()).isPresent();
    }

    private GalleryItem item(SharedMeme s) {
        String slug = templates.byName(s.getTemplate()).map(PublicTemplate::slug).orElse(null);
        return new GalleryItem(s.getToken(), s.getTemplate(), slug, s.getCaption(), "/s/" + s.getToken() + ".jpg",
                s.getApprovedAt());
    }
}
