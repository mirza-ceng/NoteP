/*
 * Click nbfs://nbhost/SystemFileSystem/Templates/Licenses/license-default.txt to change this license
 * Click nbfs://nbhost/SystemFileSystem/Templates/Classes/Class.java to edit this template
 */
package com.example.demo.Bussiness;

import com.example.demo.AuthenticationElements.SecurityContextUtil;
import com.example.demo.DTOs.GroupMapper;
import com.example.demo.DTOs.GroupPasswordUpdateRequest;
import com.example.demo.DTOs.GroupRequest;
import com.example.demo.DTOs.GroupResponse;
import com.example.demo.DTOs.GroupRoleUpdateRequest;
import com.example.demo.DTOs.JoinRequest;
import com.example.demo.DTOs.PageMapper;
import com.example.demo.DTOs.PageRequest;
import com.example.demo.DTOs.PageResponse;
import com.example.demo.DTOs.UserMapper;
import com.example.demo.DataAccess.GroupRepository;
import com.example.demo.DataAccess.PageRepository;
import com.example.demo.Entities.Attachment;
import com.example.demo.Entities.Group;
import com.example.demo.Entities.GroupMember;
import com.example.demo.Entities.GroupRole;
import com.example.demo.Entities.Page;
import com.example.demo.Entities.User;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;
import com.example.demo.ExceptionHandling.ResourceNotFoundException;
import com.example.demo.Rag.PageIndexEvent;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 *
 * @author 2005m
 */
@Service
public class GroupService {

    private final BCryptPasswordEncoder passwordEncoder;
    private final PageRepository pageRepository;
    private final GroupRepository groupRepository;
    private final UserMapper userMapper;
    private final PageMapper pageMapper;
    private final GroupMapper groupMapper;
    private final SecurityContextUtil securityContextUtil;
    private final ApplicationEventPublisher eventPublisher;

    public GroupService(GroupRepository groupRepository,
            BCryptPasswordEncoder passwordEncoder,
            PageRepository pageRepository,
            UserMapper userMapper,
            PageMapper pageMapper,
            GroupMapper groupMapper,
            SecurityContextUtil securityContextUtil,
            ApplicationEventPublisher eventPublisher) {
        this.groupRepository = groupRepository;
        this.pageRepository = pageRepository;
        this.pageMapper = pageMapper;
        this.userMapper = userMapper;
        this.groupMapper = groupMapper;
        this.passwordEncoder = passwordEncoder;
        this.securityContextUtil = securityContextUtil;
        this.eventPublisher = eventPublisher;
    }

    @Transactional
    public void createGroup(GroupRequest groupRequest) {
        if (groupRepository.findByName(groupRequest.getName()).isPresent()) {
            throw new RuntimeException("Grup ismi kullanılmış!");

        }

        Group newGroup = groupMapper.toEntity(groupRequest);
        if (groupRequest.getPassword() != null) {
            newGroup.setPassword(passwordEncoder.encode(groupRequest.getPassword()));
        }

        if (newGroup.getMemberships() == null) {
            newGroup.setMemberships(new ArrayList<>());
        }

        User creator = securityContextUtil.getAuthenticatedUser();
        newGroup.setOwner(creator);
        newGroup.addMember(creator, GroupRole.OWNER);
        groupRepository.save(newGroup);

    }

    @Transactional(readOnly = true)
    public List<GroupResponse> getMyGroups() {// use for just show groups!

        List<Group> groups = groupRepository.findByMembershipsUserId(securityContextUtil.getAuthenticatedUser().getId());

        return groupMapper.toResponseList(groups);

    }

    @PreAuthorize("@appSecurity.isGroupMember(#groupId, authentication.name)")
    @Transactional(readOnly = true)
    public GroupResponse getGroupById(Long groupId) {
        Group group = groupRepository.findById(groupId).orElseThrow(() -> new RuntimeException("Grup Bulunamadı!"));
        return groupMapper.toResponse(group);
    }

    @Transactional
    public void joinGroup(JoinRequest joinReq) {
        String groupName = joinReq.getGroupName();
        String password = joinReq.getPassword();
        Group group = groupRepository.findByName(groupName).orElseThrow(() -> new RuntimeException("Grup Bulunamadı!"));
        User u = securityContextUtil.getAuthenticatedUser();
        boolean alreadyMember = group.getMemberships().stream()
                .map(GroupMember::getUser)
                .anyMatch(m -> m == u || (m != null && m.getId() != null && m.getId().equals(u.getId())));
        if (alreadyMember) {
            throw new RuntimeException("KULLANICI ZATEN GRUBA UYE!");
        }
        if (passwordEncoder.matches(password, group.getPassword())) {
            group.addMember(u, GroupRole.MEMBER);
            groupRepository.save(group);
        } else {
            throw new RuntimeException("YANLIS SIFRE GIRDINIZ!");
        }

    }

