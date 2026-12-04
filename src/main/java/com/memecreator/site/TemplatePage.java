package com.memecreator.site;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.IdClass;
import jakarta.persistence.Table;

import java.io.Serializable;
import java.time.Instant;
import java.util.Objects;

/** Hand-written texts for one template's public page in one language. Empty fields fall back to generated text. */
@Entity
@Table(name = "template_page")
@IdClass(TemplatePage.Key.class)
public class TemplatePage {

    @Id
    @Column(name = "template_id")
    private String templateId;

    @Id
    private String lang;

    private String title;

    private String description;

    private String intro;

    @Column(name = "updated_at")
    private Instant updatedAt;

    protected TemplatePage() {
    }

    public TemplatePage(String templateId, SiteLang lang) {
        this.templateId = templateId;
        this.lang = lang.code();
    }

    public void update(String title, String description, String intro, Instant now) {
        this.title = blankToNull(title);
        this.description = blankToNull(description);
        this.intro = blankToNull(intro);
        this.updatedAt = now;
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.strip();
    }

    public String getTemplateId() {
        return templateId;
    }

    public String getLang() {
        return lang;
    }

    public String getTitle() {
        return title;
    }

    public String getDescription() {
        return description;
    }

    public String getIntro() {
        return intro;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }

    public static class Key implements Serializable {
        private String templateId;
        private String lang;

        public Key() {
        }

        public Key(String templateId, String lang) {
            this.templateId = templateId;
            this.lang = lang;
        }

        @Override
        public boolean equals(Object o) {
            return o instanceof Key k && Objects.equals(templateId, k.templateId) && Objects.equals(lang, k.lang);
        }

        @Override
        public int hashCode() {
            return Objects.hash(templateId, lang);
        }
    }
}
