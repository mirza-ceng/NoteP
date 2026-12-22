# NoteP – AI Modülü Analiz Raporu ve RAG Yol Haritası

> **Durum Notu (Güncel):** Bu dokümanda planlanan **Aşama 0 (kusur kapatma)** ile **Aşama 1–5 (`pgvector` şeması, `TextChunker`, `gemini-embedding-001` ile asenkron indeksleme, `group_pages` + `group_members` çoklu grup destekli tenant filtreli retrieval, `0.45` benzerlik eşiği, `ChatContext` arayüzü ve `combine-with-manual` ayarı)** kodlanıp birim testleriyle (`22/22`) doğrulandı. Güncel kurulum ve mimari detaylar için [`README.md`](../README.md), [`AI_CHAT_MIMARISI.md`](./AI_CHAT_MIMARISI.md) ve [`PROJE_ANALIZ_VE_YAPILACAKLAR.md`](./PROJE_ANALIZ_VE_YAPILACAKLAR.md) dosyalarına bakınız.
>
> **Amaç:** NoteP projesinin mevcut AI (chat) mimarisinin mevcut durumunu ve kusurlarını özetlemek, ardından eklenmesi planlanan **RAG** (Retrieval-Augmented Generation) mimarisi için adım adım yol haritası sunmak.
> **Kapsam:** `ChatController` → `ChatService` → `IAiService` → `GeminiServiceImpl`, ilgili entity/repository'ler, konfigürasyon ve mevcut dokümanlar (AI_CHAT_MIMARISI.md, IS_MANTIGI.md) incelenmiştir.

---

## 1. Mevcut Mimari (Nasıl Çalışıyor)

```
ChatController (/api/chat, JWT korumalı)
   │  POST /api/chat                      → chatService.handleChatWithContext(message, pageIds, conversationId)
   │  GET  /api/chat/conversations
   │  GET  /api/chat/conversations/{id}
   │  DELETE /api/chat/conversations/{id}
   ▼
ChatService (orkestrasyon)
   • Kimlik doğrulama (SecurityContextUtil)
   • Conversation doğrula/oluştur (multi-turn)
   • Not erişim kontrolü per-page
   • Bağlam paketi {title, content, fileUrls}
   • Son 20 mesajı yükle
   • User+Assistant mesajlarını kaydet
   ▼
IAiService (interface)
   ▲
GeminiServiceImpl  →  Spring AI ChatModel  →  Google Gemini 2.5 Flash
   • SystemPromptTemplate oluştur
   • Notları "--- NOT N ---" metin formatına çevir
   • Ekli dosya URL'lerini UrlResource → Media (MIME tahminiyle)
   • Geçmiş mesajları UserMessage/AssistantMessage'a çevir
```

**Kullanılan teknoloji:** Spring Boot 3.3.4, Spring AI 1.1.0-M3 (`ChatModel`), Google GenAI starter, Gemini 2.5 Flash, MySQL(lokal)/PostgreSQL(Render prod), Supabase S3, Lombok, JWT (jjwt 0.12.5).

Mevcut sistem **geri getirme (retrieval) yapmaz** — yani klasik bir "tüm bağlamı doldur, modele ver" yaklaşımıdır. RAG yok, embedding yok, vektör veritabanı yok. Kullanıcı `pageIds` ile notları **elle seçer**, sistem seçilen notların **tüm içeriğini** prompt'a basar.

---

## 2. Tespit Edilen Kusurlar (Kod içinde doğrulandı)

### A. Güvenlik / Yetkilendirme

