package com.empire.investments.audit;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.List;

public interface AuditRepository extends JpaRepository<AuditEntry, Long> {

    /** Newest first; every filter is optional. q is already lower-case and wrapped in %...%. */
    @Query("select a from AuditEntry a where (:user is null or a.username = :user)"
            + " and (:q is null or lower(a.action) like :q or lower(a.target) like :q or lower(a.details) like :q or lower(a.path) like :q)"
            + " and (:from is null or a.at >= :from) and (:to is null or a.at < :to)"
            + " order by a.at desc, a.id desc")
    Page<AuditEntry> search(@Param("user") String user, @Param("q") String q,
                            @Param("from") LocalDateTime from, @Param("to") LocalDateTime to, Pageable pageable);

    /**
     * Data changes only (rows added, changed or deleted on the given tabs, settings and month closing), newest first,
     * for the Accounts and Audit department. The record ("Sales SL-0001") starts with the tab name.
     */
    @Query("select a from AuditEntry a where (:user is null or a.username = :user)"
            + " and (:q is null or lower(a.action) like :q or lower(a.target) like :q or lower(a.details) like :q)"
            + " and (:from is null or a.at >= :from) and (:to is null or a.at < :to)"
            + " and (a.action = 'Changed settings' or a.action like '%the books'"
            + " or ((a.action like 'Added a row to %' or a.action like 'Changed a row in %' or a.action like 'Deleted a row from %')"
            + " and substring(a.target, 1, locate(' ', concat(a.target, ' ')) - 1) in :sheets))"
            + " order by a.at desc, a.id desc")
    Page<AuditEntry> dataChanges(@Param("user") String user, @Param("q") String q, @Param("from") LocalDateTime from,
                                 @Param("to") LocalDateTime to, @Param("sheets") java.util.Collection<String> sheets, Pageable pageable);

    /** Everything since a time, oldest first (for the staff check-in). */
    List<AuditEntry> findByAtGreaterThanEqualOrderByAtAsc(LocalDateTime from);

    default List<AuditEntry> findByAtGreaterThanEqual(LocalDateTime from) { return findByAtGreaterThanEqualOrderByAtAsc(from); }

    @Query("select distinct a.username from AuditEntry a where a.username is not null order by a.username")
    List<String> usernames();
}
