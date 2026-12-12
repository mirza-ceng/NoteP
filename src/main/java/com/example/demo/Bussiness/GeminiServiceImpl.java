package com.example.demo.Bussiness;

import com.example.demo.DTOs.ChatContext;
import com.example.demo.DTOs.RetrievedChunk;
import com.example.demo.DTOs.SelectedNoteContext;
import com.example.demo.Entities.ChatMessage;
import com.example.demo.Entities.Role;
import java.io.InputStream;
import java.net.URI;
import java.net.URLConnection;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.content.Media;
import org.springframework.core.io.UrlResource;
import org.springframework.stereotype.Service;
import org.springframework.util.MimeTypeUtils;

/**
 * Google Gemini implementation of {@link IAiService} using Spring AI ChatModel,
 * combining manually selected notes (with multimodal attachments) and RAG-retrieved chunks.
 */
@Service
public class GeminiServiceImpl implements IAiService {

    private static final Logger log = LoggerFactory.getLogger(GeminiServiceImpl.class);

    static final int MAX_SINGLE_NOTE_CHARS = 20_000;
    static final int MAX_TEXT_ATTACHMENT_CHARS = 10_000;
    static final int MAX_TOTAL_CONTEXT_CHARS = 60_000;
    private static final int ATTACHMENT_TIMEOUT_MS = 5_000;

    private static final Set<String> SUPPORTED_MEDIA_MIMES = Set.of(
            "image/png",
            "image/jpeg",
            "image/webp",
            "image/gif",
            "application/pdf"
    );

    private static final String SYSTEM_INSTRUCTION = """
            Sen NoteP uygulamasının akıllı not asistanısın.
            Kurallar:
            1. Kullanıcıya her zaman nazik, net ve Türkçe yanıt ver (kullanıcı açıkça başka bir dil istemedikçe).
            2. Bağlamda iki kaynak bulunabilir: "KULLANICININ SEÇTİĞİ NOTLAR" ve "OTOMATİK BULUNAN İLGİLİ NOT PARÇALARI (RAG)". Her ikisini de dikkate alarak doğru, kaynak not başlığıyla tutarlı yanıt üret.
            3. Ekli görsel veya PDF dosyaları sana multimodal medya olarak iletilmişse içeriklerini doğrudan analiz et.
            4. Bağlamda "[doğrudan okunamayan dosya biçimi]" olarak işaretlenmiş bir ek varsa içeriğini uydurma; dosya adını ve türünü belirterek içeriğin doğrudan okunamadığını dürüstçe açıkla.
            5. Kullanıcı kendi notları, kişisel kayıtları veya geçmiş olayları hakkında soru soruyorsa ve sağlanan bağlamda bu bilgi yoksa ASLA uydurma; notlarında bu bilginin bulunamadığını dürüstçe söyle.
            """;

    private final ChatModel chatModel;

    public GeminiServiceImpl(ChatModel chatModel) {
        this.chatModel = chatModel;
    }