| # | Seviye | Konum | Sorun |
|---|--------|-------|-------|
| A1 | 🔴 Yüksek | `ChatService.java:77-78` | `findAllById(pageIds)` erişim kontrolü **olmadan** tüm sayfaları çeker ve `conversation.setPages(pages)` ile **yetkisiz sayfaları `conversation_pages` join tablosuna yazar.** Yetki kontrolü (satır 83) yalnızca bağlam üretiminde yapılıyor; join tablosuna yetkisiz ilişki eklenmiş oluyor → veri sızıntısı / ilişki bütünlüğü riski. |
| A2 | 🟠 Orta | `GlobalExceptionHandler.java` | `SecurityException` bir `RuntimeException` olduğundan tümü **HTTP 400** döner. Yetkisiz erişim (aslında **403**) ile kötü istek (400) karıştırılıyor. |
| A3 | 🟠 Orta | `application.properties` | DB parolası, Supabase S3 secret key, JWT secret **şifreli değil** repo içinde fallback olarak gömülü (env ile override edilebilse de). |
| A4 | 🟡 Düşük | `ChatController:25` | `@CrossOrigin(origins="*")` + Bearer token. CSRF riski düşük ama üretimde wildcard CORS kötü pratik. |

### B. Fonksiyonel Hatalar

| # | Seviye | Konum | Sorun |
|---|--------|-------|-------|
| B1 | 🟠 Orta | `ChatService.java:110` | **Yeni sohbette `ChatResponse` yanlış ID döndürüyor:** `return new ChatResponse(conversationId, aiResponse)` — parametre olarak gelen `conversationId` (yeni sohbette `null`) döner; gerçek ID `conversation.getId()` yerine. Dokümanda (M5) not edilmiş ama kodda **hâlâ duruyor**. İstemci yeni sohbette `conversationId: null` görür → devam sohbeti bozulur. |
| B2 | 🟡 Düşük | `ChatService:78` | `setPages(pages)` her istekte yalnızca gelen `pageIds`'i yazar. İstemci tam listeyi göndermezse önceki sayfa eşleşmeleri **sessizce silinir** (kural K11 ile tutarlı ama davranış net değil). |
| B3 | 🟡 Düşük | `ChatService:107-109` | AI çağrısı başarısız olursa `@Transactional` **her şeyi rollback eder** → kullanıcı mesajı da kaybolur ve 400 döner. Retry yok, hata sonrası kullanıcı mesajını kaybetmemek için akış zayıf. |

### C. Prompt / Yanıt Kalitesi

| # | Seviye | Konum | Sorun |
|---|--------|-------|-------|
| C1 | 🟠 Orta | `GeminiServiceImpl:43-49` | **Asıl yönlendirme promptu yoruma alınmış.** Aktif system prompt yalnızca *"Sen NoteP uygulamasının akıllı asistanısın. Kullanıcıya uygun biçimde cevap ver."* — dosyalar karşısında dürüstlük, Türkçe yanıt, bağlam kullanımı yönergeleri kapalı. |
| C2 | 🟡 Düşük | `GeminiServiceImpl:69-78` | Bilinmeyen uzantı varsayılan **`image/png`** (M8): `.docx`, `.xlsx` yanlış MIME ile gider. |
| C3 | 🟡 Düşük | `GeminiServiceImpl:79-81` | PDF/TXT dosyaları `Media` part olarak gönderiliyor. Gemini görselleri işler ama keyfi metin belgelerini media kısmında garantili işlemez — belgeler **çözülüp text olarak** bağlama eklenmeli. |
| C4 | 🟠 Orta | `GeminiServiceImpl:53-96` | **Token/uzunluk sınırı yok:** Not içeriği `@Lob TEXT` olabiliyor, `pageIds` sayısı sınırsız. Bağlam budaması ya da chunking olmadığı için prompt şişer → token taşması/maliyet. |
| C5 | 🟡 Düşük | `GeminiServiceImpl:99` | `SystemPromptTemplate` gereksiz; düz `SystemMessage` yeterli. |
| C6 | 🟡 Düşük | `GeminiServiceImpl:120` | **Streaming yok** (`chatModel.call` bloklayıcı). Dokümanda `stream()` öneriliyor ama kullanılmıyor; uzun yanıtta istemci bekler. |
| C7 | 🟡 Düşük | `GeminiServiceImpl:83-87` | `UrlResource` indirme hataları sadece `print`, loglama yok. |
### D. Performans

