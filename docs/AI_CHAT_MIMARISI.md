# NoteP AI Chat & RAG Mimarisi

Bu doküman, NoteP uygulamasındaki yapay zeka (AI) sohbet sisteminin ve **PostgreSQL `pgvector` tabanlı RAG (Retrieval-Augmented Generation)** katmanının güncel mimarisini, veri akışını ve bileşenlerini canlı kod tabanıyla birebir uyumlu olarak açıklar.

> **Son Güncelleme:** `ChatContext` taşıyıcısı, `JOIN FETCH` ile N+1 çözümü, son 20 mesajın `DescIdDesc` + `Collections.reverse` ile doğru kronolojik sırayla çekilmesi, `SystemMessage` + karakter bütçesi (`20k`/`10k`/`60k`), halüsinasyon önleme kuralı (#5), gerçek MIME/metin eki işleme ve çoklu grup (`group_pages`) destekli asenkron `pgvector` RAG modülü (`gemini-embedding-001`, `768` boyut, `0.45` eşik) aktif durumdadır.

---

## 1. GENEL BAKIŞ

NoteP AI sohbet sistemi iki tamamlayıcı bağlam modunu tek bir `POST /api/chat` uç noktasında birleştirir:

1. **Manuel Not Bağlamı (`pageIds` dolu – Odak Modu):** Kullanıcı belirli notları seçtiğinde sistem bu notları ve ekli dosyalarını (`PageRepository.findAllAuthorizedWithAttachments` ile tek sorguda) çeker. Varsayılan olarak `notep.rag.combine-with-manual=false` olduğu için AI yalnızca seçilen notlara ve multimodal/metin eklerine odaklanır (ekstra RAG tokenı harcanmaz).
2. **Otomatik RAG Bağlamı (`pageIds` boş veya `combine-with-manual=true`):** `RagRetrievalService`, kullanıcının sorusunu `gemini-embedding-001` (`768` boyut) ile vektöre çevirip `document_chunk` tablosunda **yalnızca kullanıcının kendi notları ve üyesi olduğu grupların (`group_pages` + `group_members`) notları** arasında kosinüs benzerliğiyle (`similarity >= 0.45`, `top-k = 5`) arama yapar.

### Temel Özellikler

- **Çoklu Mesaj (Multi-Turn) Sohbet:** `conversationId` ile mevcut sohbete devam edilir; en son 20 mesaj (`findByConversationIdOrderByCreatedDateDescIdDesc` ile çekilip `Collections.reverse` ile ters çevrilerek) kronolojik sırayla iletilir. Yeni sohbette üretilen `conversation.getId()` yanıtta döner.
- **Asenkron RAG İndeksleme (`RagIndexingService`):** `PageService` ve `GroupService` üzerindeki not oluşturma, güncelleme ve silme olayları `PageIndexEvent` (`UPSERT` / `DELETE`) üzerinden `@TransactionalEventListener(AFTER_COMMIT)` + `@Async("ragTaskExecutor")` ile arka planda işlenir. Uygulama açılışında henüz indekslenmemiş notlar backfill edilir.
- **Çoklu Ortam (Multimodal) & Düz Metin Ekleri:** Seçili notlara ekli görseller (`image/png`, `image/jpeg`, `image/webp`, `image/gif`) ve `application/pdf` dosyaları multimodal `Media` olarak; `.txt`, `.md`, `.log`, `.csv`, `.json`, `.xml` dosyaları doğrudan metin olarak indirilir ve bağlama eklenir; okunamayan ikili dosyalar (`.docx`, `.xlsx`, `.zip` vb.) dürüstçe `[doğrudan okunamayan dosya biçimi]` olarak etiketlenir. *(Not: Dosya içerikleri `document_chunk` RAG tablosuna indekslenmez; yalnızca not başlığı ve metni RAG'a indekslenir.)*
- **Bağlam Bütçesi & Şablon Güvenliği:** `SystemPromptTemplate` yerine doğrudan `SystemMessage` kullanılır (`{...}` içeren kod notları çökmez); tekil not `20.000`, metin eki `10.000` ve toplam bağlam `60.000` karakterle sınırlandırılır.
- **Tenant Güvenliği & MySQL Fallback:** Hem manuel not erişimi (`findAllAuthorizedWithAttachments`) hem RAG araması (`DocumentChunkRepository`) `user_id` + `group_pages` + `group_members` kontrolü yapar; yetkisiz erişimde `403 Forbidden` döner. Veritabanı MySQL ise uygulama çökmeden uyarı loglar ve RAG devre dışı kalarak manuel not bağlamıyla çalışmaya devam eder.

---

## 2. MİMARİ KATMANLAR

```text
┌─────────────────────────────────────────────────────────────────────────┐
│                         ChatController (REST)                           │
│   POST /api/chat  |  GET /api/chat/conversations[/{id}]  |  DELETE      │
├─────────────────────────────────────────────────────────────────────────┤
│                         ChatService (Orkestrasyon)                      │
│   • SecurityContextUtil ile kimlik doğrulama                            │
│   • Conversation doğrulama / oluşturma (multi-turn)                     │
│   • PageRepository.findAllAuthorizedWithAttachments() (tek JOIN FETCH)  │
│   • RagRetrievalService.retrieveRelevantChunks() (tenant filtreli RAG)  │
│   • ChatMessageRepository...DescIdDesc(0, 20) + Collections.reverse()   │
│   • ChatContext(userMessage, selectedNotes, retrievedChunks, history)   │
├───────────────────────────────────────┬─────────────────────────────────┤
│      IAiService → GeminiServiceImpl   │      Rag/ (pgvector Modülü)     │
│  • Doğrudan SystemMessage + bütçe     │  • PgVectorSchemaInitializer    │
│  • Halüsinasyon önleme kuralları      │  • TextChunker (overlap'li)     │
│  • Seçili notlar + RAG parçaları      │  • RagIndexingService (@Async)  │
│  • Gerçek MIME + Media / metin eki    │  • DocumentChunkRepository      │
│  • Google Gemini 2.5 Flash ChatModel  │  • gemini-embedding-001 (768d)  │
└───────────────────────────────────────┴─────────────────────────────────┘
```

---

## 3. BİLEŞENLERİN DETAYLI İNCELEMESİ

### 3.1 ChatController (`Controllers/ChatController.java`)

- `POST /api/chat` → `@Valid @RequestBody ChatRequest` alır, `ChatResponse(conversationId, response)` döner.
- `GET /api/chat/conversations` → Kullanıcının tüm sohbet oturumlarını (`createdDate DESC`) listeler.
- `GET /api/chat/conversations/{id}` → Bir oturumun mesaj geçmişini (`createdDate ASC, id ASC`) döner.
- `DELETE /api/chat/conversations/{id}` → Oturumu ve mesajlarını siler (`204 No Content`).

### 3.2 DTO ve Bağlam Taşıyıcıları (`DTOs/`)

- **`ChatRequest(String message, List<Long> pageIds, Long conversationId)`**: `message` zorunludur (`@NotBlank`); `pageIds` ve `conversationId` opsiyoneldir.
- **`ChatResponse(Long conversationId, String response)`**: Aktif oturum ID'si ve AI yanıt metni.
- **`ChatContext(String userMessage, List<SelectedNoteContext> selectedNotes, List<RetrievedChunk> retrievedChunks, List<ChatMessage> history)`**: `ChatService` ile `IAiService` arasındaki tip güvenli tekil taşıyıcı record.
- **`SelectedNoteContext(Long pageId, String title, String content, List<AttachmentItem> attachments)`**: Seçili notun metni ve eklerinin (`fileName`, `fileUrl`, `fileType`) özeti.
- **`RetrievedChunk(Long pageId, String pageTitle, int chunkIndex, String content, double similarity)`**: `pgvector` aramasından dönen ilgili not parçası ve kosinüs benzerlik skoru.

### 3.3 ChatService (`Bussiness/ChatService.java`)

```java
@Transactional
public ChatResponse handleChatWithContext(String userMessage, List<Long> pageIds, Long conversationId) {
    User u = securityContextUtil.getAuthenticatedUser();
    Conversation conversation;
    if (conversationId != null) {
        conversation = conversationRepository.findByIdAndUserId(conversationId, u.getId())
                .orElseThrow(() -> new SecurityException("Geçersiz oturum veya yetkisiz erişim! ID: " + conversationId));
    } else {
        String title = userMessage.length() > 30 ? userMessage.substring(0, 30) + "..." : userMessage;
        conversation = conversationRepository.save(new Conversation(u, title));
    }

    LinkedHashSet<Long> uniquePageIds = new LinkedHashSet<>();
    if (pageIds != null) {
        for (Long id : pageIds) {
            if (id != null) uniquePageIds.add(id);
        }
    }

    List<Page> authorizedPages = new ArrayList<>();
    List<SelectedNoteContext> selectedNotes = new ArrayList<>();
    if (!uniquePageIds.isEmpty()) {
        List<Page> fetchedPages = pageRepository.findAllAuthorizedWithAttachments(uniquePageIds, u.getId());
        // Eksik veya yetkisiz tek bir ID bile varsa SecurityException (HTTP 403) fırlatılır
        ...
    }
    conversation.setPages(authorizedPages);

    // Tenant filtreli pgvector RAG araması (varsayılan combine-with-manual=false iken uniquePageIds doluysa atlanır)
    List<RetrievedChunk> retrievedChunks = ragRetrievalService.retrieveRelevantChunks(
            u.getId(), userMessage, uniquePageIds);

    // En son 20 mesajı çekip kronolojik sıraya (eskiden yeniye) çevir
    List<ChatMessage> recentDesc = chatMessageRepository.findByConversationIdOrderByCreatedDateDescIdDesc(
            conversation.getId(), PageRequest.of(0, 20));
    List<ChatMessage> history = new ArrayList<>(recentDesc);
    Collections.reverse(history);

    ChatContext chatContext = new ChatContext(userMessage, selectedNotes, retrievedChunks, history);
    String aiResponse = aiService.generateResponse(chatContext);

    chatMessageRepository.save(new ChatMessage(Role.USER, userMessage, conversation));
    chatMessageRepository.save(new ChatMessage(Role.ASSISTANT, aiResponse, conversation));
    return new ChatResponse(conversation.getId(), aiResponse);
}
```

### 3.4 IAiService & GeminiServiceImpl (`Bussiness/IAiService.java`, `GeminiServiceImpl.java`)

`IAiService`, birincil metot olarak `String generateResponse(ChatContext chatContext)` tanımlar (geriye dönük 3 parametreli `default` adaptör metodu korunmuştur).

`GeminiServiceImpl` içerisindeki temel mekanizmalar:
- **Karakter Bütçeleri:**
  - `MAX_SINGLE_NOTE_CHARS = 20_000`
  - `MAX_TEXT_ATTACHMENT_CHARS = 10_000`
  - `MAX_TOTAL_CONTEXT_CHARS = 60_000`
  - `ATTACHMENT_TIMEOUT_MS = 5_000`
- **Sistem Yönergesi (`SYSTEM_INSTRUCTION`):**
  1. Nazik, net ve Türkçe yanıt üretme.
  2. `"KULLANICININ SEÇTİĞİ NOTLAR"` ve `"OTOMATİK BULUNAN İLGİLİ NOT PARÇALARI (RAG)"` bölümlerini kaynak not başlığıyla tutarlı kullanma.
  3. Multimodal medya (`image/*`, `application/pdf`) iletilmişse doğrudan analiz etme.
  4. `[doğrudan okunamayan dosya biçimi]` etiketli eklerde içerik uydurmama.
  5. Kişisel notlar veya geçmiş kayıtlar hakkında sorulan bilgi bağlamda yoksa **asla uydurmama** ve notlarda bulunamadığını dürüstçe belirtme.
- **Mesaj Dizilimi:**
  1. `SystemMessage(SYSTEM_INSTRUCTION + "\nBağlam:\n" + contextBuilder)`
  2. `history` içindeki son 20 mesaj (`UserMessage` / `AssistantMessage`)
  3. `UserMessage.builder().text(chatContext.userMessage()).media(mediaList).build()`

---

## 4. PGVECTOR RAG MODÜLÜ (`com.example.demo.Rag`)

| Sınıf | Sorumluluk |
| --- | --- |
| `RagProperties` | `notep.rag.*` ayarlarını (`enabled`, `embeddingDimension=768`, `chunkSize=1200`, `chunkOverlap=180`, `topK=5`, `similarityThreshold=0.45`, `backfillOnStartup=true`, `combineWithManual=false`) bağlar. |
| `RagAsyncConfig` | `@EnableAsync` ve arka plan indeksleme için `ragTaskExecutor` thread havuzunu yapılandırır. |
| `PgVectorSchemaInitializer` | Bağlı veritabanı PostgreSQL ise `CREATE EXTENSION IF NOT EXISTS vector`, `document_chunk` tablosu ve HNSW kosinüs indeksini (`vector_cosine_ops`) otomatik oluşturur; hazır olduğunda `RagReadyForBackfillEvent` yayınlar. MySQL ise çökmeden `vectorStoreReady=false` bırakır. |
| `TextChunker` | Not başlığını her parçaya önekleyerek (`Başlık: ...\n\n...`) paragraf/cümle sınırlarına duyarlı `1200` karakterlik ve `180` karakter örtüşmeli (overlap) parçalara böler. |
| `PageIndexEvent` | `PageService` ve `GroupService` tarafından yayınlanan `UPSERT` veya `DELETE` domain olayı. |
| `RagIndexingService` | `@TransactionalEventListener(phase = AFTER_COMMIT)` + `@Async("ragTaskExecutor")` ile not kaydedildikten/güncellendikten sonra `EmbeddingModel` (`gemini-embedding-001`) üzerinden vektör üretip `document_chunk` tablosunu günceller; uygulama açılışında eksik notları backfill eder. |
| `DocumentChunkRepository` | `JdbcTemplate` / `NamedParameterJdbcTemplate` ile batch vektör yazımı ve çoklu grup (`group_pages` + `group_members`) destekli kosinüs benzerliği araması yürütür. |
| `RagRetrievalService` | Sorgu anında `combineWithManual` kontrolü yapar, kullanıcı mesajını embed eder ve yetkili top-K parçaları döndürür. |

### `DocumentChunkRepository` Tenant Filtreli Vektör Sorgusu

```sql
SELECT dc.page_id,
       p.title AS page_title,
       dc.chunk_index,
       dc.content,
       (1 - (dc.embedding <=> CAST(:queryVector AS vector))) AS similarity
FROM document_chunk dc
JOIN page p ON p.page_id = dc.page_id
WHERE (
        dc.user_id = :userId
        OR EXISTS (
            SELECT 1
            FROM group_pages gp
            JOIN group_members gm ON gm.group_id = gp.group_id
            WHERE gp.page_id = dc.page_id
              AND gm.user_id = :userId
        )
      )
  AND dc.page_id NOT IN (:excludedPageIds)
  AND (1 - (dc.embedding <=> CAST(:queryVector AS vector))) >= :threshold
ORDER BY dc.embedding <=> CAST(:queryVector AS vector) ASC
LIMIT :topK
```

> **Avantaj:** Grup üyeliği ve not-grup paylaşımı sorgu anında canlı olarak `group_pages` ve `group_members` tablolarından kontrol edildiği için, bir not yeni bir gruba eklendiğinde veya gruptan çıkarıldığında yeniden embedding üretmeye gerek kalmadan erişim yetkisi anında güncellenir.

---

## 5. DOSYA VE MEDYA DESTEĞİ (`GeminiServiceImpl`)

| Kategori | Uzantı / MIME Tipi | İşlenme Şekli |
| --- | --- | --- |
| **Multimodal Medya** | `image/png`, `image/jpeg` (`.jpg`/`.jpeg`), `image/webp`, `image/gif`, `application/pdf` | `UrlResource` → Spring AI `Media` nesnesi olarak doğrudan Gemini 2.5 Flash'a iletilir. |
| **Düz Metin Dosyaları** | `text/*`, `application/json`, `application/xml` (`.txt`, `.md`, `.log`, `.csv`, `.json`) | `5 sn` timeout ve `10.000` karakter bütçesiyle UTF-8 metin olarak indirilip prompt bağlamına gömülür. |
| **Diğer İkili Dosyalar** | `.docx`, `.xlsx`, `.zip`, `application/octet-stream` vb. | Yanlış MIME ile gönderilmez; bağlama `[doğrudan okunamayan dosya biçimi]` notu düşülür. |

---

## 6. VERİ MODELİ (Multi-Turn Sohbet)

- **`Conversation` (`conversation` tablosu):** `id`, `title` (ilk mesajın ilk 30 karakteri), `createdDate`, `user` (`ManyToOne`), `messages` (`OneToMany`, `orphanRemoval = true`), `pages` (`ManyToMany` → `conversation_pages`, son mesajda aktif seçilen yetkili notlar).
- **`ChatMessage` (`chat_message` tablosu):** `id`, `role` (`USER` / `ASSISTANT`), `content` (`TEXT`), `createdDate`, `conversation` (`ManyToOne`).

---

## 7. UÇTAN UCA VERİ AKIŞI

```text
İstemci               ChatController       ChatService               PageRepository / RagRetrievalService        GeminiServiceImpl (Gemini 2.5 Flash)
  │                         │                   │                                    │                                           │
  │ POST /api/chat          │                   │                                    │                                           │
  │ {message, pageIds, id}  │                   │                                    │                                           │
  │────────────────────────>│                   │                                    │                                           │
  │                         │ handleChat...     │                                    │                                           │
  │                         │──────────────────>│                                    │                                           │
  │                         │                   │ 1. Kullanıcı & Conversation doğrula│                                           │
  │                         │                   │ 2. pageIds doluysa tek JOIN FETCH  │                                           │
  │                         │                   │───────────────────────────────────>│                                           │
  │                         │                   │ 3. pageIds boşsa pgvector RAG ara  │                                           │
  │                         │                   │───────────────────────────────────>│ (gemini-embedding-001 + cosine >= 0.45)   │
  │                         │                   │ 4. Son 20 mesajı çek (Desc+reverse)│                                           │
  │                         │                   │ 5. generateResponse(ChatContext)   │                                           │
  │                         │                   │───────────────────────────────────────────────────────────────────────────────>│
  │                         │                   │                                    │  SystemMessage + History + UserMessage    │
  │                         │                   │<───────────────────────────────────────────────────────────────────────────────│
  │                         │                   │ 6. USER ve ASSISTANT mesajı kaydet │                                           │
  │                         │ ChatResponse      │                                    │                                           │
  │<────────────────────────│<──────────────────│                                    │                                           │
```

---

## 8. API UÇ NOKTALARI VE TEKNOLOJİ ÖZETİ

| Method | Endpoint | Auth | Açıklama |
| --- | --- | --- | --- |
| `POST` | `/api/chat` | Evet | Seçili not bağlamlı veya otomatik `pgvector` RAG destekli sohbet |
| `GET` | `/api/chat/conversations` | Evet | Kullanıcının sohbet oturumlarını listeler (`createdDate DESC`) |
| `GET` | `/api/chat/conversations/{id}` | Evet | Oturumun mesaj geçmişini kronolojik (`createdDate ASC, id ASC`) getirir |
| `DELETE` | `/api/chat/conversations/{id}` | Evet | Oturumu ve mesajlarını siler (`204 No Content`) |

| Bileşen | Teknoloji |
| --- | --- |
| Sohbet Modeli | Google `gemini-2.5-flash` (`spring-ai-starter-model-google-genai`) |
| Embedding Modeli | Google `gemini-embedding-001` (`768` boyut, `spring-ai-starter-model-google-genai-embedding`) |
| Vektör Veritabanı | PostgreSQL 16 + `pgvector` (HNSW `vector_cosine_ops` indeksi) |
| Dosya Depolama | Supabase S3 (AWS SDK S3 v2) |
