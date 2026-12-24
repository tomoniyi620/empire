package com.empire.investments.assistant;

import org.springframework.data.jpa.repository.JpaRepository;

import java.time.LocalDateTime;
import java.util.List;

public interface LabelReadRepository extends JpaRepository<LabelRead, Long> {
    List<LabelRead> findByAssessmentIdIgnoreCaseOrderByAtDesc(String assessmentId);
    List<LabelRead> findByAtBetweenOrderByAtDesc(LocalDateTime from, LocalDateTime to);
    List<LabelRead> findByStorageKeyIsNotNullAndAtBefore(LocalDateTime before);
    List<LabelRead> findByUsernameAndAtBetweenOrderByAtDesc(String username, LocalDateTime from, LocalDateTime to);
}
