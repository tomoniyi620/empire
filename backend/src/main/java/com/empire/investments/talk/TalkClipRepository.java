package com.empire.investments.talk;

import org.springframework.data.jpa.repository.JpaRepository;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;

public interface TalkClipRepository extends JpaRepository<TalkClip, Long> {
    List<TalkClip> findTop60ByChannelOrderByIdDesc(String channel);
    List<TalkClip> findByChannelAndIdGreaterThanOrderByIdAsc(String channel, Long id);
    List<TalkClip> findByChannelIn(Collection<String> channels);
    List<TalkClip> findByChannelStartingWith(String prefix);
    List<TalkClip> findByCreatedAtBefore(LocalDateTime t);
    List<TalkClip> findByCreatedAtBetweenOrderByIdDesc(LocalDateTime from, LocalDateTime to);
    List<TalkClip> findByKeptTrueOrderByIdDesc();
}
