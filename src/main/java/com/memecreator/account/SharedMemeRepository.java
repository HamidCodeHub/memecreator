package com.memecreator.account;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface SharedMemeRepository extends JpaRepository<SharedMeme, String> {

    Optional<SharedMeme> findByAccountIdAndFolderAndFile(Long accountId, String folder, String file);

    List<SharedMeme> findByFolder(String folder);

    /** The public gallery, newest approval first. */
    Page<SharedMeme> findByInGalleryTrueAndApprovedAtIsNotNullOrderByApprovedAtDesc(Pageable page);

    /** Gallery memes of one template (its name as stored with the share). */
    List<SharedMeme> findTop8ByInGalleryTrueAndApprovedAtIsNotNullAndTemplateOrderByApprovedAtDesc(String template);

    /** Waiting for an admin, oldest first. */
    List<SharedMeme> findByInGalleryTrueAndApprovedAtIsNullOrderByCreatedAtAsc();
}
