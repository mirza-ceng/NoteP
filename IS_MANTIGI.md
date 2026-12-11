# NoteP Projesi - İş Mantığı Dokümantasyonu

> **Amaç:** Bu doküman, NoteP uygulamasının iş mantığını (business logic) uçtan uca açıklar: kullanıcı yönetimi, not yönetimi, grup yönetimi, dosya ekleme ve yapay zeka sohbet sistemi. Her modülün kuralları, akışları, güvenlik kontrolleri ve istisna durumları detaylandırılmıştır.

---

## İÇİNDEKİLER

1. [Uygulamanın Temel Amacı](#1-uygulamanın-temel-amacı)
2. [Temel İş Kuralları (Özet)](#2-temel-iş-kuralları-özet)
3. [Kullanıcı Yönetimi İş Mantığı](#3-kullanıcı-yönetimi-iş-mantığı)
4. [Not (Page) Yönetimi İş Mantığı](#4-not-page-yönetimi-iş-mantığı)
5. [Grup Yönetimi İş Mantığı](#5-grup-yönetimi-iş-mantığı)
6. [Dosya Ekleme (Attachment) İş Mantığı](#6-dosya-ekleme-attachment-iş-mantığı)
7. [AI Sohbet Sistemi İş Mantığı](#7-ai-sohbet-sistemi-iş-mantığı)
8. [Erişim Kontrolü ve Güvenlik Modeli](#8-erişim-kontrolü-ve-güvenlik-modeli)
9. [İş Akışları (Flowcharts)](#9-iş-akışları-flowcharts)
10. [İş Kuralları Matrisi](#10-iş-kuralları-matrisi)
11. [Bilinen İş Mantığı Sorunları](#11-bilinen-iş-mantığı-sorunları)
12. [Özet](#12-özet)
13. [Mantık Hataları Özet Listesi](#13-mantık-hataları-özet-listesi)

---

## 1. UYGULAMANIN TEMEL AMACI

**NoteP**, kullanıcıların dijital notlarını yönetmesini, bu notları **parola korumalı gruplar** halinde başkalarıyla paylaşmasını ve notlarını **bağlam olarak kullanarak** yapay zeka asistanı (Google Gemini) ile sohbet etmesini sağlayan bir Spring Boot backend uygulamasıdır.

### Temel Kullanıcı Rolleri

| Rol | Tanım |
| --- | ----- |
| **Not Sahibi (Owner)** | Bir notu oluşturan kullanıcı. Not üzerinde tam yetkiye sahiptir (güncelleme, silme, gruba ekleme, dosya yükleme). |
| **Grup Üyesi (Member)** | Bir gruba katılmış kullanıcı. Grubun notlarını görüntüleyebilir ve (mevcut tasarımda) kendi notlarını grup uç noktası üzerinden güncelleyebilir. |
| **Kullanıcı (Authenticated User)** | Sisteme kayıtlı ve JWT ile kimliği doğrulanmış kullanıcı. |

---

## 2. TEMEL İŞ KURALLARI (ÖZET)

| # | Kural | Açıklama |
| - | ----- | -------- |
| K1 | **Kayıt benzersizliği:** | Aynı **e-posta** adresiyle ikinci bir kullanıcı kaydedilemez (`existsByEMail`). |
| K2 | **Parola güvenliği:** | Tüm parolalar (kullanıcı ve grup) BCrypt ile hash'lenerek saklanır. Düz metin asla veritabanına yazılmaz. |
| K3 | **Kimlik doğrulama:** | `/api/auth/register` ve `/api/auth/login` (ile Swagger) dışındaki tüm uç noktalar `Authorization: Bearer <token>` başlığı ile JWT token gerektirir (`STATELESS`). |
| K4 | **Not sahipliği:** | Bir notu yalnızca **sahibi** güncelleyebilir, silebilir, gruba ekleyebilir/çıkarabilir veya dosya yükleyebilir (`@PreAuthorize("@appSecurity.isPageOwner(...)")`). |
| K5 | **Grup erişimi:** | Bir grubun içeriğini yalnızca **üyeler** görüntüleyebilir. Üye olmayanlar `403 Access Denied` alır (`@PreAuthorize("@appSecurity.isGroupMember(...)")`). |
| K6 | **Gruba katılım:** | Bir gruba katılabilmek için **grup adı** ve **doğru parola** gereklidir. |
| K7 | **Grup oluşturma:** | Grubu oluşturan kullanıcı otomatik olarak grubun ilk üyesi olur. |
| K8 | **Not-grup ilişkisi:** | Bir not **en fazla bir gruba** ait olabilir (veya hiçbir gruba ait olmayabilir). Grup silinse bile notlar silinmez (`@PreRemove` ile gruptan ayrılır). |
| K9 | **AI bağlam erişimi:** | AI sohbetinde hem manuel seçilen notlarda hem RAG vektör aramasında yalnızca kullanıcının **sahip olduğu** veya **üyesi olduğu gruba ait** notlar kullanılabilir. |
| K10 | **Sohbet sahipliği:** | Bir sohbet oturumuna (conversation) yalnızca **sahibi** erişebilir, görüntüleyebilir ve silebilir. |
| K11 | **Sohbet bağlamı & RAG:** | `pageIds` gönderilirse (varsayılan `notep.rag.combine-with-manual=false`) AI yalnızca seçilen notlara odaklanır; `pageIds` boş/null ise **RAG** (`pgvector`) otomatik olarak ilgili not parçalarını getirir. |
| K12 | **Not silme:** | Bir not silinirken Supabase'deki tüm ekli dosyaları ve `document_chunk` vektörleri de silinir. |
| K13 | **Grup üyesi güncelleme yetkisi:** | Bir grup üyesi, **sahibi olduğu ve belirtilen gruba ait** bir notu, üyesi olduğu grup üzerinden güncelleyebilir (`@PreAuthorize` + `findByIdAndGroupId`). |
| K14 | **Grup parolası:** | Grup parolası değiştirilemez; görüntülenemez; yalnızca BCrypt ile doğrulanır. |
| K15 | **Kullanıcı profili:** | Kullanıcı yalnızca **parolasını** güncelleyebilir. İsim, soyisim ve e-posta değiştirilemez. |

---

## 3. KULLANICI YÖNETİMİ İŞ MANTIĞI

### 3.1 Kayıt Olma (Register)

**Uç Nokta:** `POST /api/auth/register` *(herkese açık)*

**İş Akışı:**

1. Kullanıcı `UserRequest` gönderir: `{ name, surName, eMail, password }`
2. **Benzersizlik kontrolü:** `existsByEMail()` ile aynı e-posta adresine sahip kullanıcı var mı kontrol edilir:
   - Varsa → `"This User Already Existed."` hatası fırlatılır (400).
3. Parola **BCrypt** ile hash'lenir.
4. Kullanıcı veritabanına kaydedilir.
5. Başarılı yanıt: `{ "message": "Kullanıcı oluşturuldu." }`

### 3.2 Giriş Yapma (Login)

**Uç Nokta:** `POST /api/auth/login` *(herkese açık)*

**İş Akışı:**

1. Kullanıcı `LoginRequest` gönderir: `{ eMail, password }`
2. E-posta ile kullanıcı aranır:
   - Bulunamazsa → `ResourceNotFoundException("User not found")` (**404**).
3. Parola `passwordEncoder.matches()` ile doğrulanır:
   - **Eşleşmezse** → `"Hatalı şifre ya da e-posta!"` hatası (**400**).
   - **Eşleşirse** → JWT token üretilir (subject = e-posta, geçerlilik: 5 saat).
4. Yanıt olarak **yalnızca ham JWT token** (düz metin, JSON değil) döner.

**İş Kuralı:** Login yanıtı JSON nesnesi değil, ham string tokendır. Frontend bu token'ı olduğu gibi saklamalı ve `Authorization: Bearer <token>` olarak göndermelidir.

### 3.3 Profil Görüntüleme

**Uç Nokta:** `GET /api/auth/me` *(JWT gerekli)*

- `SecurityContextUtil.getAuthenticatedUser()` üzerinden giriş yapan kullanıcı bulunur.
- `UserResponse` döner: `{ id, name, surName, eMail }`

### 3.4 Parola Güncelleme

**Uç Nokta:** `PUT /api/auth/update` *(JWT gerekli)*

**İş Akışı:**

1. Kullanıcı `UserUpdateRequest` gönderir: `{ password }`
2. `SecurityContextUtil.getAuthenticatedUserEMail()` ile e-posta alınır.
3. Yeni parola BCrypt ile hash'lenir.
4. `updatePasswordByEmail()` sorgusu ile e-posta bazlı doğrudan veritabanı güncellemesi yapılır.
5. Başarılı yanıt: `{ "message": "Kullanıcı güncelleme başarılı." }`

**Kısıtlar:** Yalnızca parola güncellenir. İsim, soyisim ve e-posta değiştirilemez.

---

## 4. NOT (PAGE) YÖNETİMİ İŞ MANTIĞI

### 4.1 Not Oluşturma

**Uç Nokta:** `POST /api/pages/save` *(JWT gerekli)*

**İş Akışı:**

1. Kullanıcı `PageRequest` gönderir: `{ title, content }`
2. Kimliği doğrulanmış kullanıcı bulunur.
3. `Page` nesnesi oluşturulur; sahibi (`user`) otomatik olarak giriş yapan kullanıcıya atanır.
4. Not kaydedilir.
5. Başarılı yanıt: `{ "message": "Not oluşturma başarılı." }`

**Doğrulama Kuralları:** `title` boş olamaz (max 100 karakter), `content` boş olamaz (max 10000 karakter).

### 4.2 Notları Listeleme

**Uç Nokta:** `GET /api/pages/my-list` *(JWT gerekli)*

- Yalnızca **giriş yapan kullanıcının sahip olduğu** notlar döner.
- Grup içindeki notlar da dahil olmak üzere kullanıcının tüm notları listelenir.

### 4.3 Not Güncelleme

**Uç Nokta:** `PUT /api/pages/{id}` *(JWT gerekli)*

**İş Kuralları:**

- `@PreAuthorize("@appSecurity.isPageOwner(#pageId, authentication.name)")` ile yalnızca notun **sahibi** güncelleyebilir (aksi halde **403 Access Denied**).
- `PageMapper.updateEntityWithResponse()` yalnızca `title`, `content` ve `lastUpdateDate` alanlarını günceller.
- Güncelleme sonrasında `PageIndexEvent(UPSERT)` yayınlanır ve RAG vektörleri arka planda yenilenir.

### 4.4 Not Silme

**Uç Nokta:** `DELETE /api/pages/{id}` *(JWT gerekli)*

**İş Akışı:**

1. **Sahiplik kontrolü:** `@PreAuthorize("@appSecurity.isPageOwner(#pageId, authentication.name)")` — sahibi değilse **403 Access Denied**.
2. Notun tüm ekli dosyaları Supabase'den silinir (`storageService.deleteFile()`).
3. Not veritabanından silinir ve `PageIndexEvent(DELETE)` ile RAG indeksinden kaldırılır.
4. Başarılı yanıt: `{ "message": "Silme işlemi başarılı." }`

### 4.5 Notu Gruba Ekleme

**Uç Nokta:** `PUT /api/pages/{pageId}/add-to-group/{groupId}` *(JWT gerekli)*

**İş Kuralları:**

- `@PreAuthorize("@appSecurity.isPageOwner(#pageId, authentication.name) and @appSecurity.isGroupMember(#groupId, authentication.name)")` ile kullanıcının hem notun sahibi hem de hedef grubun üyesi olması doğrulanır (aksi halde **403 Access Denied**).
- `page.setGroup(group)` ve `group.getPages().add(page)` ile ilişki kurulur; sonrasında `PageIndexEvent(GROUP_CHANGED)` ile `document_chunk.group_id` güncellenir.
- Not zaten başka bir gruptaysa, grup referansı **üzerine yazılır** (bir not en fazla bir gruba ait olabilir).

### 4.6 Notu Gruptan Çıkarma

**Uç Nokta:** `PUT /api/pages/{pageId}/remove-from-group` *(JWT gerekli)*

**İş Kuralları:**

- `@PreAuthorize("@appSecurity.isPageOwner(#pageId, authentication.name)")` ile sahiplik doğrulanır (**403 Access Denied**).
- Not hiçbir gruba ait değilse → `"Page doesn't have a group"` (**400**).
- İlişki kaldırıldıktan sonra `PageIndexEvent(GROUP_CHANGED)` ile `document_chunk.group_id = null` yapılır.

### 4.7 Gruptaki Notu Güncelleme (Grup Üyesi + Sahip Yetkisi)

**Uç Nokta:** `PUT /api/groups/{id}/pages/{pageId}` *(JWT gerekli)*

**İş Kuralları:**

1. `@PreAuthorize("@appSecurity.isGroupMember(#groupId, authentication.name) and @appSecurity.isPageOwner(#pageId, authentication.name)")` ile kullanıcının hem grup üyesi hem de notun sahibi olduğu doğrulanır (**403 Access Denied**).
2. `findByIdAndGroupId(pageId, groupId)` ile notun gerçekten belirtilen gruba ait olduğu doğrulanır (aksi halde `ResourceNotFoundException` → **404**).
3. `PageMapper.updateEntityWithResponse()` ile not güncellenir ve `PageIndexEvent(UPSERT)` yayınlanır.

---

## 5. GRUP YÖNETİMİ İŞ MANTIĞI

### 5.1 Grup Oluşturma

**Uç Nokta:** `POST /api/groups/create` *(JWT gerekli)*

**İş Akışı:**

1. `groupRepository.findByName()` ile grup adının benzersizliği kontrol edilir:
   - Zaten varsa → `"Grup ismi kullanılmış!"` hatası.
2. Grup parolası BCrypt ile hash'lenir.
3. **Oluşturan kullanıcı otomatik olarak üye listesine eklenir.**
4. Grup kaydedilir.
5. Başarılı yanıt: `{ "message": "Grup Olusturma Basarılı!" }`

### 5.2 Grupları Listeleme

**Uç Nokta:** `GET /api/groups/my-groups` *(JWT gerekli)*

- `findByMembersId()` ile kullanıcının **üyesi olduğu** gruplar döner.
- Her grup yanıtı üyeleri ve notları (pages) ile birlikte döner.

### 5.3 Grup Detayını Görüntüleme

**Uç Nokta:** `GET /api/groups/{id}` *(JWT gerekli)*

**İş Kuralları:**

1. `@PreAuthorize("@appSecurity.isGroupMember(#groupId, authentication.name)")` ile üyelik kontrol edilir (üye değilse **403 Access Denied**).
2. Grup ID ile bulunur; bulunamazsa → `"Grup Bulunamadı!"` hatası.
3. Üye ise grup detayı (üyeler + notlar) döner.

### 5.4 Gruba Katılma

**Uç Nokta:** `POST /api/groups/join` *(JWT gerekli)*

**İş Akışı:**

1. `JoinRequest` gönderilir: `{ groupName, password }` — **Not:** ID değil, **grup adı** kullanılır.
2. Grup adı ile bulunur; bulunamazsa → `"Grup Bulunamadı!"` hatası.
3. **Zaten üyelik kontrolü:** Kullanıcı zaten üyeyse → `"KULLANICI ZATEN GRUBA UYE!"` hatası.
4. **Parola doğrulama:** `passwordEncoder.matches()` ile parola karşılaştırılır:
   - **Yanlışsa** → `"YANLIS SIFRE GIRDINIZ!"` hatası.
   - **Doğruysa** → kullanıcı üye listesine eklenir.
5. Başarılı yanıt: `{ "message": "Gruba Katılım Basarılı!" }`

### 5.5 Gruptan Ayrılma

**Uç Nokta:** `DELETE /api/groups/{id}` *(JWT gerekli)*

**İş Akışı:**

1. Grup ID ile bulunur; bulunamazsa → `"This group doesn't exist!"` hatası.
2. **Üyelik kontrolü** yapılır:
   - Üye değilse → `"You are not member"` hatası.
3. Üye ise:
   - Kullanıcı grubun üye listesinden çıkarılır.
   - Grup, kullanıcının `groups` listesinden çıkarılır (çift yönlü ilişki bakımı).
4. Grup kaydedilir.
5. Başarılı yanıt: `{ "message": "Ayrılma işlemi başarılı." }`

**Not:** Gruptan ayrılmak, gruba ait notları **silmez** veya kullanıcının sahipliğini değiştirmez. Ayrıca `Group` entity'sindeki `@PreRemove` kancası sayesinde bir grup silinse bile notlar silinmez (`group = null` olarak ayrılır).

---

## 6. DOSYA EKLEME (ATTACHMENT) İŞ MANTIĞI

### 6.1 Dosya Yükleme

**Uç Nokta:** `POST /api/pages/{pageId}/attachments` *(JWT gerekli, multipart/form-data)*

**İş Akışı:**

1. Kullanıcı `pageId` ile nota erişmeye çalışır.
2. `findByIdAndUserId()` ile **sahiplik kontrolü** yapılır:
   - Not bulunamazsa veya kullanıcı sahibi değilse → `"Not bulunamadı veya bu işlem için yetkiniz yok."` hatası.
3. Dosya **Supabase S3'e** yüklenir:
   - Klasör yapısı: `pages/{pageId}/`
   - Dosya adı: `UUID + orijinal uzantı` (ör. `pages/5/a3f2c1b4-....pdf`)
   - Depolama: `notep-attachments` bucket (S3 uyumlu API)
4. Veritabanına `Attachment` kaydı eklenir: `{ fileName, fileUrl, fileType, fileSize, createdTime }`
5. `AttachmentResponse` döner.

**Sınırlamalar:**
- Maksimum dosya boyutu: **10MB/dosya**
- Maksimum istek boyutu: **15MB/istek**
- Dosya URL'si: `https://<proje-url>/storage/v1/object/public/notep-attachments/pages/{pageId}/{uuid}.{uzantı}`

### 6.2 Dosya Silme

**Uç Nokta:** `DELETE /api/pages/{pageId}/attachments/{attachmentId}` *(JWT gerekli)*

**İş Akışı:**

1. **Sahiplik kontrolü:** Not sayfasının sahibi kontrol edilir → yetkisizse `"Not bulunamadı veya bu işlem için yetkiniz yok."` hatası.
2. Ek dosyası ID ile bulunur; bulunamazsa → `"Dosya Bulunamadı."` hatası.
3. **Not-ek ilişkisi kontrolü:** Ek, belirtilen nota ait değilse → `"Bu dosya belirtilen nota ait değil!"` hatası.
4. Dosya **Supabase S3'ten** silinir.
5. Veritabanı kaydı silinir.
6. Başarılı yanıt: `{ "message": "Dosya Silme Basarili" }`

---

## 7. AI SOHBET SİSTEMİ İŞ MANTIĞI

### 7.1 Temel Kavramlar

| Terim | Açıklama |
| ----- | -------- |
| **Conversation** | Çoklu mesaj (multi-turn) sohbet oturumu. Kullanıcıya aittir. |
| **ChatMessage** | Tek bir sohbet mesajı. `Role.USER` (kullanıcı) veya `Role.ASSISTANT` (AI) olabilir. |
| **Bağlam (ChatContext)** | Manuel seçilen notlar (`SelectedNoteContext`), RAG ile bulunan not parçaları (`RetrievedChunk`) ve geçmiş mesajları taşıyan birleşik paket. |
| **RAG (`pgvector`)** | `pageIds` boşken (veya `combine-with-manual=true` iken) kullanıcının kendi ve grup notlarından kosinüs benzerliğiyle en alakalı `top-k` parçayı getiren katman. |
| **Geçmiş (History)** | Sohbetin son 20 mesajı, AI'a bağlam olarak iletilir. |

### 7.2 Sohbet Gönderme

**Uç Nokta:** `POST /api/chat` *(JWT gerekli)*

**İstek Formatı:**
```json
{
  "message": "Kullanıcı mesajı",
  "pageIds": [1, 2, 3],      // opsiyonel
  "conversationId": 1        // opsiyonel
}
```

**İş Akışı (Adım Adım):**

1. **Kimlik Doğrulama:** `SecurityContextUtil.getAuthenticatedUser()` üzerinden kullanıcı bulunur.

2. **Oturum Yönetimi:**
   - `conversationId` **verilmişse**:
     - `findByIdAndUserId(conversationId, userId)` ile sahiplik doğrulanır.
     - Kullanıcının kendi oturumu değilse → `SecurityException` (**403 Forbidden**).
   - `conversationId` **verilmemişse** (null):
     - **Yeni Conversation** oluşturulur ve kaydedilir (başlık: mesajın ilk 30 karakteri + `"..."`).

3. **Not Erişim Kontrolü ve `conversation_pages` Eşleştirme:**
   - `pageIds` içindeki null'lar atlanır ve tekrarlar `LinkedHashSet` ile temizlenir.
   - `PageRepository.findAllAuthorizedWithAttachments(uniquePageIds, userId)` ile tüm seçilen notlar + ekleri **tek `JOIN FETCH` sorgusunda** çekilir (sahip VEYA grup üyesi filtresiyle).
   - İstenen ID'lerden herhangi biri yetkisiz veya yoksa → `SecurityException` (**403 Forbidden**).
   - Yalnızca doğrulanmış notlar `conversation.setPages(authorizedPages)` ile kaydedilir.

4. **RAG Vektör Araması (`RagRetrievalService`):**
   - Varsayılan olarak `notep.rag.combine-with-manual=false` olduğu için kullanıcı `pageIds` seçmişse RAG atlanır (0 ekstra token).
   - `pageIds` boş/null ise (ve `pgvector` hazırsa) soru `text-embedding-004` ile embed edilip `DocumentChunkRepository.searchSimilarAuthorizedChunks()` üzerinden **tenant filtreli** (`user_id` + `group_members`) `top-k` parça getirilir.

5. **Mesaj Geçmişini Yükleme:**
   - Sohbetin **son 20 mesajı** kronolojik sırayla (`PageRequest.of(0, 20)`) çekilir.

6. **AI Yanıtı Üretme (`IAiService.generateResponse(ChatContext)`):**
   - `GeminiServiceImpl`:
     - Doğrudan `SystemMessage` kullanır (`SystemPromptTemplate` kullanılmadığı için `{...}` içeren kod notları çökmez).
     - Tekil notları `20.000`, metin eklerini `10.000`, toplam bağlamı `60.000` karakter bütçesiyle sınırlar.
     - Desteklenen görseller (`png`, `jpeg`, `webp`, `gif`) ve `pdf`'leri multimodal `Media` olarak ekler; `.txt`/`.md`/`.csv`/`.json` eklerini metin olarak bağlama yazar; okunamayan ikili dosyaları (`.docx`, `.xlsx`, `.zip`) dürüstçe etiketler.
     - Geçmiş mesajları (`UserMessage`/`AssistantMessage`) ve mevcut mesajı `ChatModel.call(prompt)` ile Gemini 2.5 Flash'a gönderir.

7. **Mesajları Kaydetme ve Yanıt:**
   - Kullanıcı (`Role.USER`) ve AI (`Role.ASSISTANT`) mesajları kaydedilir.
   - `ChatResponse(conversation.getId(), aiResponse)` döner (yeni sohbette üretilen gerçek ID döner).

### 7.3 Sohbet Listeleme

**Uç Nokta:** `GET /api/chat/conversations` *(JWT gerekli)*

- Kullanıcının **tüm** sohbet oturumları, `createdDate` **yeniden eskiye** sıralı döner.
- Her kayıt: `{ id, title, createdDate }`

### 7.4 Sohbet Mesajlarını Görüntüleme

**Uç Nokta:** `GET /api/chat/conversations/{id}` *(JWT gerekli)*

1. `existByIdAndUserId(conversationId, userId)` ile sahiplik kontrolü yapılır.
   - Sohbet yoksa veya kullanıcının değilse → `"Oturum bulunamadı veya yetkisiz erişim!"` hatası.
2. Mesajlar `createdDate` **eskiden yeniye** sıralı döner.
3. Her mesaj: `{ id, role, content, createdDate }`

### 7.5 Sohbet Silme

**Uç Nokta:** `DELETE /api/chat/conversations/{id}` *(JWT gerekli)*

1. `findByIdAndUserId(conversationId, userId)` ile sahiplik kontrolü yapılır.
   - Sohbet yoksa veya kullanıcının değilse → `"Oturum bulunamadı veya yetkisiz erişim!"` hatası.
2. Conversation silinir.
3. **Mesajlar otomatik silinir** (`orphanRemoval = true` sayesinde).
4. Yanıt: **204 No Content** (boş gövde).

### 7.6 AI Sohbetin Kritik İş Mantığı Detayları

| Detay | Açıklama |
| ----- | -------- |
| **Yeni sohbet başlığı** | Mesajın ilk 30 karakteri + "..." |
| **Geçmiş sınırı** | Son 20 mesaj AI'a iletilir (token yönetimi) |
| **Bağlam notu erişimi** | Sahip VEYA grup üyesi |
| **Sohbet erişimi** | Yalnızca sahibi |
| **Medya formatları** | Görsel (`png`, `jpeg`, `webp`, `gif`) ve `pdf` → `Media`; `.txt`/`.md`/`.csv`/`.json` → metin; diğer ikili dosyalar → `[doğrudan okunamayan dosya biçimi]` |
| **Dil** | AI Türkçe yanıt verir |
| **Bağlam formatı** | `=== KULLANICININ SEÇTİĞİ NOTLAR ===` ve `=== OTOMATİK BULUNAN İLGİLİ NOT PARÇALARI (RAG) ===` |
| **Dosya yükleme hatası** | Dosya indirilemezse SLF4J warn loglanır ve sohbet devam eder (kritik hata değil) |

---

## 8. ERİŞİM KONTROLÜ VE GÜVENLİK MODELİ

### 8.1 Kimlik Doğrulama (Authentication)

```
İstek → JWTFilter → Authorization: Bearer <token> → Token doğrula
     → SecurityContextHolder'a kullanıcı e-postası yaz → SecurityContextUtil / @PreAuthorize (@appSecurity) kontrol eder
```

- **JWT süresi:** 5 saat (`SessionCreationPolicy.STATELESS`)
- **JWT içeriği:** subject = e-posta
- **Hedef:** `/api/auth/register`, `/api/auth/login` ve Swagger uçları dışındaki tüm uç noktalar (`/api/auth/me` ve `/api/auth/update` dahil) JWT gerektirir.
- **Hata kodları (`GlobalExceptionHandler`):** `401` (`AuthenticationException`), `403` (`AccessDeniedException` / `SecurityException`), `404` (`ResourceNotFoundException`), `400` (`@Valid` + iş kuralı hataları).

### 8.2 Yetkilendirme Matrisi (Authorization)

| İşlem | Not Sahibi | Grup Üyesi | Diğer Kullanıcı |
| ----- | ---------- | ---------- | --------------- |
| Notu güncelle (kendi notu) | ✅ | — | ❌ |
| Notu sil | ✅ | ❌ | ❌ |
| Notu gruba ekle | ✅ | ❌ | ❌ |
| Notu gruptan çıkar | ✅ | ❌ | ❌ |
| Nota dosya yükle | ✅ | ❌ | ❌ |
| Nota ait dosyayı sil | ✅ | ❌ | ❌ |
| Grup detayını görüntüle | — | ✅ | ❌ |
| Grup notlarını listele | — | ✅ (üyelik kontrolü ile) | ❌ |
| Gruptaki bir notu güncelle (grup üzerinden) | ✅ (kendi notu + grup üyesiyse) | ✅ (yalnızca kendi notu + grup üyesiyse) | ❌ |
| Gruba katıl (ad + parola) | — | Mevcut üye: ❌ | ✅ (doğru parolayla) |
| AI sohbette notu bağlam olarak kullan | ✅ | ✅ | ❌ |
| Sohbet oturumunu görüntüle/sil | — | — | Yalnızca sahibi |

### 8.3 Güvenlik Kontrolü Uygulanan Temel Sorgular

| Sorgu | Kullanım Amacı |
| ----- | -------------- |
| `findByIdAndUserId(pageId, userId)` | Not sahipliği kontrolü (güncelle, sil, gruba ekle, dosya işlemleri) |
| `findByIdAndUserIdAndGroupId(pageId, userId, groupId)` | Not sahipliği + grup aitliği kontrolü (grup üzerinden notu güncelleme) |
| `findByIdAndUserOrGroupMember(pageId, userId)` | AI bağlam erişimi: sahip VEYA grup üyesi (JPQL LEFT JOIN ile) |
| `existsByIdAndMembersId(groupId, userId)` | Grup üyeliği kontrolü (gruptaki notu güncelleme) |
| `findByIdAndUserId(conversationId, userId)` | Sohbet sahipliği kontrolü (devam et, görüntüle, sil) |
| `findByMembersId(userId)` | Kullanıcının üyesi olduğu grupları listele |

---

## 9. İŞ AKIŞLARI (FLOWCHARTS)

### 9.1 Kullanıcı Kayıt Akışı

```
Başla
  │
  ▼
UserRequest al (name, surName, eMail, password)
  │
  ▼
existsByEMailAndName() kontrolü
  │
  ├── Evet → "This User Already Existed." hatası → Bitiş
  │
  └── Hayır
        │
        ▼
Parolayı BCrypt ile hash'le
        │
        ▼
Kullanıcıyı kaydet → "Kullanıcı oluşturuldu." → Bitiş
```

### 9.2 Not Ekleme Akışı

```
Başla
  │
  ▼
JWT ile kimliği doğrulanmış kullanıcıyı bul
  │
  ▼
PageRequest al (title, content)
  │
  ▼
Page nesnesi oluştur → user = giriş yapan kullanıcı
  │
  ▼
pageRepository.save(page)
  │
  ▼
"Not oluşturma başarılı." → Bitiş
```

### 9.3 Notu Gruba Ekleme Akışı

```
Başla
  │
  ▼
Notu bul (findByIdAndUserId)
  │
  ├── Yok veya sahibi değil → "Page is not exist or You are not owner." → Bitiş
  │
  ▼
Grubu bul (findById)
  │
  ├── Yok → "Group is not found." → Bitiş
  │
  ▼
Kullanıcı grubun üyesi mi? (getMembers().contains(u))
  │
  ├── Hayır → "You are not member of this group!" → Bitiş
  │
  └── Evet
        │
        ▼
page.setGroup(group) → group.getPages().add(page)
        │
        ▼
pageRepository.save(page) + groupRepository.save(group)
        │
        ▼
"Not başarıyla gruba dahil edildi." → Bitiş
```

### 9.4 AI Sohbet Akışı

```
Başla
  │
  ▼
ChatRequest al (message, pageIds?, conversationId?)
  │
  ▼
Kimliği doğrulanmış kullanıcıyı bul
  │
  ▼
conversationId null mu?
  │
  ├── Evet → Yeni Conversation oluştur (başlık = ilk 30 karakter + "...")
  │
  └── Hayır → findByIdAndUserId ile sahipliği doğrula
                │
                └── Yok → "Geçersiz oturum veya yetkisiz erişim!" → Bitiş
  │
  ▼
pageIds boş mu?
  │
  ├── Evet → Bağlam yok (genel sohbet)
  │
  └── Hayır → Her pageId için findByIdAndUserOrGroupMember ile erişim kontrolü
                │
                └── Yok → "Not bulunamadı! Id: <id>" → Bitiş
  │
  ▼
Son 20 mesajı geçmiş olarak çek
  │
  ▼
aiService.generateResponse(message, contexts, history)
  │
  ▼
Kullanıcı mesajını (USER) + AI yanıtını (ASSISTANT) kaydet
  │
  ▼
ChatResponse(conversationId, response) dön → Bitiş
```

### 9.5 Grup Üyesi → Gruptaki Notu Güncelleme Akışı

```
Başla
  │
  ▼
existsByIdAndMembersId(groupId, userId) ile üyelik kontrolü
  │
  ├── Hayır → "You are not member of this group!" → Bitiş
  │
  ▼
findByIdAndUserIdAndGroupId(pageId, userId, groupId) ile sahiplik + grup aitliği kontrolü
  │
  ├── Yok → "Page not found or you are not owner!" → Bitiş
  │
  ▼
pageMapper.updateEntityWithResponse() ile güncelle
  │
  ▼
pageRepository.save() → "Update başarılı." → Bitiş
```

---

## 10. İŞ KURALLARI MATRİSİ

### 10.1 Kullanıcı İşlemleri

| İşlem | Giriş Gerekli | Sahiplik | Ekstra Koşullar |
| ----- | ------------- | -------- | --------------- |
| Register | ❌ | — | E-posta + isim benzersiz |
| Login | ❌ | — | Parola doğrulama |
| Profil görüntüle | ✅ | — | — |
| Parola güncelle | ✅ | — | Yalnızca parola |

### 10.2 Not İşlemleri

| İşlem | Sahip Yetkisi | Grup Üyesi Yetkisi | Not |
| ----- | ------------- | ------------------ | --- |
| Oluştur | ✅ | — | — |
| Listele (kendi) | ✅ | — | Yalnızca sahibin notları |
| Güncelle | ✅ | ✅ (kendi notları, üyesi olduğu grup üzerinden) | Notun gruba aitliği `findByIdAndUserIdAndGroupId` ile doğrulanıyor |
| Sil | ✅ | ❌ | Silmede ek dosyalar da Silinir |
| Gruba ekle | ✅ | ❌ | Not en fazla 1 grupta |
| Gruptan çıkar | ✅ | ❌ | — |
| Dosya yükle | ✅ | ❌ | 10MB/dosya, 15MB/istek |
| Dosya sil | ✅ | ❌ | — |

### 10.3 Grup İşlemleri

| İşlem | Koşullar |
| ----- | -------- |
| Oluştur | Ad benzersiz; oluşturan otomatik üye |
| Katıl | Ad + doğru parola; zaten üye olamaz |
| Ayrıl | Üye olmalı |
| Detay görüntüle | Üye olmalı |
| Notları listele | Üyelik kontrolü ile sayfaları döner (`existsByIdAndMembersId`) |
| Gruptaki notu güncelle | Grup üyesi + not sahibi olmalı |

### 10.4 Sohbet İşlemleri

| İşlem | Koşullar |
| ----- | -------- |
| Sohbet başlat/ devam et | Sohbet sahibi olmalı; bağlam notları sahip veya grup üyesi olmalı |
| Sohbetleri listele | Yalnızca kendi sohbetleri |
| Mesaj geçmişini görüntüle | Sohbet sahibi olmalı |
| Sohbeti sil | Sohbet sahibi olmalı; mesajlar da silinir |

---

## 11. BİLİNEN İŞ MANTIĞI SORUNLARI

Proje kodunda tespit edilen iş mantığı açıkları ve riskler:

### ~~11.1 Grup Uç Noktası Üzerinden Gruba Ait Olmayan Not Güncellenebiliyor~~ ✅ DÜZELTİLDİ

- **Durum:** `PUT /api/groups/{id}/pages/{pageId}` uç noktası artık `pageRepository.findByIdAndUserIdAndGroupId(pageId, userId, groupId)` sorgusunu kullanıyor. Notun **hem sahibi hem de belirtilen gruba ait** olması doğrulanıyor.
- **Çözüm:** `PageRepository.findByIdAndUserIdAndGroupId()` metodu eklendi; `GroupService.updatePageOfGroup()` bu metodu kullanıyor.
- **Yeni hata mesajı:** `"Page not found or you are not owner!"`

### ~~11.2 Grup Notlarını Listeleme Üyelik Kontrolü Yapmıyor~~ ✅ DÜZELTİLDİ

- **Durum:** `GET /api/groups/{id}/pages` uç noktası (`GroupService.getPages()`) artık `groupRepository.existsByIdAndMembersId(id, userId)` ile **üyelik kontrolü** yapıyor.
- **Çözüm:** Üye olmayan kullanıcılar `"You are not member of this group!"` hatası alıyor.

### ~~11.3 E-posta Benzersizlik Kontrolü Tutarsız~~ ✅ DÜZELTİLDİ

- **Durum:** Kayıt sırasında benzersizlik kontrolü `userRepository.existsByEMail()` ile yalnızca e-posta üzerinden yapılıyor (Faz 2).

### ~~11.4 Grup Üyeliği Doğrulaması Yalnızca Güncelleme Akışını Korur~~ ✅ DÜZELTİLDİ

- **Durum:** Hem `PUT /api/groups/{id}/pages/{pageId}` hem de `GET /api/groups/{id}/pages` uç noktaları `@PreAuthorize("@appSecurity.isGroupMember(...)")` ile korunuyor.

### 11.5 Kullanıcı Profili Güncellenemiyor

- **Durum:** Kullanıcı yalnızca parola güncelleyebiliyor; isim, soyisim ve e-posta değiştirilemiyor (e-posta JWT `subject` olarak kullanıldığı için bilinçli kural K15).

### ~~11.6 Yeni Sohbette Bağlam Notları İletilmiyor~~ ✅ DÜZELTİLDİ

- **Durum:** `ChatService.handleChatWithContext()` önce `findAllAuthorizedWithAttachments()` ile yetki ve ekleri tek sorguda doğruluyor, ardından yalnızca yetkili sayfaları `conversation.setPages(authorizedPages)` ile kaydediyor.

### ~~11.7 Medya MIME Tipi Tahmini~~ ✅ DÜZELTİLDİ

- **Durum:** `GeminiServiceImpl.resolveMimeType()` artık DB'deki `fileType` bilgisini ve uzantıyı kullanıyor; bilinmeyen ikili dosyaları `image/png` yerine `application/octet-stream` olarak sınıflandırıp okunamayan dosya olarak işaretliyor.

### 11.8 `GROUP_PAGES` Tablo Birleşimi (Bilinen TODO)

- **Durum:** Proje dokümantasyonundaki TODO listesinde "Page-Group çoktan çoğa ilişki" planlanmış ancak henüz uygulanmamıştır. Şu an bir not **tek bir gruba** ait olabilir.

---

## 12. ÖZET

NoteP'in iş mantığı üç ana kavram etrafında döner:

1. **Sahiplik (Ownership):** Notlar, dosyalar ve sohbet oturumları sahiplerine aittir. Çoğu güvenlik kontrolü sahiplik üzerine kuruludur (`findByIdAndUserId`).
2. **Üyelik (Membership):** Gruplar, parola korumalı topluluklardır. Grup içeriğine erişim üyelikle belirlenir. Grup üyeleri, gruba ait notları bağlam olarak AI sohbetinde kullanabilir.
3. **Bağlam Tabanlı AI Sohbeti (Context-Aware AI Chat):** Kullanıcı, notlarını seçerek Gemini ile çoklu mesaj sohbeti yapar. Erişim kontrolü veritabanı seviyesinde JPQL sorgusuyla sağlanır.

Bu üç kavram; kayıt/giriş akışları, not CRUD işlemleri, grup yönetimi, dosya depolama ve AI entegrasyonu olmak üzere beş ana modülde hayata geçirilmiştir.

---

## 13. MANTIK HATALARI ÖZET LİSTESİ

> Aşağıdaki liste, kod incelemesinde tespit edilen **tüm mantık hatalarını** tek bir yerde özetler. Detaylar için ilgili bölümlere bakınız.

| # | Öncelik | Dosya / Sınıf | Mantık Hatası | Durum |
| - | ------- | ------------- | ------------- | ----- |
| ~~M1~~ | ~~🔴 Yüksek~~ | `GroupService.updatePageOfGroup()` | ~~Grup üyeliği + not sahipliği doğrulanıyor ama notun o gruba ait olduğu kontrol edilmiyor~~ | ✅ **DÜZELTİLDİ** — Artık `findByIdAndUserIdAndGroupId(pageId, userId, groupId)` kullanılıyor; notun hem sahibi hem de belirtilen gruba ait olması doğrulanıyor. |
| ~~M2~~ | ~~🔴 Yüksek~~ | `GroupService.getPages()` | ~~Üyelik kontrolü yapılmadan grup notları listeleniyor~~ | ✅ **DÜZELTİLDİ** — Artık `existsByIdAndMembersId(id, userId)` ile üyelik kontrolü yapılıyor; üye olmayanlar `"You are not member of this group!"` hatası alıyor. |

| ~~M3~~ | ~~🟠 Orta~~ | `UserService.register()` / `UserRepository.existsByEMail()` | ~~E-posta benzersizlik kontrolü tutarsız~~ | ✅ **DÜZELTİLDİ** — Artık `existsByEMail()` ile kontrol ediliyor (Faz 2). |

| ~~M4~~ | ~~🟠 Orta~~ | `ChatService.handleChatWithContext()` / `Conversation` | ~~Yeni sohbette `Conversation.pages` ilişkisi set edilmiyor~~ | ✅ **DÜZELTİLDİ** — Yetki doğrulamasından geçen sayfalar `conversation.setPages(authorizedPages)` ile kaydediliyor. |

| ~~M5~~ | ~~🟠 Orta~~ | `ChatService.handleChatWithContext()` | ~~Yeni sohbet oluşturulduğunda `ChatResponse`'ta yanlış `conversationId` dönüyor~~ | ✅ **DÜZELTİLDİ** — Artık `return new ChatResponse(conversation.getId(), aiResponse)` döndürülüyor (Faz 2). |

| ~~M6~~ | ~~🟡 Düşük~~ | `PageService.deleteById()` | ~~Hata mesajında yanlış değişken kullanılıyor~~ | ✅ **DÜZELTİLDİ** — Artık `pageId` kullanılıyor (`"Page not found with id :" + pageId`). |
| ~~M7~~ | ~~🟡 Düşük~~ | `GroupService.joinGroup()` | ~~Gruba katılma başarılı olduğunda group açıkça `save()` edilmiyor~~ | ✅ **DÜZELTİLDİ** — Açık `groupRepository.save(group)` ve ID tabanlı üyelik kontrolü eklendi. |
| ~~M8~~ | ~~🟡 Düşük~~ | `GeminiServiceImpl.generateResponse()` | ~~Bilinmeyen dosya uzantıları varsayılan `image/png` gönderiliyor~~ | ✅ **DÜZELTİLDİ** — `resolveMimeType()` ile gerçek tür tespit ediliyor; okunamayan ikili dosyalar medya olarak gönderilmiyor (Faz 3). |
| ~~M9~~ | ~~🟡 Düşük~~ | `PageService.addToGroup()` | ~~Not zaten bir gruptaysa, yeni gruba eklenirken eski gruptan çıkarılmıyor~~ | ✅ **DÜZELTİLDİ** — Yeni gruba geçmeden önce eski grubun `pages` koleksiyonundan (initialize edilmişse) çıkarılıyor. |
| ~~M10~~ | ~~🟡 Düşük~~ | `GroupService.leaveFromGroup()` | ~~Gruptan ayrılmada `u.getGroups().remove(group)` Lazy riski taşıyor~~ | ✅ **DÜZELTİLDİ** — `Hibernate.isInitialized(u.getGroups())` kontrolü ve ID bazlı `removeIf` ile güvenli hale getirildi. |
| M11 | 🟡 Düşük | `PageService.removeFromGroup()` | Gruptan çıkarmak için **yalnızca not sahibi** yetkili | ℹ️ **Bilinçli Kural (`K4`)** — `@PreAuthorize("@appSecurity.isPageOwner(#pageId, authentication.name)")` ile kasıtlı olarak sadece not sahibine izin verilir. |
| M12 | 🟡 Düşük | `ChatService.getConversationMessages()` | `existsByIdAndUserId()` boolean kontrolü ile sahiplik doğrulanıyor | ℹ️ **Yeterli** — Mesajları çekmeden önce sohbetin kullanıcıya ait olduğunu doğrular. |

### Durum Dağılımı

- ✅ **Düzeltildi (10):** M1, M2, M3, M4, M5, M6, M7, M8, M9, M10 — Bilinçli tercih dışındaki tüm mantık ve ilişki hataları kapatıldı.
- ℹ️ **Bilinçli Tercih / Yeterli (2):** M11, M12.

---

*Bu doküman, NoteP projesinin mevcut kaynak kodundan (service, controller, entity ve repository katmanları) çıkarılmıştır. İş mantığında yapılacak herhangi bir değişiklikte bu dokümanın güncellenmesi önerilir.*
