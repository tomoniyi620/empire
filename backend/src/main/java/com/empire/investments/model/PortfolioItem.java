package com.empire.investments.model;

import com.empire.investments.config.StringListConverter;
import jakarta.persistence.*;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

@Data
@NoArgsConstructor
@Entity
@Table(name = "portfolio_items")
public class PortfolioItem {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 200)
    private String title;

    @Column(columnDefinition = "TEXT")
    private String description;

    @Column(name = "before_image", length = 500)
    private String beforeImage;

    @Column(name = "after_image", length = 500)
    private String afterImage;

    @Convert(converter = StringListConverter.class)
    @Column(name = "before_images", columnDefinition = "TEXT")
    private List<String> beforeImages = new ArrayList<>();

    @Convert(converter = StringListConverter.class)
    @Column(name = "after_images", columnDefinition = "TEXT")
    private List<String> afterImages = new ArrayList<>();

    @Column(length = 100)
    private String category;

    @Column(name = "order_index")
    private Integer orderIndex = 0;

    @Column(nullable = false)
    private boolean visible = true;

    @Column(name = "location", length = 200)
    private String location;

    @Column(name = "project_value", length = 100)
    private String projectValue;

    @Column(name = "completion_date", length = 50)
    private String completionDate;

    @Column(name = "created_by")
    private Long createdBy;

    @CreationTimestamp
    @Column(name = "created_at", updatable = false)
    private LocalDateTime createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at")
    private LocalDateTime updatedAt;
}
