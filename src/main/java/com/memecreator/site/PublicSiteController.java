package com.memecreator.site;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.memecreator.account.AccountProperties;
import io.swagger.v3.oas.annotations.Hidden;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.context.MessageSource;
import org.springframework.data.domain.Page;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.view.RedirectView;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The public, indexed website: rendered here (Thymeleaf, templates/site/) so search engines and link previews get
 * the full page. The meme generator itself is the React app under /app/ (memecreator-fe), signed-in only; the
 * pages' "Make memes" buttons and forms lead there.
 * <p>
 * Every page exists in English (at the root) and Italian (under /it/); see {@link SitePage}.
 */
@Hidden
@Controller
public class PublicSiteController {

    /** FAQ entries, as message keys faq.q&lt;n&gt; / faq.a&lt;n&gt;. */
    static final int FAQ_COUNT = 8;
    /** Home page: FAQ entries shown before "All questions". */
    static final int HOME_FAQ = 3;

    private final PublicTemplates templates;
    private final ExampleMemeRepository examples;
    private final Gallery gallery;
    private final TemplatePageRepository pages;
    private final MessageSource messages;
    private final SiteProperties props;
    private final AccountProperties accounts;
    private final ObjectMapper json;

    public PublicSiteController(PublicTemplates templates, ExampleMemeRepository examples, Gallery gallery,
                                TemplatePageRepository pages, MessageSource messages, SiteProperties props,
                                AccountProperties accounts, ObjectMapper json) {
        this.templates = templates;
        this.examples = examples;
        this.gallery = gallery;
        this.pages = pages;
        this.messages = messages;
        this.props = props;
        this.accounts = accounts;
        this.json = json;
    }

    // ---- home --------------------------------------------------------------------------------------------------

    @GetMapping("/")
    public String home(HttpServletRequest request, HttpServletResponse response, Model model) {
        // Links in emails sent before the app moved to /app/, and Google/Facebook sign-in errors from then
        String query = request.getQueryString();
        if (query != null && (request.getParameter("verify") != null || request.getParameter("reset") != null
                || request.getParameter("login") != null)) {
            return "redirect:/app/?" + query;
        }
        return home(SiteLang.EN, response, model);
    }

    @GetMapping({"/it", "/it/"})
    public String homeIt(HttpServletResponse response, Model model) {
        return home(SiteLang.IT, response, model);
    }

    private String home(SiteLang lang, HttpServletResponse response, Model model) {
        String l = lang.code();
        Map<String, List<ExampleMeme>> byTopic = new LinkedHashMap<>();
        for (ExampleMeme e : examples.findByLangAndPublishedTrueAndDemoTopicIsNotNullOrderByDemoTopicAscIdAsc(l)) {
            byTopic.computeIfAbsent(e.getDemoTopic(), k -> new ArrayList<>()).add(e);
        }
        model.addAttribute("demo", byTopic.entrySet().stream()
                .map(en -> new DemoSet(en.getKey(), limit(en.getValue(), 6))).toList());
        model.addAttribute("examples", limit(examples.findByLangAndPublishedTrueAndDemoTopicIsNullOrderByIdDesc(l), 6));
        model.addAttribute("templates", templates.popular(props.homeTemplates()));
        model.addAttribute("gallery", gallery.page(0, 6).getContent());
        model.addAttribute("faq", faq(lang, HOME_FAQ));

        Map<String, Object> app = new LinkedHashMap<>();
        app.put("@context", "https://schema.org");
        app.put("@type", "WebApplication");
        app.put("name", "Memes for Laughs");
        app.put("url", absolute(SitePage.HOME.path(lang)));
        app.put("description", msg("home.description", lang));
        app.put("applicationCategory", "EntertainmentApplication");
        app.put("operatingSystem", "Web");
        app.put("inLanguage", l);
        app.put("offers", Map.of("@type", "Offer", "price", "0", "priceCurrency", "EUR"));
        return page(lang, SitePage.HOME, SitePage.HOME.path(SiteLang.EN), SitePage.HOME.path(SiteLang.IT),
                msg("home.title", lang), msg("home.description", lang), "/img/home/drake-ai-meme-generator.jpg",
                app, false, "site/home", response, model);
    }

