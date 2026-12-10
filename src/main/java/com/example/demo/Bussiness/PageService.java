/*
 * Click nbfs://nbhost/SystemFileSystem/Templates/Licenses/license-default.txt to change this license
 * Click nbfs://nbhost/SystemFileSystem/Templates/Classes/Class.java to edit this template
 */
package com.example.demo.Bussiness;

import com.example.demo.AuthenticationElements.SecurityContextUtil;
import com.example.demo.DTOs.AttachmentMapper;
import com.example.demo.DTOs.PageMapper;
import com.example.demo.DTOs.PageRequest;
import com.example.demo.DTOs.PageResponse;
import com.example.demo.DataAccess.AttachmentRepository;
import com.example.demo.DataAccess.GroupRepository;
import com.example.demo.DataAccess.PageRepository;
import com.example.demo.Entities.Group;
import com.example.demo.Entities.Page;
import com.example.demo.Entities.User;
import java.util.List;
import java.util.stream.Collectors;
import org.springframework.data.rest.webmvc.ResourceNotFoundException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;
import com.example.demo.DTOs.AttachmentResponse;
import com.example.demo.Entities.Attachment;
import org.springframework.security.access.prepost.PreAuthorize;

/**
 *
 * @author 2005m
 */
@Service
public class PageService {

    private final IStorageService storageService;
    private final AttachmentMapper attachmentMapper;
    private final AttachmentRepository attachmentRepository;
    private final GroupRepository groupRepository;
    private final PageRepository pageRepository;
    private final PageMapper pageMapper;
    private final SecurityContextUtil securityContextUtil;

    public PageService(PageRepository pageRepository,
            SecurityContextUtil securityContextUtil,
            PageMapper pageMapper,
            GroupRepository groupRepository,
            IStorageService storageService,
            AttachmentMapper attachmentMapper,
            AttachmentRepository attachmentRepository
    ) {
        this.securityContextUtil = securityContextUtil;
        this.pageRepository = pageRepository;
        this.pageMapper = pageMapper;
        this.groupRepository = groupRepository;
        this.storageService = storageService;
        this.attachmentMapper = attachmentMapper;
        this.attachmentRepository = attachmentRepository;

    }
    @Transactional
    public void savePage(PageRequest dto) {
        User u = securityContextUtil.getAuthenticatedUser();

        //Page page = pageMapper.toEntity(dto);
        Page page = new Page(dto.getTitle(), dto.getContent());
        page.setUser(u);
        pageRepository.save(page);

    }

    @Transactional
    public List<PageResponse> getMyPages() {

        User u = securityContextUtil.getAuthenticatedUser();

        List<Page> pages = pageRepository.findByUserId(u.getId());

        return pages.stream().map(pageMapper::toResponse).collect(Collectors.toList());
    }

    @PreAuthorize("@appSecurity.isPageOwner(#pageId,authentication.name)")
    @Transactional
    public void deleteById(Long pageId) {

        Page page = pageRepository.findById(pageId).orElseThrow(() -> new ResourceNotFoundException("Page not found with id :" + pageId));
        if (page != null) {

            for (Attachment attachment : page.getAttachments()) {
                storageService.deleteFile(attachment.getFileUrl());
            }
        }

        pageRepository.delete(page);

    }

    @PreAuthorize("@appSecurity.isPageOwner(#pageId,authentication.name)")
    @Transactional
    public void updatePage(Long pageId, PageRequest dto) {

        Page originPage = pageRepository.findById(pageId).orElseThrow(() -> new ResourceNotFoundException("Page not found "));

        pageMapper.updateEntityWithResponse(originPage, dto);

        pageRepository.save(originPage);

    }

    /**
     * Mevcut bir notu bir gruba dahil eder.
     *
     * @param pageId Gruba eklenecek notun ID'si
     * @param groupId Hedef grubun ID'si
     */
    @PreAuthorize("@appSecurity.isPageOwner(#pageId,authentication.name) and @appSecurity.isGroupMember(#groupId,authentication.name)")
    @Transactional
    public void addToGroup(Long pageId, Long groupId) {
        Page page = pageRepository.findById(pageId).orElseThrow(() -> new RuntimeException("Page not exist."));
        Group group = groupRepository.findById(groupId).orElseThrow(() -> new RuntimeException("Group  not found."));
        page.setGroup(group);

        if (!group.getPages().contains(page)) {
            group.getPages().add(page);
        }
        pageRepository.save(page);
        groupRepository.save(group);

    }

    @PreAuthorize("@appSecurity.isPageOwner(#pageId,authentication.name)")
    @Transactional
    public void removeFromGroup(Long pageId) {

        Page page = pageRepository.findById(pageId).orElseThrow(() -> new RuntimeException("Page not exist"));
        Group group = page.getGroup();
        if (group == null) {
            throw new RuntimeException("Page doesn't have a group");
        }
        page.setGroup(null);
        group.getPages().remove(page);
        pageRepository.save(page);
        groupRepository.save(group);
    }

    @PreAuthorize("@appSecurity.isPageOwner(#pageId,authentication.name)")
    @Transactional
    public AttachmentResponse uploadAttachmentToResponse(Long pageId, MultipartFile file) {

        Page page = pageRepository.findById(pageId).orElseThrow(
                () -> new ResourceNotFoundException("\"Not bulunamadı : \"" + pageId));

        String folderName = "pages/" + pageId;
        String fileUrl = storageService.uploadFile(file, folderName);
        Attachment attachment = new Attachment(file.getOriginalFilename(), fileUrl, file.getContentType(), file.getSize());
        page.addAttachment(attachment);
        Attachment savedAttachment = attachmentRepository.save(attachment);
        return attachmentMapper.toResponse(savedAttachment);

    }

    @PreAuthorize("@appSecurity.isPageOwner(#pageId,authentication.name)")
    @Transactional
    public void deleteAttachmentFromPage(Long pageId, Long attachmentId) {

        Page page = pageRepository.findById(pageId).orElseThrow(
                () -> new ResourceNotFoundException("\"Not bulunamadı : \"" + pageId));
        Attachment attachment = attachmentRepository.findById(attachmentId).orElseThrow(() -> new ResourceNotFoundException("\"Dosya bulunamadı : \"" + attachmentId));

        if (!attachment.getPage().getId().equals(pageId)) {
            throw new IllegalArgumentException("Bu dosya belirtilen nota ait değil!");
        }
        storageService.deleteFile(attachment.getFileUrl());
        page.removeAttachment(attachment);
        attachmentRepository.delete(attachment);

    }
}
