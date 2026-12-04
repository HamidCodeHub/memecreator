package com.memecreator.site;

import io.swagger.v3.oas.annotations.Hidden;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.FileSystemResource;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.MediaTypeFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;
import org.springframework.web.util.UriUtils;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.util.List;

/**
 * /admin/site (admins only): approve memes for the public gallery, make and publish example memes, and write the
 * texts of template pages. Plain server-rendered forms, so it works on the live site where Swagger is off.
 */
@Hidden
@Controller
@RequestMapping("/admin/site")
public class SiteAdminController {

    private static final Logger log = LoggerFactory.getLogger(SiteAdminController.class);

    private final Gallery gallery;
    private final ExampleMemes examples;
    private final PublicTemplates templates;
    private final TemplatePageRepository pages;
    private final Clock clock = Clock.systemUTC();

    public SiteAdminController(Gallery gallery, ExampleMemes examples, PublicTemplates templates,
                               TemplatePageRepository pages) {
        this.gallery = gallery;
        this.examples = examples;
        this.templates = templates;
        this.pages = pages;
    }

    @GetMapping
    public String page(@RequestParam(required = false) String edit, @RequestParam(defaultValue = "en") String lang,
                       Model model) {
        model.addAttribute("pending", gallery.pending());
        model.addAttribute("examples", examples.all());
        model.addAttribute("templates", templates.all());
        SiteLang l = SiteLang.ofCode(lang);
        model.addAttribute("editLang", l.code());
        if (edit != null && !edit.isBlank()) {
            templates.byId(edit.strip()).ifPresent(t -> {
                model.addAttribute("editTemplate", t);
                model.addAttribute("editPage", pages.findById(new TemplatePage.Key(t.id(), l.code()))
                        .orElse(new TemplatePage(t.id(), l)));
            });
        }
        return "site/admin";
    }

    /** An unpublished example's image (published ones are at /img/examples/&lt;id&gt;.jpg). */
    @GetMapping("/examples/{id:[0-9]+}.jpg")
    public ResponseEntity<FileSystemResource> exampleImage(@PathVariable long id) {
        return examples.imageFile(id, true)
                .map(p -> ResponseEntity.ok()
                        .contentType(MediaTypeFactory.getMediaType(p.getFileName().toString())
                                .orElse(MediaType.IMAGE_JPEG))
                        .cacheControl(CacheControl.noStore())
                        .body(new FileSystemResource(p)))
                .orElseGet(() -> ResponseEntity.notFound().build());
    }

    // ---- gallery -----------------------------------------------------------------------------------------------

    @PostMapping("/gallery/{token}/approve")
    public String approve(@PathVariable String token, RedirectAttributes flash) {
        gallery.moderate(token, true);
        flash.addFlashAttribute("done", "Approved: it's in the gallery now.");
        return "redirect:/admin/site#gallery";
    }

    @PostMapping("/gallery/{token}/reject")
    public String reject(@PathVariable String token, RedirectAttributes flash) {
        gallery.moderate(token, false);
        flash.addFlashAttribute("done", "Refused: it stays a private share link.");
        return "redirect:/admin/site#gallery";
    }

    // ---- example memes -----------------------------------------------------------------------------------------

    @PostMapping("/examples")
    public String makeExamples(@RequestParam String topic, @RequestParam(required = false) String template,
                               @RequestParam(defaultValue = "en") String lang,
                               @RequestParam(required = false) String demoTopic,
                               @RequestParam(defaultValue = "3") int count, RedirectAttributes flash) {
        try {
            List<ExampleMeme> made = examples.generate(topic, template, SiteLang.ofCode(lang), demoTopic, count);
            flash.addFlashAttribute("done", made.size() + " example memes made. Publish the good ones.");
        } catch (RuntimeException e) {
            log.warn("Example memes about \"{}\" failed: {}", topic, e.toString());
            flash.addFlashAttribute("error", "Couldn't make the memes: " + e.getMessage());
        }
        return "redirect:/admin/site#examples";
    }

    @PostMapping("/examples/{id}/publish")
    public String publish(@PathVariable long id, @RequestParam boolean value) {
        examples.setPublished(id, value);
        return "redirect:/admin/site#examples";
    }

    @PostMapping("/examples/{id}/delete")
    public String delete(@PathVariable long id, RedirectAttributes flash) {
        examples.delete(id);
        flash.addFlashAttribute("done", "Example deleted.");
        return "redirect:/admin/site#examples";
    }

    // ---- template page texts -----------------------------------------------------------------------------------

    @PostMapping("/template-pages")
    @Transactional
    public String saveTemplatePage(@RequestParam String templateId, @RequestParam(defaultValue = "en") String lang,
                                   @RequestParam(required = false) String title,
                                   @RequestParam(required = false) String description,
                                   @RequestParam(required = false) String intro, RedirectAttributes flash) {
        SiteLang l = SiteLang.ofCode(lang);
        PublicTemplate t = templates.byId(templateId).orElse(null);
        if (t == null) {
            flash.addFlashAttribute("error", "No template with id " + templateId);
            return "redirect:/admin/site#texts";
        }
        TemplatePage p = pages.findById(new TemplatePage.Key(t.id(), l.code())).orElse(new TemplatePage(t.id(), l));
        p.update(cut(title, 120), cut(description, 300), cut(intro, 2000), clock.instant());
        pages.save(p);
        flash.addFlashAttribute("done", "Saved the " + l.code() + " texts of " + t.name() + ".");
        return "redirect:/admin/site?edit=" + UriUtils.encodeQueryParam(t.id(), StandardCharsets.UTF_8)
                + "&lang=" + l.code() + "#texts";
    }

    private static String cut(String s, int max) {
        return s == null || s.length() <= max ? s : s.substring(0, max);
    }
}
