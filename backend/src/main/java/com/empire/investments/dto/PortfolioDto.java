package com.empire.investments.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;

import java.util.ArrayList;
import java.util.List;

@Data
public class PortfolioDto {
    private Long id;

    @NotBlank
    private String title;

    private String description;
    private List<String> beforeImages = new ArrayList<>();
    private List<String> afterImages = new ArrayList<>();
    private String category;
    private Integer orderIndex;
    private boolean visible;
    private String location;
    private String projectValue;
    private String completionDate;
}
