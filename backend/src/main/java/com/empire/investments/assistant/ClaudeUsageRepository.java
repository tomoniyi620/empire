package com.empire.investments.assistant;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;

public interface ClaudeUsageRepository extends JpaRepository<ClaudeUsage, Long> {
    @Query("select coalesce(sum(u.costUsd), 0) from ClaudeUsage u where u.at >= :from")
    double costSince(@Param("from") LocalDateTime from);

    @Query("select count(u) from ClaudeUsage u where u.at >= :from")
    long callsSince(@Param("from") LocalDateTime from);

    @Query("select coalesce(sum(u.costUsd), 0) from ClaudeUsage u where u.at >= :from and u.username = :username")
    double costSinceFor(@Param("username") String username, @Param("from") LocalDateTime from);

    @Query("select count(u) from ClaudeUsage u where u.at >= :from and u.username = :username")
    long callsSinceFor(@Param("username") String username, @Param("from") LocalDateTime from);
}