    @Override
    public String generateResponse(ChatContext chatContext) {
        List<Media> mediaList = new ArrayList<>();
        StringBuilder contextBuilder = new StringBuilder();

        List<SelectedNoteContext> selectedNotes = chatContext.selectedNotes();
        List<RetrievedChunk> retrievedChunks = chatContext.retrievedChunks();

        if (selectedNotes.isEmpty() && retrievedChunks.isEmpty()) {
            contextBuilder.append("Kullanıcı şu an herhangi bir not seçmedi ve soruyla eşleşen bir RAG not parçası bulunamadı. Genel bir sohbet yürütüyorsun.");
        } else {
            if (!selectedNotes.isEmpty()) {
                contextBuilder.append("=== KULLANICININ SEÇTİĞİ NOTLAR ===\n");
                for (int i = 0; i < selectedNotes.size(); i++) {
                    if (contextBuilder.length() >= MAX_TOTAL_CONTEXT_CHARS) {
                        contextBuilder.append("\n[Toplam bağlam uzunluk sınırına ulaşıldığı için kalan notlar kısaltıldı.]\n");
                        break;
                    }

                    SelectedNoteContext note = selectedNotes.get(i);
                    String title = (note.title() != null && !note.title().isBlank()) ? note.title() : "(Başlıksız)";
                    String rawContent = note.content() != null ? note.content() : "";
                    String content = truncate(rawContent, MAX_SINGLE_NOTE_CHARS, "\n...[not içeriği uzunluk sınırı nedeniyle kısaltıldı]...");

                    int remainingBudget = MAX_TOTAL_CONTEXT_CHARS - contextBuilder.length();
                    if (content.length() > remainingBudget) {
                        content = truncate(content, Math.max(0, remainingBudget), "\n...[toplam bağlam sınırı nedeniyle kısaltıldı]...");
                    }

                    contextBuilder.append(String.format("\n--- SEÇİLİ NOT %d ---\n", i + 1));
                    contextBuilder.append("Başlık: ").append(title).append("\n");
                    contextBuilder.append("İçerik: ").append(content).append("\n");

                    for (SelectedNoteContext.AttachmentItem att : note.attachments()) {
                        handleSingleAttachment(att.fileName(), att.fileUrl(), att.fileType(), contextBuilder, mediaList);
                    }
                }
            }

            if (!retrievedChunks.isEmpty() && contextBuilder.length() < MAX_TOTAL_CONTEXT_CHARS) {
                contextBuilder.append("\n=== OTOMATİK BULUNAN İLGİLİ NOT PARÇALARI (RAG) ===\n");
                for (int i = 0; i < retrievedChunks.size(); i++) {
                    if (contextBuilder.length() >= MAX_TOTAL_CONTEXT_CHARS) {
                        contextBuilder.append("\n[Toplam bağlam sınırına ulaşıldığı için kalan RAG parçaları eklenmedi.]\n");
                        break;
                    }
                    RetrievedChunk chunk = retrievedChunks.get(i);
                    String chunkHeader = String.format(
                            "\n--- İLGİLİ PARÇA %d (Not: %s | Benzerlik: %.2f) ---\n",
                            i + 1,
                            chunk.pageTitle() != null ? chunk.pageTitle() : "#" + chunk.pageId(),
                            chunk.similarity()
                    );
                    int remainingBudget = MAX_TOTAL_CONTEXT_CHARS - contextBuilder.length() - chunkHeader.length();
                    if (remainingBudget <= 50) {
                        break;
                    }
                    String chunkBody = truncate(chunk.content(), remainingBudget, "\n...[kısaltıldı]...");
                    contextBuilder.append(chunkHeader).append(chunkBody).append("\n");
                }
            }
        }

        List<Message> messages = new ArrayList<>();
        messages.add(new SystemMessage(SYSTEM_INSTRUCTION + "\nBağlam:\n" + contextBuilder));

        for (ChatMessage chatMessage : chatContext.history()) {
            if (chatMessage.getRole() == Role.USER) {
                messages.add(new UserMessage(chatMessage.getContent()));
            } else if (chatMessage.getRole() == Role.ASSISTANT) {
                messages.add(new AssistantMessage(chatMessage.getContent()));
            }
        }

        UserMessage currentUserMessage = UserMessage.builder()
                .text(chatContext.userMessage())
                .media(mediaList)
                .build();
        messages.add(currentUserMessage);

        Prompt prompt = new Prompt(messages);
        return chatModel.call(prompt).getResult().getOutput().getText();
    }

    private void handleSingleAttachment(String fileName, String urlStr, String declaredMimeType,
            StringBuilder contextBuilder, List<Media> mediaList) {
        if (urlStr == null || urlStr.isBlank()) {
            return;
        }
        String displayName = (fileName != null && !fileName.isBlank()) ? fileName : extractFileNameFromUrl(urlStr);
        String mimeType = resolveMimeType(declaredMimeType, displayName, urlStr);

        try {
            if (SUPPORTED_MEDIA_MIMES.contains(mimeType)) {
                UrlResource resource = new UrlResource(URI.create(urlStr));
                mediaList.add(new Media(MimeTypeUtils.parseMimeType(mimeType), resource));
                contextBuilder.append(String.format("Ekli Medya: %s (%s)\n", displayName, mimeType));
            } else if (isPlainTextMime(mimeType, displayName, urlStr)) {
                if (contextBuilder.length() < MAX_TOTAL_CONTEXT_CHARS) {
                    String textContent = downloadTextSnippet(urlStr);
                    contextBuilder.append(String.format("Ekli Metin Dosyası (%s):\n%s\n", displayName, textContent));
                }
            } else {
                contextBuilder.append(String.format(
                        "Ekli Dosya: %s (Tür: %s) [doğrudan okunamayan dosya biçimi]\n",
                        displayName, mimeType));
            }
        } catch (Exception ex) {
            log.warn("Ekli dosya işlenirken hata oluştu, atlanıyor (dosya={}, url={}): {}", displayName, urlStr, ex.getMessage());
            contextBuilder.append(String.format(
                    "Ekli Dosya: %s (Tür: %s) [dosya indirilemedi / okunamadı]\n",
                    displayName, mimeType));
        }
    }

