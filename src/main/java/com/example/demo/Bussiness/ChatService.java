/*
 * Click nbfs://nbhost/SystemFileSystem/Templates/Licenses/license-default.txt to change this license
 * Click nbfs://nbhost/SystemFileSystem/Templates/Classes/Class.java to edit this template
 */
package com.example.demo.Bussiness;

import com.example.demo.AuthenticationElements.SecurityContextUtil;
import com.example.demo.DTOs.ChatMessageResponse;
import com.example.demo.DTOs.ChatResponse;
import com.example.demo.DTOs.ConversationSummaryResponse;
import com.example.demo.DataAccess.ChatMessageRepository;
import com.example.demo.DataAccess.ConversationRepository;
import com.example.demo.DataAccess.PageRepository;
import com.example.demo.Entities.User;
import com.example.demo.Entities.Page;
import com.example.demo.Entities.Attachment;
import com.example.demo.Entities.ChatMessage;
import com.example.demo.Entities.Conversation;
import com.example.demo.Entities.Role;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 *
 * @author 2005m
 */
@Service
public class ChatService {

    private final PageRepository pageRepository;
    private final IAiService aiService;
    private final ConversationRepository conversationRepository;
    private final ChatMessageRepository chatMessageRepository;
    private final SecurityContextUtil securityContextUtil;

    public ChatService(PageRepository pageRepository,
            IAiService aiService,
            ConversationRepository conversationRepository,
            ChatMessageRepository chatMessageRepository,
            SecurityContextUtil securityContextUtil) {
        this.pageRepository = pageRepository;
        this.aiService = aiService;
        this.conversationRepository = conversationRepository;
        this.chatMessageRepository = chatMessageRepository;
        this.securityContextUtil = securityContextUtil;

    }

    @Transactional
    public ChatResponse handleChatWithContext(String userMessage, List<Long> pageIds, Long conversationId) {
        //Oturumu doğrula veya oluştur
        User u = securityContextUtil.getAuthenticatedUser();
        Conversation conversation;
        if (conversationId != null) {
            conversation = conversationRepository.findByIdAndUserId(conversationId, u.getId())
                    .orElseThrow(() -> new SecurityException("Geçersiz oturum veya yetkisiz erişim! ID: " + conversationId));
        } else {
            String title = userMessage.length() > 30 ? userMessage.substring(0, 30) + "..." : userMessage;
            conversation = new Conversation(u, title);

            conversation = conversationRepository.save(conversation);
        }
        List<Page> authorizedPages = new ArrayList<>();
        List<Map<String, Object>> contexts = new ArrayList<>();
        if (pageIds != null && !pageIds.isEmpty()) {
            java.util.LinkedHashSet<Long> uniquePageIds = new java.util.LinkedHashSet<>();
            for (Long id : pageIds) {
                if (id != null) {
                    uniquePageIds.add(id);
                }
            }

            if (!uniquePageIds.isEmpty()) {
                List<Page> fetchedPages = pageRepository.findAllAuthorizedWithAttachments(uniquePageIds, u.getId());
                Map<Long, Page> pageById = new HashMap<>();
                for (Page fetched : fetchedPages) {
                    pageById.put(fetched.getId(), fetched);
                }

                for (Long pageId : uniquePageIds) {
                    Page page = pageById.get(pageId);
                    if (page == null) {
                        throw new SecurityException("Not bulunamadı veya yetkisiz erişim! Id: " + pageId);
                    }
                    authorizedPages.add(page);

                    Map<String, Object> context = new HashMap<>();
                    context.put("title", page.getTitle());
                    context.put("content", page.getContent());

                    List<String> fileUrls = new ArrayList<>();
                    List<Map<String, String>> attachmentMetas = new ArrayList<>();
                    if (page.getAttachments() != null) {
                        for (Attachment attachment : page.getAttachments()) {
                            fileUrls.add(attachment.getFileUrl());
                            Map<String, String> meta = new HashMap<>();
                            meta.put("fileName", attachment.getFileName());
                            meta.put("fileUrl", attachment.getFileUrl());
                            meta.put("fileType", attachment.getFileType());
                            attachmentMetas.add(meta);
                        }
                    }
                    context.put("fileUrls", fileUrls);
                    context.put("attachments", attachmentMetas);
                    contexts.add(context);
                }
            }

        }
        conversation.setPages(authorizedPages);

        //son 20 mesajı çek
        List<ChatMessage> history = chatMessageRepository.findByConversationIdOrderByCreatedDateAsc(conversation.getId(), org.springframework.data.domain.PageRequest.of(0, 20));

        String aiResponse = aiService.generateResponse(userMessage, contexts, history);
        chatMessageRepository.save(new ChatMessage(Role.USER, userMessage, conversation));
        chatMessageRepository.save(new ChatMessage(Role.ASSISTANT, aiResponse, conversation));
        return new ChatResponse(conversation.getId(), aiResponse);

    }

    @Transactional(readOnly = true)
    public List<ConversationSummaryResponse> getUserConversations() {
        User u = securityContextUtil.getAuthenticatedUser();
        return conversationRepository.findByUserIdOrderByCreatedDateDesc(u.getId())
                .stream().map(
                        c -> new ConversationSummaryResponse(c.getId(), c.getTitle(), c.getCreatedDate())
                ).toList();

    }

    @Transactional(readOnly = true)
    public List<ChatMessageResponse> getConversationMessages(Long conversationId) {
        User u = securityContextUtil.getAuthenticatedUser();

        if (!conversationRepository.existsByIdAndUserId(conversationId, u.getId())) {
            throw new SecurityException("Oturum bulunamadı veya yetkisiz erişim!");
        }

        return chatMessageRepository.findByConversationIdOrderByCreatedDateAsc(conversationId)
                .stream().map(
                        m -> new ChatMessageResponse(m.getId(), m.getRole(), m.getContent(), m.getCreatedDate())
                ).toList();
    }

    @Transactional
    public void deleteConversation(Long conversationId) {
        User u = securityContextUtil.getAuthenticatedUser();

        Conversation conversation = conversationRepository.findByIdAndUserId(conversationId, u.getId())
                .orElseThrow(() -> new SecurityException("Oturum bulunamadı veya yetkisiz erişim!"));
        conversationRepository.delete(conversation);

    }
}
