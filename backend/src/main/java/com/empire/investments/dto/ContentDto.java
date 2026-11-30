package com.empire.investments.dto;

import com.empire.investments.model.SiteContent;
import jakarta.validation.constraints.NotBlank;
import lombok.Data;

@Data
public class ContentDto {
    private Long id;

    @NotBlank
    private String section;

    @NotBlank
    private String contentKey;

    private String value;
    private String label;
    private SiteContent.ContentType contentType;
}
