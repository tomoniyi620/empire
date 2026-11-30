package com.empire.investments.repository;

import com.empire.investments.model.PortfolioItem;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface PortfolioItemRepository extends JpaRepository<PortfolioItem, Long> {
    List<PortfolioItem> findByVisibleTrueOrderByOrderIndexAsc();
    List<PortfolioItem> findByCategoryAndVisibleTrueOrderByOrderIndexAsc(String category);
    List<PortfolioItem> findAllByOrderByOrderIndexAsc();
}
