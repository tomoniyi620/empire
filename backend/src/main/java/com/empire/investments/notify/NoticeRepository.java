package com.empire.investments.notify;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.List;

public interface NoticeRepository extends JpaRepository<Notice, Long> {
    List<Notice> findTop50ByUsernameOrderByCreatedAtDescIdDesc(String username);

    long countByUsernameAndReadAtIsNull(String username);

    @Modifying
    @Query("update Notice n set n.readAt = :at where n.username = :u and n.readAt is null")
    int readAll(@Param("u") String username, @Param("at") LocalDateTime at);

    @Modifying
    @Query("delete from Notice n where n.createdAt < :before")
    int deleteOlderThan(@Param("before") LocalDateTime before);
}
