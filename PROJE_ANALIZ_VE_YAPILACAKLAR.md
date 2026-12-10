# NoteP – Proje Analizi ve Yapılacaklar Rehberi

> **Tarih:** 2026-12-11
> **Branch:** `AddFileStorage` (son commit: `ad7343d` – `2026-08-20`)
> **Amaç:** Projenin güncel durumunu, yarım kalan geliştirmeleri, mimari/güvenlik kusurlarını öncelik ve konularına göre gruplayarak takip edilebilir bir yapılacaklar rehberi oluşturmak.

---

## 1. Güncel Durum Özeti

* **Teknoloji Yığını:** Spring Boot 3.3.4, Java 21, Spring Security + JWT (`jjwt 0.12.5`), Spring Data JPA (Lokal MySQL / Render PostgreSQL), Supabase S3 (`aws-sdk-s3`), Spring AI `1.1.0-M3` (Google Gemini 2.5 Flash).
* **Branch Durumu:** Dosya depolama (S3), AI Chat ve çoklu sohbet geçmişi (`Conversation` / `ChatMessage`) özellikleri `AddFileStorage` branch'inde geliştirilmiş; henüz `main` ile birleştirilmemiş.
* **Commitlenmemiş (Staged) 13 Dosya:** Son çalışmada iki iş yarım bırakılmış:
  1. **Yetkilendirme Refactoring'i (Yarım ve şu an uygulamayı bozar):** `SecurityContextUtil`, `AppSecurity` ve `@EnableMethodSecurity` eklenerek `PageService` ve `GroupService` metotları `@PreAuthorize` yapısına geçirilmeye başlanmış ancak yarım bırakılmış.
  2. **RAG Planı:** `RAG_PLAN.md` oluşturulmuş, kodlamaya henüz geçilmemiş.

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

- [ ] **[P2] AI sistem promptunu aktifleştir ve temizle**
  * **Dosya:** `src/main/java/com/example/demo/Bussiness/GeminiServiceImpl.java` (satır 39–49, 99)
  * **Sorun:** Detaylı Türkçe yönlendirme ve dosya dürüstlüğü yönergeleri yorum satırında bırakılmış; gereksiz `SystemPromptTemplate` kullanılıyor.
  * **Çözüm:** Yönergeleri netleştirip aktifleştir, doğrudan `SystemMessage` kullan.

- [ ] **[P2] Ekli dosya MIME tahmini ve belge işleme mantığını düzelt**
  * **Dosya:** `src/main/java/com/example/demo/Bussiness/GeminiServiceImpl.java` (satır 69–88)
  * **Sorun:** Bilinmeyen uzantılar varsayılan `image/png` kabul ediliyor (`.docx`, `.xlsx` bozuk gider); `UrlResource` indirme hataları `System.out.println` ile yutuluyor.
  * **Çözüm:** `Attachment.contentType` bilgisini DB'den taşı, desteklenmeyen/metin tabanlı belgeleri (PDF/DOCX/TXT) metin olarak parse edip bağlama ekle, SLF4J logger kullan.

- [ ] **[P2] Bağlam token sınırı ve AI hata dayanıklılığı ekle**
  * **Dosyalar:** `ChatService.java` (satır 107–109), `GeminiServiceImpl.java` (satır 53–96)
  * **Sorun:** Seçilen not sayısında ve toplam içerik uzunluğunda sınır yok (token taşması riski). AI çağrısı hata verirse `@Transactional` kullanıcı mesajını da geri alıyor.
  * **Çözüm:** Maksimum bağlam karakter/token bütçesi ekle; AI çağrısını DB transaction'ından ayır veya hata durumunda anlamlı geri bildirim döndür.

- [ ] **[P3] `IAiService` imzasını RAG/Streaming için genişletilebilir hale getir**
  * **Dosya:** `src/main/java/com/example/demo/Bussiness/IAiService.java`
  * **Çözüm:** 3 ayrı parametre yerine `ChatContext` record/DTO yapısına geç ve ileride `chatModel.stream(...)` (SSE) desteğini ekle.

---

### D. Hata Yönetimi & API Tasarımı (P1 – P2)

- [x] **[P1] `GlobalExceptionHandler` HTTP durum kodlarını ayrıştır**
  * **Dosya:** `src/main/java/com/example/demo/ExceptionHandling/GlobalExceptionHandler.java`
  * **Çözüm:** Mevcut `{ "error", "status", "path" }` yanıt şablonu korunarak `AuthenticationException` (401), `AccessDeniedException` / `SecurityException` (403), `ResourceNotFoundException` (404) ve `MethodArgumentNotValidException` (400 + `validationErrors`) ayrımları eklendi.

- [ ] **[P2] `GroupController.updatePageOfGroup` üzerindeki eski güvenlik notunu doğrula ve temizle**
  * **Dosya:** `src/main/java/com/example/demo/Controllers/GroupController.java` (satır 95–104)
  * **Çözüm:** `GroupService.updatePageOfGroup` içindeki `@PreAuthorize` ve `findByIdAndGroupId` kontrolü düzeltildikten sonra test edip eski uyarı yorumunu kaldır.

---

### E. Veritabanı, JPA & Performans (P2 – Orta)

