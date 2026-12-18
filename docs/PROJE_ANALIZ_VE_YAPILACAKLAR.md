# NoteP – Proje Analizi ve Yapılacaklar Rehberi

> **Tarih:** 2026-12-14 (Güncellendi)
> **Branch:** `AddFileStorage` (son commit: `84e1813`)
> **Amaç:** Projenin ilk analiz durumunu, giderilen mimari/güvenlik kusurlarını ve tamamlanan fazları (`Faz 1–4` + `N:M Grup Paylaşımı` + `Grup Şifre Sıfırlama`) tek bir takip rehberinde tutmak.

---

## 1. Güncel Durum Özeti

* **Teknoloji Yığını:** Spring Boot 3.3.4, Java 21, Spring Security + JWT (`jjwt 0.12.5`), Spring Data JPA + Spring JDBC (`PostgreSQL + pgvector` / Lokal MySQL fallback), Supabase S3 (`aws-sdk-s3`), Spring AI `1.1.0-M3` (Google Gemini 2.5 Flash + `gemini-embedding-001`).
* **Branch Durumu:** `Faz 1–4`, `Page ↔ Group` çoklu grup (`N:M`) mimarisi, grup kurucusu (`Group.owner`) ve grup şifresi sıfırlama (`PUT /api/groups/{id}/password`) geliştirmeleri `AddFileStorage` branch'inde tamamlandı (`22/22` birim testi başarılı); kullanıcı talebi doğrultusunda henüz `main` ile birleştirilmedi.
* **İlk Analizdeki Yarım İşlerin Akıbeti (Tamamlandı):**
  1. **Yetkilendirme Refactoring'i:** `SecurityContextUtil`, `AppSecurity` (`isPageOwner`, `isGroupMember`, `isGroupOwner`) ve `@PreAuthorize` yapısı tamamlandı.
  2. **RAG Planı (`RAG_PLAN.md`):** `com.example.demo.Rag` paketi altında uçtan uca kodlandı (`gemini-embedding-001`, `768` boyut, `0.45` eşik).

---

## 2. Öncelik Seviyeleri (Özet)

| Öncelik | Anlamı | Kapsam |
|---|---|---|
| **P0 – Bloker** | Uygulamanın ayağa kalkmasını veya temel akışların çalışmasını engelleyen hatalar | Yarım kalan `@PreAuthorize`, `GroupRepository` crash, `SecurityContextUtil` NPE |
| **P1 – Kritik** | Güvenlik açıkları ve veri bütünlüğü / fonksiyonel bug'lar | `/api/auth/**` açığı, açık secret'lar, `ChatService` yetkisiz sayfa ve `conversationId` bug'ı, `GlobalExceptionHandler` |
| **P2 – Orta** | Mimari, performans, AI kalitesi ve JPA iyileştirmeleri | `Group` cascade riski, N+1 sorgular, AI prompt/MIME/token limiti, `spring-boot-starter-data-rest`, profil ayrımı |
| **P3 – Düşük** | Kod kalitesi, test, paket temizliği ve ileri özellikler | Birim/entegrasyon testleri, paket isimlendirme, geçici dosyaların temizlenmesi, RAG geliştirme |

---

## 3. Konulara Göre Sorunlar ve Yapılacaklar

### A. Yarım Kalan Security Refactoring (P0 – Bloker) ✅ *Tamamlandı*

Uygulamayı çalıştırmadan önce mutlaka çözülmesi gereken, staged dosyalardaki yarım kalmış değişiklikler:

- [x] **[P0] `GroupRepository` startup crash'ini düzelt**
  * **Dosya:** `src/main/java/com/example/demo/DataAccess/GroupRepository.java`
  * **Çözüm:** `Group` entity'sinde karşılığı olmayan `findByIdAndGroupId` metodu kaldırıldı.

- [x] **[P0] `AppSecurity` bean adını düzelt**
  * **Dosya:** `src/main/java/com/example/demo/Bussiness/AppSecurity.java`
  * **Çözüm:** `@Component("pageSecurity")` → `@Component("appSecurity")` olarak güncellendi.

