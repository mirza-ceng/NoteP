package com.example.demo;

import com.example.demo.AuthenticationElements.SecurityContextUtil;
import com.example.demo.Bussiness.AppSecurity;
import com.example.demo.DataAccess.GroupMemberRepository;
import com.example.demo.DataAccess.PageRepository;
import com.example.demo.DataAccess.UserRepository;
import com.example.demo.Entities.GroupRole;
import com.example.demo.Entities.User;
import com.example.demo.ExceptionHandling.ResourceNotFoundException;
import java.util.Collections;
import java.util.EnumSet;
import java.util.Optional;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class SecurityComponentsTest {

    @Mock
    private PageRepository pageRepository;
    @Mock
    private GroupMemberRepository groupMemberRepository;
    @Mock
    private UserRepository userRepository;

    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void appSecurityChecksOwnershipMembershipAndRolesSafely() {
        AppSecurity appSecurity = new AppSecurity(pageRepository, groupMemberRepository);

        assertFalse(appSecurity.isPageOwner(null, "ali@test.com"));
        assertFalse(appSecurity.isPageOwner(1L, null));
        assertFalse(appSecurity.isGroupMember(null, "ali@test.com"));
        assertFalse(appSecurity.isGroupMember(2L, null));
        assertFalse(appSecurity.isGroupOwner(null, "ali@test.com"));
        assertFalse(appSecurity.hasGroupRole(20L, "ali@test.com"));
        assertFalse(appSecurity.hasGroupRole(20L, "ali@test.com", "INVALID_ROLE"));
        assertFalse(appSecurity.canShareToGroup(null, "ali@test.com"));

        when(pageRepository.existsByIdAndUserEMail(10L, "ali@test.com")).thenReturn(true);
        when(groupMemberRepository.existsByGroupIdAndUserEMail(20L, "ali@test.com")).thenReturn(true);
        when(groupMemberRepository.existsByGroupIdAndUserEMailAndRoleIn(20L, "ali@test.com", EnumSet.of(GroupRole.OWNER)))
                .thenReturn(true);
        when(groupMemberRepository.existsByGroupIdAndUserEMailAndRoleIn(20L, "ali@test.com", EnumSet.of(GroupRole.OWNER, GroupRole.ADMIN)))
                .thenReturn(true);
        when(groupMemberRepository.existsByGroupIdAndUserEMailAndRoleIn(20L, "ali@test.com", EnumSet.of(GroupRole.OWNER, GroupRole.ADMIN, GroupRole.MEMBER)))
                .thenReturn(true);
        when(groupMemberRepository.existsByGroupIdAndUserEMailAndRoleIn(20L, "viewer@test.com", EnumSet.of(GroupRole.OWNER, GroupRole.ADMIN, GroupRole.MEMBER)))
                .thenReturn(false);

        assertTrue(appSecurity.isPageOwner(10L, "ali@test.com"));
        assertTrue(appSecurity.isGroupMember(20L, "ali@test.com"));
        assertTrue(appSecurity.isGroupOwner(20L, "ali@test.com"));
        assertTrue(appSecurity.hasGroupRole(20L, "ali@test.com", "OWNER", "ADMIN"));
        assertTrue(appSecurity.canShareToGroup(20L, "ali@test.com"));
        assertFalse(appSecurity.canShareToGroup(20L, "viewer@test.com"));
    }

    @Test
    void securityContextUtilRejectsNullAndAnonymousAuth() {
        SecurityContextUtil util = new SecurityContextUtil(userRepository);

        SecurityContextHolder.clearContext();
        assertThrows(SecurityException.class, util::getAuthenticatedUserEMail);

        AnonymousAuthenticationToken anon = new AnonymousAuthenticationToken(
                "key", "anonymousUser", Collections.singletonList(new SimpleGrantedAuthority("ROLE_ANONYMOUS")));
        SecurityContextHolder.getContext().setAuthentication(anon);
        assertThrows(SecurityException.class, util::getAuthenticatedUserEMail);
    }

    @Test
    void securityContextUtilResolvesAuthenticatedUser() {
        SecurityContextUtil util = new SecurityContextUtil(userRepository);
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken("ali@test.com", null, Collections.emptyList()));

        User user = new User("Ali", "Yilmaz", "ali@test.com", "hashed");
        user.setId(5L);
        when(userRepository.findByEMail("ali@test.com")).thenReturn(Optional.of(user));

        assertEquals("ali@test.com", util.getAuthenticatedUserEMail());
        assertEquals(5L, util.getAuthenticatedUser().getId());

        when(userRepository.findByEMail("ali@test.com")).thenReturn(Optional.empty());
        assertThrows(ResourceNotFoundException.class, util::getAuthenticatedUser);
    }
}