- [ ] **[P2] `Group -> Page` ilişkisindeki `CascadeType.ALL` riskini kaldır**
  * **Dosya:** `src/main/java/com/example/demo/Entities/Group.java` (satır 34)
  * **Sorun:** Bir grup silindiğinde gruba bağlı kullanıcı notları (`Page`) da cascade ile silinir.
  * **Çözüm:** `CascadeType.ALL` yerine grup silinmeden önce sayfaların `group` referansını `null` yapacak (gruptan ayıracak) iş mantığı uygula.

- [ ] **[P2] `ChatService` içindeki N+1 sorgu sorununu çöz**
  * **Dosya:** `src/main/java/com/example/demo/Bussiness/ChatService.java` (satır 82–96), `PageRepository.java`
  * **Sorun:** Döngü içinde her `pageId` için ayrı sorgu atılıyor ve `page.getAttachments()` LAZY olarak her not için ekstra sorgu üretiyor.
  * **Çözüm:** `PageRepository`'ye `LEFT JOIN FETCH p.attachments` içeren toplu (`WHERE p.id IN :pageIds`) yetki filtreli JPQL sorgusu ekle.

- [ ] **[P2] `ddl-auto=update` yerine migration aracı (Flyway/Liquibase) planla**
  * **Dosya:** `src/main/resources/application.properties` (satır 15)
  * **Sorun:** Üretimde `ddl-auto=update` şema değişikliklerinde veri kaybı veya tutarsızlık riski taşır; özellikle `pgvector` eklendiğinde yetersiz kalır.
  * **Çözüm:** Prod profilinde `ddl-auto=validate` + Flyway geçişi yap.

---

### F. Konfigürasyon, Bağımlılıklar & DevOps (P2 – P3)

- [ ] **[P2] Gereksiz `spring-boot-starter-data-rest` bağımlılığını kaldır**
  * **Dosya:** `pom.xml` (satır 57–59)
  * **Sorun:** Sadece `ResourceNotFoundException` sınıfı için kullanılıyor ama bu starter tüm JPA repository'leri otomatik REST endpoint olarak açabilir.
  * **Çözüm:** Kendi `com.example.demo.ExceptionHandling.ResourceNotFoundException` sınıfını oluştur ve `spring-boot-starter-data-rest` bağımlılığını `pom.xml`'den çıkar.

- [ ] **[P2] `dev` ve `prod` Spring profillerini ayır**
  * **Dosya:** `src/main/resources/application.properties` (satır 16–27)
  * **Sorun:** `show-sql=true`, `hibernate.orm.queries=trace`, `jdbc.bind=TRACE`, `springframework.web=DEBUG`, `springframework.security=DEBUG` tüm ortamlarda açık.
  * **Çözüm:** `application-dev.properties` ve `application-prod.properties` oluştur; prod'da SQL/TRACE/DEBUG loglarını kapat.

- [ ] **[P3] Spring AI sürümünü kararlı sürüme yükselt**
  * **Dosya:** `pom.xml` (satır 33)
  * **Sorun:** `1.1.0-M3` (milestone) sürümü kullanılıyor.
  * **Çözüm:** Kararlı (`GA`) sürüme yükseltmeyi değerlendir.

---

### G. Test, Kod Kalitesi & Proje Temizliği (P3 – Düşük)

- [ ] **[P3] Birim ve entegrasyon testlerini yaz**
  * **Dosya:** `src/test/java/com/example/demo/NotePApplicationTests.java`
  * **Sorun:** Sadece boş `contextLoads()` testi var.
  * **Çözüm:** Öncelikli olarak `AppSecurity`, `SecurityContextUtil`, `ChatService` (yetki + `conversationId`), `GroupService` ve `PageService` için Mockito birim testleri ve `MockMvc` güvenlik testleri ekle.

- [ ] **[P3] Kök dizindeki geçici dosyaları temizle**
  * **Dosyalar:** `deps.txt`, `query`, `response.txt`
  * **Çözüm:** Gereksizse sil ve gerekirse `.gitignore`'a ekle.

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

### Faz 3 – Mimari Sağlamlaştırma (P2)
1. `Group` entity `CascadeType.ALL` düzelt.
2. `ChatService` N+1 sorgularını `JOIN FETCH` ile çöz.
3. `spring-boot-starter-data-rest` bağımlılığını kaldır, özel `ResourceNotFoundException` ekle.
4. `dev`/`prod` profil ayrımını yap, log seviyelerini düzenle.
5. `GeminiServiceImpl` prompt, MIME tipi ve token bütçesi iyileştirmelerini uygula.
6. Temel birim/güvenlik testlerini yaz ve `AddFileStorage` branch'ini `main` ile birleştir.

### Faz 4 – RAG Mimarisi (P3 / Yeni Özellik)
* Faz 1–3 tamamlandıktan sonra [`RAG_PLAN.md`](./RAG_PLAN.md) içindeki adımlarla ilerle:
  1. Veritabanını Postgres + `pgvector` olarak sabitle (Flyway ile).
  2. Tenant filtreli `document_chunk` tablosu + `EmbeddingModel` entegrasyonu.
  3. Asenkron chunking & indexing pipeline (`PageService` event'leri ile).
  4. Tenant filtreli top-k retrieval + manuel seçilen notlarla birleştirme + streaming.