| # | Seviye | Konum | Sorun |
|---|--------|-------|-------|
| D1 | 🟠 Orta | `ChatService:92` | **N+1 sorgu:** Her page için `getAttachments()` LAZY yüklemesi; döngü içinde tek tek sorgu. `JOIN FETCH` (fetch join) önerilir. |
| D2 | 🟡 Düşük | `application.properties:16-26` | `show-sql=true` + Hibernate `TRACE`/`DEBUG` + Spring `DEBUG` logları üretimde açık → performans ve bilgi sızıntısı. |

### E. Mimari / Bakım

| # | Seviye | Konum | Sorun |
|---|--------|-------|-------|
| E1 | 🟡 Düşük | `ChatService:39-40,22` | Kullanılmayan alanlar `userRepository`, `groupRepository`; kullanılmayan importlar. |
| E2 | 🟡 Düşük | `ChatMessageRepository:25`, `ChatMessage` çift import | Temizlik. |
| E3 | 🟠 Orta | `IAiService.java:26` | İmza `generateResponse(userMessage, contexts, history)` **üç ayrı parametre** taşıyor. RAG eklerken bu imza kırılır; daha iyi bir context/param taşıyıcı gerekiyor. |
| E4 | 🟠 Orta | `src/test` | Yalnızca `contextLoads()` testi var. Chat/AI için **birim ve entegrasyon testi yok.** |
| E5 | 🟡 Düşük | `ChatMessage.content` | `@Lob TEXT`, AI çıktısına üst sınır yok. |
| E6 | 🟡 Düşük | `pom.xml:33` | Spring AI **1.1.0-M3 (milestone)** sürümü; kararlı sürüme yükseltme değerlendirilmeli. |

### F. Konfigürasyon

| # | Seviye | Konum | Sorun |
|---|--------|-------|-------|
| F1 | 🟡 | `application.properties:45` | `spring.ai.google.genai.api-key` default yok, tamamen env'e bağlı (iyi ama hata mesajı/fallback yok). |
| F2 | 🟠 | `application.properties:5-6` | Akıllı MySQL/Postgres geçişi var; **RAG (pgvector) sonrası prod'u Postgres'e sabitlemek** gerekecek, aksi halde vektör DB tutarsız olur. |
---

## 3. RAG Mimarisi Nasıl İlerlenmeli

Proje **Postgres prod + Spring AI + Gemini** üzerinde olduğu için RAG için çok uygun bir zemin. Önerilen ilerleme yolu:

### Aşama 0 – Önce mevcut kusurları kapat (ön koşul)
- **B1** düzelt (`conversation.getId()` döndür) — RAG eklenecek her yer bu akışa bağlı.
- **A1** düzelt: `setPages` öncesi yetki kontrolünü doğrula; join tablosuna yetkisiz sayfa yazma.
- **A2**: `SecurityException` için özel `@ExceptionHandler` → 403.
- **C1**: yönlendirme promptunu aç; **C2/C3**: MIME ve dosya-işleme düzelt.
- **D1**: `JOIN FETCH` kullan; **D2**: prod loglarını seviyelendir.

> Bunlar yapılmadan RAG eklerseniz, güvenlik ve bütünlük hatalarını vektör katmanına taşımış olursunuz.

### Aşama 1 – Vektör depolama seçimi

| Seçenek | Değerlendirme |
|---------|----------------|
| **PostgreSQL + pgvector** *(önerilen)* | Prod zaten Postgres; aynı veritabanı içinde vektör, backfill ve tenant filtre kolay. Ek servis yok. |
| Qdrant / Weaviate ayrı servis | Ölçekte iyi ama yeni altyapı + operasyon yükü. |
| MySQL vektör | MySQL'de hazır vektör arama yok → önerilmez (mevcut akıllı geçiş de karışır). |

**Sonuç:** Prod'u Postgres'e sabitle, pgvector ile `embedding vector` kolonu ekle.

### Aşama 2 – Veri modeli (tenant filtreli chunk)

