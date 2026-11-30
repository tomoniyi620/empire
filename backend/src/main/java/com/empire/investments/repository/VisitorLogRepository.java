package com.empire.investments.repository;

import com.empire.investments.model.VisitorLog;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.List;

@Repository
public interface VisitorLogRepository extends JpaRepository<VisitorLog, Long> {

    long countByVisitedAtAfter(LocalDateTime since);

    @Query("SELECT v.country, v.countryCode, COUNT(v) as visits FROM VisitorLog v " +
           "WHERE v.visitedAt >= :since GROUP BY v.country, v.countryCode ORDER BY visits DESC")
    List<Object[]> countVisitsByCountry(@Param("since") LocalDateTime since);

    @Query("SELECT v.latitude, v.longitude, v.city, v.country, COUNT(v) as visits " +
           "FROM VisitorLog v WHERE v.latitude IS NOT NULL AND v.longitude IS NOT NULL " +
           "AND v.visitedAt >= :since GROUP BY v.latitude, v.longitude, v.city, v.country")
    List<Object[]> getMapData(@Param("since") LocalDateTime since);

    @Query("SELECT DATE(v.visitedAt) as date, COUNT(v) as visits FROM VisitorLog v " +
           "WHERE v.visitedAt >= :since GROUP BY DATE(v.visitedAt) ORDER BY date ASC")
    List<Object[]> getDailyVisits(@Param("since") LocalDateTime since);

    @Query("SELECT v.pagePath, COUNT(v) as visits FROM VisitorLog v " +
           "WHERE v.visitedAt >= :since GROUP BY v.pagePath ORDER BY visits DESC")
    List<Object[]> getTopPages(@Param("since") LocalDateTime since);

    @Query("SELECT HOUR(v.visitedAt) as hour, COUNT(v) as visits FROM VisitorLog v " +
           "WHERE v.visitedAt >= :since GROUP BY HOUR(v.visitedAt) ORDER BY hour ASC")
    List<Object[]> getVisitsByHour(@Param("since") LocalDateTime since);
}
