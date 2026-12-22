package com.example.demo.Bussiness;

import com.example.demo.AuthenticationElements.SecurityContextUtil;
import com.example.demo.DTOs.GroupInviteRequest;
import com.example.demo.DTOs.GroupInviteResponse;
import com.example.demo.DTOs.GroupMapper;
import com.example.demo.DTOs.GroupResponse;
import com.example.demo.DTOs.JoinByInviteRequest;
import com.example.demo.DataAccess.GroupInviteRepository;
import com.example.demo.DataAccess.GroupRepository;
import com.example.demo.Entities.Group;
import com.example.demo.Entities.GroupInvite;
import com.example.demo.Entities.GroupRole;
import com.example.demo.Entities.User;
import com.example.demo.ExceptionHandling.ResourceNotFoundException;
import java.security.SecureRandom;
import java.time.LocalDateTime;
import java.util.Base64;
import java.util.List;
import java.util.stream.Collectors;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Gruplar için QR / süreli davet token üretme, listeleme, iptal etme ve davetle katılım servisi.
 */
@Service
public class GroupInviteService {

    private static final int DEFAULT_EXPIRY_MINUTES = 1440; // 24 saat
    private static final int MAX_EXPIRY_MINUTES = 43200; // 30 gün
    private static final int TOKEN_BYTE_LENGTH = 24; // 32 karakter URL-safe Base64

    private final SecureRandom secureRandom = new SecureRandom();
    private final GroupInviteRepository groupInviteRepository;
    private final GroupRepository groupRepository;
    private final SecurityContextUtil securityContextUtil;
    private final GroupMapper groupMapper;

    public GroupInviteService(
            GroupInviteRepository groupInviteRepository,
            GroupRepository groupRepository,
            SecurityContextUtil securityContextUtil,
            GroupMapper groupMapper) {
        this.groupInviteRepository = groupInviteRepository;
        this.groupRepository = groupRepository;
        this.securityContextUtil = securityContextUtil;
        this.groupMapper = groupMapper;
    }

    @PreAuthorize("@appSecurity.hasGroupRole(#groupId, authentication.name, 'OWNER', 'ADMIN', 'MEMBER')")
    @Transactional
    public GroupInviteResponse createInvite(Long groupId, GroupInviteRequest req) {
        Group group = groupRepository.findById(groupId)
                .orElseThrow(() -> new ResourceNotFoundException("Grup Bulunamadı!"));
        User creator = securityContextUtil.getAuthenticatedUser();

        GroupRole defaultRole = (req != null && req.getDefaultRole() != null)
                ? req.getDefaultRole()
                : GroupRole.MEMBER;
        if (defaultRole != GroupRole.MEMBER && defaultRole != GroupRole.VIEWER) {
            throw new IllegalArgumentException("Davet ile yalnızca MEMBER veya VIEWER rolü verilebilir!");
        }

        int expiresInMinutes = (req != null && req.getExpiresInMinutes() != null)
                ? req.getExpiresInMinutes()
                : DEFAULT_EXPIRY_MINUTES;
        if (expiresInMinutes < 1 || expiresInMinutes > MAX_EXPIRY_MINUTES) {
            throw new IllegalArgumentException("Geçerlilik süresi 1 ile 43200 dakika arasında olmalıdır!");
        }

        Integer maxUses = (req != null) ? req.getMaxUses() : null;
        if (maxUses != null && maxUses < 1) {
            throw new IllegalArgumentException("Maksimum kullanım sayısı en az 1 olmalıdır!");
        }

        String token = generateSecureToken();
        LocalDateTime expiresAt = LocalDateTime.now().plusMinutes(expiresInMinutes);

        GroupInvite invite = new GroupInvite(token, group, creator, defaultRole, expiresAt, maxUses);
        GroupInvite saved = groupInviteRepository.save(invite);
        return toResponse(saved);
    }

    @PreAuthorize("@appSecurity.hasGroupRole(#groupId, authentication.name, 'OWNER', 'ADMIN')")
    @Transactional(readOnly = true)
    public List<GroupInviteResponse> getActiveInvites(Long groupId) {
        LocalDateTime now = LocalDateTime.now();
        return groupInviteRepository
                .findByGroupIdAndRevokedFalseAndExpiresAtAfterOrderByCreatedAtDesc(groupId, now)
                .stream()
                .filter(invite -> !invite.isLimitReached())
                .map(this::toResponse)
                .collect(Collectors.toList());
    }

    @PreAuthorize("@appSecurity.hasGroupRole(#groupId, authentication.name, 'OWNER', 'ADMIN')")
    @Transactional
    public void revokeInvite(Long groupId, Long inviteId) {
        GroupInvite invite = groupInviteRepository.findByIdAndGroupId(inviteId, groupId)
                .orElseThrow(() -> new ResourceNotFoundException("Davet bulunamadı!"));
        invite.setRevoked(true);
        groupInviteRepository.save(invite);
    }

    @Transactional
    public GroupResponse joinByInvite(JoinByInviteRequest req) {
        if (req == null || req.getToken() == null || req.getToken().isBlank()) {
            throw new IllegalArgumentException("Davet kodu boş bırakılamaz!");
        }

        GroupInvite invite = groupInviteRepository.findByToken(req.getToken().trim())
                .orElseThrow(() -> new ResourceNotFoundException("Geçersiz davet kodu!"));

        if (invite.isRevoked()) {
            throw new IllegalArgumentException("Bu davet kodu iptal edilmiş!");
        }
        if (invite.getExpiresAt() != null && invite.getExpiresAt().isBefore(LocalDateTime.now())) {
            throw new IllegalArgumentException("Bu davet kodunun süresi dolmuş!");
        }
        if (invite.isLimitReached()) {
            throw new IllegalArgumentException("Bu davet kodunun kullanım limiti dolmuş!");
        }

        Group group = invite.getGroup();
        User user = securityContextUtil.getAuthenticatedUser();

        if (group.findMemberByUserId(user.getId()).isPresent()) {
            throw new IllegalArgumentException("KULLANICI ZATEN GRUBA UYE!");
        }

        GroupRole roleToAssign = (invite.getDefaultRole() == GroupRole.VIEWER)
                ? GroupRole.VIEWER
                : GroupRole.MEMBER;
        group.addMember(user, roleToAssign);
        invite.setUsedCount(invite.getUsedCount() + 1);

        groupRepository.save(group);
        groupInviteRepository.save(invite);
        return groupMapper.toResponse(group);
    }

    private String generateSecureToken() {
        byte[] bytes = new byte[TOKEN_BYTE_LENGTH];
        secureRandom.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private GroupInviteResponse toResponse(GroupInvite invite) {
        Group group = invite.getGroup();
        User creator = invite.getCreatedBy();
        return new GroupInviteResponse(
                invite.getId(),
                invite.getToken(),
                group != null ? group.getId() : null,
                group != null ? group.getName() : null,
                creator != null ? creator.getId() : null,
                creator != null ? creator.getName() : null,
                invite.getDefaultRole(),
                invite.getExpiresAt(),
                invite.getMaxUses(),
                invite.getUsedCount(),
                invite.isRevoked(),
                invite.getCreatedAt()
        );
    }
}
