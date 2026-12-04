package com.memecreator.site;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface ExampleMemeRepository extends JpaRepository<ExampleMeme, Long> {

    List<ExampleMeme> findByLangAndPublishedTrueAndDemoTopicIsNotNullOrderByDemoTopicAscIdAsc(String lang);

    List<ExampleMeme> findByLangAndPublishedTrueAndDemoTopicIsNullOrderByIdDesc(String lang);

    List<ExampleMeme> findByTemplateIdAndLangAndPublishedTrueOrderByIdDesc(String templateId, String lang);

    List<ExampleMeme> findAllByOrderByPublishedAscIdDesc();
}
