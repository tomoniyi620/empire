package com.empire.investments.marketing;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface MarketingMaterialRepository extends JpaRepository<MarketingMaterial, Long> {
    List<MarketingMaterial> findAllByOrderByCreatedAtDesc();

    List<MarketingMaterial> findByAudienceInOrderByCreatedAtDesc(List<String> audiences);
}
