package com.example.demo.Bussiness;

import com.example.demo.AuthenticationElements.SecurityContextUtil;
import com.example.demo.DTOs.ChatContext;
import com.example.demo.DTOs.ChatMessageResponse;
import com.example.demo.DTOs.ChatResponse;
import com.example.demo.DTOs.ConversationSummaryResponse;
import com.example.demo.DTOs.LiveToolSearchRequest;
import com.example.demo.DTOs.LiveToolSearchResponse;
import com.example.demo.DTOs.LiveTurnSyncRequest;
import com.example.demo.DTOs.RetrievedChunk;
import com.example.demo.DTOs.SelectedNoteContext;
import com.example.demo.DataAccess.ChatMessageRepository;
import com.example.demo.DataAccess.ConversationRepository;
import com.example.demo.DataAccess.PageRepository;
import com.example.demo.Entities.Attachment;
import com.example.demo.Entities.ChatMessage;
import com.example.demo.Entities.Conversation;
import com.example.demo.Entities.Page;
import com.example.demo.Entities.Role;
import com.example.demo.Entities.User;
import com.example.demo.Rag.RagRetrievalService;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Orchestrates multi-turn AI chat conversations combining manually selected notes
 * and tenant-filtered RAG chunks retrieved via pgvector.
 */
@Service
public class ChatService {

    private final PageRepository pageRepository;
    private final IAiService aiService;
    private final ConversationRepository conversationRepository;
    private final ChatMessageRepository chatMessageRepository;
    private final SecurityContextUtil securityContextUtil;
    private final RagRetrievalService ragRetrievalService;

    public ChatService(PageRepository pageRepository,
            IAiService aiService,
            ConversationRepository conversationRepository,
            ChatMessageRepository chatMessageRepository,
            SecurityContextUtil securityContextUtil,
            RagRetrievalService ragRetrievalService) {
        this.pageRepository = pageRepository;
        this.aiService = aiService;
        this.conversationRepository = conversationRepository;
        this.chatMessageRepository = chatMessageRepository;
        this.securityContextUtil = securityContextUtil;
        this.ragRetrievalService = ragRetrievalService;
    }

