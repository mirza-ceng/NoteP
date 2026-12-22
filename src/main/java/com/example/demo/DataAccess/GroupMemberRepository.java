package com.example.demo.DataAccess;

import com.example.demo.Entities.GroupMember;
import com.example.demo.Entities.GroupRole;
import java.util.Collection;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

/**
 * Grup üyelikleri ve rol bazlı yetkilendirme sorguları için JPA Repository.
 */
public interface GroupMemberRepository extends JpaRepository<GroupMember, Long> {

    Optional<GroupMember> findByGroupIdAndUserId(Long groupId, Long userId);

    Optional<GroupMember> findByGroupIdAndUserEMail(Long groupId, String eMail);

    boolean existsByGroupIdAndUserId(Long groupId, Long userId);

    boolean existsByGroupIdAndUserEMail(Long groupId, String eMail);

    boolean existsByGroupIdAndUserEMailAndRoleIn(Long groupId, String eMail, Collection<GroupRole> roles);

    long countByGroupId(Long groupId);

    void deleteByGroupIdAndUserId(Long groupId, Long userId);
}