    // ---- templates ---------------------------------------------------------------------------------------------

    @GetMapping("/meme-templates")
    public String templates(HttpServletResponse response, Model model) {
        return templates(SiteLang.EN, response, model);
    }

    @GetMapping("/it/template-meme")
    public String templatesIt(HttpServletResponse response, Model model) {
        return templates(SiteLang.IT, response, model);
    }

    private String templates(SiteLang lang, HttpServletResponse response, Model model) {
        List<PublicTemplate> all = templates.all();
        model.addAttribute("templates", all);
        String image = all.isEmpty() ? null : templates.popular(1).get(0).imageUrl();
        return page(lang, SitePage.TEMPLATES, SitePage.TEMPLATES.path(SiteLang.EN),
                SitePage.TEMPLATES.path(SiteLang.IT), msg("templates.title", lang),
                msg("templates.description", lang, all.size()), image,
                breadcrumbs(lang, crumb(msg("templates.heading", lang), SitePage.TEMPLATES.path(lang))), false,
                "site/templates", response, model);
    }

    @GetMapping("/meme-templates/{slug}")
    public String template(@PathVariable String slug, HttpServletResponse response, Model model) {
        return template(SiteLang.EN, slug, response, model);
    }

    @GetMapping("/it/template-meme/{slug}")
    public String templateIt(@PathVariable String slug, HttpServletResponse response, Model model) {
        return template(SiteLang.IT, slug, response, model);
    }

    private String template(SiteLang lang, String slug, HttpServletResponse response, Model model) {
        PublicTemplate t = templates.bySlug(slug).orElseThrow(PublicSiteController::notFound);
        TemplatePage texts = pages.findById(new TemplatePage.Key(t.id(), lang.code())).orElse(null);
        String title = texts != null && texts.getTitle() != null ? texts.getTitle()
                : msg("template.title", lang, t.name());
        String description = texts != null && texts.getDescription() != null ? texts.getDescription()
                : msg("template.description", lang, t.name());
        // English pages fall back to the layout's usage text; Italian ones only show a hand-written one
        String intro = texts != null && texts.getIntro() != null ? texts.getIntro()
                : lang == SiteLang.EN && !t.usage().isBlank() ? t.usage() : null;

        model.addAttribute("template", t);
        model.addAttribute("heading", title);
        model.addAttribute("intro", intro);
        model.addAttribute("examples", limit(examples.findByTemplateIdAndLangAndPublishedTrueOrderByIdDesc(t.id(),
                lang.code()), 6));
        model.addAttribute("gallery", gallery.forTemplate(t.name()));
        model.addAttribute("related", templates.related(t, 6));
        return page(lang, SitePage.TEMPLATES, SitePage.TEMPLATES.path(SiteLang.EN, slug),
                SitePage.TEMPLATES.path(SiteLang.IT, slug), title, description, t.imageUrl(),
                breadcrumbs(lang, crumb(msg("templates.heading", lang), SitePage.TEMPLATES.path(lang)),
                        crumb(t.name(), SitePage.TEMPLATES.path(lang, slug))),
                false, "site/template", response, model);
    }

    // ---- how it works, FAQ, about --------------------------------------------------------------------------------

    @GetMapping("/how-it-works")
    public String how(HttpServletResponse response, Model model) {
        return simple(SiteLang.EN, SitePage.HOW_IT_WORKS, "how", "site/how", response, model);
    }

    @GetMapping("/it/come-funziona")
    public String howIt(HttpServletResponse response, Model model) {
        return simple(SiteLang.IT, SitePage.HOW_IT_WORKS, "how", "site/how", response, model);
    }

    @GetMapping("/faq")
    public String faq(HttpServletResponse response, Model model) {
        return faqPage(SiteLang.EN, response, model);
    }

    @GetMapping("/it/faq")
    public String faqIt(HttpServletResponse response, Model model) {
        return faqPage(SiteLang.IT, response, model);
    }

