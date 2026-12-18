package com.example.demo.DataAccess;

import com.example.demo.Entities.Page;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/**
 * Spring Data JPA Repository for Page entities (supports ManyToMany group sharing).
 */
public interface PageRepository extends JpaRepository<Page, Long> {

    Optional<Page> findByIdAndUserIdAndGroupsId(Long id, Long userId, Long groupId);

    Optional<Page> findByIdAndGroupsId(Long id, Long groupId);

    Optional<Page> findByIdAndUserId(Long id, Long userId);

    List<Page> findByUserId(Long userId);

    List<Page> findByGroupsId(Long groupId);

    boolean existsByIdAndUserEMail(Long id, String eMail);

    List<Page> findByUserIdAndGroupsId(Long userId, Long groupId);

    @Query("SELECT DISTINCT p FROM Page p LEFT JOIN p.groups g LEFT JOIN g.memberships gm "
            + "WHERE p.id = :pageId AND (p.user.id = :userId OR gm.user.id = :userId)")
    Optional<Page> findByIdAndUserOrGroupMember(@Param("pageId") Long pageId, @Param("userId") Long userId);

    @Query("SELECT DISTINCT p FROM Page p "
            + "LEFT JOIN FETCH p.attachments "
            + "LEFT JOIN p.groups g "
            + "LEFT JOIN g.memberships gm "
            + "WHERE p.id IN :pageIds AND (p.user.id = :userId OR gm.user.id = :userId)")
    List<Page> findAllAuthorizedWithAttachments(@Param("pageIds") Collection<Long> pageIds, @Param("userId") Long userId);

    @Query("SELECT p FROM Page p JOIN FETCH p.user WHERE p.id = :pageId")
    Optional<Page> findByIdWithOwner(@Param("pageId") Long pageId);
}
