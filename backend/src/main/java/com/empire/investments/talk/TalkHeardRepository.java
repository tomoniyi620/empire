package com.empire.investments.talk;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.transaction.annotation.Transactional;

import java.util.Collection;
import java.util.List;

public interface TalkHeardRepository extends JpaRepository<TalkHeard, Long> {
    List<TalkHeard> findByClipIdIn(Collection<Long> clipIds);
    List<TalkHeard> findByUsernameAndClipIdIn(String username, Collection<Long> clipIds);
    boolean existsByClipIdAndUsername(Long clipId, String username);
    @Transactional
    void deleteByClipIdIn(Collection<Long> clipIds);
}
