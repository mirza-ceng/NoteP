package com.example.demo.Bussiness;

import com.example.demo.DataAccess.GroupMemberRepository;
import com.example.demo.DataAccess.PageRepository;
import com.example.demo.Entities.GroupRole;
import java.util.EnumSet;
import java.util.Locale;
import java.util.Set;
import org.springframework.stereotype.Component;

/**
 * Spring Security {@code @PreAuthorize} ifadeleri için sahiplik, üyelik ve grup rolü kontrolleri.
 */
@Component("appSecurity")
public class AppSecurity {

    private static final Set<GroupRole> SHARE_ALLOWED_ROLES = EnumSet.of(
            GroupRole.OWNER,
            GroupRole.ADMIN,
            GroupRole.MEMBER
    );

    private final PageRepository pageRepository;
    private final GroupMemberRepository groupMemberRepository;

    public AppSecurity(PageRepository pageRepository, GroupMemberRepository groupMemberRepository) {
        this.pageRepository = pageRepository;
        this.groupMemberRepository = groupMemberRepository;
    }

    public boolean isPageOwner(Long pageId, String userEMail) {
        if (pageId == null || userEMail == null) {
            return false;
        }
        return pageRepository.existsByIdAndUserEMail(pageId, userEMail);
    }

    public boolean isGroupMember(Long groupId, String userEMail) {
        if (groupId == null || userEMail == null) {
            return false;
        }
        return groupMemberRepository.existsByGroupIdAndUserEMail(groupId, userEMail);
    }

    public boolean isGroupOwner(Long groupId, String userEMail) {
        return hasGroupRole(groupId, userEMail, GroupRole.OWNER.name());
    }

    public boolean hasGroupRole(Long groupId, String userEMail, String... roleNames) {
        if (groupId == null || userEMail == null || roleNames == null || roleNames.length == 0) {
            return false;
        }
        EnumSet<GroupRole> targetRoles = EnumSet.noneOf(GroupRole.class);
        for (String roleName : roleNames) {
            if (roleName == null || roleName.isBlank()) {
                continue;
            }
            try {
                targetRoles.add(GroupRole.valueOf(roleName.trim().toUpperCase(Locale.ROOT)));
            } catch (IllegalArgumentException ignored) {
                // Geçersiz rol adını yoksay
            }
        }
        if (targetRoles.isEmpty()) {
            return false;
        }
        return groupMemberRepository.existsByGroupIdAndUserEMailAndRoleIn(groupId, userEMail, targetRoles);
    }

    public boolean canShareToGroup(Long groupId, String userEMail) {
        if (groupId == null || userEMail == null) {
            return false;
        }
        return groupMemberRepository.existsByGroupIdAndUserEMailAndRoleIn(groupId, userEMail, SHARE_ALLOWED_ROLES);
    }
}
