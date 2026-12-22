package com.example.demo;

import com.example.demo.AuthenticationElements.SecurityContextUtil;
import com.example.demo.Bussiness.GroupService;
import com.example.demo.Bussiness.IStorageService;
import com.example.demo.Bussiness.PageService;
import com.example.demo.DTOs.AttachmentMapper;
import com.example.demo.DTOs.GroupMapper;
import com.example.demo.DTOs.GroupPasswordUpdateRequest;
import com.example.demo.DTOs.GroupRequest;
import com.example.demo.DTOs.GroupResponse;
import com.example.demo.DTOs.JoinRequest;
import com.example.demo.DTOs.PageMapper;
import com.example.demo.DTOs.PageResponse;
import com.example.demo.DTOs.UserMapper;
import com.example.demo.DataAccess.AttachmentRepository;
import com.example.demo.DataAccess.GroupRepository;
import com.example.demo.DataAccess.PageRepository;
import com.example.demo.Entities.Group;
import com.example.demo.Entities.GroupRole;
import com.example.demo.Entities.Page;
import com.example.demo.Entities.User;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class GroupAndPageRelationTest {

    @Mock
    private GroupRepository groupRepository;
    @Mock
    private PageRepository pageRepository;
    @Mock
    private AttachmentRepository attachmentRepository;
    @Mock
    private IStorageService storageService;
    @Mock
    private SecurityContextUtil securityContextUtil;
    @Mock
    private ApplicationEventPublisher eventPublisher;

    @Test
    void createGroupAssignsCreatorAsOwnerAndMember() {
        BCryptPasswordEncoder encoder = new BCryptPasswordEncoder();
        UserMapper userMapper = new UserMapper();
        AttachmentMapper attachmentMapper = new AttachmentMapper();
        PageMapper pageMapper = new PageMapper(attachmentMapper);
        GroupMapper groupMapper = new GroupMapper(pageMapper, userMapper);

        GroupService groupService = new GroupService(
                groupRepository, encoder, pageRepository, userMapper, pageMapper,
                groupMapper, securityContextUtil, eventPublisher);

        User creator = new User("Mirza", "German", "mirza@test.com", "pw");
        creator.setId(9L);

        when(groupRepository.findByName("ProjeEkibi")).thenReturn(Optional.empty());
        when(securityContextUtil.getAuthenticatedUser()).thenReturn(creator);

        GroupRequest req = new GroupRequest("ProjeEkibi", "123456");

        groupService.createGroup(req);

        ArgumentCaptor<Group> captor = ArgumentCaptor.forClass(Group.class);
        verify(groupRepository).save(captor.capture());
        Group saved = captor.getValue();
        saved.setId(77L);

        assertEquals(creator, saved.getOwner(), "Grubu oluşturan kullanıcı owner olarak atanmalı");
        assertEquals(1, saved.getMemberships().size());
        assertEquals(GroupRole.OWNER, saved.getMemberships().get(0).getRole());

        GroupResponse dto = groupMapper.toResponse(saved);
        assertEquals(9L, dto.getOwnerId());
        assertEquals("Mirza", dto.getOwnerName());
        assertEquals(1, dto.getMembers().size());
        assertEquals(GroupRole.OWNER, dto.getMembers().get(0).getRole());
    }

    @Test
    void joinAndLeaveGroupPersistSafelyByUserId() {
        BCryptPasswordEncoder encoder = new BCryptPasswordEncoder();
        UserMapper userMapper = new UserMapper();
        AttachmentMapper attachmentMapper = new AttachmentMapper();
        PageMapper pageMapper = new PageMapper(attachmentMapper);
        GroupMapper groupMapper = new GroupMapper(pageMapper, userMapper);

        GroupService groupService = new GroupService(
                groupRepository, encoder, pageRepository, userMapper, pageMapper,
                groupMapper, securityContextUtil, eventPublisher);

        User user = new User("Ali", "Yilmaz", "ali@test.com", "pw");
        user.setId(5L);
        Group group = new Group("Backend", encoder.encode("secret123"));
        group.setId(10L);

        when(securityContextUtil.getAuthenticatedUser()).thenReturn(user);
        when(groupRepository.findByName("Backend")).thenReturn(Optional.of(group));

        JoinRequest joinReq = new JoinRequest();
        joinReq.setGroupName("Backend");
        joinReq.setPassword("secret123");

        groupService.joinGroup(joinReq);
        assertEquals(1, group.getMemberships().size());
        assertEquals(GroupRole.MEMBER, group.getMemberships().get(0).getRole());
        verify(groupRepository, times(1)).save(group);

        when(groupRepository.findById(10L)).thenReturn(Optional.of(group));
        groupService.leaveFromGroup(10L);
        assertTrue(group.getMemberships().isEmpty());
        verify(groupRepository, times(2)).save(group);
    }

    @Test
    void pageCanBelongToMultipleGroupsSimultaneouslyAndBeRemovedSelectively() {
        AttachmentMapper attachmentMapper = new AttachmentMapper();
        PageMapper pageMapper = new PageMapper(attachmentMapper);
        PageService pageService = new PageService(
                pageRepository, securityContextUtil, pageMapper, groupRepository,
                storageService, attachmentMapper, attachmentRepository, eventPublisher);

        User owner = new User("Ali", "Yilmaz", "ali@test.com", "pw");
        owner.setId(1L);

        Group groupA = new Group("SinifGrubu", "pw");
        groupA.setId(10L);
        Group groupB = new Group("ProjeGrubu", "pw");
        groupB.setId(20L);

        Page page = new Page("Ortak Not", "İçerik");
        page.setId(50L);
        page.setUser(owner);

        when(pageRepository.findById(50L)).thenReturn(Optional.of(page));
        when(groupRepository.findById(10L)).thenReturn(Optional.of(groupA));
        when(groupRepository.findById(20L)).thenReturn(Optional.of(groupB));

        pageService.addToGroup(50L, 10L);
        pageService.addToGroup(50L, 20L);

        assertEquals(2, page.getGroups().size(), "Bir not aynı anda birden fazla gruba ait olabilmeli");
        PageResponse mapped = pageMapper.toResponse(page);
        assertEquals(List.of(10L, 20L), mapped.getGroupIds());

        // Remove only from groupA (10L); groupB (20L) must remain
        pageService.removeFromGroup(50L, 10L);
        assertEquals(1, page.getGroups().size());
        assertEquals(20L, page.getGroups().get(0).getId());

        // Remove from all remaining groups
        pageService.removeFromGroup(50L);
        assertTrue(page.getGroups().isEmpty());
    }

    @Test
    void updateGroupPasswordHashesAndSavesNewPassword() {
        BCryptPasswordEncoder encoder = new BCryptPasswordEncoder();
        UserMapper userMapper = new UserMapper();
        AttachmentMapper attachmentMapper = new AttachmentMapper();
        PageMapper pageMapper = new PageMapper(attachmentMapper);
        GroupMapper groupMapper = new GroupMapper(pageMapper, userMapper);

        GroupService groupService = new GroupService(
                groupRepository, encoder, pageRepository, userMapper, pageMapper,
                groupMapper, securityContextUtil, eventPublisher);

        Group group = new Group("Backend", encoder.encode("eskiSifre"));
        group.setId(15L);
        when(groupRepository.findById(15L)).thenReturn(Optional.of(group));

        groupService.updateGroupPassword(15L, new GroupPasswordUpdateRequest("yeniSifre2026"));

        assertTrue(encoder.matches("yeniSifre2026", group.getPassword()));
        assertFalse(encoder.matches("eskiSifre", group.getPassword()));
        verify(groupRepository).save(group);
    }
}
