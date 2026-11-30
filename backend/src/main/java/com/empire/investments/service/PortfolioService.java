package com.empire.investments.service;

import com.empire.investments.dto.PortfolioDto;
import com.empire.investments.model.ActivityLog;
import com.empire.investments.model.PortfolioItem;
import com.empire.investments.model.User;
import com.empire.investments.repository.PortfolioItemRepository;
import com.empire.investments.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
@RequiredArgsConstructor
public class PortfolioService {

    private final PortfolioItemRepository portfolioRepository;
    private final UserRepository userRepository;
    private final ActivityLogService activityLogService;

    public List<PortfolioItem> getPublicItems() {
        return portfolioRepository.findByVisibleTrueOrderByOrderIndexAsc()
                .stream().map(this::normalize).toList();
    }

    public List<PortfolioItem> getAllItems() {
        return portfolioRepository.findAllByOrderByOrderIndexAsc()
                .stream().map(this::normalize).toList();
    }

    public PortfolioItem getById(Long id) {
        return normalize(portfolioRepository.findById(id)
                .orElseThrow(() -> new RuntimeException("Portfolio item not found: " + id)));
    }

    /** Back-fills beforeImages/afterImages from legacy single-image fields when the lists are empty. */
    private PortfolioItem normalize(PortfolioItem item) {
        if ((item.getBeforeImages() == null || item.getBeforeImages().isEmpty())
                && item.getBeforeImage() != null && !item.getBeforeImage().isBlank()) {
            item.setBeforeImages(List.of(item.getBeforeImage()));
        }
        if ((item.getAfterImages() == null || item.getAfterImages().isEmpty())
                && item.getAfterImage() != null && !item.getAfterImage().isBlank()) {
            item.setAfterImages(List.of(item.getAfterImage()));
        }
        return item;
    }

    @Transactional
    public PortfolioItem create(PortfolioDto dto, String username) {
        User user = userRepository.findByUsername(username).orElseThrow();
        PortfolioItem item = mapFromDto(dto, new PortfolioItem());
        item.setCreatedBy(user.getId());
        PortfolioItem saved = portfolioRepository.save(item);
        activityLogService.log(user, ActivityLog.ActionType.PORTFOLIO_CREATE,
                "Created portfolio item: " + dto.getTitle(), "PortfolioItem", saved.getId(), null);
        return saved;
    }

    @Transactional
    public PortfolioItem update(Long id, PortfolioDto dto, String username) {
        User user = userRepository.findByUsername(username).orElseThrow();
        PortfolioItem item = getById(id);
        mapFromDto(dto, item);
        PortfolioItem saved = portfolioRepository.save(item);
        activityLogService.log(user, ActivityLog.ActionType.PORTFOLIO_UPDATE,
                "Updated portfolio item: " + dto.getTitle(), "PortfolioItem", id, null);
        return saved;
    }

    @Transactional
    public void delete(Long id, String username) {
        User user = userRepository.findByUsername(username).orElseThrow();
        PortfolioItem item = getById(id);
        portfolioRepository.delete(item);
        activityLogService.log(user, ActivityLog.ActionType.PORTFOLIO_DELETE,
                "Deleted portfolio item id=" + id, "PortfolioItem", id, null);
    }

    private PortfolioItem mapFromDto(PortfolioDto dto, PortfolioItem item) {
        item.setTitle(dto.getTitle());
        item.setDescription(dto.getDescription());
        List<String> before = dto.getBeforeImages() != null ? dto.getBeforeImages() : List.of();
        List<String> after  = dto.getAfterImages()  != null ? dto.getAfterImages()  : List.of();
        item.setBeforeImages(before);
        item.setAfterImages(after);
        item.setBeforeImage(before.isEmpty() ? null : before.get(0));
        item.setAfterImage(after.isEmpty()   ? null : after.get(0));
        item.setCategory(dto.getCategory());
        item.setOrderIndex(dto.getOrderIndex() != null ? dto.getOrderIndex() : 0);
        item.setVisible(dto.isVisible());
        item.setLocation(dto.getLocation());
        item.setProjectValue(dto.getProjectValue());
        item.setCompletionDate(dto.getCompletionDate());
        return item;
    }
}
