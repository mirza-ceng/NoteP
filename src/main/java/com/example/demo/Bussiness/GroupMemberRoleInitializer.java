package com.example.demo.Bussiness;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * Saf {@code @ManyToMany} yapısından {@code GroupMember} (RBAC) yapısına geçişte
 * mevcut grupların kurucularına ({@code app_group.owner_id}) {@code OWNER} rolünü
 * idempotent olarak atayan başlangıç senkronizasyonu.
 */
@Component
public class GroupMemberRoleInitializer {

    private static final Logger log = LoggerFactory.getLogger(GroupMemberRoleInitializer.class);

    private final JdbcTemplate jdbcTemplate;

    public GroupMemberRoleInitializer(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @EventListener(ApplicationReadyEvent.class)
    public void syncLegacyOwnerRoles() {
        try {
            int updated = jdbcTemplate.update("""
                    UPDATE group_members
                    SET role = 'OWNER'
                    WHERE (role IS NULL OR role = 'MEMBER')
                      AND EXISTS (
                          SELECT 1
                          FROM app_group g
                          WHERE g.group_id = group_members.group_id
                            AND g.owner_id = group_members.user_id
                      )
                    """);
            if (updated > 0) {
                log.info("Faz 5.1 RBAC senkronizasyonu: {} mevcut grup kurucusunun rolü OWNER olarak güncellendi.", updated);
            }
        } catch (Exception ex) {
            log.warn("Mevcut grup kurucu rolleri senkronize edilirken uyarı oluştu (uygulama devam ediyor): {}", ex.getMessage());
        }
    }
}
