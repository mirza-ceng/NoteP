package com.example.demo;

import com.example.demo.AuthenticationElements.SecurityContextUtil;
import com.example.demo.Bussiness.GroupService;
import com.example.demo.DTOs.AttachmentMapper;
import com.example.demo.DTOs.GroupMapper;
import com.example.demo.DTOs.GroupRoleUpdateRequest;
import com.example.demo.DTOs.PageMapper;
import com.example.demo.DTOs.UserMapper;
import com.example.demo.DataAccess.GroupRepository;
import com.example.demo.DataAccess.PageRepository;
import com.example.demo.Entities.Group;
import com.example.demo.Entities.GroupRole;
import com.example.demo.Entities.User;
import com.example.demo.ExceptionHandling.ResourceNotFoundException;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class GroupMemberManagementTest {

    @Mock
    private GroupRepository groupRepository;
    @Mock
    private PageRepository pageRepository;
    @Mock
    private SecurityContextUtil securityContextUtil;
    @Mock
    private ApplicationEventPublisher eventPublisher;

    private GroupService groupService;
    private Group group;
    private User owner;
    private User admin;
    private User admin2;
    private User member;
    private User viewer;

    @BeforeEach
    void setUp() {
        BCryptPasswordEncoder encoder = new BCryptPasswordEncoder();
        UserMapper userMapper = new UserMapper();
        AttachmentMapper attachmentMapper = new AttachmentMapper();
        PageMapper pageMapper = new PageMapper(attachmentMapper);
        GroupMapper groupMapper = new GroupMapper(pageMapper, userMapper);

        groupService = new GroupService(
                groupRepository, encoder, pageRepository, userMapper, pageMapper,
                groupMapper, securityContextUtil, eventPublisher);

        owner = new User("Mirza", "Owner", "owner@test.com", "pw");
        owner.setId(1L);
        admin = new User("Ali", "Admin", "admin@test.com", "pw");
        admin.setId(2L);
        admin2 = new User("Veli", "Admin2", "admin2@test.com", "pw");
        admin2.setId(3L);
        member = new User("Ayse", "Member", "member@test.com", "pw");
        member.setId(4L);
        viewer = new User("Fatma", "Viewer", "viewer@test.com", "pw");
        viewer.setId(5L);

        group = new Group("ProjeEkibi", "encoded");
        group.setId(100L);
        group.setOwner(owner);
        group.addMember(owner, GroupRole.OWNER);
        group.addMember(admin, GroupRole.ADMIN);
        group.addMember(admin2, GroupRole.ADMIN);
        group.addMember(member, GroupRole.MEMBER);
        group.addMember(viewer, GroupRole.VIEWER);
    }

    @Test
    void ownerCanUpdateMemberRoleToAdminMemberOrViewer() {
        when(groupRepository.findById(100L)).thenReturn(Optional.of(group));
        when(securityContextUtil.getAuthenticatedUser()).thenReturn(owner);

        groupService.updateMemberRole(100L, 4L, new GroupRoleUpdateRequest(GroupRole.ADMIN));
        assertEquals(GroupRole.ADMIN, group.findMemberByUserId(4L).orElseThrow().getRole());

        groupService.updateMemberRole(100L, 4L, new GroupRoleUpdateRequest(GroupRole.VIEWER));
        assertEquals(GroupRole.VIEWER, group.findMemberByUserId(4L).orElseThrow().getRole());

        verify(groupRepository, times(2)).save(group);
    }

    @Test
    void updateMemberRoleRejectsOwnerRoleAndSelfChange() {
        assertThrows(IllegalArgumentException.class,
                () -> groupService.updateMemberRole(100L, 4L, new GroupRoleUpdateRequest(GroupRole.OWNER)));

        when(groupRepository.findById(100L)).thenReturn(Optional.of(group));
        when(securityContextUtil.getAuthenticatedUser()).thenReturn(owner);

        assertThrows(IllegalArgumentException.class,
                () -> groupService.updateMemberRole(100L, 1L, new GroupRoleUpdateRequest(GroupRole.ADMIN)));
    }

    @Test
    void ownerCanKickAdminMemberAndViewer() {
        when(groupRepository.findById(100L)).thenReturn(Optional.of(group));
        when(securityContextUtil.getAuthenticatedUser()).thenReturn(owner);

        groupService.kickMember(100L, 2L); // kick admin
        assertTrue(group.findMemberByUserId(2L).isEmpty());

        groupService.kickMember(100L, 4L); // kick member
        assertTrue(group.findMemberByUserId(4L).isEmpty());

        verify(groupRepository, times(2)).save(group);
    }

    @Test
    void adminCanKickMemberAndViewerButCannotKickAdminOrOwner() {
        when(groupRepository.findById(100L)).thenReturn(Optional.of(group));
        when(securityContextUtil.getAuthenticatedUser()).thenReturn(admin);

        // ADMIN -> MEMBER & VIEWER allowed
        groupService.kickMember(100L, 4L);
        groupService.kickMember(100L, 5L);
        assertTrue(group.findMemberByUserId(4L).isEmpty());
        assertTrue(group.findMemberByUserId(5L).isEmpty());

        // ADMIN -> ADMIN forbidden
        assertThrows(AccessDeniedException.class, () -> groupService.kickMember(100L, 3L));

        // ADMIN -> OWNER forbidden
        assertThrows(AccessDeniedException.class, () -> groupService.kickMember(100L, 1L));

        // Self-kick rejected
        assertThrows(IllegalArgumentException.class, () -> groupService.kickMember(100L, 2L));
    }

    @Test
    void transferOwnershipUpdatesRolesAndGroupOwnerAndAllowsPreviousOwnerToLeave() {
        when(groupRepository.findById(100L)).thenReturn(Optional.of(group));
        when(securityContextUtil.getAuthenticatedUser()).thenReturn(owner);

        // Before transfer, OWNER cannot leave while other members exist (Seçenek A)
        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                () -> groupService.leaveFromGroup(100L));
        assertTrue(ex.getMessage().contains("devretmelisiniz"));

        // Transfer ownership to admin (id=2)
        groupService.transferOwnership(100L, 2L);
        assertEquals(admin, group.getOwner());
        assertEquals(GroupRole.ADMIN, group.findMemberByUserId(1L).orElseThrow().getRole());
        assertEquals(GroupRole.OWNER, group.findMemberByUserId(2L).orElseThrow().getRole());

        // Now former owner (ADMIN) can leave safely
        groupService.leaveFromGroup(100L);
        assertTrue(group.findMemberByUserId(1L).isEmpty());
        assertEquals(4, group.getMemberships().size());
    }

    @Test
    void transferOwnershipRejectsSelfOrNonMember() {
        when(groupRepository.findById(100L)).thenReturn(Optional.of(group));
        when(securityContextUtil.getAuthenticatedUser()).thenReturn(owner);

        assertThrows(IllegalArgumentException.class, () -> groupService.transferOwnership(100L, 1L));
        assertThrows(ResourceNotFoundException.class, () -> groupService.transferOwnership(100L, 999L));
    }

    @Test
    void soleOwnerLeavingDeletesGroupCleanly() {
        Group soloGroup = new Group("TekKisilik", "encoded");
        soloGroup.setId(200L);
        soloGroup.setOwner(owner);
        soloGroup.addMember(owner, GroupRole.OWNER);

        when(groupRepository.findById(200L)).thenReturn(Optional.of(soloGroup));
        when(securityContextUtil.getAuthenticatedUser()).thenReturn(owner);

        groupService.leaveFromGroup(200L);

        verify(groupRepository).delete(soloGroup);
        verify(groupRepository, never()).save(soloGroup);
    }

    @Test
    void deleteGroupDeletesExistingGroupOrThrowsNotFound() {
        when(groupRepository.findById(100L)).thenReturn(Optional.of(group));
        groupService.deleteGroup(100L);
        verify(groupRepository).delete(group);

        when(groupRepository.findById(999L)).thenReturn(Optional.empty());
        assertThrows(ResourceNotFoundException.class, () -> groupService.deleteGroup(999L));
    }
}
