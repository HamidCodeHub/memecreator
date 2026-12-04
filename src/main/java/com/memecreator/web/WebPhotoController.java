package com.memecreator.web;

import com.memecreator.account.AccountPrincipal;
import com.memecreator.account.AccountService;
import com.memecreator.account.MemeJob;
import com.memecreator.account.UserAccount;
import com.memecreator.photo.Elaboration;
import com.memecreator.photo.PhotoMemeService;
import com.memecreator.photo.PhotoMemeService.PhotoMemeBatch;
import com.memecreator.security.WebProperties;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.authentication.InsufficientAuthenticationException;
import org.springframework.security.core.Authentication;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.util.Set;

/**
 * "Use your own photo" in the web app: people upload a photo and get memes made from it. With a topic the captions
 * are about it; without one the AI decides what is funny about the photo. Counts as one set toward the hourly limit.
 * The upload is kept in the set's folder only as long as needed (see MemeRetention: deleted after
 * meme.retention.keep-for unless one of its memes is a favorite) and is never used as a template. Made in the
 * background like topic sets (MemeSetRequests).
 */
@Tag(name = "Web app", description = "Endpoints for the signed-in web app")
@Validated
@RestController
@RequestMapping("/api/web")
public class WebPhotoController {

    private static final Set<String> IMAGE_TYPES = Set.of("image/jpeg", "image/png", "image/gif", "image/bmp",
            "image/webp");

    private final PhotoMemeService photoMemes;
    private final AccountService accounts;
    private final WebProperties props;
    private final MemeSetRequests requests;

    public WebPhotoController(PhotoMemeService photoMemes, AccountService accounts, WebProperties props,
                              MemeSetRequests requests) {
        this.requests = requests;
        this.photoMemes = photoMemes;
        this.accounts = accounts;
        this.props = props;
    }

    @Operation(summary = "Make memes from my photo", description = "multipart/form-data: image (JPEG, PNG, GIF, BMP; "
            + "up to 10 MB), optional topic and language. Works like POST /api/web/memes: made in the background, "
            + "one set at a time per account, \"Prefer: respond-async\" for an answer at once (202), and the same "
            + "optional " + MemeSetRequests.HEADER + " header.")
    @PostMapping(value = "/photo-memes", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<?> create(
            @RequestPart("image") MultipartFile image,
            @RequestParam(required = false) @Size(max = 300) String topic,
            @RequestParam(required = false)
            @Pattern(regexp = MemeController.LANGUAGE_REGEX, message = MemeController.LANGUAGE_MESSAGE) String language,
            Authentication auth,
            @RequestHeader(value = MemeSetRequests.HEADER, required = false) String requestId,
            @RequestHeader(value = WebAppController.PREFER, required = false) String prefer) {
        if (auth == null || !(auth.getPrincipal() instanceof AccountPrincipal principal)) {
            throw new InsufficientAuthenticationException("not signed in");
        }
        UserAccount account = accounts.requireCurrentTerms(principal.accountId());
        if (image == null || image.isEmpty()) {
            throw new IllegalArgumentException("Choose a photo to upload.");
        }
        if (image.getContentType() != null && !IMAGE_TYPES.contains(image.getContentType().toLowerCase())) {
            throw new IllegalArgumentException("That file isn't a photo. Upload a JPEG or PNG image.");
        }
        byte[] bytes; // read now: the upload's temporary file is gone once this request ends
        try {
            bytes = image.getBytes();
        } catch (IOException e) {
            throw new UncheckedIOException("Could not read the upload", e);
        }
        String cleanTopic = topic == null || topic.isBlank() ? null : topic.strip();
        // The same request id again (the phone lost the answer): the same set, not a new prompt
        MemeSetRequests.Ticket ticket = requests.submit(account.getId(), account.getPlan(), requestId,
                MemeJob.Kind.PHOTO, cleanTopic, () -> make(bytes, cleanTopic, language));
        return WebAppController.answer(requests, account.getId(), ticket, prefer);
    }

    /** Makes the set; runs on a worker thread (see MemeSetRequests). */
    private MemeSetRequests.Made make(byte[] image, String topic, String language) {
        PhotoMemeBatch batch = photoMemes.create(image, topic, language, props.memesPerSet(), Elaboration.NORMAL);
        WebAppController.WebMemeSet set = new WebAppController.WebMemeSet(
                batch.topic() == null ? "" : batch.topic(), batch.language(),
                batch.memes().stream()
                        .map(m -> new WebAppController.WebMeme("Your photo", m.texts(), m.url()))
                        .toList());
        String recordTopic = batch.topic() == null ? "(photo) " + Path.of(batch.folder()).getFileName() : batch.topic();
        return new MemeSetRequests.Made(set, batch.folder(), recordTopic, batch.memes().stream()
                .map(m -> new AccountService.MemeRecipe(m.url(), null, m.style().name(), m.texts())).toList());
    }
}
