package com.memecreator.site;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface TemplatePageRepository extends JpaRepository<TemplatePage, TemplatePage.Key> {

    List<TemplatePage> findByLang(String lang);
}
