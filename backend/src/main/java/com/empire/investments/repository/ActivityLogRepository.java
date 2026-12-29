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

    /** A login is deleted: its history stays, marked with its username. */
    @org.springframework.data.jpa.repository.Modifying
    @org.springframework.data.jpa.repository.Query("update ActivityLog a set a.details = concat('[', :name, '] ', coalesce(a.details, '')), a.user = null where a.user = :u")
    int detach(@org.springframework.data.repository.query.Param("u") User u, @org.springframework.data.repository.query.Param("name") String name);
}
