package com.memecreator.site;

/**
 * A template as the public site shows it.
 *
 * @param id       MemeTemplate.id (the meme generator's ?template= value)
 * @param slug     its address: /meme-templates/&lt;slug&gt;
 * @param imageUrl the blank template, public
 * @param usage    how the format works (template-layouts.yml), English; may be empty
 * @param rank     position in Imgflip's latest top 100, 0 = not ranked
 */
public record PublicTemplate(String id, String name, String slug, String imageUrl, String usage, int rank) {
}