    private String faqPage(SiteLang lang, HttpServletResponse response, Model model) {
        List<Qa> faq = faq(lang, FAQ_COUNT);
        model.addAttribute("faq", faq);
        Map<String, Object> ld = new LinkedHashMap<>();
        ld.put("@context", "https://schema.org");
        ld.put("@type", "FAQPage");
        ld.put("mainEntity", faq.stream().map(q -> Map.of("@type", "Question", "name", q.question(),
                "acceptedAnswer", Map.of("@type", "Answer", "text", q.answer()))).toList());
        return page(lang, SitePage.FAQ, SitePage.FAQ.path(SiteLang.EN), SitePage.FAQ.path(SiteLang.IT),
                msg("faq.title", lang), msg("faq.description", lang), null, ld, false, "site/faq", response, model);
    }

    @GetMapping("/about")
    public String about(HttpServletResponse response, Model model) {
        return simple(SiteLang.EN, SitePage.ABOUT, "about", "site/about", response, model);
    }

    @GetMapping("/it/chi-siamo")
    public String aboutIt(HttpServletResponse response, Model model) {
        return simple(SiteLang.IT, SitePage.ABOUT, "about", "site/about", response, model);
    }

    private String simple(SiteLang lang, SitePage p, String key, String view, HttpServletResponse response,
                          Model model) {
        return page(lang, p, p.path(SiteLang.EN), p.path(SiteLang.IT), msg(key + ".title", lang),
                msg(key + ".description", lang), null, null, false, view, response, model);
    }

    // ---- gallery -----------------------------------------------------------------------------------------------

    @GetMapping("/gallery")
    public String gallery(@RequestParam(defaultValue = "1") int page, HttpServletResponse response, Model model) {
        return galleryPage(SiteLang.EN, page, response, model);
    }

    @GetMapping("/it/galleria")
    public String galleryIt(@RequestParam(defaultValue = "1") int page, HttpServletResponse response, Model model) {
        return galleryPage(SiteLang.IT, page, response, model);
    }

    private String galleryPage(SiteLang lang, int page, HttpServletResponse response, Model model) {
        int number = Math.max(1, page);
        Page<GalleryItem> items = gallery.page(number - 1, props.galleryPageSize());
        if (number > 1 && items.isEmpty()) {
            throw notFound();
        }
        model.addAttribute("items", items.getContent());
        model.addAttribute("pageNumber", number);
        model.addAttribute("hasNext", items.hasNext());
        String suffix = number > 1 ? "?page=" + number : "";
        String image = items.isEmpty() ? null : items.getContent().get(0).imageUrl();
        String title = number > 1 ? msg("gallery.titlePage", lang, number) : msg("gallery.title", lang);
        return page(lang, SitePage.GALLERY, SitePage.GALLERY.path(SiteLang.EN) + suffix,
                SitePage.GALLERY.path(SiteLang.IT) + suffix, title, msg("gallery.description", lang), image, null,
                false, "site/gallery", response, model);
    }

    @GetMapping("/gallery/{token}")
    public String galleryItem(@PathVariable String token, HttpServletResponse response, Model model) {
        return galleryItem(SiteLang.EN, token, response, model);
    }

    @GetMapping("/it/galleria/{token}")
    public String galleryItemIt(@PathVariable String token, HttpServletResponse response, Model model) {
        return galleryItem(SiteLang.IT, token, response, model);
    }

    private String galleryItem(SiteLang lang, String token, HttpServletResponse response, Model model) {
        GalleryItem item = gallery.find(token).orElseThrow(PublicSiteController::notFound);
        model.addAttribute("item", item);
        String title = item.text().isEmpty() ? msg("galleryItem.untitled", lang, item.template())
                : cut(item.text(), 70);
        Map<String, Object> ld = new LinkedHashMap<>();
        ld.put("@context", "https://schema.org");
        ld.put("@type", "ImageObject");
        ld.put("contentUrl", absolute(item.imageUrl()));
        ld.put("caption", item.alt());
        if (item.approvedAt() != null) {
            ld.put("datePublished", item.approvedAt().toString());
        }
        return page(lang, SitePage.GALLERY, SitePage.GALLERY.path(SiteLang.EN, token),
                SitePage.GALLERY.path(SiteLang.IT, token), title, msg("galleryItem.description", lang, item.template()),
                item.imageUrl(), ld, false, "site/gallery-item", response, model);
    }

