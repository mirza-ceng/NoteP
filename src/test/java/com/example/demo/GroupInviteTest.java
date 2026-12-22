package com.example.demo;

import com.example.demo.AuthenticationElements.SecurityContextUtil;
import com.example.demo.Bussiness.GroupInviteService;
import com.example.demo.DTOs.AttachmentMapper;
import com.example.demo.DTOs.GroupInviteRequest;
import com.example.demo.DTOs.GroupInviteResponse;
import com.example.demo.DTOs.GroupMapper;
import com.example.demo.DTOs.GroupResponse;
import com.example.demo.DTOs.JoinByInviteRequest;
import com.example.demo.DTOs.PageMapper;
import com.example.demo.DTOs.UserMapper;
import com.example.demo.DataAccess.GroupInviteRepository;
import com.example.demo.DataAccess.GroupRepository;
import com.example.demo.Entities.Group;
import com.example.demo.Entities.GroupInvite;
import com.example.demo.Entities.GroupRole;
import com.example.demo.Entities.User;
import com.example.demo.ExceptionHandling.ResourceNotFoundException;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class GroupInviteTest {

    @Mock
    private GroupInviteRepository groupInviteRepository;
    @Mock
    private GroupRepository groupRepository;
    @Mock
    private SecurityContextUtil securityContextUtil;

    private GroupInviteService groupInviteService;
    private Group group;
    private User member;
    private User newcomer;

    @BeforeEach
    void setUp() {
        UserMapper userMapper = new UserMapper();
        AttachmentMapper attachmentMapper = new AttachmentMapper();
        PageMapper pageMapper = new PageMapper(attachmentMapper);
        GroupMapper groupMapper = new GroupMapper(pageMapper, userMapper);

        groupInviteService = new GroupInviteService(
                groupInviteRepository, groupRepository, securityContextUtil, groupMapper);

        member = new User("Ali", "Yilmaz", "ali@test.com", "pw");
        member.setId(1L);
        newcomer = new User("Zeynep", "Kaya", "zeynep@test.com", "pw");
        newcomer.setId(2L);

        group = new Group("CalismaGrubu", "encoded");
        group.setId(10L);
        group.setOwner(member);
        group.addMember(member, GroupRole.OWNER);
    }

    @Test
    void createInviteGeneratesSecureTokenWithMemberOrViewerDefaults() {
        when(groupRepository.findById(10L)).thenReturn(Optional.of(group));
        when(securityContextUtil.getAuthenticatedUser()).thenReturn(member);
        when(groupInviteRepository.save(any(GroupInvite.class))).thenAnswer(inv -> {
            GroupInvite saved = inv.getArgument(0);
            saved.setId(55L);
            return saved;
        });

        GroupInviteResponse res = groupInviteService.createInvite(10L, new GroupInviteRequest(GroupRole.VIEWER, 60, 5));

        assertEquals(55L, res.getId());
        assertNotNull(res.getToken());
        assertEquals(32, res.getToken().length());
        assertEquals(GroupRole.VIEWER, res.getDefaultRole());
        assertEquals(5, res.getMaxUses());
        assertEquals(0, res.getUsedCount());
        assertFalse(res.isRevoked());
        assertTrue(res.getExpiresAt().isAfter(LocalDateTime.now().plusMinutes(55)));
    }

    @Test
    void createInviteRejectsOwnerOrAdminRole() {
        when(groupRepository.findById(10L)).thenReturn(Optional.of(group));
        when(securityContextUtil.getAuthenticatedUser()).thenReturn(member);

        assertThrows(IllegalArgumentException.class,
                () -> groupInviteService.createInvite(10L, new GroupInviteRequest(GroupRole.OWNER, 60, null)));
        assertThrows(IllegalArgumentException.class,
                () -> groupInviteService.createInvite(10L, new GroupInviteRequest(GroupRole.ADMIN, 60, null)));
    }

    @Test
    void getActiveInvitesFiltersOutLimitReachedInvites() {
        GroupInvite active = new GroupInvite("tok-active", group, member, GroupRole.MEMBER, LocalDateTime.now().plusHours(2), 5);
        active.setId(1L);
        active.setUsedCount(2);

        GroupInvite maxed = new GroupInvite("tok-maxed", group, member, GroupRole.VIEWER, LocalDateTime.now().plusHours(2), 3);
        maxed.setId(2L);
        maxed.setUsedCount(3);

        when(groupInviteRepository.findByGroupIdAndRevokedFalseAndExpiresAtAfterOrderByCreatedAtDesc(eq(10L), any(LocalDateTime.class)))
                .thenReturn(List.of(active, maxed));

        List<GroupInviteResponse> result = groupInviteService.getActiveInvites(10L);
        assertEquals(1, result.size());
        assertEquals("tok-active", result.get(0).getToken());
    }

    @Test
    void revokeInviteMarksRevokedOrThrowsNotFound() {
        GroupInvite invite = new GroupInvite("tok-1", group, member, GroupRole.MEMBER, LocalDateTime.now().plusHours(1), null);
        invite.setId(7L);

        when(groupInviteRepository.findByIdAndGroupId(7L, 10L)).thenReturn(Optional.of(invite));
        groupInviteService.revokeInvite(10L, 7L);

        assertTrue(invite.isRevoked());
        verify(groupInviteRepository).save(invite);

        when(groupInviteRepository.findByIdAndGroupId(999L, 10L)).thenReturn(Optional.empty());
        assertThrows(ResourceNotFoundException.class, () -> groupInviteService.revokeInvite(10L, 999L));
    }

    @Test
    void joinByInviteAddsUserWithDefaultRoleAndIncrementsUsedCount() {
        GroupInvite invite = new GroupInvite("valid-token", group, member, GroupRole.VIEWER, LocalDateTime.now().plusHours(1), 2);
        when(groupInviteRepository.findByToken("valid-token")).thenReturn(Optional.of(invite));
        when(securityContextUtil.getAuthenticatedUser()).thenReturn(newcomer);

        GroupResponse res = groupInviteService.joinByInvite(new JoinByInviteRequest("valid-token"));

        assertEquals(10L, res.getId());
        assertEquals(2, group.getMemberships().size());
        assertEquals(GroupRole.VIEWER, group.findMemberByUserId(2L).orElseThrow().getRole());
        assertEquals(1, invite.getUsedCount());
        verify(groupRepository).save(group);
        verify(groupInviteRepository).save(invite);
    }

    @Test
    void joinByInviteRejectsRevokedExpiredMaxedOrDuplicateMember() {
        // Revoked
        GroupInvite revoked = new GroupInvite("rev", group, member, GroupRole.MEMBER, LocalDateTime.now().plusHours(1), null);
        revoked.setRevoked(true);
        when(groupInviteRepository.findByToken("rev")).thenReturn(Optional.of(revoked));
        assertThrows(IllegalArgumentException.class, () -> groupInviteService.joinByInvite(new JoinByInviteRequest("rev")));

        // Expired
        GroupInvite expired = new GroupInvite("exp", group, member, GroupRole.MEMBER, LocalDateTime.now().minusMinutes(5), null);
        when(groupInviteRepository.findByToken("exp")).thenReturn(Optional.of(expired));
        assertThrows(IllegalArgumentException.class, () -> groupInviteService.joinByInvite(new JoinByInviteRequest("exp")));

        // Max uses reached
        GroupInvite maxed = new GroupInvite("max", group, member, GroupRole.MEMBER, LocalDateTime.now().plusHours(1), 1);
        maxed.setUsedCount(1);
        when(groupInviteRepository.findByToken("max")).thenReturn(Optional.of(maxed));
        assertThrows(IllegalArgumentException.class, () -> groupInviteService.joinByInvite(new JoinByInviteRequest("max")));

        // Already a member
        GroupInvite valid = new GroupInvite("dup", group, member, GroupRole.MEMBER, LocalDateTime.now().plusHours(1), 5);
        when(groupInviteRepository.findByToken("dup")).thenReturn(Optional.of(valid));
        when(securityContextUtil.getAuthenticatedUser()).thenReturn(member);
        assertThrows(IllegalArgumentException.class, () -> groupInviteService.joinByInvite(new JoinByInviteRequest("dup")));
    }
}
