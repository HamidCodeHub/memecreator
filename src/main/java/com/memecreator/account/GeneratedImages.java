package com.memecreator.account;

import com.memecreator.config.MemeProperties;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * Who may see an image in meme.output-dir (/generated/&lt;folder&gt;/&lt;file&gt;). A set made by an account (web app
 * or personal API key, recorded in meme_set) belongs to that account: only it and admins see its images, including
 * the uploaded photo (00_upload.jpg). Folders no account made (programs such as footballmeme, admin tools) are for
 * programs and admins only. Everything else looks like a missing file, so nobody learns which folders exist.
 */
@Service
@Transactional(readOnly = true)
public class GeneratedImages {

    private static final Pattern FOLDER = Pattern.compile("[A-Za-z0-9][A-Za-z0-9._-]{0,299}");
    private static final Pattern FILE = Pattern.compile("[A-Za-z0-9][A-Za-z0-9._-]{0,199}\\.(?:jpe?g|png|gif|webp)");

    /** Who is asking. accountId is null for callers without an account (programs with a service key). */
    public record Viewer(Long accountId, boolean admin, boolean service) {
    }

    private final MemeSetRepository memeSets;
    private final Path outputDir;

    public GeneratedImages(MemeSetRepository memeSets, MemeProperties memeProps) {
        this.memeSets = memeSets;
        this.outputDir = Path.of(memeProps.outputDir()).toAbsolutePath().normalize();
    }

    /** The image file if this viewer may see it and it exists; otherwise empty (shown as 404). */
    public Optional<Path> find(String folder, String file, Viewer viewer) {
        if (folder == null || file == null || viewer == null || !FOLDER.matcher(folder).matches()
                || !FILE.matcher(file).matches() || folder.contains("..")) {
            return Optional.empty();
        }
        Path dir = outputDir.resolve(folder).normalize();
        Path image = dir.resolve(file).normalize();
        if (!outputDir.equals(dir.getParent()) || !dir.equals(image.getParent()) || !Files.isRegularFile(image)) {
            return Optional.empty();
        }
        return mayView(folder, viewer) ? Optional.of(image) : Optional.empty();
    }

    private boolean mayView(String folder, Viewer viewer) {
        if (viewer.admin()) {
            return true;
        }
        List<MemeSet> owners = memeSets.findByFolder(folder);
        if (owners.isEmpty()) {
            return viewer.service();                    // not an account's set: programs only
        }
        return viewer.accountId() != null
                && owners.stream().anyMatch(s -> viewer.accountId().equals(s.getAccountId()));
    }
}
