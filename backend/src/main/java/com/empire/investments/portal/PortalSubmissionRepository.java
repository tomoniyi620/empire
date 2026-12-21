package com.empire.investments.portal;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface PortalSubmissionRepository extends JpaRepository<PortalSubmission, Long> {
    List<PortalSubmission> findByOwnerUsernameOrderByCreatedAtDesc(String owner);

    Optional<PortalSubmission> findFirstByOwnerUsernameAndTypeAndRefKeyOrderByCreatedAtDesc(
            String owner, PortalSubmission.Type type, String refKey);

    List<PortalSubmission> findByTypeInOrderBySubmittedAtDesc(Collection<PortalSubmission.Type> types);

    List<PortalSubmission> findByTypeAndRefKey(PortalSubmission.Type type, String refKey);
}
