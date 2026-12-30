package com.example.demo.Bussiness;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class GeminiServiceImplTest {

    @Mock
    private ChatModel chatModel;

    @Test
    void resolveMimeTypeDoesNotDefaultUnknownFilesToPng() {
        assertEquals("application/pdf",
                GeminiServiceImpl.resolveMimeType(null, "ders.pdf", "https://host/ders.pdf"));
        assertEquals("image/jpeg",
                GeminiServiceImpl.resolveMimeType("application/octet-stream", "foto.jpeg", "https://host/1.jpeg"));
        assertEquals("application/vnd.openxmlformats-officedocument.wordprocessingml.document",
                GeminiServiceImpl.resolveMimeType(null, "odev.docx", "https://host/odev.docx"));
        assertEquals("application/octet-stream",
                GeminiServiceImpl.resolveMimeType(null, "arsiv.zip", "https://host/arsiv.zip"));
    }

    @Test
    void curlyBracesInCodeNotesAndAttachmentsWorkSafely(@TempDir Path tempDir) throws Exception {
        Path pngFile = tempDir.resolve("sekil.png");
        Files.write(pngFile, new byte[]{(byte) 0x89, 'P', 'N', 'G'});

        Path txtFile = tempDir.resolve("ek_bilgi.txt");
        Files.writeString(txtFile, "Metin dosyasindaki onemli satir");

        GeminiServiceImpl service = new GeminiServiceImpl(chatModel);
        when(chatModel.call(any(Prompt.class)))
                .thenReturn(new ChatResponse(List.of(new Generation(new AssistantMessage("Yanıt hazır")))));

        Map<String, Object> ctx = new HashMap<>();
        ctx.put("title", "Java Kod Notu");
        ctx.put("content", "public class Main { public static void main(String[] args) { System.out.println(\"{json}\"); } }");
        ctx.put("attachments", List.of(
                Map.of("fileName", "rapor.docx", "fileUrl", "https://example.com/rapor.docx", "fileType", "application/octet-stream"),
                Map.of("fileName", "sekil.png", "fileUrl", pngFile.toUri().toString(), "fileType", "image/png"),
                Map.of("fileName", "ek_bilgi.txt", "fileUrl", txtFile.toUri().toString(), "fileType", "text/plain")
        ));

        String answer = service.generateResponse("Kodu açıkla", List.of(ctx), List.of());
        assertEquals("Yanıt hazır", answer);

        ArgumentCaptor<Prompt> promptCaptor = ArgumentCaptor.forClass(Prompt.class);
        verify(chatModel).call(promptCaptor.capture());

        Prompt captured = promptCaptor.getValue();
        SystemMessage sysMsg = (SystemMessage) captured.getInstructions().get(0);
        UserMessage usrMsg = (UserMessage) captured.getInstructions().get(1);

        assertTrue(sysMsg.getText().contains("public class Main {"));
        assertTrue(sysMsg.getText().contains("[doğrudan okunamayan dosya biçimi]"));
        assertFalse(sysMsg.getText().contains("Metin dosyasindaki onemli satir"),
                "SSRF koruması file:// şemasından metin indirmeyi engellemeli");
        assertEquals(1, usrMsg.getMedia().size(), "Sadece desteklenen medya (PNG) eklenmeli, DOCX medya olarak gönderilmemeli");
    }

    @Test
    void validateSafeRemoteUriBlocksSsrfTargets() {
        assertThrows(SecurityException.class,
                () -> GeminiServiceImpl.validateSafeRemoteUri("file:///etc/passwd"));
        assertThrows(SecurityException.class,
                () -> GeminiServiceImpl.validateSafeRemoteUri("http://localhost:8081/api/pages/my-list"));
        assertThrows(SecurityException.class,
                () -> GeminiServiceImpl.validateSafeRemoteUri("https://127.0.0.1/secret.txt"));
        assertThrows(SecurityException.class,
                () -> GeminiServiceImpl.validateSafeRemoteUri("http://169.254.169.254/latest/meta-data/"));
        assertThrows(SecurityException.class,
                () -> GeminiServiceImpl.validateSafeRemoteUri("https://169.254.169.254/latest/meta-data/"));
        assertThrows(SecurityException.class,
                () -> GeminiServiceImpl.validateSafeRemoteUri("https://10.0.0.1/internal.txt"));
        assertThrows(SecurityException.class,
                () -> GeminiServiceImpl.validateSafeRemoteUri("https://192.168.1.10/internal.txt"));
    }

    @Test
    void oversizedNoteContentIsTruncatedWithinBudget() {
        GeminiServiceImpl service = new GeminiServiceImpl(chatModel);
        when(chatModel.call(any(Prompt.class)))
                .thenReturn(new ChatResponse(List.of(new Generation(new AssistantMessage("Tamam")))));

        String hugeText = "A".repeat(GeminiServiceImpl.MAX_SINGLE_NOTE_CHARS + 5_000);
        Map<String, Object> ctx = Map.of("title", "Büyük Not", "content", hugeText);

        service.generateResponse("Özet", List.of(ctx), List.of());

        ArgumentCaptor<Prompt> promptCaptor = ArgumentCaptor.forClass(Prompt.class);
        verify(chatModel).call(promptCaptor.capture());
        SystemMessage sysMsg = (SystemMessage) promptCaptor.getValue().getInstructions().get(0);
        assertTrue(sysMsg.getText().contains("...[not içeriği uzunluk sınırı nedeniyle kısaltıldı]..."));
    }
}
