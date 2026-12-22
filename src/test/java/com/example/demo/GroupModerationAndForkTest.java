package com.example.demo;

import com.example.demo.AuthenticationElements.SecurityContextUtil;
import com.example.demo.Bussiness.GroupService;
import com.example.demo.Bussiness.IStorageService;
import com.example.demo.Bussiness.PageService;
import com.example.demo.DTOs.AttachmentMapper;
import com.example.demo.DTOs.GroupMapper;
import com.example.demo.DTOs.PageMapper;
import com.example.demo.DTOs.PageResponse;
import com.example.demo.DTOs.UserMapper;
import com.example.demo.DataAccess.AttachmentRepository;
import com.example.demo.DataAccess.GroupRepository;
import com.example.demo.DataAccess.PageRepository;
import com.example.demo.Entities.Attachment;
import com.example.demo.Entities.Group;
import com.example.demo.Entities.Page;
import com.example.demo.Entities.User;
import com.example.demo.ExceptionHandling.ResourceNotFoundException;
import com.example.demo.Rag.PageIndexEvent;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class GroupModerationAndForkTest {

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

    private GroupService groupService;
    private PageService pageService;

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
        pageService = new PageService(
                pageRepository, securityContextUtil, pageMapper, groupRepository,
                storageService, attachmentMapper, attachmentRepository, eventPublisher);
    }

    @Test
    void moderatorUnlinksPageOnlyFromTargetGroupPreservingK6AndOtherGroups() {
        User noteOwner = new User("Ali", "Yilmaz", "ali@test.com", "pw");
        noteOwner.setId(1L);

        Group groupA = new Group("GrupA", "pw");
        groupA.setId(10L);
        Group groupB = new Group("GrupB", "pw");
        groupB.setId(20L);

        Page page = new Page("Ders Notu", "İçerik");
        page.setId(50L);
        page.setUser(noteOwner);
        page.addGroup(groupA);
        page.addGroup(groupB);

        when(groupRepository.findById(10L)).thenReturn(Optional.of(groupA));
        when(pageRepository.findByIdAndGroupsId(50L, 10L)).thenReturn(Optional.of(page));

        groupService.removePageFromGroupByModerator(10L, 50L);

        assertEquals(1, page.getGroups().size(), "Yalnızca hedef grup bağı kopmalı");
        assertEquals(20L, page.getGroups().get(0).getId(), "Diğer grup paylaşımı korunmalı");
        verify(pageRepository).save(page);
        verify(pageRepository, never()).delete(any());
        verify(storageService, never()).deleteFile(any());
    }

    @Test
    void moderatorRemovalThrowsNotFoundWhenPageNotInGroup() {
        Group groupA = new Group("GrupA", "pw");
        groupA.setId(10L);

        when(groupRepository.findById(10L)).thenReturn(Optional.of(groupA));
        when(pageRepository.findByIdAndGroupsId(99L, 10L)).thenReturn(Optional.empty());

        assertThrows(ResourceNotFoundException.class,
                () -> groupService.removePageFromGroupByModerator(10L, 99L));
    }

    @Test
    void forkCopiesTitleContentAndAttachmentsAsPersonalNoteAndPublishesRagEvent() {
        User originalOwner = new User("Ali", "Yilmaz", "ali@test.com", "pw");
        originalOwner.setId(1L);
        User viewer = new User("Fatma", "Demir", "fatma@test.com", "pw");
        viewer.setId(2L);

        Group group = new Group("Sinif", "pw");
        group.setId(10L);

        Page sourcePage = new Page("Vize Özeti", "Önemli konular...");
        sourcePage.setId(50L);
        sourcePage.setUser(originalOwner);
        sourcePage.addGroup(group);

        Attachment srcAtt = new Attachment("slayt.pdf", "https://s3.local/pages/50/uuid-slayt.pdf", "application/pdf", 2048L);
        srcAtt.setId(500L);
        sourcePage.addAttachment(srcAtt);

        when(pageRepository.findByIdAndGroupsId(50L, 10L)).thenReturn(Optional.of(sourcePage));
        when(securityContextUtil.getAuthenticatedUser()).thenReturn(viewer);
        when(pageRepository.save(any(Page.class))).thenAnswer(inv -> {
            Page p = inv.getArgument(0);
            p.setId(77L);
            return p;
        });

        PageResponse response = groupService.copyPageFromGroup(10L, 50L);

        assertEquals(77L, response.getId());
        assertEquals("Vize Özeti", response.getTitle());
        assertEquals("Önemli konular...", response.getContent());
        assertEquals(2L, response.getOwnerId(), "Kopyalanan notun sahibi forklayan kullanıcı olmalı");
        assertTrue(response.getGroupIds().isEmpty(), "Kopyalanan not otomatik olarak gruba paylaşılmamalı");
        assertEquals(1, response.getAttachments().size());
        assertEquals("https://s3.local/pages/50/uuid-slayt.pdf", response.getAttachments().get(0).fileUrl());
        assertEquals("slayt.pdf", response.getAttachments().get(0).fileName());

        // Kaynak not bozulmamış olmalı
        assertEquals(1L, sourcePage.getUser().getId());
        assertEquals(1, sourcePage.getGroups().size());

        ArgumentCaptor<PageIndexEvent> eventCaptor = ArgumentCaptor.forClass(PageIndexEvent.class);
        verify(eventPublisher).publishEvent(eventCaptor.capture());
        assertEquals(77L, eventCaptor.getValue().pageId());
        assertEquals(PageIndexEvent.Action.UPSERT, eventCaptor.getValue().action());
    }

    @Test
    void forkThrowsNotFoundWhenPageNotInGroup() {
        when(pageRepository.findByIdAndGroupsId(999L, 10L)).thenReturn(Optional.empty());
        assertThrows(ResourceNotFoundException.class,
                () -> groupService.copyPageFromGroup(10L, 999L));
    }

    @Test
    void deletingSharedAttachmentPreservesS3FileUntilLastReferenceIsRemoved() {
        String sharedUrl = "https://s3.local/pages/50/shared.pdf";
        Page page = new Page("Not", "İçerik");
        page.setId(50L);
        Attachment att = new Attachment("shared.pdf", sharedUrl, "application/pdf", 1024L);
        att.setId(500L);
        page.addAttachment(att);

        when(pageRepository.findById(50L)).thenReturn(Optional.of(page));
        when(attachmentRepository.findById(500L)).thenReturn(Optional.of(att));

        // Başka bir forklanmış not aynı dosyayı kullanıyor -> S3'ten silinmemeli!
        when(attachmentRepository.countByFileUrlAndIdNot(sharedUrl, 500L)).thenReturn(1L);

        pageService.deleteAttachmentFromPage(50L, 500L);

        verify(attachmentRepository).delete(att);
        verify(storageService, never()).deleteFile(sharedUrl);
    }

    @Test
    void deletingPagePreservesS3FileWhenForkedReferenceExistsAndDeletesWhenUnreferenced() {
        String sharedUrl = "https://s3.local/pages/50/shared.pdf";
        String uniqueUrl = "https://s3.local/pages/50/unique.pdf";

        Page page = new Page("Not", "İçerik");
        page.setId(50L);
        page.addAttachment(new Attachment("shared.pdf", sharedUrl, "application/pdf", 1024L));
        page.addAttachment(new Attachment("unique.pdf", uniqueUrl, "application/pdf", 512L));

        when(pageRepository.findById(50L)).thenReturn(Optional.of(page));
        when(attachmentRepository.countByFileUrlAndPageIdNot(sharedUrl, 50L)).thenReturn(2L);
        when(attachmentRepository.countByFileUrlAndPageIdNot(uniqueUrl, 50L)).thenReturn(0L);

        pageService.deleteById(50L);

        verify(storageService, never()).deleteFile(sharedUrl);
        verify(storageService, times(1)).deleteFile(uniqueUrl);
        verify(pageRepository).delete(page);
    }
}
