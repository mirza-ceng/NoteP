/*
 * Click nbfs://nbhost/SystemFileSystem/Templates/Licenses/license-default.txt to change this license
 * Click nbfs://nbhost/SystemFileSystem/Templates/Classes/Class.java to edit this template
 */
package com.example.demo.DataAccess;

import com.example.demo.Entities.Page;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/**
 *
 * @author 2005m
 */
public interface PageRepository extends JpaRepository<Page, Long> {

    Optional<Page> findByIdAndUserIdAndGroupId(Long id, Long userId, Long groupId);
    Optional<Page> findByIdAndGroupId(Long id,Long groupId);
    Optional<Page> findByIdAndUserId(Long id, Long userId);

    List<Page> findByUserId(Long userId);

    List<Page> findByGroupId(Long groupId);

    boolean existsByIdAndUserEMail(Long id, String eMail);

    List<Page> findByUserIdAndGroupId(Long userId, Long groupId);

    @Query("SELECT p FROM Page p LEFT JOIN p.group g LEFT JOIN g.members m "
            + "WHERE p.id = :pageId AND (p.user.id = :userId OR m.id = :userId)")
    Optional<Page> findByIdAndUserOrGroupMember(@Param("pageId") Long pageId, @Param("userId") Long userId);

    @Query("SELECT DISTINCT p FROM Page p "
            + "LEFT JOIN FETCH p.attachments "
            + "LEFT JOIN p.group g "
            + "LEFT JOIN g.members m "
            + "WHERE p.id IN :pageIds AND (p.user.id = :userId OR m.id = :userId)")
    List<Page> findAllAuthorizedWithAttachments(@Param("pageIds") Collection<Long> pageIds, @Param("userId") Long userId);

    @Query("SELECT p FROM Page p JOIN FETCH p.user LEFT JOIN FETCH p.group WHERE p.id = :pageId")
    Optional<Page> findByIdWithOwnerAndGroup(@Param("pageId") Long pageId);
}
