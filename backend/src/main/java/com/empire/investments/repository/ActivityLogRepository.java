package com.empire.investments.repository;

import com.empire.investments.model.ActivityLog;
import com.empire.investments.model.User;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.List;

@Repository
public interface ActivityLogRepository extends JpaRepository<ActivityLog, Long> {
    Page<ActivityLog> findAllByOrderByCreatedAtDesc(Pageable pageable);
    Page<ActivityLog> findByUserOrderByCreatedAtDesc(User user, Pageable pageable);
    List<ActivityLog> findByUserAndCreatedAtAfterOrderByCreatedAtDesc(User user, LocalDateTime since);
    long countByCreatedAtAfter(LocalDateTime since);
}
