package com.memecreator.site;

import com.memecreator.harvest.TemplateRanks;
import com.memecreator.template.LayoutRepository;
import com.memecreator.template.MemeTemplate;
import com.memecreator.template.TemplateRepository;
import org.springframework.stereotype.Service;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * The templates as public pages: one address (slug) per template, the blank image, the usage text. Follows the
 * template folders (and template-layouts.yml duplicates) like the meme generator does.
 */
@Service
public class PublicTemplates {

    private final TemplateRepository templates;
    private final LayoutRepository layouts;
    private final TemplateRanks ranks;

    /** Rebuilt at least this often, so usage texts edited in template-layouts.yml show up. */
    private static final long MAX_AGE_MS = 60_000;

    private record Catalog(long builtAt, List<MemeTemplate> source, List<PublicTemplate> sorted, Map<String, PublicTemplate> bySlug,
                           Map<String, PublicTemplate> byId, Map<String, PublicTemplate> byName,
                           Map<String, Path> files) {
    }

    private volatile Catalog catalog = new Catalog(0, List.of(), List.of(), Map.of(), Map.of(), Map.of(), Map.of());

    public PublicTemplates(TemplateRepository templates, LayoutRepository layouts, TemplateRanks ranks) {
        this.templates = templates;
        this.layouts = layouts;
        this.ranks = ranks;
    }

    /** All templates, by name. */
    public List<PublicTemplate> all() {
        return catalog().sorted();
    }

    public Optional<PublicTemplate> bySlug(String slug) {
        return Optional.ofNullable(catalog().bySlug().get(slug));
    }

    public Optional<PublicTemplate> byId(String id) {
        return Optional.ofNullable(catalog().byId().get(id));
    }

    /** By the template name stored with a shared meme. */
    public Optional<PublicTemplate> byName(String name) {
        return Optional.ofNullable(catalog().byName().get(MemeTemplate.normalize(name)));
    }

    /** The image file of a template page, by its slug. */
    public Optional<Path> imageFile(String slug) {
        return Optional.ofNullable(catalog().files().get(slug));
    }

    /** The best-known templates first (Imgflip's top 100), then those with hand-made layouts, then by name. */
    public List<PublicTemplate> popular(int count) {
        List<PublicTemplate> list = new ArrayList<>(all());
        list.sort(Comparator.comparingInt((PublicTemplate t) -> t.rank() == 0 ? Integer.MAX_VALUE : t.rank())
                .thenComparing(t -> t.usage().isEmpty())
                .thenComparing(PublicTemplate::name, String.CASE_INSENSITIVE_ORDER));
        return list.subList(0, Math.min(count, list.size()));
    }

    /** A few other well-known templates to link from a template page (never the template itself). */
    public List<PublicTemplate> related(PublicTemplate of, int count) {
        List<PublicTemplate> pool = new ArrayList<>(popular(Math.max(40, count * 4)));
        pool.removeIf(t -> t.slug().equals(of.slug()));
        if (pool.isEmpty()) {
            return List.of();
        }
        // a different, stable choice per template
        int start = Math.floorMod(of.slug().hashCode(), pool.size());
        List<PublicTemplate> out = new ArrayList<>();
        for (int i = 0; i < pool.size() && out.size() < count; i++) {
            out.add(pool.get((start + i) % pool.size()));
        }
        return out;
    }

    private Catalog catalog() {
        List<MemeTemplate> source = templates.findAll();
        Catalog c = catalog;
        if (c.source() != source || System.currentTimeMillis() - c.builtAt() > MAX_AGE_MS) {
            c = build(source);
            catalog = c;
        }
        return c;
    }

    private Catalog build(List<MemeTemplate> source) {
        // Ids in a stable order, so a name shared by two templates always gives the same one the plain slug
        List<MemeTemplate> byId = new ArrayList<>(source);
        byId.sort(Comparator.comparing(MemeTemplate::id));
        Map<String, PublicTemplate> bySlug = new LinkedHashMap<>();
        Map<String, PublicTemplate> ids = new HashMap<>();
        Map<String, PublicTemplate> names = new HashMap<>();
        Map<String, Path> files = new HashMap<>();
        for (MemeTemplate t : byId) {
            String slug = Slugs.of(t.name());
            if (bySlug.containsKey(slug)) {
                slug = slug + "-" + Slugs.of(t.id());
            }
            if (bySlug.containsKey(slug)) {
                continue;
            }
            String usage = layouts.layoutFor(t).usage();
            PublicTemplate p = new PublicTemplate(t.id(), t.name(), slug, "/img/templates/" + slug + extension(t.path()),
                    usage == null ? "" : usage.strip(), ranks.rankOf(t).orElse(0));
            bySlug.put(slug, p);
            ids.putIfAbsent(t.id(), p);
            names.putIfAbsent(t.normalizedName(), p);
            files.put(slug, t.path());
        }
        List<PublicTemplate> sorted = new ArrayList<>(bySlug.values());
        sorted.sort(Comparator.comparing(PublicTemplate::name, String.CASE_INSENSITIVE_ORDER));
        return new Catalog(System.currentTimeMillis(), source, List.copyOf(sorted), Map.copyOf(bySlug), Map.copyOf(ids), Map.copyOf(names),
                Map.copyOf(files));
    }

    private static String extension(Path file) {
        String name = file.getFileName().toString().toLowerCase(Locale.ROOT);
        int dot = name.lastIndexOf('.');
        String ext = dot < 0 ? "" : name.substring(dot);
        return switch (ext) {
            case ".jpeg" -> ".jpg";
            case ".jpg", ".png", ".gif", ".webp" -> ext;
            default -> ".jpg";
        };
    }
}