    @PreAuthorize("@appSecurity.isGroupMember(#groupId, authentication.name)")
    @Transactional
    public void leaveFromGroup(Long groupId) {
        User u = securityContextUtil.getAuthenticatedUser();
        Group group = groupRepository.findById(groupId)
                .orElseThrow(() -> new ResourceNotFoundException("Grup Bulunamadı!"));

        GroupMember membership = group.findMemberByUserId(u.getId())
                .orElseThrow(() -> new ResourceNotFoundException("Üyelik kaydı bulunamadı!"));

        boolean isOwner = membership.getRole() == GroupRole.OWNER
                || (group.getOwner() != null && u.getId() != null && u.getId().equals(group.getOwner().getId()));

        if (isOwner) {
            if (group.getMemberships().size() > 1) {
                throw new IllegalArgumentException("Ayrılmadan önce kuruculuğu başka bir üyeye devretmelisiniz.");
            }
            groupRepository.delete(group);
            return;
        }

        group.removeMemberByUserId(u.getId());
        if (org.hibernate.Hibernate.isInitialized(u.getGroupMemberships()) && u.getGroupMemberships() != null) {
            u.getGroupMemberships().removeIf(m -> m.getGroup() == group
                    || (m.getGroup() != null && m.getGroup().getId() != null && m.getGroup().getId().equals(group.getId())));
        }
        groupRepository.save(group);
    }

    @PreAuthorize("@appSecurity.isGroupOwner(#groupId, authentication.name)")
    @Transactional
    public void updateMemberRole(Long groupId, Long targetUserId, GroupRoleUpdateRequest req) {
        if (req == null || req.getRole() == null) {
            throw new IllegalArgumentException("Rol alanı boş bırakılamaz!");
        }
        if (req.getRole() == GroupRole.OWNER) {
            throw new IllegalArgumentException("OWNER rolü bu uç noktadan atanamaz! Sahiplik devri için transfer-ownership kullanın.");
        }

        Group group = groupRepository.findById(groupId)
                .orElseThrow(() -> new ResourceNotFoundException("Grup Bulunamadı!"));
        User actor = securityContextUtil.getAuthenticatedUser();

        if (actor.getId() != null && actor.getId().equals(targetUserId)) {
            throw new IllegalArgumentException("Kurucu kendi rolünü değiştiremez! Önce kuruculuğu devredin.");
        }

        GroupMember targetMember = group.findMemberByUserId(targetUserId)
                .orElseThrow(() -> new ResourceNotFoundException("Kullanıcı bu grubun üyesi değil!"));

        if (targetMember.getRole() == GroupRole.OWNER) {
            throw new IllegalArgumentException("Kurucunun rolü değiştirilemez!");
        }

        targetMember.setRole(req.getRole());
        groupRepository.save(group);
    }

    @PreAuthorize("@appSecurity.hasGroupRole(#groupId, authentication.name, 'OWNER', 'ADMIN')")
    @Transactional
    public void kickMember(Long groupId, Long targetUserId) {
        Group group = groupRepository.findById(groupId)
                .orElseThrow(() -> new ResourceNotFoundException("Grup Bulunamadı!"));
        User actor = securityContextUtil.getAuthenticatedUser();

        if (actor.getId() != null && actor.getId().equals(targetUserId)) {
            throw new IllegalArgumentException("Kendinizi gruptan atamazsınız! Ayrılmak için gruptan ayrılma ucunu kullanın.");
        }

        GroupMember actorMember = group.findMemberByUserId(actor.getId())
                .orElseThrow(() -> new AccessDeniedException("Bu işlem için yetkiniz yok!"));

        if (actorMember.getRole() != GroupRole.OWNER && actorMember.getRole() != GroupRole.ADMIN) {
            throw new AccessDeniedException("Bu işlem için yetkiniz yok!");
        }

        GroupMember targetMember = group.findMemberByUserId(targetUserId)
                .orElseThrow(() -> new ResourceNotFoundException("Kullanıcı bu grubun üyesi değil!"));

        if (targetMember.getRole() == GroupRole.OWNER) {
            throw new AccessDeniedException("Grup kurucusu gruptan atılamaz!");
        }
        if (actorMember.getRole() == GroupRole.ADMIN && targetMember.getRole() == GroupRole.ADMIN) {
            throw new AccessDeniedException("Yönetici başka bir yöneticiyi gruptan atamaz!");
        }

        group.removeMemberByUserId(targetUserId);
        User targetUser = targetMember.getUser();
        if (targetUser != null && org.hibernate.Hibernate.isInitialized(targetUser.getGroupMemberships()) && targetUser.getGroupMemberships() != null) {
            targetUser.getGroupMemberships().removeIf(m -> m.getGroup() == group
                    || (m.getGroup() != null && m.getGroup().getId() != null && m.getGroup().getId().equals(group.getId())));
        }
        groupRepository.save(group);
    }

