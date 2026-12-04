package com.memecreator.account;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;

/** A meme someone chose to share: public at /s/&lt;token&gt; until the account is deleted. */
@Entity
@Table(name = "shared_meme")
public class SharedMeme {

    @Id
    private String token;

    @Column(name = "account_id")
    private Long accountId;

    private String folder;

    private String file;

    private String template;

    private String caption;

    @Column(name = "created_at")
    private Instant createdAt;

    /** The owner asked to show it in the public gallery (memesforlaughs.com/gallery). */
    @Column(name = "in_gallery")
    private boolean inGallery;

    /** When an admin approved it for the gallery; null = waiting (or never asked). */
    @Column(name = "approved_at")
    private Instant approvedAt;

    protected SharedMeme() {
    }

    SharedMeme(String token, Long accountId, MemeLibrary.MemeRef ref, String template, String caption,
               Instant createdAt) {
        this.token = token;
        this.accountId = accountId;
        this.folder = ref.folder();
        this.file = ref.file();
        this.template = template;
        this.caption = caption;
        this.createdAt = createdAt;
    }

    public String getToken() {
        return token;
    }

    public Long getAccountId() {
        return accountId;
    }

    public String getFolder() {
        return folder;
    }

    public String getFile() {
        return file;
    }

    public String getTemplate() {
        return template;
    }

    public String getCaption() {
        return caption;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public boolean isInGallery() {
        return inGallery;
    }

    public Instant getApprovedAt() {
        return approvedAt;
    }

    /** Shown in the public gallery: the owner asked for it and an admin approved it. */
    public boolean isInPublicGallery() {
        return inGallery && approvedAt != null;
    }

    /** The owner's choice. Taking it out also drops the approval, so asking again needs a new one. */
    public void setInGallery(boolean inGallery) {
        this.inGallery = inGallery;
        if (!inGallery) {
            this.approvedAt = null;
        }
    }

    /** An admin's decision: approved (now) or refused (taken out of the gallery). */
    public void moderate(boolean approved, Instant now) {
        if (approved) {
            this.approvedAt = now;
        } else {
            this.inGallery = false;
            this.approvedAt = null;
        }
    }
}
