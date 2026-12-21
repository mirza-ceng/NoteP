# NoteP – Backend İş Mantığı ve Frontend Entegrasyon Rehberi

> **Amaç:** Bu doküman, **NoteP** backend uygulamasının güncel iş kurallarını, veri modellerini, tüm REST API uç noktalarını, yetkilendirme mantığını ve uçtan uca ekran akışlarını **Frontend geliştirici / Frontend AI ajanı** için tek bir referansta eksiksiz olarak açıklar.

---

## 1. UYGULAMANIN GENEL TANIMI

**NoteP**, kullanıcıların kişisel dijital notlar oluşturabildiği, notlarına dosya (görsel, PDF, metin, belge) ekleyebildiği, bu notları **parola korumalı birden fazla grupla** paylaşabildiği ve **Google Gemini 2.5 Flash + PostgreSQL `pgvector` (RAG)** destekli yapay zeka asistanıyla notları üzerinden çok turlu (multi-turn) sohbet edebildiği bir Spring Boot REST API servisidir.

---

## 2. FRONTEND AJANI İÇİN KRİTİK ENTEGRASYON KURALLARI (ÖNCE BUNU OKU)

1. **Base URL:** Yerel ortamda `http://localhost:8081` (CORS tüm controller'larda açıktır).
2. **Kimlik Doğrulama (JWT):**
   - Yalnızca `POST /api/auth/register` ve `POST /api/auth/login` herkese açıktır.
   - `/api/auth/me` ve `/api/auth/update` **dahil** diğer tüm uç noktalar `Authorization: Bearer <token>` başlığı ister.
   - Token eksik, geçersiz veya süresi dolmuşsa backend **HTTP 401** döner (gövde: `{ "error", "status", "path" }`). Frontend'de 401 oturum sonu demektir; 403 ise oturum geçerli ama işlem için yetki yok demektir ve oturum kapatılmamalıdır.
   - Token geçerlilik süresi **5 saattir**.
3. **⚠️ Login Yanıtı JSON Değildir:**
   - `POST /api/auth/login` başarılı olduğunda JSON nesnesi **dönmez**; doğrudan **ham JWT string** (`text/plain`, örn. `eyJhbGciOiJIUzI1NiJ9...`) döner. Frontend'de `response.text()` olarak okunup saklanmalıdır (`response.json()` çağrılırsa parse hatası verir).
4. **⚠️ Alan Adı Büyük/Küçük Harf Hassasiyeti (`camelCase`):**
   - E-posta alanı `email` **değil**, **`eMail`** olarak adlandırılmıştır (`UserRequest`, `LoginRequest`, `UserResponse`).
   - Soyisim alanı `surname` **değil**, **`surName`** olarak adlandırılmıştır (`UserRequest`, `UserResponse`).
   - Notun bağlı olduğu gruplar tekil `groupId` **değil**, **`groupIds`** (`number[]`) dizisidir (`PageResponse`).
   - Gruba katılma alanı grup ID'si değil, **`groupName`** + **`password`** şeklindedir (`JoinRequest`).
5. **⚠️ `204 No Content` Boş Gövde:**
   - `DELETE /api/chat/conversations/{id}` başarılı olduğunda **HTTP 204** ve **boş gövde** döner (`response.json()` çağrılmamalıdır). Diğer silme/güncelleme uçları HTTP `200` ile `{ "message": "..." }` JSON döner.
6. **Dosya Yükleme ve Görüntüleme:**
   - Yükleme: `POST /api/pages/{pageId}/attachments` uç noktasına `multipart/form-data` ve form alanı adı **`file`** olarak gönderilir (HTTP istemcisinin `boundary` değerini otomatik eklemesi için manuel `Content-Type` ezilmemelidir).
   - Boyut sınırı: Tek dosya en fazla **10 MB**, toplam istek en fazla **15 MB**.
   - Görüntüleme/İndirme: Dosyalar Supabase S3 üzerinde public URL olarak saklanır; frontend dosyayı göstermek için backend'e istek atmaz, doğrudan `AttachmentResponse.fileUrl` adresini kullanır.

---

## 3. TEMEL İŞ KURALLARI VE YETKİ MATRİSİ

### 3.1 Temel İş Kuralları

| Kod | Kural | Açıklama |
| --- | --- | --- |
| **K1** | **Tekil E-posta** | Aynı `eMail` adresiyle ikinci bir hesap açılamaz. |
| **K2** | **Sabit Profil Kimliği** | Kullanıcı kayıt olduktan sonra yalnızca **parolasını** güncelleyebilir (`name`, `surName`, `eMail` değiştirilemez). |
| **K3** | **Not Sahipliği** | Her notun tek bir sahibi (`ownerId`) vardır. Notu güncelleme, silme, gruba ekleme/çıkarma ve nota dosya yükleme/silme yetkisi **yalnızca not sahibine** aittir. |
| **K4** | **Çoklu Grup Paylaşımı (`N:M`)** | Bir not aynı anda **birden fazla gruba** eklenebilir (`groupIds: number[]`) veya hiçbir grupta olmayabilir (`groupIds: []`). Tek bir gruptan çıkarılması diğer gruplardaki paylaşımını etkilemez. |
| **K5** | **Grup Rolleri (`RBAC`), Şifre ve QR Davet** | Grup üyeleri 4 role sahiptir: `OWNER` (kurucu), `ADMIN` (yönetici), `MEMBER` (üye), `VIEWER` (izleyici). Grubu oluşturan kullanıcı `OWNER` olur; parola ile katılanlar `MEMBER`, süreli QR/davet koduyla katılanlar davetin `defaultRole` (`MEMBER`/`VIEWER`) rolüyle katılır. Grup şifresini yalnızca `OWNER` sıfırlayabilir (`PUT /api/groups/{id}/password`). |
| **K6** | **Grup İçi Salt-Okunur Paylaşım, Moderasyon ve Fork** | Başkasının notu hiçbir rol (`OWNER`/`ADMIN` dahil) tarafından **düzenlenemez veya silinemez**. Ancak `OWNER`/`ADMIN` bir notu **gruptan çıkarabilir** (`DELETE /api/groups/{id}/pages/{pageId}` — kişisel not silinmez), `VIEWER` dahil tüm üyeler gruptaki notu ekleriyle birlikte kendi notlarına **kopyalayabilir (Fork)** (`POST /api/groups/{id}/pages/{pageId}/copy`). `VIEWER` rolündeki üye gruba not ekleyemez (`403`). |
| **K7** | **Gruptan Ayrılma ve Kurucu Kuralı (Seçenek A)** | Üyenin gruptan ayrılması kendi notlarını silmez. **`OWNER` kuralı:** Grupta başka üyeler varken `OWNER` kuruculuğu başka bir üyeye devretmeden (`transfer-ownership`) ayrılamaz (`400`). Gruptaki tek üye kendisiyse ayrılma işlemi grubu otomatik temizler; ayrıca `OWNER` istediği zaman `DELETE /api/groups/{id}/delete` ile grubu tamamen silebilir (kullanıcıların notları güvende kalır). |
| **K8** | **Not Silme & Referans Sayımlı S3 Temizliği** | Bir not silindiğinde DB kaydı ve AI RAG vektörleri silinir. Supabase S3 üzerindeki ek dosyalar, başka bir forklanmış not tarafından kullanılmıyorsa (`count == 0`) fiziksel olarak silinir; paylaşılan bir kopya varsa fiziksel dosya korunur. |
| **K9** | **AI Sohbet İki Modlu Bağlam** | `POST /api/chat` çağrısında:<br>• **`pageIds` boş (`[]` veya `null`) gönderilirse → Otomatik RAG Modu:** Backend kullanıcının tüm kişisel notları + üyesi olduğu grupların notları içinde anlamsal vektör araması yapar.<br>• **`pageIds` dolu (`[1, 2]`) gönderilirse → Seçili Notlara Odaklanma Modu:** AI yalnızca seçilen bu notlara ve ekli görsel/PDF/metin dosyalarına odaklanır. |
| **K10** | **Anlık Seçili Not Durumu** | Çok turlu (`conversationId` verilen) bir sohbette `pageIds` her mesajda o anki aktif seçimi temsil eder. Kullanıcı arayüzde bir notun seçimini kaldırırsa, sonraki mesajda güncel `pageIds` dizisi gönderilir. |
| **K11** | **Sohbet Gizliliği** | Sohbet oturumları (`Conversation`) tamamen kişiseldir; yalnızca oluşturan kullanıcı listeleyebilir, mesajlarını okuyabilir, devam ettirebilir veya silebilir. |

### 3.2 UI Buton / Aksiyon Görünürlük Matrisi (Frontend İçin)

Frontend oturum açtıktan sonra `GET /api/auth/me` ile `currentUser` (`id`, `name`, `surName`, `eMail`) bilgisini state'te tutmalı ve arayüz kontrollerini buna göre göstermelidir:

| Aksiyon / UI Elemanı | Koşul (Frontend Kontrolü) | Backend Karşılığı |
| --- | --- | --- |
| Notu Düzenle / Sil | `page.ownerId === currentUser.id` | Sahip değilse `403 Forbidden` |
| Nota Dosya Yükle / Dosya Sil | `page.ownerId === currentUser.id` | Sahip değilse `403 Forbidden` |
| Notu Gruba Ekle | `page.ownerId === currentUser.id` ve kullanıcının gruptaki rolü `OWNER`/`ADMIN`/`MEMBER` (`VIEWER` hariç) | Değilse `403 Forbidden` |
| Notu Gruptan Çıkar (Kendi Notu) | `page.ownerId === currentUser.id` | Sahip değilse `403 Forbidden` |
| Başkasının Notunu Gruptan Çıkar (Moderasyon) | Kullanıcının gruptaki rolü `OWNER` veya `ADMIN` | Değilse `403 Forbidden` |
| Gruptaki Notu Kendi Notlarına Kopyala (Fork) | Grup üyesi (`VIEWER` dahil tüm roller) | Üye değilse `403 Forbidden` |
| Grup Sayfalarını / Üyelerini Gör | Kullanıcı grubun üyesi (`my-groups` listesinde) | Üye değilse `403 Forbidden` |
| Gruptaki Notu AI Sohbette Seç | Kullanıcı notun sahibi **veya** grubun üyesi | Yetkisizse `403 Forbidden` |
| QR / Davet Kodu Üret | Kullanıcının gruptaki rolü `OWNER`, `ADMIN` veya `MEMBER` (`VIEWER` hariç) | Değilse `403 Forbidden` |
| Aktif Davetleri Gör / İptal Et | Kullanıcının gruptaki rolü `OWNER` veya `ADMIN` | Değilse `403 Forbidden` |
| Üye At (Kick) | `OWNER` → `ADMIN`/`MEMBER`/`VIEWER`; `ADMIN` → sadece `MEMBER`/`VIEWER` | Yetkisizse `403 Forbidden` |
| Üye Rolü Değiştir / Kuruculuk Devret / Grubu Sil | Kullanıcının gruptaki rolü `OWNER` (`group.ownerId === currentUser.id`) | Kurucu değilse `403 Forbidden` |
| Grup Kurucu Rozeti ("Kurucu") | `member.role === "OWNER"` (veya `member.id === group.ownerId`) | `GroupMemberResponse.role` |
| Grup Şifresini Güncelle / Sıfırla | `group.ownerId === currentUser.id` (`OWNER`) | Kurucu değilse `403 Forbidden` |

---

## 4. VERİ MODELLERİ (TYPESCRIPT ŞEMALARI VE VALIDATION KURALLARI)

```typescript
// ===================== AUTH & USER =====================
export interface UserRequest {
  name: string;      // Zorunlu (@NotBlank), max 50 karakter
  surName: string;   // Zorunlu (@NotBlank), max 50 karakter (Dikkat: 'N' büyük)
  eMail: string;     // Zorunlu (@NotBlank, @Email), max 100 karakter (Dikkat: 'M' büyük)
  password: string;  // Zorunlu (@NotBlank), min 6 - max 100 karakter
}

export interface LoginRequest {
  eMail: string;     // Dikkat: 'M' büyük
  password: string;
}

export interface UserUpdateRequest {
  password: string;  // Zorunlu (@NotBlank), min 6 - max 100 karakter
}

export interface UserResponse {
  id: number;
  name: string;
  surName: string;
  eMail: string;
}

// ===================== PAGES & ATTACHMENTS =====================
export interface PageRequest {
  title: string;     // Zorunlu (@NotBlank), max 100 karakter
  content: string;   // Zorunlu (@NotBlank), max 10.000 karakter
}

export interface AttachmentResponse {
  id: number;
  fileName: string;
  fileUrl: string;     // Doğrudan erişilebilir public Supabase S3 URL'si
  fileType: string;    // MIME tipi (örn. "image/png", "application/pdf", "text/plain")
  fileSize: number;    // Byte cinsinden boyut
  createdTime: string; // ISO-8601 tarih-saat (örn. "2026-12-11T19:00:00")
}

export interface PageResponse {
  id: number;
  title: string;
  content: string;
  groupIds: number[];                // Notun paylaşıldığı tüm grup ID'leri (yoksa [])
  ownerId: number;                   // Not sahibinin user ID'si
  ownerName: string;                 // Not sahibinin adı
  attachments: AttachmentResponse[]; // Ekli dosyalar listesi (yoksa [])
}

// ===================== GROUPS & RBAC & INVITES =====================
export type GroupRole = "OWNER" | "ADMIN" | "MEMBER" | "VIEWER";

export interface GroupRequest {
  name: string;      // Zorunlu (@NotBlank), benzersiz grup adı
  password: string;  // Zorunlu (@NotBlank)
}

export interface GroupPasswordUpdateRequest {
  password: string;  // Zorunlu (@NotBlank), min 4 - max 100 karakter
}

export interface GroupRoleUpdateRequest {
  role: "ADMIN" | "MEMBER" | "VIEWER"; // OWNER bu uçtan atanamaz (transfer-ownership kullanılır)
}

export interface JoinRequest {
  groupName: string; // Zorunlu (@NotBlank) — ID değil, grup adı!
  password: string;  // Zorunlu (@NotBlank)
}

export interface GroupMemberResponse {
  id: number;
  name: string;
  surName: string;
  eMail: string;
  role: GroupRole;
  joinedAt: string | null; // ISO-8601 tarih-saat
}

export interface GroupResponse {
  id: number;
  name: string;
  ownerId: number | null;   // Grubu oluşturan / mevcut kurucunun ID'si
  ownerName: string | null; // Mevcut kurucunun adı
  members: GroupMemberResponse[];
  pages: PageResponse[];
}

export interface GroupInviteRequest {
  defaultRole?: "MEMBER" | "VIEWER"; // Opsiyonel; varsayılan "MEMBER" (OWNER/ADMIN olamaz)
  expiresInMinutes?: number;         // Opsiyonel; 1–43200 dk, varsayılan 1440 (24 saat)
  maxUses?: number | null;           // Opsiyonel; null ise sınırsız, min 1
}

export interface GroupInviteResponse {
  id: number;
  token: string;           // 32 karakter URL-safe rastgele token (QR kodun içeriği)
  groupId: number;
  groupName: string;
  createdById: number;
  createdByName: string;
  defaultRole: "MEMBER" | "VIEWER";
  expiresAt: string;       // ISO-8601
  maxUses: number | null;
  usedCount: number;
  revoked: boolean;
  createdAt: string | null;
}

export interface JoinByInviteRequest {
  token: string;           // Zorunlu (@NotBlank)
}

// ===================== AI CHAT & CONVERSATIONS =====================
export interface ChatRequest {
  message: string;                // Zorunlu (@NotBlank)
  pageIds?: number[] | null;      // Boş/null => Otomatik RAG araması | Dolu => Seçili notlara odaklanma
  conversationId?: number | null; // null/undefined => Yeni sohbet başlatır | sayı => Mevcut sohbete devam eder
}

export interface ChatResponse {
  conversationId: number; // Yeni oluşturulan veya devam edilen oturumun ID'si
  response: string;       // AI asistanın Türkçe yanıt metni (Markdown içerebilir)
}

export interface ConversationSummaryResponse {
  id: number;
  title: string;       // İlk mesajın ilk 30 karakterinden otomatik üretilir
  createdDate: string; // ISO-8601 tarih-saat
}

export type ChatRole = "USER" | "ASSISTANT";

export interface ChatMessageResponse {
  id: number;
  role: ChatRole;
  content: string;
  createdDate: string; // ISO-8601 tarih-saat
}

// ===================== HATA YANITI =====================
export interface ApiErrorResponse {
  error: string;                           // Kullanıcıya gösterilebilecek özet hata mesajı
  status: number;                          // HTTP durum kodu (400, 401, 403, 404, 500)
  path: string;                            // İstek atılan URI (örn. "/api/pages/save")
  validationErrors?: Record<string, string>; // Yalnızca @Valid doğrulama hatalarında (400) alan bazlı mesajlar
}
```

---

## 5. TÜM API UÇ NOKTALARI DETAYLI REFERANSI

### 5.1 Kimlik Doğrulama & Kullanıcı (`/api/auth`)

#### `POST /api/auth/register` — Yeni Kullanıcı Kaydı *(Public)*
- **İstek Gövdesi (`UserRequest`):**
  ```json
  {
    "name": "Ali",
    "surName": "Yılmaz",
    "eMail": "ali@example.com",
    "password": "password123"
  }
  ```
- **Başarılı Yanıt (`200 OK`):**
  ```json
  { "message": "Kullanıcı oluşturuldu." }
  ```
- **Olası Hata (`400 Bad Request`):** `eMail` zaten kayıtlıysa `"This User Already Existed."` döner.

#### `POST /api/auth/login` — Giriş ve Token Alma *(Public)*
- **İstek Gövdesi (`LoginRequest`):**
  ```json
  {
    "eMail": "ali@example.com",
    "password": "password123"
  }
  ```
- **Başarılı Yanıt (`200 OK` — `text/plain` HAM STRING):**
  ```text
  eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiJhbGlAZXhhbXBsZS5jb20iLCJpYXQiOjE3...
  ```
- **Olası Hatalar:** Kullanıcı yoksa `404` (`"User not found"`), şifre yanlışsa `400` (`"Hatalı şifre ya da e-posta!"`).

#### `GET /api/auth/me` — Giriş Yapan Kullanıcının Profili *(JWT Gerekli)*
- **Başarılı Yanıt (`200 OK` — `UserResponse`):**
  ```json
  {
    "id": 1,
    "name": "Ali",
    "surName": "Yılmaz",
    "eMail": "ali@example.com"
  }
  ```

#### `PUT /api/auth/update` — Parola Güncelleme *(JWT Gerekli)*
- **İstek Gövdesi (`UserUpdateRequest`):**
  ```json
  { "password": "newSecurePassword123" }
  ```
- **Başarılı Yanıt (`200 OK`):**
  ```json
  { "message": "Kullanıcı güncelleme başarılı." }
  ```

---

### 5.2 Notlar ve Dosya Ekleri (`/api/pages`) — *Tümü JWT Gerektirir*

#### `POST /api/pages/save` — Yeni Not Oluşturma
- **İstek Gövdesi (`PageRequest`):**
  ```json
  {
    "title": "Veritabanı Ders Notları",
    "content": "PostgreSQL pgvector eklentisi ve HNSW indeksleme..."
  }
  ```
- **Başarılı Yanıt (`200 OK`):** `{ "message": "Not oluşturma başarılı." }`
- **Yan Etki:** Not arka planda otomatik olarak parçalanıp RAG vektör indeksine eklenir. *(Not: Oluşturma anında dosya gönderilmez; önce not oluşturulur, ardından `/{pageId}/attachments` ile dosya yüklenir.)*

#### `GET /api/pages/my-list` — Kullanıcının Kendi Notlarını Listeleme
- **Başarılı Yanıt (`200 OK` — `PageResponse[]`):**
  ```json
  [
    {
      "id": 10,
      "title": "Veritabanı Ders Notları",
      "content": "PostgreSQL pgvector eklentisi...",
      "groupIds": [3, 5],
      "ownerId": 1,
      "ownerName": "Ali",
      "attachments": [
        {
          "id": 1,
          "fileName": "sema.png",
          "fileUrl": "https://<project>.supabase.co/storage/v1/object/public/notep-attachments/pages/10/uuid.png",
          "fileType": "image/png",
          "fileSize": 245120,
          "createdTime": "2026-12-11T19:00:00"
        }
      ]
    }
  ]
  ```
- **Davranış:** Giriş yapan kullanıcının sahip olduğu tüm notları (gruplarda paylaşılanlar dahil) getirir.

#### `PUT /api/pages/{id}` — Not Güncelleme *(Yalnızca Not Sahibi)*
- **İstek Gövdesi (`PageRequest`):** `{ "title": "Güncel Başlık", "content": "Güncel İçerik" }`
- **Başarılı Yanıt (`200 OK`):** `{ "message": "Update başarılı." }`
- **Yetki:** Sahip değilse `403` (`"Access Denied"`). Güncelleme sonrası RAG indeksi arka planda otomatik yenilenir.

#### `DELETE /api/pages/{id}` — Not Silme *(Yalnızca Not Sahibi)*
- **Başarılı Yanıt (`200 OK`):** `{ "message": "Silme işlemi başarılı." }`
- **Davranış:** Notun tüm S3 dosyaları, grup bağlantıları ve RAG vektörleri birlikte silinir.

#### `PUT /api/pages/{pageId}/add-to-group/{groupId}` — Notu Bir Gruba Paylaşma
- **İstek Gövdesi:** Yok.
- **Yetki:** Kullanıcı hem notun sahibi (`isPageOwner`) hem de hedef grubun üyesi (`isGroupMember`) olmalıdır (`403`).
- **Davranış:** Çoklu grup desteklenir; not zaten başka gruplardaysa onlardan **çıkarılmaz**, yeni gruba da eklenir.
- **Başarılı Yanıt (`200 OK`):** `{ "message": "Not başarıyla gruba dahil edildi." }`

#### `PUT /api/pages/{pageId}/remove-from-group/{groupId}` — Notu Belirli Bir Gruptan Çıkarma
- **İstek Gövdesi:** Yok.
- **Yetki:** Yalnızca not sahibi (`403`).
- **Davranış:** Notu **yalnızca belirtilen `groupId` grubundan** çıkarır; diğer gruplardaki paylaşımı devam eder.
- **Başarılı Yanıt (`200 OK`):** `{ "message": "Not belirtilen gruptan çıkarıldı." }`

#### `PUT /api/pages/{pageId}/remove-from-group` — Notu Tüm Gruplardan Çıkarma
- **İstek Gövdesi:** Yok.
- **Yetki:** Yalnızca not sahibi (`403`). Not hiçbir grupta değilse `400` (`"Page doesn't have a group"`).
- **Başarılı Yanıt (`200 OK`):** `{ "message": "Not tüm gruplardan çıkarıldı." }`

#### `POST /api/pages/{pageId}/attachments` — Nota Dosya Yükleme *(Yalnızca Not Sahibi)*
- **İstek Tipi:** `multipart/form-data`, form alanı: `file` (`MultipartFile`).
- **Başarılı Yanıt (`200 OK` — `AttachmentResponse`):** Yüklenen dosyanın `id`, `fileName`, `fileUrl`, `fileType`, `fileSize`, `createdTime` bilgilerini döner (frontend listeye anında ekleyebilir).

#### `DELETE /api/pages/{pageId}/attachments/{attachmentId}` — Nottan Dosya Silme *(Yalnızca Not Sahibi)*
- **Başarılı Yanıt (`200 OK`):** `{ "message": "Dosya Silme Basarili" }`
- **Olası Hatalar:** Sahip değilse `403`, dosya yoksa `404`, dosya farklı bir nota aitse `400` (`"Bu dosya belirtilen nota ait değil!"`).

---

### 5.3 Gruplar (`/api/groups`) — *Tümü JWT Gerektirir*

#### `POST /api/groups/create` — Yeni Grup Oluşturma
- **İstek Gövdesi (`GroupRequest`):**
  ```json
  {
    "name": "Backend Ekibi",
    "password": "groupSecretPassword"
  }
  ```
- **Davranış:** Grup adı benzersiz olmalıdır (değilse `400`: `"Grup ismi kullanılmış!"`). Oluşturan kullanıcı otomatik olarak `owner` ve ilk üye yapılır.
- **Başarılı Yanıt (`200 OK`):** `{ "message": "Grup Olusturma Basarılı!" }`

#### `POST /api/groups/join` — Parola ile Gruba Katılma
- **İstek Gövdesi (`JoinRequest` — ID değil `groupName` kullanılır):**
  ```json
  {
    "groupName": "Backend Ekibi",
    "password": "groupSecretPassword"
  }
  ```
- **Başarılı Yanıt (`200 OK`):** `{ "message": "Gruba Katılım Basarılı!" }`
- **Olası Hatalar (`400`):** `"Grup Bulunamadı!"`, `"KULLANICI ZATEN GRUBA UYE!"`, `"YANLIS SIFRE GIRDINIZ!"`.

#### `GET /api/groups/my-groups` — Üye Olunan Grupları Listeleme
- **Başarılı Yanıt (`200 OK` — `GroupResponse[]`):** Kullanıcının üyesi olduğu tüm grupları (`id`, `name`, `ownerId`, `ownerName`, `members`, `pages`) döner.

#### `GET /api/groups/{id}` — Tekil Grup Detayı *(Yalnızca Grup Üyesi)*
- **Başarılı Yanıt (`200 OK` — `GroupResponse`):** Grubun kurucu bilgisi, üye listesi ve gruba paylaşılmış notları döner. Üye değilse `403`.

#### `GET /api/groups/{id}/pages` — Gruptaki Notları Listeleme *(Yalnızca Grup Üyesi)*
- **Başarılı Yanıt (`200 OK` — `PageResponse[]`):** Gruptaki tüm üyelerin o gruba paylaştığı notları döner. Üye değilse `403`.

#### `PUT /api/groups/{id}/pages/{pageId}` — Grup Üzerinden Kendi Notunu Güncelleme
- **İstek Gövdesi (`PageRequest`):** `{ "title": "...", "content": "..." }`
- **Yetki:** Kullanıcı hem grubun üyesi **hem de notun sahibi** olmalıdır (`403`), ayrıca not o gruba paylaşılmış olmalıdır (`404`).
- **Başarılı Yanıt (`200 OK`):** `{ "message": "Update başarılı." }`

#### `DELETE /api/groups/{id}` — Gruptan Ayrılma *(Yalnızca Grup Üyesi)*
- **Başarılı Yanıt (`200 OK`):** `{ "message": "Ayrılma işlemi başarılı." }`
- **Davranış (Seçenek A):** Normal üye/admin/viewer ayrıldığında yalnızca üyeliği kalkar. Kullanıcı **`OWNER`** ise ve grupta başka üye varsa `400` (`"Ayrılmadan önce kuruculuğu başka bir üyeye devretmelisiniz."`) döner; gruptaki tek üye kendisiyse grup otomatik silinir.

#### `PUT /api/groups/{id}/password` — Grup Şifresini Güncelleme / Sıfırlama *(Yalnızca `OWNER`)*
- **İstek Gövdesi (`GroupPasswordUpdateRequest`):**
  ```json
  { "password": "yeniGrupSifresi123" }
  ```
- **Yetki:** Yalnızca `OWNER`; aksi halde `403 Access Denied`.
- **Başarılı Yanıt (`200 OK`):** `{ "message": "Grup şifresi başarıyla güncellendi." }`

#### `PUT /api/groups/{id}/members/{userId}/role` — Üye Rolü Güncelleme *(Yalnızca `OWNER`)*
- **İstek Gövdesi (`GroupRoleUpdateRequest`):** `{ "role": "ADMIN" }` (`ADMIN`, `MEMBER` veya `VIEWER`).
- **Olası Hatalar:** `OWNER` rolü verilmeye veya kendi rolünü değiştirmeye çalışılırsa `400`, üye grupta değilse `404`, çağıran `OWNER` değilse `403`.
- **Başarılı Yanıt (`200 OK`):** `{ "message": "Üye rolü başarıyla güncellendi." }`

#### `DELETE /api/groups/{id}/members/{userId}` — Üye Atma / Kick *(`OWNER` veya `ADMIN`)*
- **Yetki Hiyerarşisi:** `OWNER` → `ADMIN`/`MEMBER`/`VIEWER` atabilir; `ADMIN` → yalnızca `MEMBER`/`VIEWER` atabilir (`ADMIN` başka bir `ADMIN`'i veya `OWNER`'ı atamaz → `403`). Kendi kendini atmaya çalışmak `400` döner.
- **Başarılı Yanıt (`200 OK`):** `{ "message": "Üye gruptan çıkarıldı." }`

#### `PUT /api/groups/{id}/transfer-ownership/{newOwnerUserId}` — Kuruculuk Devri *(Yalnızca `OWNER`)*
- **Davranış:** Hedef grup üyesi `OWNER` olur, eski kurucu `ADMIN` rolüne geçer ve `group.ownerId` güncellenir.
- **Başarılı Yanıt (`200 OK`):** `{ "message": "Grup kuruculuğu başarıyla devredildi." }`

#### `DELETE /api/groups/{id}/delete` — Grubu Tamamen Silme *(Yalnızca `OWNER`)*
- **Davranış:** Grubu, üyelikleri ve davetleri temizler; `group_pages` bağları koparılır ancak hiçbir kullanıcının kişisel notu silinmez (**K6** korunur).
- **Başarılı Yanıt (`200 OK`):** `{ "message": "Grup başarıyla silindi." }`

#### `DELETE /api/groups/{id}/pages/{pageId}` — Moderasyon: Başkasının Notunu Gruptan Çıkarma *(`OWNER` veya `ADMIN`)*
- **Davranış:** Yalnızca bu grubun `group_pages` paylaşım bağını koparır; not sahibinin kişisel notu, dosyaları ve diğer gruplardaki paylaşımları kesinlikle bozulmaz.
- **Başarılı Yanıt (`200 OK`):** `{ "message": "Not gruptan çıkarıldı." }`

#### `POST /api/groups/{id}/pages/{pageId}/copy` — Fork / Kendi Notlarına Kopyala *(Tüm Grup Üyeleri, `VIEWER` dahil)*
- **Davranış:** Gruptaki notun başlık, içerik ve ek dosyalarını (referans sayımlı paylaşım ile) giriş yapan kullanıcı adına yeni bir kişisel not olarak kaydeder, otomatik RAG'a indeksler (`PageIndexEvent.UPSERT`) ve yeni `PageResponse` döner.
- **Başarılı Yanıt (`200 OK` — `PageResponse`):** Yeni oluşturulan kişisel not.

#### `POST /api/groups/{id}/invites` — QR / Süreli Davet Oluşturma *(`OWNER`, `ADMIN`, `MEMBER` — `VIEWER` hariç)*
- **İstek Gövdesi (`GroupInviteRequest`, opsiyonel):** `{ "defaultRole": "MEMBER", "expiresInMinutes": 60, "maxUses": 20 }` (`defaultRole` yalnızca `MEMBER` veya `VIEWER` olabilir).
- **Başarılı Yanıt (`200 OK` — `GroupInviteResponse`):** Frontend dönen `token` değerini QR koda çevirip paylaşır.

#### `GET /api/groups/{id}/invites` — Aktif Davetleri Listeleme *(`OWNER` veya `ADMIN`)*
- **Başarılı Yanıt (`200 OK` — `GroupInviteResponse[]`):** Süresi dolmamış, iptal edilmemiş ve kullanım limiti dolmamış davetleri döner.

#### `DELETE /api/groups/{id}/invites/{inviteId}` — Daveti İptal Etme *(`OWNER` veya `ADMIN`)*
- **Başarılı Yanıt (`200 OK`):** `{ "message": "Davet iptal edildi." }`

#### `POST /api/groups/join-by-invite` — QR / Davet Kodu ile Gruba Katılma *(JWT Gerekli)*
- **İstek Gövdesi (`JoinByInviteRequest`):** `{ "token": "..." }`
- **Başarılı Yanıt (`200 OK` — `GroupResponse`):** Kullanıcı davetin `defaultRole` rolüyle gruba eklenir ve katıldığı grubun detayı döner.
- **Olası Hatalar:** Geçersiz token `404`; iptal edilmiş, süresi dolmuş, limiti dolmuş veya zaten üye ise `400`.

---

### 5.4 Yapay Zeka Sohbet ve RAG Sistemi (`/api/chat`) — *Tümü JWT Gerektirir*

#### `POST /api/chat` — Mesaj Gönderme (RAG veya Seçili Not Bağlamlı, Multi-Turn)

- **Senaryo A – Yeni Sohbet + Otomatik RAG Arama Modu (`pageIds` boş, `conversationId` null):**
  ```json
  {
    "message": "Veritabanı ödevinin teslim tarihi neydi?",
    "pageIds": [],
    "conversationId": null
  }
  ```
  *Backend ne yapar?* Yeni bir `Conversation` açar, kullanıcının tüm kişisel notları ve üyesi olduğu grupların notları arasında `pgvector` (`gemini-embedding-001`, `768` boyut, `0.45` benzerlik eşiği) anlamsal araması yapar, en alakalı not parçalarını bulup Gemini 2.5 Flash ile yanıt üretir. *(Not: RAG indeksine notların `title` ve `content` metinleri otomatik dahil edilir; ekli dosyaların analizi için Senaryo B'deki gibi ilgili notun `pageIds` ile seçilmesi gerekir.)*

- **Senaryo B – Mevcut Sohbete Devam + Seçili Notlara Odaklanma Modu (`pageIds` dolu, `conversationId` dolu):**
  ```json
  {
    "message": "Seçtiğim bu iki nottaki mimari farkları ve ekteki diyagramı açıkla.",
    "pageIds": [10, 14],
    "conversationId": 42
  }
  ```
  *Backend ne yapar?* `42` numaralı oturumun son 20 mesajını yükler, `10` ve `14` numaralı notlara erişim yetkisini (sahip veya grup üyesi) doğrular, bu notların metinlerini ve ekli dosyalarını (`png`/`jpeg`/`webp`/`gif`/`pdf` → multimodal medya; `.txt`/`.md`/`.csv`/`.json` → metin) doğrudan modele verir. Gereksiz token harcamamak için RAG aramasını bu istekte atlar.

- **Başarılı Yanıt (`200 OK` — `ChatResponse`):**
  ```json
  {
    "conversationId": 42,
    "response": "Notlarınıza göre veritabanı ödevinin teslim tarihi..."
  }
  ```
  > **Frontend İpucu:** Yeni sohbette (`conversationId: null`) dönen `response.conversationId` değerini aktif sohbet state'ine kaydet; kullanıcının aynı penceredeki sonraki mesajlarında bu `conversationId` değerini gönder.

#### `GET /api/chat/conversations` — Sohbet Geçmişi Listesi (Sol Menü / Sidebar İçin)
- **Başarılı Yanıt (`200 OK` — `ConversationSummaryResponse[]`):** Yeniden eskiye (`createdDate DESC`) sıralı oturum listesi döner.

#### `GET /api/chat/conversations/{id}` — Bir Sohbetin Mesajlarını Getirme
- **Başarılı Yanıt (`200 OK` — `ChatMessageResponse[]`):** Eskiden yeniye (`createdDate ASC`) sıralı `USER` ve `ASSISTANT` mesajlarını döner. Başkasının oturumuysa `403`.

#### `DELETE /api/chat/conversations/{id}` — Sohbet Oturumunu Silme
- **Başarılı Yanıt (`204 No Content`):** Gövde boştur. Oturum ve tüm mesajları silinir. Başkasının oturumuysa `403`.

#### `POST /api/chat/live/session` — Canlı Sesli Sohbet (Gemini 4 Live) Oturumu Başlatma *(Faz 6)*
- **Amaç:** `GOOGLE_GENAI_API_KEY` sunucuda kalacak şekilde `bidiGenerateContentSetup` (`models/gemini-4-live`, mevcut sistem promptu, seçili notlar, `NON_BLOCKING` `search_notes` tool, `inputAudioTranscription`/`outputAudioTranscription` ve geçmiş varsa `historyConfig.initialHistoryInClientContent = true`) kilitlenmiş tek kullanımlık **Ephemeral Token** üretir.
- **İstek Gövdesi (`LiveSessionRequest`, opsiyonel):**
  ```json
  { "conversationId": 42, "pageIds": [10], "voiceName": "Puck" }
  ```
- **Başarılı Yanıt (`200 OK` — `LiveSessionResponse`):**
  ```json
  {
    "conversationId": 42,
    "ephemeralToken": "auth_tokens/...",
    "model": "gemini-4-live",
    "expiresAt": "2026-12-21T02:20:00Z",
    "initialHistory": [{ "role": "user", "text": "..." }, { "role": "model", "text": "..." }]
  }
  ```
- **Olası Hatalar:** `403` (başkasının sohbeti/notu), `429` (kullanıcı başına dakikada maks. 5 oturum), `502` (Google token servisi hatası).

#### `POST /api/chat/live/tool/search-notes` — Canlı Sesli `search_notes` RAG Tool Ucu *(Faz 6)*
- **İstek Gövdesi (`LiveToolSearchRequest`):** `{ "query": "...", "excludedPageIds": [10] }`
- **Davranış:** `notep.rag.combine-with-manual=false` yazılı sohbet ayarından bağımsız olarak her zaman tenant filtreli `pgvector` araması yapar (`retrieveRelevantChunksForTool`).
- **Başarılı Yanıt (`200 OK` — `LiveToolSearchResponse`):** `{ "chunks": [{ "pageId", "pageTitle", "chunkIndex", "content", "similarity" }] }`

#### `POST /api/chat/conversations/{id}/live-turns` — Canlı Sesli Transkripsiyon Senkronu *(Faz 6)*
- **İstek Gövdesi (`LiveTurnSyncRequest`):** `{ "userTranscript": "...", "assistantTranscript": "...", "interrupted": false }`
- **Davranış:** Dolu transkripsiyonları aynı `Conversation` altına `USER`/`ASSISTANT` olarak kaydeder; oturum başlığı hâlâ `"Sesli Sohbet"` ise ilk kullanıcı mesajından (max 30 karakter) otomatik günceller.
- **Başarılı Yanıt (`200 OK` — `ChatMessageResponse[]`):** Kaydedilen mesajlar.

---

## 6. HATA YÖNETİMİ VE FRONTEND TEPKİ REHBERİ

| HTTP Kodu | Ne Zaman Döner? | Örnek JSON Gövdesi | Önerilen Frontend Davranışı |
| --- | --- | --- | --- |
| **`400`** | İş kuralı ihlali (`RuntimeException`) | `{ "error": "YANLIS SIFRE GIRDINIZ!", "status": 400, "path": "/api/groups/join" }` | `error` mesajını doğrudan kullanıcıya (toast/snackbar) göster. |
| **`400`** | Form doğrulama hatası (`@Valid`) | `{ "error": "title: Not başlığı boş olamaz!", "validationErrors": { "title": "Not başlığı boş olamaz!" }, "status": 400, "path": "/api/pages/save" }` | `validationErrors` varsa ilgili input alanlarının altına yaz, yoksa `error` göster. |
| **`401`** | Token eksik, süresi dolmuş veya geçersiz (Spring Security filtre zincirinde `JsonAuthenticationEntryPoint` üretir) | `{ "error": "Oturum geçersiz veya süresi dolmuş. Lütfen tekrar giriş yapın.", "status": 401, "path": "/api/pages/my-list" }` | Saklanan token'ı sil ve kullanıcıyı `/login` ekranına yönlendir. |
| **`403`** | Kimliği doğrulanmış kullanıcının yetkisiz işlemi (`@PreAuthorize` veya başkasının verisi). Token sorunları artık 403 değil **401** döner | `{ "error": "Access Denied", "status": 403, "path": "/api/pages/99" }` | *"Bu işlem için yetkiniz yok"* uyarısı göster. |
| **`404`** | İstenen kayıt bulunamadı | `{ "error": "User not found", "status": 404, "path": "/api/auth/login" }` | Kayıt bulunamadı uyarısı göster veya listeyi yenile. |
| **`429`** | Hız sınırı aşıldı (`RateLimitExceededException`, ör. canlı ses oturumu limiti) | `{ "error": "Dakikada en fazla 5 canlı ses oturumu başlatabilirsiniz...", "status": 429, "path": "/api/chat/live/session" }` | Kullanıcıya kısa bekleme uyarısı göster. |
| **`500`** | Beklenmeyen sunucu hatası | `{ "error": "Internal Server Error", "status": 500, "path": "..." }` | Genel bağlantı/sunucu hatası bildirimi göster. |
| **`502`** | Dış AI/token servisi hatası (`UpstreamAiException`) | `{ "error": "Canlı ses oturumu için Google token üretilemedi...", "status": 502, "path": "/api/chat/live/session" }` | Geçici bağlantı hatası bildirip tekrar dene butonu göster. |

---

## 7. ÖNERİLEN FRONTEND EKRAN VE STATE AKIŞLARI

1. **Uygulama Açılışı & Oturum Kontrolü:**
   - LocalStorage / SecureStorage içinde JWT varsa `GET /api/auth/me` çağır.
   - `200` dönerse `currentUser` state'ine kaydet ve ana ekrana geç; `401` dönerse token'ı temizleyip Giriş ekranına yönlendir.
2. **Notlarım & Çoklu Grup Paylaşım Akışı:**
   - `GET /api/pages/my-list` ve `GET /api/groups/my-groups` birlikte çekilir.
   - Bir not kartında `page.groupIds` içindeki ID'ler `myGroups` listesiyle eşleştirilerek notun hangi gruplarda paylaşıldığı rozet (chip/badge) olarak gösterilir.
   - Rozetteki `×` butonuna basıldığında `PUT /api/pages/{pageId}/remove-from-group/{groupId}` çağrılır; *"Gruba Paylaş"* menüsünden yeni grup seçildiğinde `PUT /api/pages/{pageId}/add-to-group/{groupId}` çağrılır.
3. **Not Oluşturma + Dosya Yükleme İki Adımlı Akışı:**
   - Kullanıcı yeni not formunda dosya da seçtiyse:
     1. Önce `POST /api/pages/save` ile notu kaydet,
     2. `GET /api/pages/my-list` ile oluşan notun `id`'sini al (veya mevcut not detay ekranında doğrudan),
     3. Seçilen her dosya için `POST /api/pages/{pageId}/attachments` çağır.
4. **AI Chat Ekranı Tasarımı:**
   - Sol panelde `GET /api/chat/conversations` listesi ve **"+ Yeni Sohbet"** butonu (`activeConversationId = null`).
   - Mesaj kutusunun üstünde opsiyonel **"Not Seç (Odak Modu)"** seçicisi (`my-list` + üye olunan grupların notları):
     - Hiç not seçilmemişse kullanıcıya *"Tüm kişisel ve grup notlarınızda otomatik arama (RAG) aktif"* bilgisi gösterilebilir (`pageIds: []`).
     - 1 veya daha fazla not seçilmişse seçili notlar chip olarak gösterilir ve yalnızca o notlara odaklanılır (`pageIds: [seçiliIdler]`).