- [x] **[P0] `GroupService` içindeki `@PreAuthorize` SpEL hatalarını düzelt**
  * **Dosya:** `src/main/java/com/example/demo/Bussiness/GroupService.java`
  * **Çözüm:** `Authentication.name` ifadeleri `authentication.name` yapıldı ve metot parametre adları `#groupId` ile eşleştirildi.

- [x] **[P0] `SecurityContextUtil` null kontrolü sırasını düzelt**
  * **Dosya:** `src/main/java/com/example/demo/AuthenticationElements/SecurityContextUtil.java`
  * **Çözüm:** `auth == null || !auth.isAuthenticated() || auth instanceof AnonymousAuthenticationToken` kontrolüne geçirildi.

- [x] **[P1] Yarım kalan `SecurityContextUtil` geçişini tamamla**
  * **Dosya:** `UserService.java`, `PageService.java`, `GroupService.java`, `ChatService.java`
  * **Çözüm:** `UserService.update()` `SecurityContextUtil`'e geçirildi; servislerdeki kullanılmayan repository alanları ve importlar temizlendi.

---

### B. Güvenlik & Kimlik Doğrulama (P1 – Kritik) ✅ *P1 Maddeleri Tamamlandı*

- [x] **[P1] `/api/auth/me` ve `/api/auth/update` endpoint'lerini koruma altına al**
  * **Dosya:** `src/main/java/com/example/demo/SecurityConfig.java`
  * **Çözüm:** İstemci URL uyumluluğu korunarak `permitAll()` kapsamı yalnızca `/api/auth/login` ve `/api/auth/register` olarak daraltıldı; `.cors(Customizer.withDefaults())` eklendi.

- [x] **[P1] Token eksik/geçersiz/süresi dolmuş isteklerde 403 yerine 401 dön**
  * **Dosyalar:** `SecurityConfig.java`, `AuthenticationElements/JsonAuthenticationEntryPoint.java`, `JsonAuthenticationEntryPointTest.java`
  * **Sorun:** `httpBasic` kapalı ve `authenticationEntryPoint` tanımsız olduğundan Spring Security varsayılan olarak 403 döndürüyordu. `@ControllerAdvice` yalnızca controller katmanını kapsadığı için `GlobalExceptionHandler`'daki 401 ayrımı bu durumda hiç devreye girmiyordu; dokümanlardaki "401" beklentisi ile davranış çelişiyordu.
  * **Çözüm:** `JsonAuthenticationEntryPoint` eklendi ve `.exceptionHandling(...)` ile bağlandı; yanıt `{ "error", "status": 401, "path" }` şablonunu kullanır. `@PreAuthorize` kaynaklı yetki hataları (kimliği doğrulanmış kullanıcı) 403 olarak kalır.

- [x] **[P1] Spring Security oturum politikasını `STATELESS` yap**
  * **Dosya:** `src/main/java/com/example/demo/SecurityConfig.java`
  * **Çözüm:** `.sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))` eklendi.

- [x] **[P1] `application.properties` içindeki açık secret'ları temizle ve rotate et**
  * **Dosyalar:** `src/main/resources/application.properties`, `.gitignore`
  * **Çözüm:** Açık metin parolalar, JWT secret ve Supabase S3 anahtarları `application.properties`'ten çıkarılıp `.gitignore`'a eklenen `application-local.properties` (ve `.env` desteği) üzerinden okunacak şekilde ayrıştırıldı. *(Üretim ortamında eski Supabase/JWT anahtarlarının yenilenmesi önerilir.)*

- [x] **[P1] `ChatService` yetkisiz sayfa ilişkilendirme açığını ve `null` hatasını kapat**
  * **Dosya:** `src/main/java/com/example/demo/Bussiness/ChatService.java`
  * **Çözüm:** Yetkisiz `findAllById(pageIds)` kaldırıldı; `pageIds` null/tekrarlı ID güvenli hale getirilip yalnızca `findByIdAndUserOrGroupMember` kontrolünden geçen sayfalar `conversation.setPages(authorizedPages)` ile kaydedildi.

