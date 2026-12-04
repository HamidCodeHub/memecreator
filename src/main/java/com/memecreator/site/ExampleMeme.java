package com.memecreator.site;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;

/** A meme made by an admin for the public pages. Public only once published. */
@Entity
@Table(name = "example_meme")
public class ExampleMeme {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "template_id")
    private String templateId;

    private String template;

    private String lang;

    private String topic;

    @Column(name = "demo_topic")
    private String demoTopic;

    private String caption;

    private String file;

    private boolean published;

    @Column(name = "created_at")
    private Instant createdAt;

    protected ExampleMeme() {
    }

    public ExampleMeme(String templateId, String template, SiteLang lang, String topic, String demoTopic,
                       String caption, String file, Instant createdAt) {
        this.templateId = templateId;
        this.template = template;
        this.lang = lang.code();
        this.topic = topic;
        this.demoTopic = demoTopic;
        this.caption = caption;
        this.file = file;
        this.createdAt = createdAt;
    }

    public void setPublished(boolean published) {
        this.published = published;
    }

    public Long getId() {
        return id;
    }

    public String getTemplateId() {
        return templateId;
    }

    public String getTemplate() {
        return template;
    }

    public String getLang() {
        return lang;
    }

    public String getTopic() {
        return topic;
    }

    public String getDemoTopic() {
        return demoTopic;
    }

    public String getCaption() {
        return caption;
    }

    public String getFile() {
        return file;
    }

    public boolean isPublished() {
        return published;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    /** The public image address. */
    public String getImageUrl() {
        return "/img/examples/" + id + ".jpg";
    }

    /** The texts on one line, for alt text. */
    public String getAlt() {
        String text = caption == null ? "" : caption.replace('\n', ' ').strip();
        return template + " meme" + (text.isEmpty() ? "" : ": " + text);
    }
}