Önerilen yeni tablo (ör. `document_chunk`):

```
id, page_id (FK), user_id (FK, sahip), group_id (nullable),
chunk_index, content (TEXT), embedding (vector), created_at
```

> **Kritik:** `user_id` ve `group_id` kolonları **yetkilendirme için şart.** RAG aramasında her zaman `WHERE (user_id = :me OR group_id IN (:myGroups))` filtresi uygulanmazsa, başka kullanıcının notu arama sonucuna sızar — mevcut A1 açığıyla birleşirse ciddi güvenlik riski olur.

### Aşama 3 – Indexing (ingestion) pipeline

- Spring AI `EmbeddingModel` bean (örn. `text-embedding-004`) ekle.
- **Chunking stratejisi:** Not içeriğini başlık+bloklara böl (ör. ~512-800 token, %10-15 overlap). Satır satır değil, anlam bütünlüğüne göre böl.
- **Ne zaman çalışsın:** `PageService` create/update/delete'e hook. Async yap (Spring `@Async` / `ApplicationEvent`) — kullanıcı not kaydederken embedding için beklemesin. Update'te eski chunk'ları sil, yenilerini embed et.
- Mevcut dosya eklemeleri (attachments) text ise içerik de ayrıca çözülüp indekslenebilir (PDF/DOCX parser).

### Aşama 4 – Retrieval (sorgu zamanı)

- Kullanıcı mesajını embed et.
- **Top-k cosine similarity** sorgusu (k değeri ör. 3-5), **tenant filtreli**.
- Getirilen chunk'ları bağlam olarak prompt'a ekle. Mevcut elle seçilen `pageIds` bağlamıyla **birleştir** (hem RAG hit'leri hem manuel notlar).
- İsteğe bağlı ileri adımlar: re-ranking, `cross-encoder`, metadata filtresi (sadece grup notları, sadece kişisel notlar).

### Aşama 5 – Arayüzü yeniden tasarla

- `IAiService.generateResponse(userMessage, contexts, history)` imzasını bir taşıyıcıya dönüştür, ör.:

```
record ChatContext(
    String userMessage,
    List<SelectedNote> selectedNotes,
    List<RetrievedChunk> retrieved,
    List<ChatMessage> history
)
```

Böylece RAG, streaming, re-ranking gibi ileride eklenecek özellikler arayüzü kırmaz (E3 sorunu çözülür).

### Aşama 6 – Kalite & evrim

- Token bütçesi ekle (toplam prompt boyutunu sınırla, C4 çözümü).
- Streaming desteği (`chatModel.stream`, C6).
- A/B: top-k ve chunk boyutu ayarı; yanıt kalitesi metrikleri.
- Kost yönetimi: retrieval+üretim maliyeti, istek başına limit.
- Fallback senaryosu: RAG hiç sonuç getirmezse mevcut "elle seçilen not" bağlam modunu koru.

### Önerilen sıralı iş paketi
1. Aşama 0 (kusur kapatma) → 2. Postgres sabitle + pgvector → 3. `EmbeddingModel` + chunk modeli → 4. indexleme (async) → 5. tenant filtreli retrieval → 6. arayüz yeniden tasarımı → 7. streaming + kalite.

---

## 4. Sonuç / Özet

- **Güçlü yönler:** Katmanlı yapı (`IAiService` soyutlaması), tenant filtreli JPQL erişim kontrolü, multi-turn sohbet, multimodal (URL→Media) hazırlığı — RAG için sağlam bir zemin var.
- **En kritik / hemen düzeltilecek:** B1 (conversationId bug), A1 (yetkisiz sayfa yazımı), A2 (403/400 karışıklığı), C1 (kapalı prompt yönergeleri).
- **RAG için en önemli ders:** Sistemde zaten bir bağlam tabanlı çalışma var; RAG'ı **mevcut manuel bağlama alternatif değil, tamamlayıcı** bir geri getirme katmanı olarak tasarla ve **her retrieval sorgusunu tenant filtresine** bağlı tut.