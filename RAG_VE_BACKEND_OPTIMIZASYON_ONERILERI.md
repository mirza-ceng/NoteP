# NoteP — RAG ve Backend Optimizasyon Değerlendirmesi & Eylem Planı

> **Kaynak Rapor:** *NoteP - RAG ve Backend Optimizasyon Raporu (Aralık 2026)*  
> **Değerlendirme Tarihi:** 27 Aralık 2026  
> **Amaç:** Dış optimizasyon raporundaki önerilerin mevcut **NoteP** kaynak kodu ile karşılaştırılması, mimariye uymayan maddelerin elenmesi ve canlı sistemi/frontend'i bozmadan uygulanabilecek seçeneklerin belirlenmesi.

---

## 1. Mevcut Kodumuzla Karşılaştırma Analizi

### 1.1. Rapordan Uygulamamamız Gereken 2 Nokta

1. **`PgVectorStore` + JSONB `allowedUsers` Metadata Yetkilendirmesi**
   - **Raporun Önerisi:** Her chunk kaydının `metadata` (JSONB) alanına `allowedUsers` dizisi gömmek.
   - **Neden Reddedilmeli?** NoteP'de grup üyelikleri, QR kod davetleri ve çoklu grup paylaşımları (`group_pages` + `group_members`) dinamik olarak değişmektedir. Yetki listesini chunk içine kopyalamak, gruba her üye eklendiğinde/çıkarıldığında yüzlerce chunk satırının güncellenmesini gerektirir ve yetki senkron kayması (stale permission) riski doğurur.
   - **Mevcut Üstün Yapımız:** `src/main/java/com/example/demo/Rag/DocumentChunkRepository.java` doğrudan ilişkisel SQL (`dc.user_id = :userId OR EXISTS (SELECT 1 FROM group_pages gp JOIN group_members gm ...)`) ile sorgu anında kesin yetki kontrolü yapmaktadır. **Bu yapı kesinlikle korunmalıdır.**

2. **"Sıfır DTO / Doğrudan `@Entity`" Tasarım İlkesi**
   - **Raporun Önerisi:** DTO ve Mapper katmanlarını kaldırıp doğrudan JPA `@Entity` sınıflarını kullanmak.
   - **Neden Reddedilmeli?** Faz 1–6 boyunca oturmuş DTO/Record kontratlarımız, grup RBAC kurallarımız ve yayında çalışan bir frontend uygulamamız var. Entity'leri doğrudan dışarı açmak hem güvenlik (hassas alan sızıntısı, `LazyInitializationException`) hem de API sözleşmesi açısından zararlıdır.

---

### 1.2. Projede Zaten Kurulu Olan Noktalar

- **768 Boyutlu Embedding + HNSW İndeksi:** `src/main/resources/application.properties` (`gemini-embedding-001`, `dimensions=768`) ve `src/main/java/com/example/demo/Rag/PgVectorSchemaInitializer.java` içinde `USING hnsw (embedding vector_cosine_ops)` zaten aktif.
- **Asenkron & Event-Driven RAG İndeksleme:** `src/main/java/com/example/demo/Rag/RagIndexingService.java` halihazırda `@Async("ragTaskExecutor")` ve `@TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)` ile çalışıyor; not kaydetme/güncelleme uç noktalarını bloklamıyor.

---

### 1.3. Raporun Yakaladığı Gerçek ve Kritik Darboğazlar

1. **`@Transactional` İçinde Dış Ağ / LLM Çağrıları ve `open-in-view` Açığı *(En Kritik Bulgu)***
   - `ChatService.handleChatWithContext(...)` metodu baştan sona `@Transactional` olarak işaretli. İçeride hem RAG embedding çağrısı hem de 3–10 saniye sürebilen `aiService.generateResponse(...)` (Gemini API + ek dosya okuma) çalışırken veritabanı bağlantısı havuzda **kilitli** tutuluyor.
   - Aynı durum `GeminiLiveSessionService.createLiveSession(...)` (`createEphemeralToken` HTTP çağrısı) ve `PageService.uploadAttachmentToResponse(...)` (`storageService.uploadFile` S3 yüklemesi) metotlarında da mevcut.
   - Ayrıca `spring.jpa.open-in-view=false` tanımlı olmadığı için (varsayılan `true`), HTTP isteği bitene kadar DB bağlantısı tutulmaktan kurtulamıyor.

