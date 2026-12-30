# NoteP — RAG ve Backend Optimizasyon Önerileri (V2 — Revize Eylem Planı)

> **Önceki Doküman:** `RAG_VE_BACKEND_OPTIMIZASYON_ONERILERI.md` (V1)  
> **Revizyon Tarihi:** 29 Aralık 2026  
> **Temel Mimari Karar (V2):** Kod tabanına ve `Dockerfile` içine **yalnızca Render Free katmanına özgü hiçbir statik/agresif kısıtlama commitlenmeyecektir.** Yapılacak tüm iyileştirmeler hem bugünkü düşük kaynaklı ortamda hem de ileride geçilecek **Render Pro / VPS / çok çekirdekli** sunucularda tam performansla çalışacak şekilde evrensel ve ortam değişkeni (`ENV`) tabanlı olacaktır.

---

## 1. Yerel Açılış Süresi (Benchmark) Bulguları

Güncel `target/app.jar` paketi üzerinde (`prod` profili, tüm Hibernate/Tomcat/Security/Spring AI katmanları aktif) yapılan 3 senaryolu yerel ölçüm sonuçları:

| Senaryo | Spring Boot (`Started in`) | Toplam Süre (`process running`) | Sonuç & Karar |
| :--- | :---: | :---: | :--- |
| **1. Mevcut Varsayılan** *(G1GC + Tam JIT, Eager Init)* | **10.27 sn** | **11.21 sn** | **Referans — Korunacak.** Çok çekirdekli ortamda hızlı ve sağlıklı. |
| **2. Cold-Start JVM Bayrakları** *(`UseSerialGC` + `TieredStopAtLevel=1`)* | **11.74 sn** | **12.46 sn** | **%11 daha yavaş (+1.25 sn).** Çok çekirdekli/Pro sunucuda hem açılışı hem çalışma hızını düşürüyor. Koda/Dockerfile'a **gömülmeyecek**. |
| **3. Cold-Start JVM + `lazy-initialization=true`** | **8.97 sn** | **9.72 sn** | Sadece **~1.5 sn** kazanç sağlıyor (`PgVectorSchemaInitializer` ve `GroupMemberRoleInitializer` zaten DB/Hibernate'i açılışta uyandırıyor). *Fail-fast* güvenliğini bozmaya değmez; **iptal edildi**. |

---

## 2. Karar Özeti: Neler İptal Edildi, Neler Devam Ediyor?

### ❌ İptal Edilen / Koda Commitlenmeyecek Maddeler

1. **`Dockerfile` İçine Sabit Cold-Start JVM Bayrakları Gömülmesi (`UseSerialGC`, `TieredStopAtLevel=1`) — İPTAL**
   - **Neden?** Çok çekirdekli ve Pro sunucularda paralel GC'yi ve JIT C2 optimizasyonunu kapatarak runtime CPU performansını %20–40 düşürür, açılışı da yavaşlatır.
   - **Nasıl Yönetilecek?** `Dockerfile` standart `CMD ["java", "-jar", "/app/app.jar"]` olarak temiz kalacak. Yalnızca Render Free'de OOM (`512 MB`) önlemek istenirse Render Dashboard → Environment üzerinden `JAVA_TOOL_OPTIONS=-XX:MaxRAMPercentage=65.0` (veya gerekirse `+UseSerialGC`) tanımlanacak; Pro'ya geçildiğinde tek satır kod değiştirmeden panelden silinecek.
2. **`spring.main.lazy-initialization=true` — İPTAL**
   - **Neden?** Ölçümde yalnızca ~1.5 saniye kazandırdı; buna karşılık ilk kullanıcı isteğini yavaşlatıyor ve olası bean hatalarını deploy anından çalışma anına gizliyor.
3. **HikariCP `maximum-pool-size=5` Değerinin Sabit (Hardcoded) Yazılması — SABİT DEĞER İPTAL**
   - **Neden?** Sabit `5` değeri Pro sunucuda eşzamanlı trafikte veritabanı kuyruğu oluşturur. Bunun yerine varsayılanı standart `10` olan ortam değişkenli (`${DB_POOL_MAX_SIZE:10}`) yapıya geçilecek.
4. **`PgVectorStore` + JSONB `allowedUsers` Metadata Yetkilendirmesi — İPTAL (V1'den beri reddedildi)**
   - **Neden?** Dinamik grup üyeliklerinde (`group_pages` + `group_members`) veri tutarsızlığı ve sürekli re-index yükü yaratır; mevcut ilişkisel SQL JOIN yetki kontrolümüz çok daha güvenlidir.
5. **"Sıfır DTO / Doğrudan `@Entity`" Yaklaşımı — İPTAL (V1'den beri reddedildi)**
   - **Neden?** Mevcut API kontratlarını, güvenliği ve çalışan frontend'i bozar.
6. **`vector(768)` → `halfvec(768)` Geçişi — ŞİMDİLİK ERTELENDİ**
   - **Neden?** Tabloyu sıfırlayıp yeniden indeksleme gerektirir; disk boyutu 1 GB sınırına yaklaşmadıkça acil bir getirisi yoktur.

---

### ✅ Devam Eden / Uygulanacak Maddeler (Üretim & Pro Uyumlu)

#### Faz A — Evrensel Backend & Bağlantı Havuzu Sağlamlaştırma *(Öncelik 1 — Sıfır Şema / Sıfır Frontend Etkisi)*

Bu maddeler Render Free yaması değil, **her ölçekte (Free ve Pro)** zorunlu olan temiz mimari kurallarıdır:

| # | İşlem | Hedef Dosyalar | Kazanım |
| :-: | :--- | :--- | :--- |
| **A1** | **`@Transactional` İçinden Ağ Çağrılarını Çıkarma:** Gemini LLM, Embedding, Ephemeral Token ve Supabase S3 yükleme/silme çağrılarını DB transaction dışına taşıma; DB okuma ve kaydetme adımlarını kısa transaction'lara bölme. | `ChatService.java`, `GeminiLiveSessionService.java`, `PageService.java` | 3–10 sn süren AI/S3 istekleri sırasında DB bağlantı havuzunun kilitlenmesini hem Free hem Pro ortamda kesin olarak önler. |
| **A2** | **OSIV Kapatma (`open-in-view=false`):** HTTP isteği boyunca Hibernate oturumunun DB bağlantısını tutmasını engelleme. | `application.properties` | Gereksiz bağlantı tutma süresini milisaniyelere indirir. |
| **A3** | **Parametrik (Ölçeklenebilir) HikariCP Ayarları:** Sabit düşük limit yerine `ENV` destekli sağlıklı varsayılanlar tanımlama (`maximum-pool-size=${DB_POOL_MAX_SIZE:10}`, `minimum-idle=${DB_POOL_MIN_IDLE:2}`, `connection-timeout=20000`, `idle-timeout=300000`, `keepalive-time=60000`, `max-lifetime=600000`, `leak-detection-threshold=${DB_LEAK_DETECTION_MS:30000}`). | `application.properties` | Bulut NAT/firewall kaynaklı `Broken pipe` kopmalarını önler; Render Free'de `DB_POOL_MAX_SIZE=5`, Pro'da `15-20` ile kod değiştirmeden ölçeklenir. |

---

#### Faz B — RAG Kalite Sıçraması: Hibrit Arama (RRF) + Markdown Chunking + SHA-256 Hash *(Öncelik 2 — Sıfır Frontend Etkisi)*

| # | İşlem | Hedef Dosyalar | Kazanım |
| :-: | :--- | :--- | :--- |
| **B1** | **Geriye Dönük Uyumlu Şema Genişletme:** Mevcut ilişkisel yetki sorgusunu koruyarak `document_chunk` tablosuna `ADD COLUMN IF NOT EXISTS` ile `heading_path`, `chunk_hash` (SHA-256) ve `search_tsv` (`turkish` + `english` + `simple` GIN indeksli) sütunlarını ekleme. | `PgVectorSchemaInitializer.java` | Canlı veriler silinmeden Türkçe + İngilizce + kod sembolü tam metin indeksleme altyapısı kurulur. |
| **B2** | **Hibrit Arama (Vektör + Full-Text + RRF `k=60`) & Iterative Scan:** Sorguyu cosine similarity + `ts_rank_cd` RRF birleştirmesine yükseltme; `pgvector 0.8+` varsa `SET LOCAL hnsw.iterative_scan = 'relaxed_order'` uygulama (eski sürümde otomatik fallback); RAG bağlamına ~3.000 token (~12.000 karakter) üst sınır koyma. | `DocumentChunkRepository.java`, `RagRetrievalService.java`, `GeminiServiceImpl.java` | Hata kodları (`401`, `EPERM`), sınıf adları ve Türkçe-İngilizce karışık teknik sorularda hem yazılı sohbet hem de Faz 6 sesli asistan (`search_notes`) isabeti ciddi oranda artar. |
| **B3** | **Markdown-Aware Chunking & SHA-256 Hash Kontrolü:** `# / ## / ###` başlık hiyerarşisini (`heading_path`) ve ```` ``` ```` kod bloklarını bölmeden parçalama; not güncellendiğinde yalnızca hash'i değişen chunk'ları yeniden embed etme. | `TextChunker.java`, `RagIndexingService.java`, `DocumentChunkRepository.java` | Kod blokları ortadan bölünmez; düzenlemelerde Gemini Embedding API maliyeti %70–90 düşer. |

---

#### Faz C — İsteğe Bağlı Gelecek Geliştirmeler *(Öncelik 3)*

1. **Dosya Eklerinin (PDF / TXT `Attachment`) RAG İndeksine Dahil Edilmesi** *(Backend odaklı, frontend değişikliği gerektirmez).*
2. **Kaynak Not Gösterimi (`sourcePageIds`) ve SSE Streaming (`stream().content()`)** *(Frontend'de arayüz güncellemesi istendiğinde devreye alınır).*

---

## 3. Uygulama Sırası

1. **Adım 1 (`Faz A`):** Transaction ayrıştırma + `open-in-view=false` + parametrik HikariCP ayarları uygulanır ve mevcut birim/entegrasyon testleriyle doğrulanır.
2. **Adım 2 (`Faz B`):** Türkçe-İngilizce Hibrit RRF Arama + Markdown-Aware Chunker + SHA-256 Hash kontrolü uygulanır ve yeni RAG testleriyle doğrulanır.
3. **Render Ortam Notu (Kod Dışı):** Render Free'de kalındığı sürece yalnızca Render panelinde `DB_POOL_MAX_SIZE=5` ve `JAVA_TOOL_OPTIONS=-XX:MaxRAMPercentage=65.0` tanımlanır; Pro pakete geçildiğinde yalnızca bu iki ortam değişkeni güncellenir/kaldırılır.
