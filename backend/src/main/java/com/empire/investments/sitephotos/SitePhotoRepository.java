package com.empire.investments.sitephotos;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface SitePhotoRepository extends JpaRepository<SitePhoto, Long> {
    List<SitePhoto> findByWoNoIgnoreCaseOrderByAtAsc(String woNo);
}
