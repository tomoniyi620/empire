package com.empire.investments.portal;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;

public interface PortalMessageRepository extends JpaRepository<PortalMessage, Long> {
    List<PortalMessage> findByThreadUsernameOrderByCreatedAtAscIdAsc(String threadUsername);

    List<PortalMessage> findByPartyRoleInOrderByCreatedAtDescIdDesc(Collection<String> roles);

    long countByThreadUsernameAndFromStaffTrueAndReadAtIsNull(String threadUsername);
}
