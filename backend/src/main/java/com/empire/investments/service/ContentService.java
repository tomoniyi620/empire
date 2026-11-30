package com.empire.investments.service;

import com.empire.investments.dto.ContentDto;
import com.empire.investments.model.ActivityLog;
import com.empire.investments.model.SiteContent;
import com.empire.investments.model.User;
import com.empire.investments.repository.SiteContentRepository;
import com.empire.investments.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class ContentService {

    private final SiteContentRepository contentRepository;
    private final UserRepository userRepository;
    private final ActivityLogService activityLogService;

    public Map<String, String> getSection(String section) {
        return contentRepository.findBySection(section).stream()
                .collect(Collectors.toMap(SiteContent::getContentKey, c -> c.getValue() == null ? "" : c.getValue()));
    }

    public List<SiteContent> getAll() {
        return contentRepository.findAllByOrderBySectionAscContentKeyAsc();
    }

    @Transactional
    public SiteContent upsert(ContentDto dto, String username) {
        User user = userRepository.findByUsername(username).orElseThrow();
        SiteContent content = contentRepository
                .findBySectionAndContentKey(dto.getSection(), dto.getContentKey())
                .orElseGet(SiteContent::new);

        content.setSection(dto.getSection());
        content.setContentKey(dto.getContentKey());
        content.setValue(dto.getValue());
        content.setLabel(dto.getLabel());
        if (dto.getContentType() != null) content.setContentType(dto.getContentType());
        content.setUpdatedBy(user.getId());

        SiteContent saved = contentRepository.save(content);
        activityLogService.log(user, ActivityLog.ActionType.CONTENT_UPDATE,
                "Updated " + dto.getSection() + "." + dto.getContentKey(),
                "SiteContent", saved.getId(), null);
        return saved;
    }

    @Transactional
    public void delete(Long id, String username) {
        User user = userRepository.findByUsername(username).orElseThrow();
        SiteContent content = contentRepository.findById(id)
                .orElseThrow(() -> new RuntimeException("Content not found"));
        contentRepository.delete(content);
        activityLogService.log(user, ActivityLog.ActionType.CONTENT_DELETE,
                "Deleted content id=" + id, "SiteContent", id, null);
    }

    @Transactional
    public List<SiteContent> bulkUpsert(List<ContentDto> dtos, String username) {
        return dtos.stream().map(dto -> upsert(dto, username)).collect(Collectors.toList());
    }
}
