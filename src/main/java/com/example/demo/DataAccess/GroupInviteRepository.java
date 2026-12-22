package com.example.demo.DataAccess;

import com.example.demo.Entities.GroupInvite;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

/**
 * Grup davet / QR token sorguları için JPA Repository.
 */
public interface GroupInviteRepository extends JpaRepository<GroupInvite, Long> {

    Optional<GroupInvite> findByToken(String token);

    Optional<GroupInvite> findByIdAndGroupId(Long id, Long groupId);

    List<GroupInvite> findByGroupIdAndRevokedFalseAndExpiresAtAfterOrderByCreatedAtDesc(Long groupId, LocalDateTime now);
}