2. **HikariCP Bağlantı Havuzu ve Render 512 MB JVM Bellek Ayarlarının Eksikliği**
   - `application.properties` ve `Dockerfile` içinde HikariCP havuz sınırları (varsayılan 10 bağlantı) ve JVM bellek bayrakları (`MaxRAMPercentage`, `UseSerialGC`) bulunmuyor.
   - Render düşük katmanlarında bu durum `OOMKilled (Exit Code 137)` ve bulut NAT kaynaklı `Broken pipe / Connection is not available` hatalarına yol açabilir.

3. **Yalnızca Saf Vektör Araması Yapılması (Hibrit Arama & Iterative Scan Eksikliği)**
   - `DocumentChunkRepository` şu an yalnızca cosine similarity (`<=>`) araması yapıyor.
   - Kesin hata kodları (`401`, `EPERM`), sınıf/metot isimleri (`@PreAuthorize`, `PgVectorStore`), kısaltmalar ve Türkçe ek almış İngilizce teknik terimlerde **Full-Text (`turkish` + `english` + `simple` GIN indeks) + Vektör + Reciprocal Rank Fusion (RRF)** çok daha yüksek isabet (recall) sağlar.
   - Çok kullanıcılı `WHERE` filtrelerinde az sonuç dönmesini (post-filtering starvation) önleyen `SET LOCAL hnsw.iterative_scan = 'relaxed_order'` ayarı henüz aktif değil.

4. **Başlık / Kod Bloğu Korumasız Chunking ve Gereksiz Re-Embed Maliyeti**
   - `TextChunker` metni paragraf ve cümlelere bölüyor ancak Markdown ```` ``` ```` kod bloklarını ortadan bölebiliyor ve alt başlık yolunu (`heading_path`) korumuyor.
   - `RagIndexingService` notta küçük bir düzenleme yapıldığında bile değişmeyen tüm chunk'ları baştan Gemini Embedding API'ye gönderiyor (SHA-256 hash kontrolü yok).

---

## 2. Öneri Seçenekler (Uygulama Paketleri)

Aşağıdaki seçenekler **mevcut canlı veriyi bozmayacak** şekilde gruplandırılmıştır:

### Seçenek A — Altyapı, Bağlantı Havuzu ve Render Kararlılık Paketi *(Hızlı & Sıfır Risk)*

| Kalem | Yapılacak İşlem | Etki |
| :--- | :--- | :--- |
| **Transaction Ayrıştırma** | `ChatService`, `GeminiLiveSessionService` ve `PageService` içindeki dış ağ çağrılarını (Gemini API, Ephemeral Token, Supabase S3) `@Transactional` sınırlarının dışına çıkarmak; DB okuma ve yazma işlemlerini kısa işlemlere bölmek. | DB bağlantı havuzunun LLM yanıtı beklerken tıkanmasını tamamen önler. |
| **HikariCP & JPA Ayarları** | `spring.jpa.open-in-view=false`, `maximum-pool-size=5`, `minimum-idle=2`, `connection-timeout=20000`, `idle-timeout=300000`, `keepalive-time=60000`, `max-lifetime=600000`, `leak-detection-threshold=30000` ayarlarını eklemek. | Boşta kopan DB bağlantılarını ve havuz tükenmesini engeller. |
| **JVM Konteyner Bayrakları** | `Dockerfile` çalışma katmanına `-XX:MaxRAMPercentage=65.0 -XX:InitialRAMPercentage=35.0 -XX:+UseSerialGC -XX:TieredStopAtLevel=1` (`JAVA_TOOL_OPTIONS` veya `ENTRYPOINT`) eklemek. | Render 512 MB RAM ortamında OOM çökmesini önler ve cold-start süresini kısaltır. |

- **Şema Değişikliği:** Yok  
- **Frontend Etkisi:** Yok (Sıfır değişiklik)

---

### Seçenek B — RAG Kalite Sıçraması: Hibrit Arama (RRF) + Markdown Chunking + SHA-256 Hash

| Kalem | Yapılacak İşlem | Etki |
| :--- | :--- | :--- |
| **Şema Genişletme (Otomatik)** | Mevcut ilişkisel yetki modelini (`group_pages` + `group_members`) bozmadan `document_chunk` tablosuna `ADD COLUMN IF NOT EXISTS` ile `heading_path`, `chunk_hash` (SHA-256) ve `search_tsv` (`turkish` + `english` + `simple` GIN indeksli) sütunlarını eklemek. | Mevcut veriler silinmeden Türkçe + İngilizce tam metin indeksleme kazanılır. |
| **Hibrit RRF Sorgusu + Iterative Scan** | `DocumentChunkRepository` arama sorgusunu **Vektör (`<=>`) + Full-Text (`ts_rank_cd`) + RRF (`k=60`)** birleştirmesine yükseltmek; `pgvector 0.8+` destekliyorsa `SET LOCAL hnsw.iterative_scan = 'relaxed_order'` çalıştırmak (eski sürümde güvenli fallback); RAG bağlamına ~3.000 token (~12.000 karakter) tavan koymak. | Hem yazılı asistan hem de Faz 6 sesli asistan (`search_notes`) kod, hata kodu ve teknik terimleri çok daha isabetli bulur. |
| **Markdown-Aware Chunker & Hash** | `TextChunker`'ı `# / ## / ###` başlık hiyerarşisini ve ```` ``` ```` kod bloklarını koruyacak şekilde güncellemek; not düzenlendiğinde yalnızca SHA-256 hash değeri değişen chunk'lar için embedding üretmek. | Kod blokları bölünmez; Gemini Embedding API tüketimi %70–90 azalır. |