    static String resolveMimeType(String declaredMimeType, String fileName, String urlStr) {
        if (declaredMimeType != null && !declaredMimeType.isBlank()) {
            String normalized = declaredMimeType.split(";")[0].trim().toLowerCase(Locale.ROOT);
            if (!"application/octet-stream".equals(normalized)) {
                return normalized;
            }
        }

        String candidate = ((fileName != null ? fileName : "") + " " + (urlStr != null ? urlStr : ""))
                .toLowerCase(Locale.ROOT);

        if (hasExtension(candidate, ".png")) {
            return "image/png";
        } else if (hasExtension(candidate, ".jpg") || hasExtension(candidate, ".jpeg")) {
            return "image/jpeg";
        } else if (hasExtension(candidate, ".webp")) {
            return "image/webp";
        } else if (hasExtension(candidate, ".gif")) {
            return "image/gif";
        } else if (hasExtension(candidate, ".pdf")) {
            return "application/pdf";
        } else if (hasExtension(candidate, ".txt") || hasExtension(candidate, ".md") || hasExtension(candidate, ".log")) {
            return "text/plain";
        } else if (hasExtension(candidate, ".csv")) {
            return "text/csv";
        } else if (hasExtension(candidate, ".json")) {
            return "application/json";
        } else if (hasExtension(candidate, ".docx")) {
            return "application/vnd.openxmlformats-officedocument.wordprocessingml.document";
        } else if (hasExtension(candidate, ".xlsx")) {
            return "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet";
        }
        return "application/octet-stream";
    }

    private static boolean hasExtension(String candidate, String ext) {
        return candidate.endsWith(ext) || candidate.contains(ext + " ") || candidate.contains(ext + "?");
    }

    private static boolean isPlainTextMime(String mimeType, String fileName, String urlStr) {
        if (mimeType.startsWith("text/") || "application/json".equals(mimeType) || "application/xml".equals(mimeType)) {
            return true;
        }
        String candidate = ((fileName != null ? fileName : "") + " " + (urlStr != null ? urlStr : ""))
                .toLowerCase(Locale.ROOT);
        return hasExtension(candidate, ".txt") || hasExtension(candidate, ".md")
                || hasExtension(candidate, ".csv") || hasExtension(candidate, ".json");
    }

    private String downloadTextSnippet(String urlStr) throws Exception {
        URLConnection conn = URI.create(urlStr).toURL().openConnection();
        conn.setConnectTimeout(ATTACHMENT_TIMEOUT_MS);
        conn.setReadTimeout(ATTACHMENT_TIMEOUT_MS);
        try (InputStream in = conn.getInputStream()) {
            byte[] bytes = in.readNBytes(MAX_TEXT_ATTACHMENT_CHARS * 4);
            String text = new String(bytes, StandardCharsets.UTF_8);
            int budget = Math.min(MAX_TEXT_ATTACHMENT_CHARS, Math.max(0, MAX_TOTAL_CONTEXT_CHARS - 500));
            return truncate(text, budget, "\n...[dosya içeriği kısaltıldı]...");
        }
    }

    private static String extractFileNameFromUrl(String urlStr) {
        if (urlStr == null) {
            return "unknown";
        }
        String clean = urlStr.split("\\?")[0];
        int slash = clean.lastIndexOf('/');
        return (slash >= 0 && slash < clean.length() - 1) ? clean.substring(slash + 1) : clean;
    }

    private static String truncate(String text, int maxChars, String suffix) {
        if (text == null || text.length() <= maxChars) {
            return text != null ? text : "";
        }
        return text.substring(0, maxChars) + suffix;
    }
}
