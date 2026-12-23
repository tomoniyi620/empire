package com.empire.investments.training;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface VideoWatchRepository extends JpaRepository<VideoWatch, Long> {
    Optional<VideoWatch> findByUsernameAndVideoKey(String username, String videoKey);
    List<VideoWatch> findByUsername(String username);
}
