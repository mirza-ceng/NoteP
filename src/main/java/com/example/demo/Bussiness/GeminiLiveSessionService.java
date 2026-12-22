package com.example.demo.Bussiness;

import com.example.demo.AuthenticationElements.SecurityContextUtil;
import com.example.demo.DTOs.LiveHistoryTurn;
import com.example.demo.DTOs.LiveSessionRequest;
import com.example.demo.DTOs.LiveSessionResponse;
import com.example.demo.DataAccess.ChatMessageRepository;
import com.example.demo.DataAccess.ConversationRepository;
import com.example.demo.DataAccess.PageRepository;
import com.example.demo.Entities.Attachment;
import com.example.demo.Entities.ChatMessage;
import com.example.demo.Entities.Conversation;
import com.example.demo.Entities.Page;
import com.example.demo.Entities.Role;
import com.example.demo.Entities.User;
import com.example.demo.ExceptionHandling.RateLimitExceededException;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Gemini 4 Live gerçek zamanlı sesli sohbet oturumlarını başlatır:
 * <ul>
 *   <li>Kullanıcı başına hız sınırı (rate-limit) uygular,</li>
 *   <li>Conversation + seçili not yetkilerini ve son 20 ChatMessage geçmişini hazırlar,</li>
 *   <li>Yazılı asistanla aynı kişiliği ({@link GeminiServiceImpl#SYSTEM_INSTRUCTION}) ve {@code search_notes}
 *       aracını {@code bidiGenerateContentSetup} içine kilitleyerek tek kullanımlık Ephemeral Token üretir.</li>
 * </ul>
 */
@Service
public class GeminiLiveSessionService {

    private static final Logger log = LoggerFactory.getLogger(GeminiLiveSessionService.class);
    static final String DEFAULT_LIVE_TITLE = "Sesli Sohbet";

    private static final String VOICE_MODE_SUPPLEMENT = """
            Canlı Sesli Konuşma Ek Kuralları:
            - Şu an kullanıcıyla gerçek zamanlı SESLİ konuşuyorsun.
            - Yanıtlarını doğal konuşma dilinde, kısa, akıcı ve doğrudan kulaktan anlaşılır tut; yıldız (*), diyez (#), tablo çizgisi gibi markdown işaretlerini asla sesli okuma.
            - Kullanıcı kendi notları, dersleri, grupları veya geçmiş kayıtları hakkında seçili notlarda yer almayan bir şey sorarsa tahmin yürütme; hemen "search_notes" aracını çağırıp gerçek notlarına bak.
            """;

    private final ConcurrentHashMap<Long, Deque<Instant>> userSessionWindows = new ConcurrentHashMap<>();

    private final LiveChatProperties liveChatProperties;
    private final GoogleAuthTokenClient googleAuthTokenClient;
    private final ConversationRepository conversationRepository;
    private final ChatMessageRepository chatMessageRepository;
    private final PageRepository pageRepository;
    private final SecurityContextUtil securityContextUtil;
    private final String geminiApiKey;

    public GeminiLiveSessionService(
            LiveChatProperties liveChatProperties,
            GoogleAuthTokenClient googleAuthTokenClient,
            ConversationRepository conversationRepository,
            ChatMessageRepository chatMessageRepository,
            PageRepository pageRepository,
            SecurityContextUtil securityContextUtil,
            @Value("${spring.ai.google.genai.api-key:}") String geminiApiKey) {
        this.liveChatProperties = liveChatProperties;
        this.googleAuthTokenClient = googleAuthTokenClient;
        this.conversationRepository = conversationRepository;
        this.chatMessageRepository = chatMessageRepository;
        this.pageRepository = pageRepository;
        this.securityContextUtil = securityContextUtil;
        this.geminiApiKey = geminiApiKey;
    }

    @Transactional
    public LiveSessionResponse createLiveSession(LiveSessionRequest request) {
        if (!liveChatProperties.isEnabled()) {
            throw new IllegalArgumentException("Canlı sesli sohbet özelliği şu an devre dışı.");
        }

        User user = securityContextUtil.getAuthenticatedUser();
        enforceRateLimit(user.getId());

        Long requestedConversationId = (request != null) ? request.conversationId() : null;
        List<Long> requestedPageIds = (request != null) ? request.pageIds() : null;
        String requestedVoice = (request != null) ? request.voiceName() : null;

        Conversation conversation;
        if (requestedConversationId != null) {
            conversation = conversationRepository.findByIdAndUserId(requestedConversationId, user.getId())
                    .orElseThrow(() -> new SecurityException("Geçersiz oturum veya yetkisiz erişim! ID: " + requestedConversationId));
        } else {
            conversation = conversationRepository.save(new Conversation(user, DEFAULT_LIVE_TITLE));
        }

        LinkedHashSet<Long> uniquePageIds = new LinkedHashSet<>();
        if (requestedPageIds != null) {
            for (Long id : requestedPageIds) {
                if (id != null) {
                    uniquePageIds.add(id);
                }
            }
        }

        List<Page> authorizedPages = resolveAuthorizedPages(uniquePageIds, user.getId());
        conversation.setPages(authorizedPages);

        List<LiveHistoryTurn> initialHistory = loadRecentHistory(conversation.getId());
        String fullSystemPrompt = buildVoiceSystemInstruction(authorizedPages);

        String cleanModel = normalizeModelName(liveChatProperties.getModel());
        String resourceModel = "models/" + cleanModel;
        String voiceName = (requestedVoice != null && !requestedVoice.isBlank())
                ? requestedVoice.trim()
                : liveChatProperties.getDefaultVoice();

        Instant now = Instant.now();
        Instant newSessionExpireAt = now.plusSeconds(Math.max(30, liveChatProperties.getNewSessionWindowSeconds()));
        Instant expireAt = now.plus(Duration.ofMinutes(Math.max(5, liveChatProperties.getSessionTtlMinutes())));

        Map<String, Object> authTokenPayload = buildLockedAuthTokenPayload(
                resourceModel,
                voiceName,
                fullSystemPrompt,
                !initialHistory.isEmpty(),
                newSessionExpireAt,
                expireAt
        );

        String ephemeralToken = googleAuthTokenClient.createEphemeralToken(geminiApiKey, authTokenPayload);

        return new LiveSessionResponse(
                conversation.getId(),
                ephemeralToken,
                cleanModel,
                expireAt.toString(),
                initialHistory
        );
    }

    private void enforceRateLimit(Long userId) {
        if (userId == null) {
            return;
        }
        int maxPerMin = Math.max(1, liveChatProperties.getMaxSessionsPerMinute());
        Instant now = Instant.now();
        Instant cutoff = now.minusSeconds(60);

        Deque<Instant> timestamps = userSessionWindows.computeIfAbsent(userId, k -> new ArrayDeque<>());
        synchronized (timestamps) {
            while (!timestamps.isEmpty() && timestamps.peekFirst().isBefore(cutoff)) {
                timestamps.pollFirst();
            }
            if (timestamps.size() >= maxPerMin) {
                throw new RateLimitExceededException(
                        "Dakikada en fazla " + maxPerMin + " canlı ses oturumu başlatabilirsiniz. Lütfen biraz bekleyin.");
            }
            timestamps.addLast(now);
        }
    }

    private List<Page> resolveAuthorizedPages(LinkedHashSet<Long> uniquePageIds, Long userId) {
        List<Page> authorizedPages = new ArrayList<>();
        if (uniquePageIds.isEmpty()) {
            return authorizedPages;
        }

        List<Page> fetchedPages = pageRepository.findAllAuthorizedWithAttachments(uniquePageIds, userId);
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
        }
        return authorizedPages;
    }

    private List<LiveHistoryTurn> loadRecentHistory(Long conversationId) {
        if (conversationId == null) {
            return List.of();
        }
        List<ChatMessage> recentDesc = chatMessageRepository.findByConversationIdOrderByCreatedDateDescIdDesc(
                conversationId, PageRequest.of(0, 20));
        if (recentDesc.isEmpty()) {
            return List.of();
        }

        List<ChatMessage> chronological = new ArrayList<>(recentDesc);
        Collections.reverse(chronological);

        List<LiveHistoryTurn> turns = new ArrayList<>(chronological.size());
        for (ChatMessage msg : chronological) {
            if (msg.getContent() == null || msg.getContent().isBlank()) {
                continue;
            }
            String liveRole = (msg.getRole() == Role.ASSISTANT) ? "model" : "user";
            turns.add(new LiveHistoryTurn(liveRole, msg.getContent()));
        }
        return turns;
    }

    private String buildVoiceSystemInstruction(List<Page> selectedPages) {
        StringBuilder sb = new StringBuilder();
        sb.append(GeminiServiceImpl.SYSTEM_INSTRUCTION.strip()).append("\n\n");
        sb.append(VOICE_MODE_SUPPLEMENT.strip()).append("\n\n");

        if (selectedPages.isEmpty()) {
            sb.append("Bağlam: Kullanıcı şu an özel bir not seçmedi. Kişisel veya grup notlarıyla ilgili sorularda \"search_notes\" aracını kullan.");
            return sb.toString();
        }

        StringBuilder contextBuilder = new StringBuilder();
        contextBuilder.append("=== KULLANICININ SEÇTİĞİ NOTLAR ===\n");
        for (int i = 0; i < selectedPages.size(); i++) {
            if (contextBuilder.length() >= GeminiServiceImpl.MAX_TOTAL_CONTEXT_CHARS) {
                contextBuilder.append("\n[Toplam bağlam uzunluk sınırına ulaşıldığı için kalan notlar kısaltıldı.]\n");
                break;
            }
            Page note = selectedPages.get(i);
            String title = (note.getTitle() != null && !note.getTitle().isBlank()) ? note.getTitle() : "(Başlıksız)";
            String rawContent = note.getContent() != null ? note.getContent() : "";
            String content = GeminiServiceImpl.truncate(
                    rawContent,
                    GeminiServiceImpl.MAX_SINGLE_NOTE_CHARS,
                    "\n...[not içeriği uzunluk sınırı nedeniyle kısaltıldı]..."
            );

            int remainingBudget = GeminiServiceImpl.MAX_TOTAL_CONTEXT_CHARS - contextBuilder.length();
            if (content.length() > remainingBudget) {
                content = GeminiServiceImpl.truncate(
                        content,
                        Math.max(0, remainingBudget),
                        "\n...[toplam bağlam sınırı nedeniyle kısaltıldı]..."
                );
            }

            contextBuilder.append(String.format("\n--- SEÇİLİ NOT %d ---\n", i + 1));
            contextBuilder.append("Başlık: ").append(title).append("\n");
            contextBuilder.append("İçerik: ").append(content).append("\n");

            if (note.getAttachments() != null) {
                for (Attachment att : note.getAttachments()) {
                    appendAttachmentContextForVoice(att, contextBuilder);
                }
            }
        }

        sb.append("Bağlam:\n").append(contextBuilder);
        return sb.toString();
    }

    private void appendAttachmentContextForVoice(Attachment att, StringBuilder contextBuilder) {
        if (att == null || att.getFileUrl() == null || att.getFileUrl().isBlank()) {
            return;
        }
        String urlStr = att.getFileUrl();
        String displayName = (att.getFileName() != null && !att.getFileName().isBlank())
                ? att.getFileName()
                : GeminiServiceImpl.extractFileNameFromUrl(urlStr);
        String mimeType = GeminiServiceImpl.resolveMimeType(att.getFileType(), displayName, urlStr);

        if (GeminiServiceImpl.isPlainTextMime(mimeType, displayName, urlStr)) {
            if (contextBuilder.length() < GeminiServiceImpl.MAX_TOTAL_CONTEXT_CHARS) {
                try {
                    String textContent = GeminiServiceImpl.downloadTextSnippet(urlStr);
                    contextBuilder.append(String.format("Ekli Metin Dosyası (%s):\n%s\n", displayName, textContent));
                } catch (Exception ex) {
                    log.warn("Sesli oturum bağlamı için metin eki indirilemedi ({}): {}", displayName, ex.getMessage());
                    contextBuilder.append(String.format("Ekli Dosya: %s (Tür: %s) [dosya indirilemedi / okunamadı]\n", displayName, mimeType));
                }
            }
        } else if (GeminiServiceImpl.SUPPORTED_MEDIA_MIMES.contains(mimeType)) {
            contextBuilder.append(String.format(
                    "Ekli Görsel/PDF: %s (Tür: %s) [sesli oturumda yalnızca başlık bilgisi mevcut; görsel/PDF incelemesi için yazılı sohbeti öner]\n",
                    displayName, mimeType));
        } else {
            contextBuilder.append(String.format(
                    "Ekli Dosya: %s (Tür: %s) [doğrudan okunamayan dosya biçimi]\n",
                    displayName, mimeType));
        }
    }

    private Map<String, Object> buildLockedAuthTokenPayload(
            String resourceModel,
            String voiceName,
            String fullSystemPrompt,
            boolean hasInitialHistory,
            Instant newSessionExpireAt,
            Instant expireAt) {

        Map<String, Object> generationConfig = new LinkedHashMap<>();
        generationConfig.put("responseModalities", List.of("AUDIO"));
        generationConfig.put("speechConfig", Map.of(
                "voiceConfig", Map.of(
                        "prebuiltVoiceConfig", Map.of("voiceName", voiceName)
                )
        ));

        Map<String, Object> searchNotesDecl = new LinkedHashMap<>();
        searchNotesDecl.put("name", "search_notes");
        searchNotesDecl.put("behavior", "NON_BLOCKING");
        searchNotesDecl.put("description",
                "Kullanıcının kendi kişisel notlarında ve üyesi olduğu grup notlarında anlamsal (RAG) arama yapar. "
                + "Seçili notlarda yer almayan her not, ders, ödev, grup veya geçmiş kayıt sorusunda bu aracı çağır.");
        searchNotesDecl.put("parameters", Map.of(
                "type", "OBJECT",
                "properties", Map.of(
                        "query", Map.of(
                                "type", "STRING",
                                "description", "Notlarda aranacak soru, konu veya anahtar kelimeler"
                        )
                ),
                "required", List.of("query")
        ));

        Map<String, Object> setup = new LinkedHashMap<>();
        setup.put("model", resourceModel);
        setup.put("generationConfig", generationConfig);
        setup.put("inputAudioTranscription", Map.of());
        setup.put("outputAudioTranscription", Map.of());
        setup.put("sessionResumption", Map.of());
        setup.put("contextWindowCompression", Map.of("slidingWindow", Map.of()));
        if (hasInitialHistory) {
            setup.put("historyConfig", Map.of("initialHistoryInClientContent", true));
        }
        setup.put("systemInstruction", Map.of(
                "parts", List.of(Map.of("text", fullSystemPrompt))
        ));
        setup.put("tools", List.of(Map.of(
                "functionDeclarations", List.of(searchNotesDecl)
        )));

        Map<String, Object> authToken = new LinkedHashMap<>();
        authToken.put("uses", 1);
        authToken.put("newSessionExpireTime", newSessionExpireAt.toString());
        authToken.put("expireTime", expireAt.toString());
        authToken.put("bidiGenerateContentSetup", setup);
        return authToken;
    }

    private static String normalizeModelName(String configuredModel) {
        if (configuredModel == null || configuredModel.isBlank()) {
            return "gemini-4-live";
        }
        String trimmed = configuredModel.trim();
        return trimmed.startsWith("models/") ? trimmed.substring("models/".length()) : trimmed;
    }
}