- [x] **[P1] Kayıt (register) duplicate e-posta kontrolünü düzelt**
  * **Dosyalar:** `src/main/java/com/example/demo/Bussiness/UserService.java`, `src/main/java/com/example/demo/DataAccess/UserRepository.java`
  * **Çözüm:** `UserRepository.existsByEMail` eklendi ve kayıt kontrolü doğrudan e-posta tekilliği üzerinden yapıldı.

- [ ] **[P2] Wildcard CORS (`*`) ayarını ortam bazlı kısıtla** *(Bilinçli tercih #4 kapsamında şimdilik korundu; prod öncesi opsiyonel)*
  * **Dosyalar:** `PageController.java`, `ChatController.java`, `GroupController.java`, `UserController.java`
  * **Çözüm:** Controller bazlı `@CrossOrigin(origins = "*")` yerine `SecurityConfig` içinde tek merkezli `CorsConfigurationSource` tanımla ve izinli origin'leri env değişkeninden al.

---

### C. Fonksiyonel Hatalar & AI Modülü (P1 – P2)

- [x] **[P1] Yeni sohbette `conversationId: null` dönme bug'ını düzelt**
  * **Dosya:** `src/main/java/com/example/demo/Bussiness/ChatService.java`
  * **Çözüm:** `return new ChatResponse(conversation.getId(), aiResponse);` olacak şekilde düzeltildi.

- [x] **[P2] AI sistem promptunu aktifleştir ve temizle**
  * **Dosya:** `src/main/java/com/example/demo/Bussiness/GeminiServiceImpl.java`
  * **Çözüm:** Multimodal uyumlu Türkçe sistem yönergesi aktifleştirildi; not içindeki `{...}` kod bloklarında şablon çökmesine yol açabilen `SystemPromptTemplate` yerine doğrudan `SystemMessage` kullanımına geçildi.

- [x] **[P2] Ekli dosya MIME tahmini ve belge işleme mantığını düzelt**
  * **Dosyalar:** `ChatService.java`, `GeminiServiceImpl.java`
  * **Çözüm:** `Attachment` kayıtlarındaki `fileName` ve `fileType` bilgisi bağlama taşındı; bilinmeyen uzantıların `image/png` sayılması önlendi, düz metin dosyaları (`.txt`, `.md`, `.csv`, `.json`) doğrudan metin olarak bağlama eklendi, okunamayan ikili dosyalar (`.docx`, `.xlsx`, `.zip`) dürüstçe etiketlendi ve SLF4J loglamasına geçildi.

- [x] **[P2] Bağlam token sınırı ekle**
  * **Dosya:** `src/main/java/com/example/demo/Bussiness/GeminiServiceImpl.java`
  * **Çözüm:** Tekil not (`20.000` karakter), metin eki (`10.000` karakter) ve toplam bağlam (`60.000` karakter) bütçesi tanımlanarak dev `@Lob TEXT` notlarda token taşması engellendi.

- [x] **[P3] `IAiService` imzasını RAG/Streaming için genişletilebilir hale getir**
  * **Dosyalar:** `IAiService.java`, `ChatContext.java`, `SelectedNoteContext.java`, `RetrievedChunk.java`
  * **Çözüm:** `ChatContext(userMessage, selectedNotes, retrievedChunks, history)` taşıyıcı record yapısına geçildi (geriye dönük default adaptör metodu korunarak).

---

### D. Hata Yönetimi & API Tasarımı (P1 – P2) ✅ *Tamamlandı*

- [x] **[P1] `GlobalExceptionHandler` HTTP durum kodlarını ayrıştır**
  * **Dosya:** `src/main/java/com/example/demo/ExceptionHandling/GlobalExceptionHandler.java`
  * **Çözüm:** Mevcut `{ "error", "status", "path" }` yanıt şablonu korunarak `AuthenticationException` (401), `AccessDeniedException` / `SecurityException` (403), `ResourceNotFoundException` (404) ve `MethodArgumentNotValidException` (400 + `validationErrors`) ayrımları eklendi. *(Not: Filtre zincirinde, controller'a ulaşmadan reddedilen token hataları bu handler'a düşmez; onların 401'i `JsonAuthenticationEntryPoint` üzerinden üretilir.)*

- [x] **[P2] `GroupController.updatePageOfGroup` üzerindeki eski güvenlik notunu doğrula ve temizle**
  * **Dosya:** `src/main/java/com/example/demo/Controllers/GroupController.java`
  * **Çözüm:** `GroupService.updatePageOfGroup` yetkilendirmesi doğrulanıp eski uyarı yorumu ve kullanılmayan importlar temizlendi.

---

### E. Veritabanı, JPA & Performans (P2 – Orta)

- [x] **[P2] `Group -> Page` ilişkisindeki `CascadeType.ALL` riskini kaldır**
  * **Dosya:** `src/main/java/com/example/demo/Entities/Group.java`
  * **Çözüm:** `CascadeType.ALL` yerine `{CascadeType.PERSIST, CascadeType.MERGE}` ve `@PreRemove` (`page.setGroup(null)`) eklendi; grup silindiğinde kullanıcı notlarının silinmesi engellendi.

- [x] **[P2] `ChatService` içindeki N+1 sorgu sorununu çöz**
  * **Dosyalar:** `src/main/java/com/example/demo/DataAccess/PageRepository.java`, `ChatService.java`
  * **Çözüm:** `PageRepository.findAllAuthorizedWithAttachments` (`LEFT JOIN FETCH p.attachments`) eklendi; seçili notlar ve ekleri tek sorguda çekilip eksik/yetkisiz ID kontrolü korundu.

- [ ] **[P2] `ddl-auto=update` yerine migration aracı (Flyway/Liquibase) planla** *(Faz 4 Postgres + `pgvector` sabitlemesiyle birlikte uygulanacak)*
  * **Dosya:** `src/main/resources/application-prod.properties`
  * **Sorun:** Üretimde `ddl-auto=update` şema değişikliklerinde veri kaybı veya tutarsızlık riski taşır; özellikle `pgvector` eklendiğinde yetersiz kalır.
  * **Çözüm:** Prod profilinde `ddl-auto=validate` + Flyway geçişi yap.

---

### F. Konfigürasyon, Bağımlılıklar & DevOps (P2 – P3)

- [x] **[P2] Gereksiz `spring-boot-starter-data-rest` bağımlılığını kaldır**
  * **Dosyalar:** `pom.xml`, `src/main/java/com/example/demo/ExceptionHandling/ResourceNotFoundException.java`
  * **Çözüm:** Özel `ResourceNotFoundException` sınıfı oluşturuldu, tüm servis importları güncellendi ve `spring-boot-starter-data-rest` bağımlılığı `pom.xml`'den kaldırıldı.

- [x] **[P2] `dev` ve `prod` Spring profillerini ayır**
  * **Dosyalar:** `application.properties`, `application-dev.properties`, `application-prod.properties`
  * **Çözüm:** Varsayılan profil `dev` olarak bırakılıp (yerel sıfır-ayar kolaylığı korunarak) SQL/TRACE/DEBUG logları `application-dev.properties`'e taşındı; `application-prod.properties` içinde hassas SQL/TRACE logları kapatıldı.

- [ ] **[P3] Spring AI sürümünü kararlı sürüme yükselt**
  * **Dosya:** `pom.xml` (satır 33)
  * **Sorun:** `1.1.0-M3` (milestone) sürümü kullanılıyor.
  * **Çözüm:** Kararlı (`GA`) sürüme yükseltmeyi değerlendir.

---

### G. Test, Kod Kalitesi & Proje Temizliği (P3 – Düşük)

- [x] **[P3] Temel birim ve güvenlik testlerini yaz**
  * **Dosyalar:** `SecurityComponentsTest.java`, `ChatServiceTest.java`, `GeminiServiceImplTest.java`, `UserAndExceptionHandlingTest.java`, `RagModuleTest.java`, `GroupAndPageRelationTest.java`
  * **Çözüm:** `AppSecurity` (`isGroupOwner` dahil), `SecurityContextUtil`, `ChatService` (batch yetki, yeni sohbet `conversationId`, `DescIdDesc` + reverse son 20 mesaj), `GeminiServiceImpl` (MIME çözümleme, `{...}` kod blokları, bağlam bütçesi), `RagModuleTest` (`TextChunker`, `RagRetrievalService`, `RagIndexingService`), `GroupAndPageRelationTest` (`N:M` grup paylaşımı, grup kurucusu şifre sıfırlama) ve `GlobalExceptionHandler` için toplam `22` birim testi eklendi.

- [ ] **[P3] Kök dizindeki geçici dosyaları temizle**
  * **Dosyalar:** `deps.txt`, `query` (`response.txt` silindi ve dokümanlar `docs/` klasörüne taşındı)
  * **Çözüm:** Gereksizse kalan geçici dosyaları sil ve gerekirse `.gitignore`'a ekle.

- [ ] **[P3] Paket isimlendirmesini Java standartlarına çek (opsiyonel büyük refactor)**
  * **Sorun:** `Bussiness` (yazım hatası + büyük harf), `Controllers`, `DataAccess`, `DTOs`, `Entities`, `AuthenticationElements`, `ExceptionHandling`.
  * **Çözüm:** `service`, `controller`, `repository`, `dto`, `entity`, `security`, `exception` şeklinde küçük harfli standart paketlere taşı (mümkünse ayrı bir commit'te yap).

---

## 4. Bilinçli Tasarım Tercihleri (Hata Gibi Görünen Ama Kasıtlı Olabilecek Noktalar)

Aşağıdaki maddeler dışarıdan bakıldığında "kusur" veya "standart dışı" gibi görünse de projenin geliştirme pratikleri ve `IS_MANTIGI.md` kuralları incelendiğinde **bilinçli tercihler** olduğu anlaşılan noktalardır; istemciyi veya iş akışını bozmamak adına dokunmadan önce teyit edilmelidir:

1. **Lokal MySQL ↔ Render PostgreSQL "Akıllı Geçiş" ve Fallback Ayarları (`application.properties`):**
   * Lokal geliştirmede ekstra profil/env tanımlamadan tek tıkla çalıştırmak, Render'da ise sadece `DB_URL` ve `DB_DIALECT` vererek Postgres'e geçmek için kasıtlı kurulmuş. *(Not: Lokal DB fallback'i pratiktir ancak gerçek Supabase S3 anahtarlarının public repoda durması yine de ayrıştırılmalıdır.)*
2. **`GeminiServiceImpl` İçindeki Yorum Satırına Alınmış Sistem Promptu:**
   * Yorumdaki *"URL stringlerini incele, içeriği göremediğini söyle..."* metni, **multimodal (`UrlResource` → `Media`) desteği eklenmeden önceki döneme** ait. Görseller ve PDF'ler artık modele doğrudan `Media` olarak gönderildiği için eski promptun kapatılması doğru ve bilinçli bir karar.
3. **Sohbette `pageIds` Bağlamının Her Mesajda Sıfırdan Belirlenmesi (`K11`):**
   * `conversation.setPages(pages)` ile önceki sayfa seçimlerinin ezilmesi bir bug değil; kullanıcının sohbet esnasında seçili notları anlık olarak tikleyip çıkarabilmesi için kurgulanmış (`IS_MANTIGI.md` Kural K11). *(Yalnızca yetki kontrolünden geçmiş sayfaların set edilmesi yeterli.)*
4. **Wildcard CORS (`*`) ve CSRF'in Kapalı Olması:**
   * Mobil uygulama veya farklı porttaki lokal frontend istemcisiyle çalışırken CORS engeline takılmamak ve Bearer JWT kullanıldığı için cookie-tabanlı CSRF riski bulunmaması sebebiyle bilinçli bırakılmış.
5. **Login Yanıtının JSON Yerine Düz String Token Dönmesi & `/api/auth` Altında `/me`, `/update`:**
   * Frontend/mobil istemci doğrudan ham token string'i bekleyecek ve `/api/auth/me` adresine gidecek şekilde yazılmış. Endpoint URL'lerini değiştirmek istemciyi bozar; URL'leri koruyup sadece `SecurityConfig` içinde `permitAll` kapsamını `/api/auth/login` ve `/api/auth/register` olarak daraltmak en doğrusudur.
6. **Tek Tip Hata Formatı (`{ "error": "...", "status": 400 }`) ve `RuntimeException` Kullanımı:**
   * İstemci tarafında tek bir `error` alanını yakalayıp kullanıcıya doğrudan Türkçe uyarı (toast/alert) göstermek için iş kuralı hataları özellikle `400` altında toplanmış olabilir.
7. **Gruptaki Notları Sadece Sahibinin Güncelleyebilmesi (`K4`, `K13`) ve E-postanın Değiştirilememesi (`K15`):**
   * Grupların ortak düzenleme (collaborative) yerine "paylaşım panosu" mantığında çalışması ve e-posta JWT `subject` olduğu için profilde sadece şifrenin güncellenebilmesi bilinçli iş kurallarıdır.
8. **C# / .NET Tarzı Katmanlı Paket İsimlendirmesi (`Bussiness`, `DataAccess`, `Entities`, `DTOs`, `Controllers`):**
   * Klasik N-Tier mimari şablonuna göre özellikle isimlendirilmiş; çalışmaya hiçbir zararı yoktur, sırf Java konvansiyonu için değiştirmek şart değildir.

---

## 5. Adım Adım Uygulama Yol Haritası

### Faz 1 – Uygulamayı Ayağa Kaldır (P0) ✅ *Tamamlandı*
1. `GroupRepository.findByIdAndGroupId` sil.
2. `AppSecurity` bean adını `@Component("appSecurity")` yap.
3. `GroupService` `@PreAuthorize` ifadelerindeki `Authentication.name` → `authentication.name` ve `#groupId` → `#id` hatalarını düzelt.
4. `SecurityContextUtil` null kontrol sırasını düzelt.
5. `UserService.update()` geçişini tamamla, uygulamayı derleyip başlat ve bu refactoring'i temiz bir commit olarak kaydet.

### Faz 2 – Güvenlik & Kritik Bug Kapatma (P1) ✅ *Tamamlandı*
1. `SecurityConfig`: `/api/auth/login` ve `/api/auth/register` dışını auth zorunlu yap + `STATELESS` ekle. *(Tamamlandı)*
2. `GlobalExceptionHandler`: 401/403/404/400 validation ayrımlarını ekle. *(Tamamlandı)*
3. `ChatService`: `conversation.getId()` bug'ını ve `setPages` yetki/null açığını kapat. *(Tamamlandı)*
4. `UserService`: `existsByEMail` ile duplicate kontrolünü düzelt. *(Tamamlandı)*
5. `application.properties`: Açık secret'ları kaldır (`application-local.properties`'e taşı). *(Tamamlandı — prod anahtar rotasyonu manuel yapılmalı)*

### Faz 3 – Mimari Sağlamlaştırma (P2) ✅ *Tamamlandı (Branch birleştirme hariç)*
1. `Group` entity `CascadeType.ALL` düzelt (`@PreRemove` ile sayfa ayırma). *(Tamamlandı)*
2. `ChatService` N+1 sorgularını `JOIN FETCH` ile çöz. *(Tamamlandı)*
3. `spring-boot-starter-data-rest` bağımlılığını kaldır, özel `ResourceNotFoundException` ekle. *(Tamamlandı)*
4. `dev`/`prod` profil ayrımını yap, log seviyelerini düzenle. *(Tamamlandı)*
5. `GeminiServiceImpl` prompt (`SystemMessage`), MIME tipi, düz metin okuma ve bağlam bütçesi iyileştirmelerini uygula. *(Tamamlandı)*
6. Temel birim/güvenlik testlerini yaz. *(Tamamlandı — İstek üzerine `AddFileStorage` branch'i `main` ile birleştirilmedi)*

### Faz 4 – RAG Mimarisi & Domain Geliştirmeleri ✅ *Tamamlandı*
* [`RAG_PLAN.md`](./RAG_PLAN.md) kapsamındaki tüm RAG katmanları ve ek domain geliştirmeleri kodlandı:
  - [x] `docker-compose.yml` (`pgvector/pgvector:pg16`), `RagProperties` ve `PgVectorSchemaInitializer` (`vector` eklentisi + `document_chunk` tablosu + HNSW indeksi; MySQL üzerindeyken çökmeden güvenli fallback).
  - [x] `spring-ai-starter-model-google-genai-embedding` (`gemini-embedding-001`, `768` boyut), anlam bütünlüğünü koruyan `TextChunker`, `DocumentChunkRepository` ve `@TransactionalEventListener(AFTER_COMMIT)` + `@Async` tabanlı `RagIndexingService` (`PageIndexEvent` `UPSERT`/`DELETE` + başlangıç backfill desteği).
  - [x] Çoklu grup (`group_pages` + `group_members`) ve sahip (`user_id`) filtreli top-K kosinüs benzerliği araması (`RagRetrievalService`, `similarity-threshold=0.45`), varsayılan `notep.rag.combine-with-manual=false`, son 20 sohbet mesajının `DescIdDesc` + `Collections.reverse` ile doğru sıralanması, halüsinasyon önleme kuralı (#5) ve `ChatContext` akışı.
  - [x] `Page ↔ Group` ilişkisinin `@ManyToMany` (`group_pages`, `PageResponse.groupIds`, `PUT /api/pages/{pageId}/remove-from-group/{groupId}`) yapısına yükseltilmesi, `Group.owner` (`owner_id`) eklenmesi ve grup kurucusuna özel grup şifresi sıfırlama uç noktası (`PUT /api/groups/{id}/password`), toplam `22/22` birim testi.
  - [ ] **Opsiyonel Üretim/Lokal Adımı:** RAG vektör aramasını kullanmak için çalışma ortamında `DB_URL` ve `DB_DIALECT` değerlerini PostgreSQL (`pgvector`) olarak aktif etmek.

### Faz 5 – Grup Rol/Yetki Sistemi (RBAC), Moderasyon, Fork ve QR Davet ✅ *Tamamlandı*
* Detaylı tasarım ve kesinleştirilmiş rol/yetki matrisi için [`FAZ5_GRUP_ROL_VE_DAVET_PLANI.md`](./FAZ5_GRUP_ROL_VE_DAVET_PLANI.md) dosyasına bakınız.
  - [x] **5.1 RBAC Altyapısı:** `group_members` ara tablosu `GroupMember` entity'sine ve `GroupRole` (`OWNER`, `ADMIN`, `MEMBER`, `VIEWER`) yapısına geçirildi; `AppSecurity.hasGroupRole` / `canShareToGroup`, `GroupMemberResponse` ve `GroupMemberRoleInitializer` eklendi.
  - [x] **5.2 Üye & Sahiplik Yönetimi:** Rol değiştirme (`PUT /api/groups/{id}/members/{userId}/role`), üye atma/kick (`DELETE /api/groups/{id}/members/{userId}`), sahiplik devri (`PUT /api/groups/{id}/transfer-ownership/{newOwnerUserId}`), grup silme (`DELETE /api/groups/{id}/delete`) ve **Seçenek A** (`OWNER` başka üye varken devretmeden ayrılamaz) kuralı uygulandı.
  - [x] **5.3 Moderasyon & Fork (K6 Korunarak):** `OWNER`/`ADMIN` için başkasının notunu gruptan çıkarma (`DELETE /api/groups/{id}/pages/{pageId}`) ve tüm üyeler için referans sayımlı dosya paylaşımı destekli *"Kendi Notlarıma Kopyala"* (`POST /api/groups/{id}/pages/{pageId}/copy`) eklendi.
  - [x] **5.4 QR / Süreli Davet (`GroupInvite`):** `GroupInvite`, `GroupInviteRepository`, `GroupInviteService` ile süreli/limitli/iptal edilebilir token üretimi (`OWNER`/`ADMIN`/`MEMBER`) ve `POST /api/groups/join-by-invite` akışı eklendi.
  - [x] **5.5 Test & Doküman Güncellemesi:** `GroupMemberManagementTest`, `GroupModerationAndForkTest` ve `GroupInviteTest` eklendi (**42/42** birim testi `BUILD SUCCESS`) ve canlı dokümanlar (`IS_MANTIGI.md`, `PROJECT_DOCUMENTATION.md`, `project_schema.puml`, `README.md`) senkronize edildi.
