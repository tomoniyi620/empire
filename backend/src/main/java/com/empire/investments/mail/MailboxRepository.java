package com.empire.investments.mail;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface MailboxRepository extends JpaRepository<Mailbox, Long> {
    Optional<Mailbox> findByAddressIgnoreCase(String address);
    List<Mailbox> findAllByOrderByAddressAsc();
}
