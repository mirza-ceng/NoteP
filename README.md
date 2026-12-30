# NoteP

NoteP, Spring Boot ile geliştirilmiş JWT tabanlı bir not, grup yönetimi ve yapay zeka destekli sohbet backend projesidir. Kullanıcı kaydı/girişi, kişisel not yönetimi, parola korumalı gruplar, Supabase S3 dosya ekleri (attachment), Google Gemini 2.5 Flash ile multimodal sohbet ve PostgreSQL `pgvector` tabanlı **RAG (Retrieval-Augmented Generation)** özelliklerini destekler.

## Canlı Demo

- **Web arayüzü:** `https://mirza-ceng.github.io/NoteP_Web/` ([NoteP-Web](https://github.com/mirza-ceng/NoteP_Web))
- **Swagger (API dokümantasyonu):** `https://notep.onrender.com/swagger-ui/index.html`

> **İlk açılış yavaş olabilir.** Backend, ücretsiz Render planında çalışıyor ve bir süre istek almazsa uykuya geçiyor. Uyku sonrası ilk istek **yaklaşık 1 dakika** sürebilir; sonraki istekler normal hızda yanıt verir.

## Özellikler

- Kullanıcı kaydı ve girişi (BCrypt parola hashleme + JWT kimlik doğrulama)
- `@EnableMethodSecurity` ve `@PreAuthorize` tabanlı bildirimli (declarative) sahiplik / grup üyeliği yetkilendirmesi
- Kişisel not oluşturma, listeleme, güncelleme ve silme
- Parola korumalı grup oluşturma, rol/yetki sistemi (`OWNER`, `ADMIN`, `MEMBER`, `VIEWER`), üye rolü güncelleme, üye atma (kick), kuruculuk devri (`transfer-ownership`), grup şifresi sıfırlama ve grup silme
- Süreli, kullanım limitli ve iptal edilebilir **QR / Davet Token** sistemi (`GroupInvite`)
- Notları birden fazla gruba ekleme/çıkarma (`N:M` paylaşım), `OWNER`/`ADMIN` moderasyonu, tüm üyeler için referans sayımlı dosya destekli **Not Kopyalama (Fork)** (başkasının notu hiçbir rol tarafından düzenlenemez/silinemez — **K6**)
- Notlara dosya (attachment) yükleme ve silme (Supabase S3 uyumlu depolama)
- Bean Validation (`@Valid`) ve ayrıştırılmış HTTP hata kodları (`400` / `401` / `403` / `404` / `500`)
- Swagger / OpenAPI 3 dokümantasyonu (Bearer JWT destekli)
- **Google Gemini 2.5 Flash ile akıllı sohbet:**
  - Çoklu mesaj (**multi-turn**) sohbet geçmişi (`Conversation` / `ChatMessage`, son 20 mesaj bağlamı)
  - Multimodal ek dosya analizi (görseller, PDF'ler ve düz metin ekleri)
  - **PostgreSQL `pgvector` tabanlı RAG:** Kişisel ve üye olunan grup notlarının asenkron parçalanıp (`TextChunker`) embed edilmesi (`gemini-embedding-001`) ve tenant filtreli kosinüs benzerliği araması

## Teknolojiler

- Java 21
- Spring Boot 3.3.4
- Spring Web MVC
- Spring Security + JJWT 0.12.5 (`STATELESS` JWT)
- Spring Data JPA / Hibernate + Spring JDBC (`NamedParameterJdbcTemplate`)
- PostgreSQL (+ `pgvector` eklentisi) / MySQL (lokal geçiş desteği)
- Spring AI 1.1.0-M3 (Google Gemini 2.5 Flash & `gemini-embedding-001`)
- AWS SDK S3 v2 (Supabase S3 uyumlu API)
- Springdoc OpenAPI 2.6.0 / Swagger UI
- Lombok, JUnit 5, Mockito, Docker Compose, Maven Wrapper

## Gereksinimler

- Java 21 veya üzeri
- Maven Wrapper proje içinde mevcuttur (`mvnw` / `mvnw.cmd`)
- **Docker** (RAG için önerilen `pgvector/pgvector:pg16` konteyneri) veya PostgreSQL / MySQL sunucusu
- **Google Gemini API anahtarı** (`GOOGLE_GENAI_API_KEY`)
- **Supabase S3** depolama bilgileri (dosya ekleri için)

## Konfigürasyon ve Profil Yapısı

Proje ayarları 4 dosyaya ayrılmıştır:

| Dosya | Git'te Takip | Açıklama |
| --- | --- | --- |
| `src/main/resources/application.properties` | Evet | Ortak ayarlar, ortam değişkeni eşlemeleri ve `notep.rag.*` parametreleri |
| `src/main/resources/application-dev.properties` | Evet | Varsayılan yerel geliştirme profili (`show-sql=true`, `DEBUG`/`TRACE` logları) |
| `src/main/resources/application-prod.properties` | Evet | Üretim profili (`SPRING_PROFILES_ACTIVE=prod`; `show-sql=false`, `INFO`/`WARN` logları) |
| `src/main/resources/application-local.properties` (veya `.env`) | Hayır (`.gitignore`) | Yerelde kullanılan gizli anahtarlar (`DB_PASSWORD`, `JWT_SECRET`, `Supabase_Storage_*`, `GOOGLE_GENAI_API_KEY`) |

### `application.properties` Özeti

```properties
spring.application.name=NoteP
spring.profiles.active=${SPRING_PROFILES_ACTIVE:dev}
spring.config.import=optional:file:.env[.properties],optional:classpath:application-local.properties

# 1. Veritabanı (Render'da DB_URL varsa PostgreSQL, yoksa lokal varsayılan)
spring.datasource.url=${DB_URL:jdbc:mysql://localhost:3306/notep_db?createDatabaseIfNotExist=true}
spring.datasource.username=${DB_USERNAME:root}
spring.datasource.password=${DB_PASSWORD:}
spring.datasource.driver-class-name=
spring.jpa.database-platform=${DB_DIALECT:org.hibernate.dialect.MySQLDialect}

# 2. Sunucu & JWT
server.port=${PORT:8081}
jwt.secretSTR=${JWT_SECRET}

# 3. Supabase Storage (S3 API)
supabase.s3.endpoint=${Supabase_Storage_Endpoint}
supabase.s3.region=${Supabase_Storage_Region:eu-central-1}
supabase.s3.access-key=${Supabase_Storage_Access_Key}
supabase.s3.secret-key=${Supabase_Storage_Secret_Key}
supabase.s3.bucket-name=${Supabase_Storage_Bucket_Name:notep-attachments}

# 4. Dosya Boyut Sınırları
spring.servlet.multipart.max-file-size=10MB
spring.servlet.multipart.max-request-size=15MB

# 5. Spring AI - Google Gemini (Chat + Embedding)
spring.ai.google.genai.api-key=${GOOGLE_GENAI_API_KEY:}
spring.ai.google.genai.chat.options.model=gemini-2.5-flash
spring.ai.google.genai.embedding.api-key=${GOOGLE_GENAI_API_KEY:}
spring.ai.google.genai.embedding.text.options.model=${GEMINI_EMBEDDING_MODEL:gemini-embedding-001}
spring.ai.google.genai.embedding.text.options.dimensions=${RAG_EMBEDDING_DIM:768}

# 6. RAG (pgvector) Ayarları
notep.rag.enabled=${RAG_ENABLED:true}
notep.rag.embedding-dimension=${RAG_EMBEDDING_DIM:768}
notep.rag.chunk-size=${RAG_CHUNK_SIZE:1200}
notep.rag.chunk-overlap=${RAG_CHUNK_OVERLAP:180}
notep.rag.top-k=${RAG_TOP_K:5}
notep.rag.similarity-threshold=${RAG_SIMILARITY_THRESHOLD:0.45}
notep.rag.backfill-on-startup=${RAG_BACKFILL_ON_STARTUP:true}
notep.rag.combine-with-manual=${RAG_COMBINE_WITH_MANUAL:false}
```

### Önemli RAG Ayarları (`notep.rag.*`)

| Özellik | Env Değişkeni | Varsayılan | Açıklama |
| --- | --- | --- | --- |
| `notep.rag.enabled` | `RAG_ENABLED` | `true` | RAG indeksleme ve vektör araması ana anahtarı |
| `notep.rag.combine-with-manual` | `RAG_COMBINE_WITH_MANUAL` | `false` | `false` iken kullanıcı elle `pageIds` seçtiğinde RAG atlanır (0 ekstra token); `pageIds` boşken RAG otomatik devreye girer |
| `notep.rag.top-k` | `RAG_TOP_K` | `5` | Sorgu başına getirilecek en fazla ilgili parça (chunk) sayısı |
| `notep.rag.similarity-threshold` | `RAG_SIMILARITY_THRESHOLD` | `0.45` | Minimum kosinüs benzerlik eşiği (`0.0–1.0`); ilgisiz sorularda gereksiz bağlam eklenmesini önler |
| `notep.rag.chunk-size` | `RAG_CHUNK_SIZE` | `1200` | Parça başına hedef maksimum karakter uzunluğu |
| `notep.rag.chunk-overlap` | `RAG_CHUNK_OVERLAP` | `180` | Ardışık parçalar arasındaki örtüşme (karakter) |
| `notep.rag.embedding-dimension` | `RAG_EMBEDDING_DIM` | `768` | Embedding vektör boyutu (`gemini-embedding-001` için `768`) |
| `notep.rag.backfill-on-startup` | `RAG_BACKFILL_ON_STARTUP` | `true` | Uygulama açılışında henüz indekslenmemiş mevcut notları arka planda indeksler |

### Yerel Gizli Anahtar Dosyası (`application-local.properties` örneği)

```properties
DB_PASSWORD=...
JWT_SECRET=en-az-32-karakterlik-guclu-gizli-anahtar
Supabase_Storage_Endpoint=https://<project>.supabase.co/storage/v1/s3
Supabase_Storage_Region=eu-central-1
Supabase_Storage_Access_Key=...
Supabase_Storage_Secret_Key=...
GOOGLE_GENAI_API_KEY=...
```

> **Üretim (Render) Notu:** Render panelinde `SPRING_PROFILES_ACTIVE=prod`, `DB_URL`, `DB_USERNAME`, `DB_PASSWORD`, `DB_DIALECT=org.hibernate.dialect.PostgreSQLDialect`, `JWT_SECRET`, `GOOGLE_GENAI_API_KEY` ve `Supabase_Storage_*` ortam değişkenleri tanımlanmalıdır.

## Çalıştırma

### 1. (Opsiyonel – RAG için) Docker ile PostgreSQL + `pgvector` Başlatma

```bash
docker compose up -d
```

PostgreSQL (`pgvector/pgvector:pg16`) `localhost:5432` üzerinde `notep_db` veritabanıyla ayağa kalkar. Uygulama PostgreSQL'e bağlandığında `vector` eklentisini, `document_chunk` tablosunu ve HNSW kosinüs indeksini otomatik oluşturur. *(PostgreSQL yerine MySQL kullanılıyorsa uygulama çökmeden uyarı logu basar ve manuel not bağlamıyla çalışmaya devam eder.)*

### 2. Spring Boot Uygulamasını Başlatma

Windows:
```bash
.\mvnw.cmd spring-boot:run
```

Linux/macOS:
```bash
./mvnw spring-boot:run
```

Varsayılan adres: `http://localhost:8081`

## Swagger / OpenAPI

- **Swagger UI:** `http://localhost:8081/swagger-ui.html`
- **OpenAPI JSON:** `http://localhost:8081/v3/api-docs`

JWT gerektiren uç noktaları Swagger üzerinden test etmek için:
1. `POST /api/auth/register` ile kullanıcı oluşturun.
2. `POST /api/auth/login` ile ham JWT token alın.
3. Swagger UI'daki `Authorize` butonuna tıklayıp token'ı girin.

## Kimlik Doğrulama

Herkese açık uç noktalar:
- `POST /api/auth/register`
- `POST /api/auth/login`
- `/swagger-ui/**`, `/v3/api-docs/**`

Diğer tüm uç noktalar (`/api/auth/me` ve `/api/auth/update` dahil) `Authorization: Bearer <jwt-token>` başlığı gerektirir (`SessionCreationPolicy.STATELESS`).

Token eksik, geçersiz veya süresi dolmuşsa **HTTP 401** döner (`{ "error", "status", "path" }`); kimliği doğrulanmış kullanıcı yetkisiz bir kaynağa eriştiğinde ise **HTTP 403** döner.

## API Uç Noktaları

### Auth (`/api/auth`)

| Method | Endpoint | Auth | Açıklama |
| --- | --- | --- | --- |
| POST | `/api/auth/register` | Hayır | Yeni kullanıcı kaydı (e-posta tekilliği kontrolü) |
| POST | `/api/auth/login` | Hayır | Kullanıcı girişi (ham string JWT döner) |
| PUT | `/api/auth/update` | Evet | Giriş yapan kullanıcının şifresini güncelleme |
| GET | `/api/auth/me` | Evet | Giriş yapan kullanıcının profil bilgileri |

### Pages (`/api/pages`) — *Tümü JWT gerektirir*

| Method | Endpoint | Açıklama |
| --- | --- | --- |
| POST | `/api/pages/save` | Yeni not oluşturma |
| GET | `/api/pages/my-list` | Giriş yapan kullanıcının notlarını listeleme |
| PUT | `/api/pages/{id}` | Not güncelleme (yalnızca sahibi) |
| DELETE | `/api/pages/{id}` | Not ve ekli S3 dosyalarını silme (yalnızca sahibi) |
| PUT | `/api/pages/{pageId}/add-to-group/{groupId}` | Notu gruba ekleme / paylaşma (çoklu grup destekli; sahip + grup üyesi) |
| PUT | `/api/pages/{pageId}/remove-from-group/{groupId}` | Notu yalnızca belirtilen gruptan çıkarma (yalnızca sahibi) |
| PUT | `/api/pages/{pageId}/remove-from-group` | Notu bağlı olduğu tüm gruplardan çıkarma (yalnızca sahibi) |
| POST | `/api/pages/{pageId}/attachments` | Nota dosya yükleme (`multipart/form-data`, `file`) |
| DELETE | `/api/pages/{pageId}/attachments/{attachmentId}` | Nottan dosya silme (DB + Supabase S3) |

### Groups (`/api/groups`) — *Tümü JWT gerektirir*

| Method | Endpoint | Açıklama |
| --- | --- | --- |
| POST | `/api/groups/create` | Yeni parola korumalı grup oluşturma (oluşturan `OWNER` olur) |
| GET | `/api/groups/my-groups` | Kullanıcının üyesi olduğu grupları listeleme (`members[].role` dahil) |
| GET | `/api/groups/{id}` | Grup detayını getirme (yalnızca grup üyesi) |
| POST | `/api/groups/join` | Grup adı + parola ile katılma (`MEMBER` rolüyle) |
| DELETE | `/api/groups/{id}` | Gruptan ayrılma (`OWNER` başka üye varken önce devretmelidir) |
| PUT | `/api/groups/{id}/password` | Grup şifresini sıfırlama / güncelleme (`OWNER`) |
| PUT | `/api/groups/{id}/members/{userId}/role` | Üye rolünü güncelleme (`OWNER` → `ADMIN`/`MEMBER`/`VIEWER`) |
| DELETE | `/api/groups/{id}/members/{userId}` | Üyeyi gruptan çıkarma / kick (`OWNER` veya `ADMIN`) |
| PUT | `/api/groups/{id}/transfer-ownership/{newOwnerUserId}` | Grup kuruculuğunu devretme (`OWNER` → eski kurucu `ADMIN` olur) |
| DELETE | `/api/groups/{id}/delete` | Grubu tamamen silme (`OWNER`; kişisel notlar korunur) |
| GET | `/api/groups/{id}/pages` | Gruptaki tüm notları listeleme (salt-okunur) |
| PUT | `/api/groups/{id}/pages/{pageId}` | Gruptaki kendi notunu güncelleme (grup üyesi + not sahibi) |
| DELETE | `/api/groups/{id}/pages/{pageId}` | Moderasyon: başkasının notunu gruptan çıkarma (`OWNER`/`ADMIN`, not silinmez) |
| POST | `/api/groups/{id}/pages/{pageId}/copy` | Fork: gruptaki notu ekleriyle kendi notlarına kopyalama (tüm üyeler) |
| POST | `/api/groups/{id}/invites` | Süreli / limitli QR davet kodu üretme (`OWNER`/`ADMIN`/`MEMBER`) |
| GET | `/api/groups/{id}/invites` | Aktif davetleri listeleme (`OWNER`/`ADMIN`) |
| DELETE | `/api/groups/{id}/invites/{inviteId}` | Davet / QR kodunu iptal etme (`OWNER`/`ADMIN`) |
| POST | `/api/groups/join-by-invite` | Davet / QR token ile gruba katılma |

### AI Chat (`/api/chat`) — *Tümü JWT gerektirir*

| Method | Endpoint | Açıklama |
| --- | --- | --- |
| POST | `/api/chat` | Gemini AI ile not bağlamı / RAG destekli sohbet |
| GET | `/api/chat/conversations` | Kullanıcının sohbet oturumlarını listeleme |
| GET | `/api/chat/conversations/{id}` | Bir oturumun mesaj geçmişini getirme |
| DELETE | `/api/chat/conversations/{id}` | Bir oturumu silme (`204 No Content`) |
| POST | `/api/chat/live/session` | Gemini 4 Live için kilitli Ephemeral Token üretme ve son 20 mesajı alma |
| POST | `/api/chat/live/tool/search-notes` | Canlı sesli sohbette `search_notes` tool çağrısı için yetkili `pgvector` RAG araması |
| POST | `/api/chat/conversations/{id}/live-turns` | Canlı sesli tur transkripsiyonlarını `ChatMessage` tablosuna senkronize etme |

Örnek istek:
```json
{
  "message": "Veritabanı ödevinin teslim tarihi neydi?",
  "pageIds": [],
  "conversationId": null
}
```

- `pageIds` boş/null gönderildiğinde **RAG** otomatik olarak kullanıcının kendi ve grup notlarında anlamsal arama yapar.
- `pageIds` dolu gönderildiğinde (varsayılan `combine-with-manual=false`) AI yalnızca seçilen notlara ve ekli dosyalarına odaklanır.
- `conversationId` null gönderilirse yeni oturum oluşturulur ve üretilen ID yanıtta döner.

## Test

Birim testlerini çalıştırmak için:

```bash
.\mvnw.cmd test "-Dtest=SecurityComponentsTest,ChatServiceTest,GeminiServiceImplTest,UserAndExceptionHandlingTest,RagModuleTest,GroupAndPageRelationTest,GroupMemberManagementTest,GroupModerationAndForkTest,GroupInviteTest,GeminiLiveSessionServiceTest,LiveChatToolAndSyncTest"
```

### Statik Analiz ve Güvenlik Taraması (SpotBugs + FindSecBugs)

Build'i bozmadan (`failOnError=false`) olası Java bug'larını ve güvenlik açıklarını taramak için:

```bash
# Taramayı çalıştır (XML rapor: target/spotbugsXml.xml)
.\mvnw.cmd compile spotbugs:check

# Sonuçları görsel arayüzde incele
.\mvnw.cmd spotbugs:gui
```

- Öncelikli olarak `SECURITY` (FindSecBugs) ve `CORRECTNESS` kategorisindeki bulgulara bakın.
- `EI_EXPOSE_REP*` (Spring/JPA) ve `SPRING_CSRF_PROTECTION_DISABLED` (stateless JWT API) uyarıları beklenen gürültülerdir.

## Proje Yapısı

```text
src/main/java/com/example/demo
  AuthenticationElements/   JWTFilter, JWTUtil, LoginRequest/Response, SecurityContextUtil
  Bussiness/                AppSecurity, UserService, PageService, GroupService, ChatService,
                            IStorageService, SupabaseServiceImpl, IAiService, GeminiServiceImpl
  Controllers/              UserController, PageController, GroupController, ChatController
  DTOs/                     Request/Response DTO'ları, Mapper'lar, ChatContext, SelectedNoteContext, RetrievedChunk
  DataAccess/               JPA Repository arayüzleri
  Entities/                 User, Page, Group, Attachment, Conversation, ChatMessage, Role
  ExceptionHandling/        GlobalExceptionHandler, ResourceNotFoundException
  Rag/                      RagProperties, RagAsyncConfig, PgVectorSchemaInitializer, TextChunker,
                            PageIndexEvent, DocumentChunkRepository, RagIndexingService, RagRetrievalService
  SecurityConfig.java       Spring Security (@EnableWebSecurity, @EnableMethodSecurity, STATELESS)
  OpenApiConfig.java        Swagger/OpenAPI Bearer JWT yapılandırması
  StorageConfig.java        Supabase S3Client bean yapılandırması
  NotePApplication.java     Ana uygulama sınıfı (@EnableJpaAuditing)
```

## İlgili Dokümanlar

- [`IS_MANTIGI.md`](./IS_MANTIGI.md) — Backend iş kuralları ve Frontend entegrasyon rehberi
- [`docs/PROJECT_DOCUMENTATION.md`](./docs/PROJECT_DOCUMENTATION.md) — Kapsamlı teknik mimari ve API referansı
- [`docs/AI_CHAT_MIMARISI.md`](./docs/AI_CHAT_MIMARISI.md) — AI Chat ve RAG modülü detaylı mimari açıklaması
- [`docs/PROJE_ANALIZ_VE_YAPILACAKLAR.md`](./docs/PROJE_ANALIZ_VE_YAPILACAKLAR.md) — Proje analiz raporu ve faz bazlı takip listesi
- [`docs/RAG_PLAN.md`](./docs/RAG_PLAN.md) — RAG tasarım ve yol haritası notları
- [`docs/FAZ5_GRUP_ROL_VE_DAVET_PLANI.md`](./docs/FAZ5_GRUP_ROL_VE_DAVET_PLANI.md) — Faz 5 grup rol/yetki (RBAC), moderasyon, fork ve QR davet planı
- [`docs/FAZ6_GEMINI_LIVE_SESLI_ASISTAN_PLANI.md`](./docs/FAZ6_GEMINI_LIVE_SESLI_ASISTAN_PLANI.md) — Faz 6 Gemini 4 Live gerçek zamanlı sesli asistan (Ephemeral Token) planı ve frontend kontratı