    // ---- old addresses of the app's pages ------------------------------------------------------------------------

    @GetMapping({"/profile", "/premium", "/contact"})
    public RedirectView oldAppPage(HttpServletRequest request) {
        return redirect("/app" + request.getRequestURI());
    }

    @GetMapping("/templates")
    public RedirectView oldTemplatesPage() {
        return redirect(SitePage.TEMPLATES.path(SiteLang.EN));
    }

    // ---- helpers -----------------------------------------------------------------------------------------------

    /** A question and its answer. */
    public record Qa(String question, String answer) {
    }

    /** One of the home page's demo buttons and its memes. */
    public record DemoSet(String topic, List<ExampleMeme> memes) {
    }

    private List<Qa> faq(SiteLang lang, int count) {
        List<Qa> out = new ArrayList<>();
        for (int i = 1; i <= Math.min(count, FAQ_COUNT); i++) {
            out.add(new Qa(msg("faq.q" + i, lang), msg("faq.a" + i, lang)));
        }
        return out;
    }

    private String page(SiteLang lang, SitePage page, String enPath, String itPath, String title, String description,
                        String image, Object jsonLd, boolean noindex, String view, HttpServletResponse response,
                        Model model) {
        String canonical = absolute(lang == SiteLang.IT ? itPath : enPath);
        String switchUrl = lang == SiteLang.IT ? enPath : itPath;
        String img = absolute(image != null ? image : "/img/home/drake-ai-meme-generator.jpg");
        model.addAttribute("meta", new PageMeta(lang, page, title, description, canonical, absolute(enPath),
                absolute(itPath), switchUrl, img, toJson(jsonLd), noindex));
        model.addAttribute("social", props.social());
        model.addAttribute("ads", props.ads());
        response.setHeader("Cache-Control", "public, max-age=" + props.pageCache());
        return view;
    }

    @SafeVarargs
    private Map<String, Object> breadcrumbs(SiteLang lang, Map<String, Object>... items) {
        List<Map<String, Object>> list = new ArrayList<>();
        list.add(crumb(msg("nav.home", lang), SitePage.HOME.path(lang)));
        list.addAll(List.of(items));
        for (int i = 0; i < list.size(); i++) {
            list.get(i).put("position", i + 1);
        }
        Map<String, Object> ld = new LinkedHashMap<>();
        ld.put("@context", "https://schema.org");
        ld.put("@type", "BreadcrumbList");
        ld.put("itemListElement", list);
        return ld;
    }

    private Map<String, Object> crumb(String name, String path) {
        Map<String, Object> c = new LinkedHashMap<>();
        c.put("@type", "ListItem");
        c.put("name", name);
        c.put("item", absolute(path));
        return c;
    }

    /** JSON for a &lt;script type="application/ld+json"&gt;: "&lt;" escaped so the text can't end the script. */
    private String toJson(Object value) {
        if (value == null) {
            return null;
        }
        try {
            return json.writeValueAsString(value).replace("<", "\\u003c");
        } catch (JsonProcessingException e) {
            return null;
        }
    }

    private String absolute(String path) {
        String base = accounts.publicUrl().endsWith("/")
                ? accounts.publicUrl().substring(0, accounts.publicUrl().length() - 1) : accounts.publicUrl();
        return base + path;
    }

    private String msg(String key, SiteLang lang, Object... args) {
        return messages.getMessage(key, args, lang.locale());
    }

    private static <T> List<T> limit(List<T> list, int max) {
        return list.size() <= max ? list : list.subList(0, max);
    }

    private static String cut(String s, int max) {
        return s.length() <= max ? s : s.substring(0, max - 1).strip() + "…";
    }

    private static RedirectView redirect(String url) {
        RedirectView v = new RedirectView(url);
        v.setStatusCode(HttpStatus.MOVED_PERMANENTLY);
        v.setExposeModelAttributes(false);
        return v;
    }

    private static ResponseStatusException notFound() {
        return new ResponseStatusException(HttpStatus.NOT_FOUND);
    }
}
