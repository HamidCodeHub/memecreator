package com.memecreator.site;

import io.swagger.v3.oas.annotations.Hidden;
import org.springframework.core.io.FileSystemResource;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.MediaTypeFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Optional;

/**
 * Public images of the website: blank templates (/img/templates/&lt;slug&gt;.jpg) and published example memes
 * (/img/examples/&lt;id&gt;.jpg). Gallery memes use their share link's image (/s/&lt;token&gt;.jpg).
 */
@Hidden
@RestController
public class PublicImageController {

    private final PublicTemplates templates;
    private final ExampleMemes examples;

    public PublicImageController(PublicTemplates templates, ExampleMemes examples) {
        this.templates = templates;
        this.examples = examples;
    }

    @GetMapping("/img/templates/{file:[a-z0-9-]+\\.(?:jpg|png|gif|webp)}")
    public ResponseEntity<FileSystemResource> template(@PathVariable String file) {
        String slug = file.substring(0, file.lastIndexOf('.'));
        return image(templates.imageFile(slug), Duration.ofDays(7));
    }

    @GetMapping("/img/examples/{id:[0-9]+}.jpg")
    public ResponseEntity<FileSystemResource> example(@PathVariable long id) {
        return image(examples.imageFile(id, false), Duration.ofDays(30));
    }

    private static ResponseEntity<FileSystemResource> image(Optional<Path> file, Duration cache) {
        return file.filter(Files::isRegularFile)
                .map(p -> ResponseEntity.ok()
                        .contentType(MediaTypeFactory.getMediaType(p.getFileName().toString())
                                .orElse(MediaType.IMAGE_JPEG))
                        .cacheControl(CacheControl.maxAge(cache).cachePublic())
                        .body(new FileSystemResource(p)))
                .orElseGet(() -> ResponseEntity.notFound().build());
    }
}