- **Şema Değişikliği:** Geriye dönük uyumlu (`ALTER TABLE ... ADD COLUMN IF NOT EXISTS`)  
- **Frontend Etkisi:** Yok (Sıfır değişiklik)

---

### Seçenek C — İleri Seviye / Frontend Etkili Uzatmalar *(İsteğe Bağlı)*

1. **Kaynak Not Gösterimi (`sourcePageIds`) ve SSE Streaming:**
   - `ChatResponse` içine cevabın üretildiği kaynak not ID'lerini eklemek ve/veya yazılı sohbet için SSE (`stream().content()`) akışı açmak. *(Frontend güncellemesi gerektirir.)*
2. **`vector(768)` → `halfvec(768)` (FP16) Geçişi:**
   - Vektör indeksinin RAM/disk boyutunu yarıya indirir. Ancak yalnızca on binlerce chunk sonrası 1 GB disk sınırına yaklaşıldığında anlamlıdır ve mevcut `document_chunk` tablosunun yeniden indekslenmesini gerektirir; şu aşamada acil değildir.
3. **Dosya Eklerinin (PDF / TXT Attachment) RAG'a İndekslenmesi:**
   - Notlara eklenen metin ve PDF dosyalarının `attachment_id` referansıyla `document_chunk` tablosuna dahil edilmesi.

---

## 3. Önerilen Yol Haritası (Ne Yapılmalı?)

1. **1. Adım — Seçenek A'yı Uygula (Öncelik: Kritik):**  
   Üretim ortamında en büyük risk `@Transactional` içinde Gemini/S3 çağrısı yapılması ve Render JVM/HikariCP sınırlarının olmamasıdır. Sıfır şema ve sıfır frontend riskiyle ilk olarak bu paket tamamlanmalıdır.
2. **2. Adım — Seçenek B'yi Uygula (Öncelik: Yüksek):**  
   Mevcut ilişkisel grup yetkilendirmemizi koruyarak **Türkçe-İngilizce Hibrit RRF Arama + Markdown-Aware Chunking + SHA-256 Hash** geçişi yapılmalıdır. Böylece hem yazılı sohbet hem de canlı sesli asistan doğrudan güçlenir.
3. **3. Adım — Seçenek C (İhtiyaca Göre):**  
   Frontend tarafında kaynak not rozeti veya kelime kelime akış (streaming) istendiğinde ya da PDF/TXT RAG indeksleme fazına geçildiğinde ele alınmalıdır.