    @Transactional
    public ChatResponse handleChatWithContext(String userMessage, List<Long> pageIds, Long conversationId) {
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

        LinkedHashSet<Long> uniquePageIds = new LinkedHashSet<>();
        if (pageIds != null) {
            for (Long id : pageIds) {
                if (id != null) {
                    uniquePageIds.add(id);
                }
            }
        }

        List<Page> authorizedPages = new ArrayList<>();
        List<SelectedNoteContext> selectedNotes = new ArrayList<>();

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

                List<SelectedNoteContext.AttachmentItem> attachmentItems = new ArrayList<>();
                if (page.getAttachments() != null) {
                    for (Attachment attachment : page.getAttachments()) {
                        attachmentItems.add(new SelectedNoteContext.AttachmentItem(
                                attachment.getFileName(),
                                attachment.getFileUrl(),
                                attachment.getFileType()
                        ));
                    }
                }
                selectedNotes.add(new SelectedNoteContext(
                        page.getId(),
                        page.getTitle(),
                        page.getContent(),
                        attachmentItems
                ));
            }
        }
        conversation.setPages(authorizedPages);

        // Complementary tenant-filtered RAG retrieval (excludes already-selected pageIds)
        List<RetrievedChunk> retrievedChunks = ragRetrievalService.retrieveRelevantChunks(
                u.getId(),
                userMessage,
                uniquePageIds
        );

        // En son 20 mesajı çekip kronolojik sıraya (eskiden yeniye) çevir
        List<ChatMessage> recentDesc = chatMessageRepository.findByConversationIdOrderByCreatedDateDescIdDesc(
                conversation.getId(), PageRequest.of(0, 20));
        List<ChatMessage> history = new ArrayList<>(recentDesc);
        java.util.Collections.reverse(history);

        ChatContext chatContext = new ChatContext(userMessage, selectedNotes, retrievedChunks, history);
        String aiResponse = aiService.generateResponse(chatContext);

        chatMessageRepository.save(new ChatMessage(Role.USER, userMessage, conversation));
        chatMessageRepository.save(new ChatMessage(Role.ASSISTANT, aiResponse, conversation));
        return new ChatResponse(conversation.getId(), aiResponse);
    }

    @Transactional(readOnly = true)
    public List<ConversationSummaryResponse> getUserConversations() {
        User u = securityContextUtil.getAuthenticatedUser();
        return conversationRepository.findByUserIdOrderByCreatedDateDesc(u.getId())
                .stream()
                .map(c -> new ConversationSummaryResponse(c.getId(), c.getTitle(), c.getCreatedDate()))
                .toList();
    }

    @Transactional(readOnly = true)
    public List<ChatMessageResponse> getConversationMessages(Long conversationId) {
        User u = securityContextUtil.getAuthenticatedUser();
        if (!conversationRepository.existsByIdAndUserId(conversationId, u.getId())) {
            throw new SecurityException("Oturum bulunamadı veya yetkisiz erişim!");
        }

        return chatMessageRepository.findByConversationIdOrderByCreatedDateAscIdAsc(conversationId)
                .stream()
                .map(m -> new ChatMessageResponse(m.getId(), m.getRole(), m.getContent(), m.getCreatedDate()))
                .toList();
    }

    @Transactional
    public void deleteConversation(Long conversationId) {
        User u = securityContextUtil.getAuthenticatedUser();
        Conversation conversation = conversationRepository.findByIdAndUserId(conversationId, u.getId())
                .orElseThrow(() -> new SecurityException("Oturum bulunamadı veya yetkisiz erişim!"));
        conversationRepository.delete(conversation);
    }

    @Transactional(readOnly = true)
    public LiveToolSearchResponse searchNotesForLiveTool(LiveToolSearchRequest request) {
        User u = securityContextUtil.getAuthenticatedUser();
        LinkedHashSet<Long> excludedIds = new LinkedHashSet<>();
        if (request.excludedPageIds() != null) {
            for (Long id : request.excludedPageIds()) {
                if (id != null) {
                    excludedIds.add(id);
                }
            }
        }
        List<RetrievedChunk> chunks = ragRetrievalService.retrieveRelevantChunksForTool(
                u.getId(),
                request.query(),
                excludedIds
        );
        return new LiveToolSearchResponse(chunks);
    }

    @Transactional
    public List<ChatMessageResponse> syncLiveTurn(Long conversationId, LiveTurnSyncRequest request) {
        User u = securityContextUtil.getAuthenticatedUser();
        Conversation conversation = conversationRepository.findByIdAndUserId(conversationId, u.getId())
                .orElseThrow(() -> new SecurityException("Oturum bulunamadı veya yetkisiz erişim!"));

        if (request == null) {
            return List.of();
        }

        List<ChatMessageResponse> savedResponses = new ArrayList<>();
        String userText = request.userTranscript() != null ? request.userTranscript().trim() : "";
        String assistantText = request.assistantTranscript() != null ? request.assistantTranscript().trim() : "";

        if (!userText.isEmpty()) {
            if (GeminiLiveSessionService.DEFAULT_LIVE_TITLE.equals(conversation.getTitle())) {
                String newTitle = userText.length() > 30 ? userText.substring(0, 30) + "..." : userText;
                conversation.setTitle(newTitle);
                conversationRepository.save(conversation);
            }
            ChatMessage userMsg = chatMessageRepository.save(new ChatMessage(Role.USER, userText, conversation));
            savedResponses.add(new ChatMessageResponse(userMsg.getId(), userMsg.getRole(), userMsg.getContent(), userMsg.getCreatedDate()));
        }

        if (!assistantText.isEmpty()) {
            ChatMessage assistantMsg = chatMessageRepository.save(new ChatMessage(Role.ASSISTANT, assistantText, conversation));
            savedResponses.add(new ChatMessageResponse(assistantMsg.getId(), assistantMsg.getRole(), assistantMsg.getContent(), assistantMsg.getCreatedDate()));
        }

        return savedResponses;
    }
}
