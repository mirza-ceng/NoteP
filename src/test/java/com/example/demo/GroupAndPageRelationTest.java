package com.example.demo;

import com.example.demo.AuthenticationElements.SecurityContextUtil;
import com.example.demo.Bussiness.GroupService;
import com.example.demo.Bussiness.IStorageService;
import com.example.demo.Bussiness.PageService;
import com.example.demo.DTOs.AttachmentMapper;
import com.example.demo.DTOs.GroupMapper;
import com.example.demo.DTOs.JoinRequest;
import com.example.demo.DTOs.PageMapper;
import com.example.demo.DTOs.UserMapper;
import com.example.demo.DataAccess.AttachmentRepository;
import com.example.demo.DataAccess.GroupRepository;
import com.example.demo.DataAccess.PageRepository;
import com.example.demo.Entities.Group;
import com.example.demo.Entities.Page;
import com.example.demo.Entities.User;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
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
        assertEquals(1, group.getMembers().size());
        verify(groupRepository, times(1)).save(group);

        when(groupRepository.findById(10L)).thenReturn(Optional.of(group));
        groupService.leaveFromGroup(10L);
        assertTrue(group.getMembers().isEmpty());
        verify(groupRepository, times(2)).save(group);
    }

    @Test
    void addToGroupDetachesPageFromPreviousGroupCollection() {
        AttachmentMapper attachmentMapper = new AttachmentMapper();
        PageMapper pageMapper = new PageMapper(attachmentMapper);
        PageService pageService = new PageService(
                pageRepository, securityContextUtil, pageMapper, groupRepository,
                storageService, attachmentMapper, attachmentRepository, eventPublisher);

        Group oldGroup = new Group("EskiGrup", "pw");
        oldGroup.setId(1L);
        Group newGroup = new Group("YeniGrup", "pw");
        newGroup.setId(2L);

        Page page = new Page("Not", "İçerik");
        page.setId(50L);
        page.setGroup(oldGroup);
        oldGroup.getPages().add(page);

        when(pageRepository.findById(50L)).thenReturn(Optional.of(page));
        when(groupRepository.findById(2L)).thenReturn(Optional.of(newGroup));

        pageService.addToGroup(50L, 2L);

        assertEquals(newGroup, page.getGroup());
        assertTrue(oldGroup.getPages().isEmpty(), "Not eski grubun pages listesinden çıkarılmalı");
        assertEquals(1, newGroup.getPages().size(), "Not yeni grubun pages listesine eklenmeli");
    }
}