    @PreAuthorize("@appSecurity.isGroupOwner(#groupId, authentication.name)")
    @Transactional
    public void transferOwnership(Long groupId, Long newOwnerUserId) {
        Group group = groupRepository.findById(groupId)
                .orElseThrow(() -> new ResourceNotFoundException("Grup Bulunamadı!"));
        User actor = securityContextUtil.getAuthenticatedUser();

        if (actor.getId() != null && actor.getId().equals(newOwnerUserId)) {
            throw new IllegalArgumentException("Kuruculuk zaten sizde!");
        }

        GroupMember currentOwnerMember = group.findMemberByUserId(actor.getId())
                .orElseThrow(() -> new ResourceNotFoundException("Üyelik kaydı bulunamadı!"));
        GroupMember newOwnerMember = group.findMemberByUserId(newOwnerUserId)
                .orElseThrow(() -> new ResourceNotFoundException("Hedef kullanıcı bu grubun üyesi değil!"));

        currentOwnerMember.setRole(GroupRole.ADMIN);
        newOwnerMember.setRole(GroupRole.OWNER);
        group.setOwner(newOwnerMember.getUser());
        groupRepository.save(group);
    }

    @PreAuthorize("@appSecurity.isGroupOwner(#groupId, authentication.name)")
    @Transactional
    public void deleteGroup(Long groupId) {
        Group group = groupRepository.findById(groupId)
                .orElseThrow(() -> new ResourceNotFoundException("Grup Bulunamadı!"));
        groupRepository.delete(group);
    }

    @PreAuthorize("@appSecurity.isGroupOwner(#groupId, authentication.name)")
    @Transactional
    public void updateGroupPassword(Long groupId, GroupPasswordUpdateRequest req) {
        Group group = groupRepository.findById(groupId)
                .orElseThrow(() -> new ResourceNotFoundException("Grup Bulunamadı!"));
        group.setPassword(passwordEncoder.encode(req.getPassword()));
        groupRepository.save(group);
    }

    //PAGE 
    @PreAuthorize("@appSecurity.isGroupMember(#groupId, authentication.name)")
    @Transactional(readOnly = true)
    public List<PageResponse> getPages(Long groupId) {
        List<Page> pages = pageRepository.findByGroupsId(groupId);
        return pages.stream().map(pageMapper::toResponse).collect(Collectors.toList());
    }

    @PreAuthorize("@appSecurity.isGroupMember(#groupId, authentication.name) and @appSecurity.isPageOwner(#pageId, authentication.name)")
    @Transactional
    public void updatePageOfGroup(Long groupId, Long pageId, PageRequest pageReq) {

        Page originPage = pageRepository.findByIdAndGroupsId(pageId, groupId).orElseThrow(
                () -> new ResourceNotFoundException("Page not found!       "));

        pageMapper.updateEntityWithResponse(originPage, pageReq);

        pageRepository.save(originPage);
        eventPublisher.publishEvent(new PageIndexEvent(originPage.getId(), PageIndexEvent.Action.UPSERT));
    }

    @PreAuthorize("@appSecurity.hasGroupRole(#groupId, authentication.name, 'OWNER', 'ADMIN')")
    @Transactional
    public void removePageFromGroupByModerator(Long groupId, Long pageId) {
        Group group = groupRepository.findById(groupId)
                .orElseThrow(() -> new ResourceNotFoundException("Grup Bulunamadı!"));
        Page page = pageRepository.findByIdAndGroupsId(pageId, groupId)
                .orElseThrow(() -> new ResourceNotFoundException("Not bu grupta bulunamadı!"));

        page.removeGroup(group);
        pageRepository.save(page);
    }

    @PreAuthorize("@appSecurity.isGroupMember(#groupId, authentication.name)")
    @Transactional
    public PageResponse copyPageFromGroup(Long groupId, Long pageId) {
        Page sourcePage = pageRepository.findByIdAndGroupsId(pageId, groupId)
                .orElseThrow(() -> new ResourceNotFoundException("Not bu grupta bulunamadı!"));
        User currentUser = securityContextUtil.getAuthenticatedUser();

        Page copy = new Page(sourcePage.getTitle(), sourcePage.getContent());
        copy.setUser(currentUser);

        if (sourcePage.getAttachments() != null) {
            for (Attachment srcAttachment : sourcePage.getAttachments()) {
                Attachment attCopy = new Attachment(
                        srcAttachment.getFileName(),
                        srcAttachment.getFileUrl(),
                        srcAttachment.getFileType(),
                        srcAttachment.getFileSize()
                );
                copy.addAttachment(attCopy);
            }
        }

        Page savedCopy = pageRepository.save(copy);
        eventPublisher.publishEvent(new PageIndexEvent(savedCopy.getId(), PageIndexEvent.Action.UPSERT));
        return pageMapper.toResponse(savedCopy);
    }

}
