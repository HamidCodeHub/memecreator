package com.memecreator.site;

import com.memecreator.service.MemeService;
import com.memecreator.service.MemeService.GeneratedMeme;
import com.memecreator.service.MemeService.MemeBatch;
import com.memecreator.service.MemeService.Strategy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;

/**
 * Example memes for the public pages, made by an admin with the normal meme generator. The images are copied to
 * meme.site.examples-dir (meme.retention never looks there) and stay unpublished until an admin publishes them.
 */
@Service
public class ExampleMemes {

    private static final Logger log = LoggerFactory.getLogger(ExampleMemes.class);

    private final MemeService memes;
    private final ExampleMemeRepository repo;
    private final PublicTemplates templates;
    private final Path dir;
    private final Clock clock;

    public ExampleMemes(MemeService memes, ExampleMemeRepository repo, PublicTemplates templates,
                        SiteProperties props) {
        this.memes = memes;
        this.repo = repo;
        this.templates = templates;
        this.dir = Path.of(props.examplesDir()).toAbsolutePath().normalize();
        this.clock = Clock.systemUTC();
    }

    /**
     * Makes {@code count} memes about the topic and keeps them as unpublished examples.
     *
     * @param templateId one template for all of them, or null to let the AI pick
     * @param demoTopic  the home page demo button they belong to, or null for plain examples
     */
    @Transactional
    public List<ExampleMeme> generate(String topic, String templateId, SiteLang lang, String demoTopic, int count) {
        String cleanTopic = topic == null ? "" : topic.strip();
        if (cleanTopic.isEmpty()) {
            throw new IllegalArgumentException("topic must not be empty");
        }
        int n = Math.max(1, Math.min(6, count));
        MemeBatch batch = templateId == null || templateId.isBlank()
                ? memes.create(cleanTopic, List.of(), Strategy.AI_PICK, lang.captionLanguage(), n)
                : memes.createOnTemplate(cleanTopic, templateId.strip(), lang.captionLanguage(), n);
        String demo = demoTopic == null || demoTopic.isBlank() ? null : demoTopic.strip();
        List<ExampleMeme> saved = new ArrayList<>();
        for (GeneratedMeme m : batch.memes()) {
            String file = copy(Path.of(m.file()));
            String id = templates.byName(m.template()).map(PublicTemplate::id).orElse(m.template());
            String caption = String.join("\n", m.texts().stream().filter(t -> t != null && !t.isBlank()).toList());
            saved.add(repo.save(new ExampleMeme(id, m.template(), lang, cut(cleanTopic, 300), cut(demo, 100),
                    cut(caption, 1000), file, clock.instant())));
        }
        log.info("Made {} example memes about \"{}\" ({}), unpublished", saved.size(), cleanTopic, lang.code());
        return saved;
    }

    @Transactional
    public void setPublished(long id, boolean published) {
        repo.findById(id).ifPresent(e -> {
            e.setPublished(published);
            repo.save(e);
        });
    }

    @Transactional
    public void delete(long id) {
        repo.findById(id).ifPresent(e -> {
            repo.delete(e);
            try {
                Files.deleteIfExists(dir.resolve(e.getFile()).normalize());
            } catch (IOException ex) {
                log.warn("Couldn't delete example meme file {}: {}", e.getFile(), ex.toString());
            }
        });
    }

    public List<ExampleMeme> all() {
        return repo.findAllByOrderByPublishedAscIdDesc();
    }

    /** The image of a published example (unpublished ones only for admins: {@code includeUnpublished}). */
    public Optional<Path> imageFile(long id, boolean includeUnpublished) {
        return repo.findById(id)
                .filter(e -> includeUnpublished || e.isPublished())
                .map(e -> dir.resolve(e.getFile()).normalize())
                .filter(p -> p.getParent().equals(dir) && Files.isRegularFile(p));
    }

    private String copy(Path source) {
        String name = source.getFileName().toString().toLowerCase(Locale.ROOT);
        String ext = name.endsWith(".png") ? ".png" : ".jpg";
        String file = UUID.randomUUID() + ext;
        try {
            Files.createDirectories(dir);
            Files.copy(source, dir.resolve(file), StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            throw new UncheckedIOException("Couldn't keep the example meme " + source, e);
        }
        return file;
    }

    private static String cut(String s, int max) {
        return s == null || s.length() <= max ? s : s.substring(0, max);
    }
}
