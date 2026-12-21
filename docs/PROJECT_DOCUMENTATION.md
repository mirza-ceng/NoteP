# NoteP Project - Complete Documentation

> **Goal:** This file contains everything another LLM needs to know about this project in a single document. Use this to ask questions, generate code, or understand the architecture.

---

## 1. PROJECT OVERVIEW

**NoteP** is a Spring Boot backend application for note-taking and group management. It allows users to register/login, create personal notes, organize notes into password-protected groups, collaborate with other users, and chat with an AI assistant (Google Gemini) that has context of the user's notes.

- **Java Version:** 21
- **Spring Boot Version:** 3.3.4
- **Build Tool:** Maven (with Maven Wrapper: `mvnw` / `mvnw.cmd`)
- **Base Package:** `com.example.demo`
- **Main Class:** `com.example.demo.NotePApplication`
- **Application Name:** NoteP
- **GitHub:** https://github.com/mirza-ceng/NoteP.git

### Tech Stack

| Category            | Technology                                      |
| ------------------- | ----------------------------------------------- |
| Framework           | Spring Boot 3.3.4                               |
| Web Layer           | Spring Web MVC (REST)                           |
| Security            | Spring Security + JWT (jjwt 0.12.5)             |
| Database            | JPA / Hibernate + Spring JDBC (`NamedParameterJdbcTemplate`) |
| Database Drivers    | PostgreSQL + `pgvector` (RAG & production/Render), MySQL (local fallback) |
| Validation          | Hibernate Validator (Bean Validation)           |
| API Documentation   | Springdoc OpenAPI 2.6.0 (Swagger UI)            |
| AI Integration      | Spring AI 1.1.0-M3 (`gemini-2.5-flash` + `gemini-embedding-001`) |
| File Storage        | Supabase S3-compatible API (AWS SDK S3 v2)      |
| Testing             | Spring Boot Starter Test                        |
| Utility             | Lombok (on Attachment entity)                   |

---

## 2. DATABASE INFO

### Dual-Database Setup (Smart Detection)

The application supports both MySQL (local development) and PostgreSQL (production on Render). It picks the correct driver automatically based on the `DB_URL` environment variable.

**application.properties logic:**
```properties
# Loads git-ignored local secrets (.env or application-local.properties) when present
spring.config.import=optional:file:.env[.properties],optional:classpath:application-local.properties

# If DB_URL env var is set → PostgreSQL; otherwise → MySQL (localhost)
spring.datasource.url=${DB_URL:jdbc:mysql://localhost:3306/notep_db?createDatabaseIfNotExist=true}
spring.datasource.username=${DB_USERNAME:root}
spring.datasource.password=${DB_PASSWORD:}
spring.datasource.driver-class-name=   # Auto-detected from URL
spring.jpa.database-platform=${DB_DIALECT:org.hibernate.dialect.MySQLDialect}
spring.jpa.hibernate.ddl-auto=update
server.port=${PORT:8081}
```

### Tables

| Table Name       | Entity | Description              |
| ---------------- | ------ | ------------------------ |
| `app_user`       | User   | Registered users         |
| `page`           | Page   | Notes/pages              |
| `app_group`      | Group  | Groups (password-protected) |
| `group_members`  | GroupMember | Group ↔ User membership with `role` (`OWNER`/`ADMIN`/`MEMBER`/`VIEWER`) & `joined_at` (`UNIQUE(group_id, user_id)`) |
| `group_invite`   | GroupInvite | Timed/max-use-limited/revocable QR invite tokens (`MEMBER`/`VIEWER` defaultRole) |
| `group_pages`    | (join) | Many-to-many: Page ↔ Group (a page can be shared across multiple groups) |
| `page_attachment`| Attachment | File attachments for pages |
| `conversation`   | Conversation | AI chat sessions (multi-turn) |
| `chat_message`   | ChatMessage | Individual chat messages (USER/ASSISTANT roles) |
| `conversation_pages` | (join) | Many-to-many: Conversation ↔ Page |
| `document_chunk` | *(JDBC / pgvector)* | Chunked note text + `vector(768)` embeddings with `user_id` + `group_pages`/`group_members` tenant filtering and HNSW index (PostgreSQL) |


### Column Mappings (Entity → Database)

| Entity | Java Field | DB Column Name    |
| ------ | ---------- | ----------------- |
| User   | id         | `user_id`         |
| User   | name       | `name`            |
| User   | surName    | `surName`         |
| User   | eMail      | `eMail` (unique)  |
| User   | password   | `password`        |
| Page   | id         | `page_id`         |
| Page   | title      | `title`           |
| Page   | content    | `content` (TEXT)  |
| Page   | createdDate | `created_date`   |
| Page   | lastUpdateDate | `last_update_date` |
| Page   | user       | `user_id` (FK)    |
| Page   | groups     | `group_pages(page_id, group_id)` (join table) |
| Group  | id         | `group_id`        |
| Group  | name       | `name`            |
| Group  | password   | `password`        |
| Group  | owner      | `owner_id` (FK, nullable) |
| Attachment | id     | `id`              |
| Attachment | fileName | `file_name`      |
| Attachment | fileUrl  | `file_url`       |
| Attachment | fileType | `file_type`      |
| Attachment | fileSize | `file_size`      |
| Attachment | createdTime | `created_time` |
| Attachment | page     | `page_id` (FK)    |
| Conversation | id     | `id`              |
| Conversation | title  | `title`           |
| Conversation | createdDate | `created_date` |
| Conversation | user   | `user_id` (FK)    |
| ChatMessage | id     | `id`              |
| ChatMessage | role   | `role` (ENUM: USER/ASSISTANT) |
| ChatMessage | content | `content` (TEXT) |
| ChatMessage | createdDate | `created_date` |
| ChatMessage | conversation | `conversation_id` (FK) |

---

## 3. ENTITY RELATIONSHIPS (JPA)

### User Entity (`Entities/User.java`)
```java
@Entity @Table(name = "app_user") @DynamicUpdate
public class User {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "user_id") Long id;
    @Column(name = "name", nullable = false) String name;
    @Column(name = "surName", nullable = false) String surName;
    @Column(name = "eMail", nullable = false, unique = true) String eMail;
    @Column(name = "password", nullable = false) String password;

    @OneToMany(mappedBy = "user", cascade = CascadeType.ALL, orphanRemoval = true)
    List<Page> pages = new ArrayList<>();

    @ManyToMany(mappedBy = "members")
    List<Group> groups = new ArrayList<>();

    @OneToMany(mappedBy = "user", cascade = CascadeType.ALL, orphanRemoval = true)
    List<Conversation> conversations = new ArrayList<>();
}
```

### Page Entity (`Entities/Page.java`)
```java
@Entity @Table(name = "page") @EntityListeners(AuditingEntityListener.class)
public class Page {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "page_id") Long id;
    @Column(name = "title", nullable = false) String title;
    @Lob @Column(name = "content", columnDefinition = "TEXT") String content;
    @CreatedDate @Column(updatable = false) LocalDateTime createdDate;
    @LastModifiedDate LocalDateTime lastUpdateDate;

    @ManyToOne(fetch = FetchType.LAZY) @JoinColumn(name = "user_id", nullable = false)
    User user;

    @ManyToMany
    @JoinTable(name = "group_pages",
        joinColumns = @JoinColumn(name = "page_id"),
        inverseJoinColumns = @JoinColumn(name = "group_id"))
    List<Group> groups = new ArrayList<>();   // a page can be in 0, 1, or multiple groups
    
    @OneToMany(mappedBy = "page", cascade = CascadeType.ALL, orphanRemoval = true)
    List<Attachment> attachments = new ArrayList<>();
}
```

### Group Entity (`Entities/Group.java`)
```java
@Entity @Table(name = "app_group")
public class Group {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "group_id") Long id;
    @Column(name = "name", nullable = false) String name;
    @Column(name = "password", nullable = false) String password;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "owner_id")
    User owner;   // group creator (can reset group password)

    @ManyToMany
    @JoinTable(name = "group_members",
        joinColumns = @JoinColumn(name = "group_id"),
        inverseJoinColumns = @JoinColumn(name = "user_id"))
    List<User> members = new ArrayList<>();

    @ManyToMany(mappedBy = "groups")
    List<Page> pages = new ArrayList<>();

    @PreRemove
    private void detachPagesBeforeRemove() {
        // Removes this group from page.getGroups() so deleting a group never deletes users' notes
    }
}
```

### Attachment Entity (`Entities/Attachment.java`)
```java
@Entity @Table(name = "page_attachment") @EntityListeners(AuditingEntityListener.class)
@NoArgsConstructor @Getter @Setter
public class Attachment {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) Long id;
    @Column(nullable = false) String fileName;
    @Column(nullable = false, length = 512) String fileUrl;
    @Column(nullable = false) String fileType;
    @Column(nullable = false) Long fileSize;
    @CreatedDate @Column(updatable = false) LocalDateTime createdTime;

    @ManyToOne(fetch = FetchType.LAZY) @JoinColumn(name = "page_id", nullable = false)
    Page page;
}
```

### Conversation Entity (`Entities/Conversation.java`) - *Multi-Turn Chat Session*
```java
@Entity @Table(name = "conversation")
public class Conversation {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) Long id;
    @Column(nullable = false) String title = "Yeni Sohbet";
    @CreationTimestamp @Column(name = "created_date", updatable = false) LocalDateTime createdDate;

    @ManyToOne(fetch = FetchType.LAZY) @JoinColumn(name = "user_id", nullable = false)
    User user;

    @OneToMany(mappedBy = "conversation", cascade = CascadeType.ALL, orphanRemoval = true)
    @OrderBy("createdDate ASC")
    List<ChatMessage> messages = new ArrayList<>();

    @ManyToMany
    @JoinTable(name = "conversation_pages",
        joinColumns = @JoinColumn(name = "conversation_id"),
        inverseJoinColumns = @JoinColumn(name = "page_id"))
    List<Page> pages = new ArrayList<>();
}
```

### ChatMessage Entity (`Entities/ChatMessage.java`) - *Individual Message in a Conversation*
```java
@Entity @Table(name = "chat_message")
public class ChatMessage {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) Long id;
    @Enumerated(EnumType.STRING) @Column(nullable = false, length = 20)
    Role role;   // USER or ASSISTANT
    @Lob @Column(nullable = false, columnDefinition = "TEXT") String content;
    @CreationTimestamp @Column(name = "created_date", updatable = false) LocalDateTime createdDate;

    @ManyToOne(fetch = FetchType.LAZY) @JoinColumn(name = "conversation_id", nullable = false)
    Conversation conversation;
}
```

### Role Enum (`Entities/Role.java`)
```java
public enum Role {
    USER,
    ASSISTANT
}
```

### Summary of Relationships

```
User     ──OneToMany──→ Page          (A user has many pages)
User     ──ManyToMany←→ Group         (group_members: a user belongs to many groups, a group has many users)
User     ──OneToMany──→ Conversation  (A user has many chat conversations)
Group    ──ManyToOne──→ User          (owner_id: a group has one creator/owner)
Page     ──ManyToMany←→ Group         (group_pages: a page can be shared in multiple groups; a group has many pages)
Page     ──ManyToOne──→ User          (A page belongs to one user/owner)
Page     ──OneToMany──→ Attachment    (A page has many attachments)
Page     ──ManyToMany←→ Conversation  (conversation_pages: a conversation references many pages)
Attachment ──ManyToOne→ Page          (An attachment belongs to one page)
Conversation ──OneToMany──→ ChatMessage (A conversation has many messages)
Conversation ──ManyToOne──→ User       (A conversation belongs to one user)
ChatMessage ──ManyToOne──→ Conversation (A message belongs to one conversation)
```

---

## 4. LAYERED ARCHITECTURE

```
┌──────────────────────────────────────────────────┐
│                  Controllers                      │  (REST API endpoints)
├──────────────────────────────────────────────────┤
│                 Bussiness (Services)              │  (Business logic)
├──────────────────────────────────────────────────┤
│                   DTOs                           │  (Request/Response objects & Mappers)
├──────────────────────────────────────────────────┤
│                DataAccess (Repositories)          │  (JPA Repositories)
├──────────────────────────────────────────────────┤
│                   Entities                       │  (JPA Entity classes)
└──────────────────────────────────────────────────┘
```

### Package Structure

```
src/main/java/com/example/demo/
├── AuthenticationElements/    ← JWT utilities, login DTOs, auth filter, security context helper
│   ├── JWTFilter.java         ← OncePerRequestFilter: validates JWT on every request
│   ├── JWTUtil.java           ← Token generation, extraction, validation
│   ├── LoginRequest.java      ← { eMail, password }
│   ├── LoginResponse.java     ← { token, message, user (UserResponse) }
│   └── SecurityContextUtil.java ← Centralized helper to fetch authenticated User / email safely
│
├── Bussiness/                 ← Service layer (business logic & method-security evaluator)
│   ├── AppSecurity.java       ← @Component("appSecurity"): isPageOwner, isGroupMember, isGroupOwner, hasGroupRole & canShareToGroup
│   ├── GroupMemberRoleInitializer.java ← ApplicationReadyEvent SQL sync ensuring legacy group owners have OWNER role
│   ├── UserService.java       ← User CRUD, auth, profile, implements UserDetailsService
│   ├── GroupService.java      ← Group CRUD, RBAC member management (role/kick/transfer/delete), moderation, note fork (with ref-counted attachments)
│   ├── GroupInviteService.java ← Timed/limited QR invite generation, listing, revocation, and join-by-invite
│   ├── PageService.java       ← Page CRUD, multi-group sharing (canShareToGroup), reference-counted S3 file attachment management
│   ├── IStorageService.java   ← Interface for file storage operations
│   ├── SupabaseServiceImpl.java ← Supabase S3 implementation of IStorageService
│   ├── IAiService.java        ← Interface for AI chat response generation
│   ├── GeminiServiceImpl.java ← Google Gemini implementation of IAiService (uses Spring AI ChatModel)
│   └── ChatService.java       ← Orchestrates AI chat with manual page context + pgvector RAG retrieval
│
├── Controllers/               ← REST endpoints
│   ├── UserController.java    ← /api/auth/**
│   ├── PageController.java    ← /api/pages/**
│   ├── GroupController.java   ← /api/groups/**
│   └── ChatController.java    ← /api/chat (AI chat with note context)
│
├── DTOs/                      ← Data Transfer Objects
│   ├── IMapper.java           ← Generic mapper interface: <Response, Entity> → toResponse(Entity)
│   ├── UserRequest.java       ← Register payload
│   ├── UserResponse.java      ← User profile output
│   ├── UserUpdateRequest.java ← Password update payload
│   ├── PageRequest.java       ← Create/update page payload
│   ├── PageResponse.java      ← Page output (includes groupIds: List<Long>, ownerId, ownerName, attachments: List<AttachmentResponse>)
│   ├── GroupRequest.java      ← Create group payload
│   ├── GroupPasswordUpdateRequest.java ← Group password reset payload (owner only)
│   ├── GroupResponse.java     ← Group output (includes ownerId, ownerName, members & pages lists)
│   ├── JoinRequest.java       ← Join group payload (groupName + password)
│   ├── AttachmentRequest.java ← Attachment creation payload
│   ├── AttachmentResponse.java ← Attachment output (id, fileName, fileUrl, fileType, fileSize, createdTime)
│   ├── ChatRequest.java       ← AI chat payload (message + pageIds + conversationId)
│   ├── ChatResponse.java      ← AI chat response (conversationId + response)
│   ├── ChatContext.java       ← Unified AI input carrier (userMessage + selectedNotes + retrievedChunks + history)
│   ├── SelectedNoteContext.java ← Typed selected note + attachment metadata
│   ├── RetrievedChunk.java    ← pgvector RAG retrieval hit (pageId, pageTitle, chunkIndex, content, similarity)
│   ├── ChatMessageResponse.java ← Chat message output (id, role, content, createdDate)
│   ├── ConversationSummaryResponse.java ← Conversation list item (id, title, createdDate)
│   ├── UserMapper.java        ← User ↔ UserResponse/UserRequest
│   ├── PageMapper.java        ← Page ↔ PageResponse/PageRequest
│   ├── GroupMapper.java       ← Group ↔ GroupResponse/GroupRequest
│   └── AttachmentMapper.java  ← Attachment ↔ AttachmentResponse
│
├── DataAccess/                ← Spring Data JPA Repositories
│   ├── UserRepository.java    ← findByEMail, existsByEMail, existsByEMailAndName, updatePasswordByEmail (@Modifying @Query)
│   ├── PageRepository.java    ← findByIdAndUserId, findByIdAndGroupsId, findByIdAndUserIdAndGroupsId,
│   │                            findByUserId, findByGroupsId, findByUserIdAndGroupsId, existsByIdAndUserEMail,
│   │                            findByIdAndUserOrGroupMember, findAllAuthorizedWithAttachments (JOIN FETCH),
│   │                            findByIdWithOwner (JOIN FETCH for async RAG indexing)
│   ├── GroupRepository.java   ← findByName, findByMembersId, existsByIdAndMembersId, existsByIdAndMembersEMail, existsByIdAndOwnerEMail
│   ├── AttachmentRepository.java ← findByPageId
│   ├── ConversationRepository.java ← findByUserIdOrderByCreatedDateDesc, findByIdAndUserId, existsByIdAndUserId
│   └── ChatMessageRepository.java ← findByConversationIdOrderByCreatedDateDescIdDesc (Pageable), findByConversationIdOrderByCreatedDateAscIdAsc
│
├── Entities/                  ← JPA entities
│   ├── User.java              → table: app_user
│   ├── Page.java              → table: page
│   ├── Group.java             → table: app_group
│   ├── Attachment.java        → table: page_attachment (Lombok @Getter/@Setter/@NoArgsConstructor)
│   ├── Conversation.java      → table: conversation (multi-turn chat session)
│   ├── ChatMessage.java       → table: chat_message (individual chat message)
│   └── Role.java              → enum: USER, ASSISTANT
│
├── ExceptionHandling/
│   ├── GlobalExceptionHandler.java  ← @ControllerAdvice exception handler (400/401/403/404/500 + validationErrors)
│   └── ResourceNotFoundException.java ← Custom 404 exception (replaced spring-boot-starter-data-rest)
│
├── Rag/                       ← PostgreSQL pgvector RAG module
│   ├── RagProperties.java     ← @ConfigurationProperties(prefix = "notep.rag")
│   ├── RagAsyncConfig.java    ← @EnableAsync + ragTaskExecutor thread pool
│   ├── PgVectorSchemaInitializer.java ← Auto-creates vector extension, document_chunk table & HNSW index on Postgres
│   ├── TextChunker.java       ← Semantic paragraph/sentence chunker with title prefix & overlap
│   ├── PageIndexEvent.java    ← Domain event (UPSERT / DELETE)
│   ├── DocumentChunkRepository.java ← JDBC pgvector upsert + tenant-filtered cosine similarity search
│   ├── RagIndexingService.java ← @Async + @TransactionalEventListener(AFTER_COMMIT) indexer & startup backfill
│   └── RagRetrievalService.java ← Query-time top-K tenant-filtered retrieval (skips when manual pageIds selected by default)
│
├── SecurityConfig.java        ← Spring Security filter chain (@EnableWebSecurity, @EnableMethodSecurity, STATELESS)
├── OpenApiConfig.java         ← Swagger/OpenAPI config with Bearer JWT auth
├── StorageConfig.java         ← Supabase S3 client configuration (S3Client bean)
└── NotePApplication.java      ← Main class (@SpringBootApplication, @EnableJpaAuditing)
```

---

## 5. SECURITY

### Authentication Flow

1. **Register:** `POST /api/auth/register` → password is BCrypt-hashed → saved to DB
2. **Login:** `POST /api/auth/login` → password verified with BCrypt → JWT token returned as **raw string** (plain text, not JSON)
3. **Authenticated Requests:** Every subsequent request must include header: `Authorization: Bearer <token>`

### JWT Details

- **Library:** `io.jsonwebtoken` (jjwt) 0.12.5
- **Algorithm:** HMAC-SHA256 (via `Keys.hmacShaKeyFor`)
- **Secret Key:** From `application.properties` → `jwt.secretSTR=${JWT_SECRET}` (provided via environment variable, `.env`, or git-ignored `application-local.properties`)
- **Expiration:** 5 hours from generation
- **Claims:** `subject` = user's email (eMail)
- **Token in response:** The `login` endpoint extracts the token from `LoginResponse` and returns it as a **raw string** (not JSON).

### Security Configuration (`SecurityConfig.java`)

`@EnableWebSecurity` and `@EnableMethodSecurity` are both active:

```java
http
  .cors(Customizer.withDefaults())
  .csrf(csrf -> csrf.disable())
  .httpBasic(httpBasic -> httpBasic.disable())
  .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
  .authorizeHttpRequests(auth -> auth
    .requestMatchers("/swagger-ui.html", "/swagger-ui/**", "/v3/api-docs", "/v3/api-docs/**", "/v3/api-docs.yaml").permitAll()
    .requestMatchers("/api/auth/login", "/api/auth/register").permitAll()   // only login & register are public
    .anyRequest().authenticated()                                           // everything else (/api/auth/me, /api/auth/update, etc.) needs JWT
  )
  .addFilterBefore(jwtFilter, UsernamePasswordAuthenticationFilter.class);
```

### JWT Filter (`JWTFilter.java`)

- Extends `OncePerRequestFilter`
- Reads `Authorization` header (expects `Bearer <token>` format)
- Extracts email from token using `JWTUtil.extractEMail()`
- Validates token with `JWTUtil.validateToken()`
- Sets `UsernamePasswordAuthenticationToken` in `SecurityContextHolder`
- On missing/invalid/expired token → Spring Security rejects protected endpoints automatically

### BCryptPasswordEncoder

- Defined as a `@Bean` in `SecurityConfig`
- Used in `UserService.register()` to hash passwords
- Used in `UserService.logIn()` to verify passwords via `passwordEncoder.matches()`
- Used in `GroupService` to hash and verify group passwords

### Authentication & Method-Level Authorization in Services

1. **`SecurityContextUtil` (`AuthenticationElements/SecurityContextUtil.java`):**
   Centralized component injected into services (`UserService`, `PageService`, `GroupService`, `ChatService`) to retrieve the current user or email safely (rejecting null, unauthenticated, or `AnonymousAuthenticationToken` principals):
   ```java
   User currentUser = securityContextUtil.getAuthenticatedUser();
   String currentEmail = securityContextUtil.getAuthenticatedUserEMail();
   ```
2. **`AppSecurity` (`Bussiness/AppSecurity.java` — `@Component("appSecurity")`):**
   Provides declarative ownership and membership checks used with `@PreAuthorize` on `PageService` and `GroupService` methods:
   - `isPageOwner(Long pageId, String userEMail)` → `pageRepository.existsByIdAndUserEMail(pageId, userEMail)`
   - `isGroupMember(Long groupId, String userEMail)` → `groupRepository.existsByIdAndMembersEMail(groupId, userEMail)`
   - `isGroupOwner(Long groupId, String userEMail)` → `groupRepository.existsByIdAndOwnerEMail(groupId, userEMail)`
   - Failing a `@PreAuthorize` check throws Spring Security's `AccessDeniedException`, mapped to **HTTP 403 Forbidden** by `GlobalExceptionHandler`.

---

## 6. COMPLETE API ENDPOINTS REFERENCE

### 6.1 Auth Endpoints (`/api/auth/`)

| Method | Endpoint          | Auth  | Description                          |
| ------ | ----------------- | ----- | ------------------------------------ |
| POST   | `/api/auth/register` | ❌ No  | Register a new user                  |
| POST   | `/api/auth/login`    | ❌ No  | Login, returns JWT token (raw string)|
| PUT    | `/api/auth/update`   | ✅ Yes | Update current user's password       |
| GET    | `/api/auth/me`       | ✅ Yes | Get current user's profile           |

#### POST `/api/auth/register`
```json
// Request
{
  "name": "Ali",
  "surName": "Yilmaz",
  "eMail": "ali@example.com",
  "password": "123456"
}
// Success Response (200)
{ "message": "Kullanıcı oluşturuldu." }
// Error (400)
{ "error": "This User Already Existed.", "status": 400, "path": "/api/auth/register" }
```

#### POST `/api/auth/login`
```json
// Request
{
  "eMail": "ali@example.com",
  "password": "123456"
}
// Success Response (200) - IMPORTANT: Returns raw string, NOT JSON
<eyJhbGciOiJIUzI1NiJ9...>   (the JWT token as plain text)
// Error (400)
{ "error": "Hatalı şifre ya da e-posta!", "status": 400, "path": "/api/auth/login" }
```

#### PUT `/api/auth/update`
```json
// Request (only password can be updated)
{ "password": "newpassword123" }
// Success Response (200)
{ "message": "Kullanıcı güncelleme başarılı." }
```

#### GET `/api/auth/me`
```json
// Success Response (200)
{
  "id": 1,
  "name": "Ali",
  "surName": "Yilmaz",
  "eMail": "ali@example.com"
}
```

### 6.2 Page Endpoints (`/api/pages/`) - All require JWT

| Method | Endpoint                                    | Description                          |
| ------ | ------------------------------------------- | ------------------------------------ |
| POST   | `/api/pages/save`                           | Create a new page (note)             |
| GET    | `/api/pages/my-list`                        | List current user's pages            |
| PUT    | `/api/pages/{id}`                           | Update a page (only owner)           |
| DELETE | `/api/pages/{id}`                           | Delete a page (only owner)           |
| PUT    | `/api/pages/{pageId}/add-to-group/{groupId}` | Share/add page to a group (multi-group supported) |
| PUT    | `/api/pages/{pageId}/remove-from-group/{groupId}` | Remove page from a specific group (only owner) |
| PUT    | `/api/pages/{pageId}/remove-from-group`     | Remove page from all groups (only owner) |
| POST   | `/api/pages/{pageId}/attachments`           | Upload a file attachment to a page   |
| DELETE | `/api/pages/{pageId}/attachments/{attachmentId}` | Delete a file attachment from a page |

#### POST `/api/pages/save`
```json
// Request
{
  "title": "Ders Notu",
  "content": "Spring Boot çalışma notları"
}
// Success Response (200)
{ "message": "Not oluşturma başarılı." }
```

#### GET `/api/pages/my-list`
```json
// Success Response (200)
[
  {
    "id": 1,
    "title": "Ders Notu",
    "content": "Spring Boot çalışma notları",
    "groupIds": [],
    "ownerId": 1,
    "ownerName": "Ali",
    "attachments": []
  }
]
```

#### PUT `/api/pages/{id}`
```json
// Request
{
  "title": "Yeni Başlık",
  "content": "Güncellenmiş içerik"
}
// Success Response (200)
{ "message": "Update başarılı." }
// Error (403) - if not owned by user (or page does not exist during @PreAuthorize check)
{ "error": "Access Denied", "status": 403, "path": "/api/pages/1" }
```

#### DELETE `/api/pages/{id}`
```json
// Success Response (200)
{ "message": "Silme işlemi başarılı." }
// Error (403) - if not owned by user
{ "error": "Access Denied", "status": 403, "path": "/api/pages/1" }
```

#### PUT `/api/pages/{pageId}/add-to-group/{groupId}`
```json
// No request body
// Requires @PreAuthorize: user must own the page AND be a member of the target group
// Supports multi-group sharing (does NOT remove existing group memberships)
// Success Response (200)
{ "message": "Not başarıyla gruba dahil edildi." }
// Possible errors:
// "Access Denied" (403) - not page owner or not a member of target group
```

#### PUT `/api/pages/{pageId}/remove-from-group/{groupId}`
```json
// No request body
// Requires @PreAuthorize: user must own the page
// Removes the page ONLY from the specified group; other group associations remain intact
// Success Response (200)
{ "message": "Not belirtilen gruptan çıkarıldı." }
// Possible errors:
// "Access Denied" (403) - not page owner
```

#### PUT `/api/pages/{pageId}/remove-from-group`
```json
// No request body
// Requires @PreAuthorize: user must own the page
// Detaches the page from ALL groups it is currently shared with
// Success Response (200)
{ "message": "Not tüm gruplardan çıkarıldı." }
// Possible errors:
// "Access Denied" (403) - not page owner
// "Page doesn't have a group" (400)
```

#### POST `/api/pages/{pageId}/attachments` (Upload File)
- **Content-Type:** `multipart/form-data`
- **Request:** Multipart file with field name `file`
- **Success Response (200):**
```json
{
  "id": 1,
  "fileName": "document.pdf",
  "fileUrl": "https://<supabase>/storage/v1/.../pages/1/<uuid>.pdf",
  "fileType": "application/pdf",
  "fileSize": 1024000,
  "createdTime": "2025-06-19T03:00:00"
}
```
- **Possible errors:**
  - `"Access Denied"` (403) — user does not own the page
- **Storage path:** Files are uploaded to Supabase S3 under `pages/{pageId}/{uuid}.{ext}`
- **File size limits:** max 10MB per file, max 15MB per request

#### DELETE `/api/pages/{pageId}/attachments/{attachmentId}` (Delete File)
- **Success Response (200):**
```json
{ "message": "Dosya Silme Basarili" }
```
- **Possible errors:**
  - `"Access Denied"` (403) — user does not own the page
  - `"\"Dosya bulunamadı : \"<id>"` (404) — attachment does not exist
  - `"Bu dosya belirtilen nota ait değil!"` (400) — attachment belongs to a different page
- Both the database record and the actual file in Supabase S3 are deleted

### 6.3 Group Endpoints (`/api/groups/`) - All require JWT

| Method | Endpoint                                         | Description                                                         |
| ------ | ------------------------------------------------ | ------------------------------------------------------------------- |
| POST   | `/api/groups/create`                             | Create a new group (creator becomes `OWNER`)                        |
| GET    | `/api/groups/my-groups`                          | List current user's groups (with `members[].role` & `joinedAt`)     |
| GET    | `/api/groups/{id}`                               | Get group details (must be member)                                  |
| POST   | `/api/groups/join`                               | Join a group with name + password (assigned `MEMBER`)               |
| DELETE | `/api/groups/{id}`                               | Leave a group (`OWNER` must transfer first if other members exist)  |
| PUT    | `/api/groups/{id}/password`                      | Reset/update group password (`OWNER` only)                          |
| PUT    | `/api/groups/{id}/members/{userId}/role`         | Update member role to `ADMIN`/`MEMBER`/`VIEWER` (`OWNER` only)      |
| DELETE | `/api/groups/{id}/members/{userId}`              | Kick member (`OWNER`: any; `ADMIN`: `MEMBER`/`VIEWER` only)         |
| PUT    | `/api/groups/{id}/transfer-ownership/{newOwnerUserId}` | Transfer `OWNER` role to target member (old owner → `ADMIN`)   |
| DELETE | `/api/groups/{id}/delete`                        | Delete group completely (`OWNER` only; personal notes preserved)    |
| GET    | `/api/groups/{id}/pages`                         | List all pages in a group                                           |
| PUT    | `/api/groups/{id}/pages/{pageId}`                | Update own page inside a group (K6 preserved)                       |
| DELETE | `/api/groups/{id}/pages/{pageId}`                | Moderation: unlink any page from group (`OWNER`/`ADMIN`, K6 safe)   |
| POST   | `/api/groups/{id}/pages/{pageId}/copy`           | Fork/copy group page + attachments as personal note (all members)   |
| POST   | `/api/groups/{id}/invites`                       | Create timed/limited QR invite (`OWNER`/`ADMIN`/`MEMBER`)           |
| GET    | `/api/groups/{id}/invites`                       | List active invites (`OWNER`/`ADMIN`)                               |
| DELETE | `/api/groups/{id}/invites/{inviteId}`            | Revoke invite (`OWNER`/`ADMIN`)                                     |
| POST   | `/api/groups/join-by-invite`                     | Join group via invite token (assigned `defaultRole`, returns group) |

#### POST `/api/groups/create`
```json
// Request
{
  "name": "Backend Ekibi",
  "password": "group123"
}
// The creator automatically becomes both the group owner (ownerId) and first member
// Success Response (200)
{ "message": "Grup Olusturma Basarılı!" }
// Error (400)
{ "error": "Grup ismi kullanılmış!", "status": 400, "path": "/api/groups/create" }
```

#### GET `/api/groups/my-groups`
```json
// Success Response (200)
[
  {
    "id": 1,
    "name": "Backend Ekibi",
    "ownerId": 1,
    "ownerName": "Ali",
    "members": [
      {"id": 1, "name": "Ali", "surName": "Yilmaz", "eMail": "ali@example.com"}
    ],
    "pages": []
  }
]
```
Note: This only returns groups the current user is a member of. Pages list may be empty.

#### GET `/api/groups/{id}`
```json
// Success Response (200)
{
  "id": 1,
  "name": "Backend Ekibi",
  "ownerId": 1,
  "ownerName": "Ali",
  "members": [
    {"id": 1, "name": "Ali", "surName": "Yilmaz", "eMail": "ali@example.com"},
    {"id": 2, "name": "Ayşe", "surName": "Kaya", "eMail": "ayse@example.com"}
  ],
  "pages": [
    {
      "id": 1,
      "title": "Ders Notu",
      "content": "Spring Boot notları",
      "groupIds": [1],
      "ownerId": 1,
      "ownerName": "Ali",
      "attachments": []
    }
  ]
}
// Error (403) - if user is not a member of the group
{ "error": "Access Denied", "status": 403, "path": "/api/groups/2" }
```

#### POST `/api/groups/join`
```json
// Request (note: using groupName, NOT groupId)
{
  "groupName": "Backend Ekibi",
  "password": "group123"
}
// Success Response (200)
{ "message": "Gruba Katılım Basarılı!" }
// Possible errors:
// "Grup Bulunamadı!" (400)
// "KULLANICI ZATEN GRUBA UYE!" (400)
// "YANLIS SIFRE GIRDINIZ!" (400)
```

#### DELETE `/api/groups/{id}` (Leave Group)
```json
// No request body - removes current user from the group
// Success Response (200)
{ "message": "Ayrılma işlemi başarılı." }
// Possible errors:
// "Access Denied" (403) - user is not a member of the group (or group does not exist)
```

#### PUT `/api/groups/{id}/password` (Update / Reset Group Password)
```json
// Request (GroupPasswordUpdateRequest: @NotBlank, min 4 - max 100 chars)
{
  "password": "newGroupPassword123"
}
// Requires @PreAuthorize("@appSecurity.isGroupOwner(#groupId, authentication.name)")
// Old password is NOT required (allows owner to reset forgotten password)
// Success Response (200)
{ "message": "Grup şifresi başarıyla güncellendi." }
// Possible errors:
// "Access Denied" (403) - user is not the group owner
```

#### GET `/api/groups/{id}/pages`
```json
// Success Response (200)
[
  {
    "id": 1,
    "title": "Ders Notu",
    "content": "Spring Boot notları",
    "groupIds": [1],
    "ownerId": 1,
    "ownerName": "Ali",
    "attachments": []
  }
]
// Note: Returns ALL pages in the group (read-only view for members); non-members get 403
```

#### PUT `/api/groups/{id}/pages/{pageId}`
```json
// Request (same as PageRequest)
{
  "title": "Güncellenmiş Başlık",
  "content": "Güncellenmiş içerik"
}
// Success Response (200)
{ "message": "Update başarılı." }
// Error (403) - if user is not a member of the group OR not the owner of the page
{ "error": "Access Denied", "status": 403, "path": "/api/groups/1/pages/5" }
// Error (404) - if the page does not belong to the specified group
{ "error": "Page not found!       ", "status": 404, "path": "/api/groups/1/pages/5" }
```
This endpoint requires **both** group membership and page ownership (`@PreAuthorize("@appSecurity.isGroupMember(#groupId, authentication.name) and @appSecurity.isPageOwner(#pageId, authentication.name)")`), and verifies via `pageRepository.findByIdAndGroupsId(pageId, groupId)` that the page is actually shared with that group. Other group members can read group pages, but **only the page owner** can update their own page.

### 6.4 Chat Endpoints (`/api/chat/`) - All require JWT

| Method | Endpoint     | Description                                                                 |
| ------ | ------------ | --------------------------------------------------------------------------- |
| POST   | `/api/chat`  | Send a message to the AI assistant with optional note context (multi-turn)  |
| GET    | `/api/chat/conversations` | List all of the current user's chat conversations               |
| GET    | `/api/chat/conversations/{id}` | Get the full message history of a conversation                |
| DELETE | `/api/chat/conversations/{id}` | Delete a conversation (returns 204 No Content)                 |
| POST   | `/api/chat/live/session` | Mint locked Gemini 4 Live ephemeral token (`v1beta/auth_tokens`), load selected notes & last 20 messages |
| POST   | `/api/chat/live/tool/search-notes` | Explicit `search_notes` tool-call tenant-filtered `pgvector` RAG search |
| POST   | `/api/chat/conversations/{id}/live-turns` | Persist live voice turn transcriptions into `ChatMessage` |

#### POST `/api/chat`
```json
// Request (new conversation)
{
  "message": "Bu notlar hakkında ne düşünüyorsun?",
  "pageIds": [1, 2, 3]
}
// Success Response (200)
{ "conversationId": 1, "response": "Notlarınızı inceledim... (AI generated response)" }

// Request (continue existing conversation)
{
  "message": "Peki ikinci notta ne anlatılmış?",
  "pageIds": [1, 2, 3],
  "conversationId": 1
}
// Success Response (200)
{ "conversationId": 1, "response": "İkinci notta... (AI generated response)" }

// Request (without manual selection - triggers automatic pgvector RAG search across user & group notes)
{
  "message": "Veritabanı ödevinin teslim tarihi neydi?",
  "pageIds": []
}
// Success Response (200)
{ "conversationId": 2, "response": "Notlarınıza göre... (AI generated response)" }
```

- **Auth:** Required (JWT token)
- **Request body:** `ChatRequest` record with fields:
  - `message` (String, @NotBlank) - The user's message
  - `pageIds` (List<Long>, nullable) - Optional list of page IDs to focus on (`empty/null` → automatic `pgvector` RAG search; `non-empty` → focuses on selected notes & attachments when `notep.rag.combine-with-manual=false`)
  - `conversationId` (Long, nullable) - Optional conversation ID. If null → new conversation is created with the first 30 chars of the message as title. If provided → continues the existing conversation (must belong to the authenticated user).
- **How it works:**
  1. `ChatController` receives the `ChatRequest`
  2. `ChatService.handleChatWithContext()` retrieves authenticated user via `SecurityContextUtil`
  3. If `conversationId` is null → creates and saves a new `Conversation` (title = first 30 chars of message + "..."). If provided → validates via `ConversationRepository.findByIdAndUserId()` (checks ownership; throws `SecurityException` → `403` otherwise)
  4. Deduplicates `pageIds` (`LinkedHashSet`), skips nulls, and fetches all requested pages + attachments in a **single query** via `PageRepository.findAllAuthorizedWithAttachments()` (allows access if user owns the page OR is a member of any group the page is shared with; throws `SecurityException` → `403` if any ID is missing/unauthorized)
  5. Syncs the validated pages onto the conversation via `conversation.setPages(authorizedPages)` (`conversation_pages` join table) and builds typed `SelectedNoteContext` objects (`pageId`, `title`, `content`, `attachments` with `fileName`/`fileUrl`/`fileType`)
  6. Calls `RagRetrievalService.retrieveRelevantChunks()` — when `pageIds` is empty (or `combine-with-manual=true`) and PostgreSQL `pgvector` is active, embeds the query via `gemini-embedding-001` (`768` dim) and searches top-K (`5`, threshold `0.45`) authorized chunks across user-owned and `group_pages`/`group_members`-accessible notes
  7. Loads the **most recent 20 messages** via `ChatMessageRepository.findByConversationIdOrderByCreatedDateDescIdDesc(..., PageRequest.of(0, 20))` and reverses them into chronological order (`Collections.reverse`)
  8. Passes a unified `ChatContext(userMessage, selectedNotes, retrievedChunks, history)` to `IAiService.generateResponse(chatContext)`
  9. `GeminiServiceImpl` builds a direct `SystemMessage` (avoiding template crashes on `{...}` code blocks) enforcing character budgets (`20k` per note, `10k` per text attachment, `60k` total) and anti-hallucination rules
  10. Supported media (`image/png`, `image/jpeg`, `image/webp`, `image/gif`, `application/pdf`) are attached as multimodal `Media`; plain-text files (`.txt`, `.md`, `.csv`, `.json`) are downloaded and injected as text; unsupported binaries (`.docx`, `.xlsx`, etc.) are honestly labeled
  11. Saves both the user message and the AI response as `ChatMessage` records (`USER` / `ASSISTANT`) and returns `ChatResponse(conversation.getId(), aiResponse)`
- **Validation:** `message` field cannot be blank (`@NotBlank`)

#### GET `/api/chat/conversations`
```json
// Success Response (200)
[
  { "id": 1, "title": "Bu notlar hakkında ne düşünüyor", "createdDate": "2025-06-19T03:00:00" },
  { "id": 2, "title": "Merhaba, nasılsın?", "createdDate": "2025-06-18T05:30:00" }
]
```
- Returns all of the authenticated user's conversations, ordered by `createdDate DESC`
- Each item contains `id`, `title`, and `createdDate`

#### GET `/api/chat/conversations/{id}`
```json
// Success Response (200)
[
  { "id": 1, "role": "USER", "content": "Bu notlar hakkında ne düşünüyorsun?", "createdDate": "2025-06-19T03:00:01" },
  { "id": 2, "role": "ASSISTANT", "content": "Notlarınızı inceledim...", "createdDate": "2025-06-19T03:00:05" },
  { "id": 3, "role": "USER", "content": "Peki ikinci not ne anlatılmış?", "createdDate": "2025-06-19T03:01:00" }
]
```
- Returns all messages of a conversation, ordered by `createdDate ASC`
- Only accessible by the conversation owner (validated via `ConversationRepository.existsByIdAndUserId()`)
- Throws `SecurityException` (`403 Forbidden`) if not owned by the current user

#### DELETE `/api/chat/conversations/{id}`
```json
// Success (204 No Content) - empty body
// Error (403)
{ "error": "Oturum bulunamadı veya yetkisiz erişim!", "status": 403, "path": "/api/chat/conversations/99" }
```
- Deletes a conversation (and its messages via `orphanRemoval = true`)
- Only the conversation owner can delete it

---

## 7. VALIDATION RULES

| DTO                  | Field     | Rules                                |
| -------------------- | --------- | ------------------------------------ |
| **UserRequest**      | name      | @NotBlank, max 50                    |
|                      | surName   | @NotBlank, max 50                    |
|                      | eMail     | @NotBlank, @Email, max 100           |
|                      | password  | @NotBlank, min 6, max 100            |
| **UserUpdateRequest**| password  | @NotBlank, min 6, max 100            |
| **PageRequest**      | title     | @NotBlank, max 100                   |
|                      | content   | @NotBlank, max 10000                 |
| **GroupRequest**     | name      | @NotBlank                            |
|                      | password  | @NotBlank                            |
| **GroupPasswordUpdateRequest** | password | @NotBlank, min 4, max 100     |
| **JoinRequest**      | groupName | @NotBlank                            |
|                      | password  | @NotBlank                            |
| **ChatRequest**      | message   | @NotBlank                            |

---

## 8. EXCEPTION HANDLING

Handled by `GlobalExceptionHandler.java` (a `@ControllerAdvice` class):

| Exception                        | HTTP Status | Response Format                                                                 |
| -------------------------------- | ----------- | ------------------------------------------------------------------------------- |
| AuthenticationException          | 401         | `{ "error": "<message>", "status": 401, "path": "..." }`                        |
| AccessDeniedException            | 403         | `{ "error": "Access Denied", "status": 403, "path": "..." }` (`@PreAuthorize`)  |
| SecurityException                | 403         | `{ "error": "<message>", "status": 403, "path": "..." }` (`ChatService` / auth) |
| ResourceNotFoundException        | 404         | `{ "error": "<message>", "status": 404, "path": "..." }`                        |
| MethodArgumentNotValidException  | 400         | `{ "error": "<summary>", "validationErrors": { "<field>": "<msg>" }, "status": 400, "path": "..." }` |
| IllegalArgumentException         | 400         | `{ "error": "<message>", "status": 400, "path": "..." }`                        |
| RuntimeException (business rule) | 400         | `{ "error": "<message>", "status": 400, "path": "..." }`                        |
| Exception (generic)              | 500         | `{ "error": "Internal Server Error", "status": 500, "path": "..." }`            |
| Missing/invalid JWT filter block | 401/403     | Handled by Spring Security filter chain before reaching controllers             |

---

## 9. SWAGGER / OPENAPI

- **URL:** `http://localhost:8081/swagger-ui.html`
- **JSON Spec:** `http://localhost:8081/v3/api-docs`
- **Config file:** `OpenApiConfig.java`
- **Auth method:** Bearer JWT (configured via SecurityScheme in OpenApiConfig)
- **Security:** Swagger endpoints are `permitAll()` in SecurityConfig

### How to test with Swagger:
1. Register a user via `/api/auth/register`
2. Login via `/api/auth/login` → copy the token (raw string)
3. Click "Authorize" button in Swagger UI → paste token
4. Test any protected endpoint

---

## 10. CORS

- **Controllers:** CORS is enabled on all controllers via `@CrossOrigin` or `@CrossOrigin(origins = "*")`
- This allows frontend applications on different origins to access the API.

---

## 11. DEPLOYMENT

### Docker (Multi-stage build)
```dockerfile
# Build stage: maven:3.9-eclipse-temurin-21
# Runtime stage: eclipse-temurin:21-jre
# Final artifact: /app/app.jar (from target/app.jar)
```

### Production (Render)
- Deployed on Render.com with PostgreSQL
- Environment variables:
  - Database: `DB_URL`, `DB_USERNAME`, `DB_PASSWORD`, `DB_DIALECT` (`org.hibernate.dialect.PostgreSQLDialect`)
  - Server & Auth: `PORT`, `JWT_SECRET`
  - Supabase S3: `Supabase_Storage_Endpoint`, `Supabase_Storage_Region`, `Supabase_Storage_Access_Key`, `Supabase_Storage_Secret_Key`, `Supabase_Storage_Bucket_Name`
  - AI: `GOOGLE_GENAI_API_KEY`
- Automatic deploy from GitHub on push

### Local Configuration & Run
Secrets are never committed to `application.properties`. Locally, provide `DB_PASSWORD`, `JWT_SECRET`, `Supabase_Storage_*`, and `GOOGLE_GENAI_API_KEY` in git-ignored `src/main/resources/application-local.properties` or `.env`.

```bash
# Windows
.\mvnw.cmd spring-boot:run

# Linux/macOS
./mvnw spring-boot:run
```

### Build & Package
```bash
.\mvnw.cmd clean package -DskipTests
# Output: target/app.jar
```

### Test
```bash
.\mvnw.cmd test
```

---

## 12. KEY BUSINESS LOGIC NOTES

### User Registration
- Password is BCrypt-hashed before saving to DB
- Duplicate check: `userRepository.existsByEMail()`
- If user exists with the same email → throws `"This User Already Existed."` (400)

### Login
- Finds user by email → throws `ResourceNotFoundException("User not found")` (404) if missing
- Verifies password with BCrypt `passwordEncoder.matches()`
- If password matches → generates JWT token (5-hour expiry) with email as subject
- Returns token as **raw string** (not JSON object!)

### Get Profile
- `GET /api/auth/me` (JWT required) returns the current authenticated user's profile (`id`, `name`, `surName`, `eMail`)
- Uses `securityContextUtil.getAuthenticatedUser()` to retrieve user from security context

### Password Update
- `PUT /api/auth/update` (JWT required) — only password can be updated (`name`, `surName`, `eMail` cannot be changed)
- Retrieves current email via `securityContextUtil.getAuthenticatedUserEMail()`
- Uses `@Modifying @Query` in `UserRepository.updatePasswordByEmail()` for direct DB update
- Password is BCrypt-hashed before persistence

### Page Ownership & Security
- Enforced declaratively via `@PreAuthorize("@appSecurity.isPageOwner(#pageId, authentication.name)")`
- Users can only update, delete, add/remove from a group, or upload/delete attachments on **their own** pages
- Adding a page to a group additionally enforces `@appSecurity.isGroupMember(#groupId, authentication.name)`
- Deleting a page deletes all its files from Supabase S3 before deleting the DB entity

### Page Access for Chat & RAG
- `ChatService` uses `PageRepository.findAllAuthorizedWithAttachments()` (single `JOIN FETCH` query) which allows manual page access if:
  - The user owns the page (`p.user.id = :userId`), OR
  - The user is a member of **any** group the page is shared with (`p.groups` → `g.members`)
- Only pages passing this check are stored in `conversation_pages` (`conversation.setPages(authorizedPages)`)
- Automatic `pgvector` RAG search (`DocumentChunkRepository.searchSimilarAuthorizedChunks`) enforces the exact same tenant filter in SQL (`dc.user_id = :userId` OR `EXISTS (SELECT 1 FROM group_pages gp JOIN group_members gm ...)`).

### Group Membership & Security
- When creating a group, the creator is set as both `group.setOwner(creator)` (`owner_id`) and the first member
- Group passwords are BCrypt-hashed
- Only the **group owner** (`@PreAuthorize("@appSecurity.isGroupOwner(#groupId, authentication.name)")`) can reset/update the group password via `PUT /api/groups/{id}/password` (no old password required; existing members remain in the group)
- Group details/pages can only be viewed by **members** of the group (`@PreAuthorize("@appSecurity.isGroupMember(#groupId, authentication.name)")`)
- To join a group, user must provide the correct group **name** AND **password** (via `JoinRequest` with `groupName` + `password`)
- Updating a page via `PUT /api/groups/{id}/pages/{pageId}` requires **both** group membership AND page ownership (`@PreAuthorize("@appSecurity.isGroupMember(#groupId, authentication.name) and @appSecurity.isPageOwner(#pageId, authentication.name)")`), plus `pageRepository.findByIdAndGroupsId(pageId, groupId)` verification that the page belongs to that group. Other group members have read-only access to the group's pages.
- Users can leave a group via `DELETE /api/groups/{id}` which:
  - Verifies membership via `@PreAuthorize`
  - Removes the user from the group's members list and removes the group from the user's groups list (bidirectional relationship maintenance)
  - Saves the group

### Page ↔ Group Relationship (Many-to-Many)
- A page can belong to **0, 1, or multiple groups simultaneously** via the `group_pages(page_id, group_id)` join table (`PageResponse.groupIds: List<Long>`)
- Adding to a group (`PUT /api/pages/{pageId}/add-to-group/{groupId}`): adds `group` to `page.getGroups()` and `page` to `group.getPages()` without removing existing group shares
- Removing from a specific group (`PUT /api/pages/{pageId}/remove-from-group/{groupId}`): removes only that group from `page.getGroups()` while keeping other group shares intact
- Removing from all groups (`PUT /api/pages/{pageId}/remove-from-group`): clears all group associations for that page

### Auditing
- `@EnableJpaAuditing` in main application class
- `@EntityListeners(AuditingEntityListener.class)` on `Page` and `Attachment` entities
- `@CreatedDate` on `createdDate` / `createdTime` fields (auto-set on creation)
- `@LastModifiedDate` on `lastUpdateDate` field (auto-set on update)

### Data Flow for Creating a Page
1. Controller receives `PageRequest` (`title` + `content`)
2. Service resolves authenticated user via `securityContextUtil.getAuthenticatedUser()`
3. Service creates `new Page(dto.getTitle(), dto.getContent())` and calls `page.setUser(u)`
4. Saves via `pageRepository.save(page)` and publishes `PageIndexEvent(page.getId(), UPSERT)` so `RagIndexingService` chunks and embeds the note asynchronously after commit

### AI Chat Data Flow (Multi-Turn + pgvector RAG)
1. Controller receives `ChatRequest` (`message` + optional `pageIds` + optional `conversationId`)
2. `ChatService` retrieves authenticated user via `securityContextUtil.getAuthenticatedUser()`
3. If `conversationId` is null → creates and saves new `Conversation` (title = first 30 chars of user message). If provided → validates ownership via `findByIdAndUserId()`
4. Deduplicates `pageIds` (`LinkedHashSet`) and fetches all authorized pages + attachments in one query via `findAllAuthorizedWithAttachments()`
5. Persists `conversation.setPages(authorizedPages)` and builds `List<SelectedNoteContext>`
6. Calls `ragRetrievalService.retrieveRelevantChunks(u.getId(), userMessage, uniquePageIds)` (runs automatically when `pageIds` is empty, or alongside manual selection if `combine-with-manual=true`)
7. Loads the **most recent 20 chat messages** via `ChatMessageRepository.findByConversationIdOrderByCreatedDateDescIdDesc(..., PageRequest.of(0, 20))` and reverses them into chronological order
8. Calls `IAiService.generateResponse(new ChatContext(userMessage, selectedNotes, retrievedChunks, history))`
9. `GeminiServiceImpl` builds a direct `SystemMessage` (with character budgets `20k`/`10k`/`60k` and anti-hallucination rules), appends history (`UserMessage` / `AssistantMessage`) and current `UserMessage` (with multimodal `Media` attachments and inline plain-text attachments), then calls Google Gemini 2.5 Flash via `chatModel.call()`
10. Saves user's message and AI response as `ChatMessage` records (roles `USER`/`ASSISTANT`) and returns `ChatResponse(conversation.getId(), aiResponse)`

### Conversation Management
- **Create:** Automatically created when `conversationId` is null on `POST /api/chat`. Title derived from first 30 chars of the message.
- **List:** `GET /api/chat/conversations` → `ConversationSummaryResponse` list (id, title, createdDate), ordered newest first.
- **Read:** `GET /api/chat/conversations/{id}` → `ChatMessageResponse` list (id, role, content, createdDate), ensures ownership via `findByIdAndUserId`.
- **Delete:** `DELETE /api/chat/conversations/{id}` → 204 No Content. Messages auto-deleted via `orphanRemoval = true`.
- **Security:** All conversation operations verify the conversation belongs to the authenticated user.

---

## 13. MAPPER ARCHITECTURE

```java
// Generic interface
interface IMapper<Response, Entity> {
    Response toResponse(Entity e);
}
```

Each mapper implements this interface. Additional methods exist per mapper:

| Mapper               | Methods                                                                 |
| -------------------- | ----------------------------------------------------------------------- |
| **UserMapper**       | `toResponse(User)`, `toRequest(User)`, `toResponseList(List<User>)`, `toEntity(UserRequest)` |
| **PageMapper**       | `toResponse(Page)`, `toResponseList(List<Page>)`, `toEntity(PageRequest)`, `updateEntityWithResponse(Page, PageRequest)` |
| **GroupMapper**      | `toResponse(Group)`, `toResponseList(List<Group>)`, `toEntity(GroupRequest)` (uses UserMapper and PageMapper internally) |
| **AttachmentMapper** | `toResponse(Attachment)`, `toResponseList(List<Attachment>)`            |

Key note about `PageMapper.updateEntityWithResponse()`:
- Only updates `content`, `title`, and `lastUpdateDate`
- Used in both `PageService.updatePage()` and `GroupService.updatePageOfGroup()`

---

## 14. IMPORTANT CODE SNIPPETS

### How to get current authenticated user or email in any service (`SecurityContextUtil`):
```java
// AuthenticationElements/SecurityContextUtil.java
User currentUser = securityContextUtil.getAuthenticatedUser();
String currentEmail = securityContextUtil.getAuthenticatedUserEMail();
```

### How declarative ownership & group membership checks work (`AppSecurity` + `@PreAuthorize`):
```java
// Bussiness/AppSecurity.java (@Component("appSecurity"))
public boolean isPageOwner(Long pageId, String userEMail) {
    if (pageId == null || userEMail == null) return false;
    return pageRepository.existsByIdAndUserEMail(pageId, userEMail);
}

public boolean isGroupMember(Long groupId, String userEMail) {
    if (groupId == null || userEMail == null) return false;
    return groupRepository.existsByIdAndMembersEMail(groupId, userEMail);
}

public boolean isGroupOwner(Long groupId, String userEMail) {
    if (groupId == null || userEMail == null) return false;
    return groupRepository.existsByIdAndOwnerEMail(groupId, userEMail);
}

// Example usage in GroupService.java:
@PreAuthorize("@appSecurity.isGroupMember(#groupId, authentication.name) and @appSecurity.isPageOwner(#pageId, authentication.name)")
@Transactional
public void updatePageOfGroup(Long groupId, Long pageId, PageRequest pageReq) {
    Page originPage = pageRepository.findByIdAndGroupsId(pageId, groupId)
        .orElseThrow(() -> new ResourceNotFoundException("Page not found!       "));
    pageMapper.updateEntityWithResponse(originPage, pageReq);
    pageRepository.save(originPage);
    eventPublisher.publishEvent(new PageIndexEvent(originPage.getId(), PageIndexEvent.Action.UPSERT));
}
```

### How JWT is generated:
```java
// JWTUtil.java
return Jwts.builder()
    .subject(eMail)
    .issuedAt(new Date())
    .expiration(new Date(System.currentTimeMillis() + 1000 * 60 * 60 * 5)) // 5 hours
    .signWith(secretKey)
    .compact();
```

### How JWT is validated:
```java
// JWTFilter.java
if (jwtUtil.validateToken(jwt, eMail)) {
    UsernamePasswordAuthenticationToken authToken = new UsernamePasswordAuthenticationToken(
        eMail, null, new ArrayList<>()
    );
    authToken.setDetails(new WebAuthenticationDetailsSource().buildDetails(request));
    SecurityContextHolder.getContext().setAuthentication(authToken);
}
```

### How password is updated directly in DB:
```java
// UserRepository.java
@Modifying(clearAutomatically = true, flushAutomatically = true)
@Query("UPDATE User u SET u.password = :password WHERE u.eMail = :eMail")
void updatePasswordByEmail(@Param("eMail") String eMail, @Param("password") String password);
```

### How AI chat works with manual page context & pgvector RAG (multi-turn):
```java
// ChatService.java
@Transactional
public ChatResponse handleChatWithContext(String userMessage, List<Long> pageIds, Long conversationId) {
    User u = securityContextUtil.getAuthenticatedUser();
    Conversation conversation = (conversationId != null)
        ? conversationRepository.findByIdAndUserId(conversationId, u.getId())
            .orElseThrow(() -> new SecurityException("Geçersiz oturum veya yetkisiz erişim! ID: " + conversationId))
        : conversationRepository.save(new Conversation(u,
            userMessage.length() > 30 ? userMessage.substring(0, 30) + "..." : userMessage));

    LinkedHashSet<Long> uniquePageIds = new LinkedHashSet<>();
    if (pageIds != null) pageIds.stream().filter(Objects::nonNull).forEach(uniquePageIds::add);

    List<Page> authorizedPages = new ArrayList<>();
    List<SelectedNoteContext> selectedNotes = new ArrayList<>();
    if (!uniquePageIds.isEmpty()) {
        Map<Long, Page> pageById = pageRepository.findAllAuthorizedWithAttachments(uniquePageIds, u.getId())
            .stream().collect(Collectors.toMap(Page::getId, p -> p));
        for (Long pageId : uniquePageIds) {
            Page page = pageById.get(pageId);
            if (page == null) throw new SecurityException("Not bulunamadı veya yetkisiz erişim! Id: " + pageId);
            authorizedPages.add(page);
            List<SelectedNoteContext.AttachmentItem> attachments = page.getAttachments().stream()
                .map(a -> new SelectedNoteContext.AttachmentItem(a.getFileName(), a.getFileUrl(), a.getFileType()))
                .toList();
            selectedNotes.add(new SelectedNoteContext(page.getId(), page.getTitle(), page.getContent(), attachments));
        }
    }
    conversation.setPages(authorizedPages);

    List<RetrievedChunk> retrievedChunks = ragRetrievalService.retrieveRelevantChunks(
        u.getId(), userMessage, uniquePageIds);

    // Fetch most recent 20 messages and reverse into chronological order
    List<ChatMessage> history = new ArrayList<>(chatMessageRepository
        .findByConversationIdOrderByCreatedDateDescIdDesc(conversation.getId(), PageRequest.of(0, 20)));
    Collections.reverse(history);

    String aiResponse = aiService.generateResponse(
        new ChatContext(userMessage, selectedNotes, retrievedChunks, history));

    chatMessageRepository.save(new ChatMessage(Role.USER, userMessage, conversation));
    chatMessageRepository.save(new ChatMessage(Role.ASSISTANT, aiResponse, conversation));
    return new ChatResponse(conversation.getId(), aiResponse);
}
```

### How Gemini generates AI responses:
```java
// GeminiServiceImpl.java
List<Message> messages = new ArrayList<>();
messages.add(new SystemMessage(SYSTEM_INSTRUCTION + "\nBağlam:\n" + contextBuilder));

for (ChatMessage chatMessage : chatContext.history()) {
    if (chatMessage.getRole() == Role.USER) {
        messages.add(new UserMessage(chatMessage.getContent()));
    } else if (chatMessage.getRole() == Role.ASSISTANT) {
        messages.add(new AssistantMessage(chatMessage.getContent()));
    }
}

UserMessage currentUserMessage = UserMessage.builder()
    .text(chatContext.userMessage())
    .media(mediaList)
    .build();
messages.add(currentUserMessage);

Prompt prompt = new Prompt(messages);
return chatModel.call(prompt).getResult().getOutput().getText();
```

### Page repository queries for chat access (Many-to-Many groups + JOIN FETCH):
```java
// PageRepository.java
@Query("SELECT DISTINCT p FROM Page p "
        + "LEFT JOIN FETCH p.attachments "
        + "LEFT JOIN p.groups g "
        + "LEFT JOIN g.members m "
        + "WHERE p.id IN :pageIds AND (p.user.id = :userId OR m.id = :userId)")
List<Page> findAllAuthorizedWithAttachments(@Param("pageIds") Collection<Long> pageIds, @Param("userId") Long userId);
```

---

## 15. RESPONSE FORMATS SUMMARY

### Success Responses
- **Simple message:** `{ "message": "...Turkish text..." }`
- **Single object:** Direct JSON object (e.g., UserResponse, GroupResponse)
- **List:** JSON array of objects
- **Login:** **Raw string** (the JWT token itself, NOT wrapped in JSON!)
- **Chat:** `{ "conversationId": 1, "response": "...AI generated text..." }`
- **Conversation list:** JSON array of `ConversationSummaryResponse` objects (`id`, `title`, `createdDate`)
- **Conversation messages:** JSON array of `ChatMessageResponse` objects (`id`, `role`, `content`, `createdDate`)

### Error Responses
All errors handled by `GlobalExceptionHandler` follow this JSON pattern (status can be `400`, `401`, `403`, `404`, or `500`; `@Valid` errors also include a `validationErrors` field map):
```json
{
  "error": "Error message text",
  "status": 400,
  "path": "/api/endpoint/path"
}
```

### Common Messages (Turkish & English)
- "Kullanıcı oluşturuldu." → User created successfully (200)
- "Kullanıcı güncelleme başarılı." → User update successful (200)
- "Not oluşturma başarılı." → Note created successfully (200)
- "Not başarıyla gruba dahil edildi." → Note successfully added to group (200)
- "Not belirtilen gruptan çıkarıldı." → Note removed from specific group (200)
- "Not tüm gruplardan çıkarıldı." → Note removed from all groups (200)
- "Silme işlemi başarılı." → Deletion successful (200)
- "Grup Olusturma Basarılı!" → Group creation successful (200)
- "Gruba Katılım Basarılı!" → Successfully joined group (200)
- "Ayrılma işlemi başarılı." → Left/quit group successfully (200)
- "Grup şifresi başarıyla güncellendi." → Group password reset/updated by group owner (200)
- "This User Already Existed." → Duplicate email on registration (400)
- "Hatalı şifre ya da e-posta!" → Wrong password on login (400)
- "User not found" → User not found (404)
- "Grup ismi kullanılmış!" → Group name already taken (400)
- "Grup Bulunamadı!" → Group not found (400)
- "KULLANICI ZATEN GRUBA UYE!" → User already a member (400)
- "YANLIS SIFRE GIRDINIZ!" → Wrong group password (400)
- "Page doesn't have a group" → Page not associated with any group (400)
- "Bu dosya belirtilen nota ait değil!" → Attachment does not belong to specified page (400)
- "Access Denied" → Failed `@PreAuthorize` ownership or group membership check (403)
- "User not authenticated!" → Missing or anonymous authentication context (403)
- "Not bulunamadı veya yetkisiz erişim! Id: ..." → Page not found or unauthorized in ChatService (403)
- "Geçersiz oturum veya yetkisiz erişim! ID: ..." → Invalid conversation or unauthorized access in ChatService (403)
- "Oturum bulunamadı veya yetkisiz erişim!" → Conversation not found or unauthorized access in ChatService (403)

---

## 16. APPLICATION PROPERTIES REFERENCE

Shared base (`application.properties`), with profile overrides in `application-dev.properties` (default: SQL/DEBUG/TRACE logs enabled) and `application-prod.properties` (`SPRING_PROFILES_ACTIVE=prod`: SQL/TRACE logs disabled):

```properties
spring.application.name=NoteP
spring.profiles.active=${SPRING_PROFILES_ACTIVE:dev}
spring.config.import=optional:file:.env[.properties],optional:classpath:application-local.properties

# 1. Database (Smart Switch: Render DB_URL → PostgreSQL, otherwise local default)
spring.datasource.url=${DB_URL:jdbc:mysql://localhost:3306/notep_db?createDatabaseIfNotExist=true}
spring.datasource.username=${DB_USERNAME:root}
spring.datasource.password=${DB_PASSWORD:}
spring.datasource.driver-class-name=

# 2. JPA / Hibernate
spring.jpa.database-platform=${DB_DIALECT:org.hibernate.dialect.MySQLDialect}

# 3. Server Port
server.port=${PORT:8081}

# 4. JWT
jwt.secretSTR=${JWT_SECRET}

# 5. Supabase Storage (S3 API)
supabase.s3.endpoint=${Supabase_Storage_Endpoint}
supabase.s3.region=${Supabase_Storage_Region:eu-central-1}
supabase.s3.access-key=${Supabase_Storage_Access_Key}
supabase.s3.secret-key=${Supabase_Storage_Secret_Key}
supabase.s3.bucket-name=${Supabase_Storage_Bucket_Name:notep-attachments}

# 6. File Upload Limits
spring.servlet.multipart.max-file-size=10MB
spring.servlet.multipart.max-request-size=15MB

# 7. Spring AI - Google Gemini (Chat + Embedding)
spring.ai.google.genai.api-key=${GOOGLE_GENAI_API_KEY:}
spring.ai.google.genai.chat.options.model=gemini-2.5-flash
spring.ai.google.genai.embedding.api-key=${GOOGLE_GENAI_API_KEY:}
spring.ai.google.genai.embedding.text.options.model=${GEMINI_EMBEDDING_MODEL:gemini-embedding-001}
spring.ai.google.genai.embedding.text.options.dimensions=${RAG_EMBEDDING_DIM:768}

# 8. RAG (pgvector) Settings
notep.rag.enabled=${RAG_ENABLED:true}
notep.rag.embedding-dimension=${RAG_EMBEDDING_DIM:768}
notep.rag.chunk-size=${RAG_CHUNK_SIZE:1200}
notep.rag.chunk-overlap=${RAG_CHUNK_OVERLAP:180}
notep.rag.top-k=${RAG_TOP_K:5}
notep.rag.similarity-threshold=${RAG_SIMILARITY_THRESHOLD:0.45}
notep.rag.backfill-on-startup=${RAG_BACKFILL_ON_STARTUP:true}
notep.rag.combine-with-manual=${RAG_COMBINE_WITH_MANUAL:false}
```

---

## 17. TO-DO LIST
- [x] Implement many-to-many relationship between Page and Group (`group_pages` join table, `PageResponse.groupIds`, `remove-from-group/{groupId}`)
- [x] Add `Group.owner` (`owner_id`), owner password reset (`PUT /api/groups/{id}/password`), and `User.conversations` cascade delete integrity
- [x] Fix duplicate variable names (name, email) in repository operations
- [ ] When user profile info is updated, pages and group components belonging to that user should also be updated (currently only password update is allowed)
- [x] Security issue: If a user is a group member, they can modify any page by guessing the page ID, regardless of group association *(Fixed via `@PreAuthorize` ownership + membership check and `findByIdAndGroupsId`)*
- *See [`PROJE_ANALIZ_VE_YAPILACAKLAR.md`](./PROJE_ANALIZ_VE_YAPILACAKLAR.md) and [`RAG_PLAN.md`](./RAG_PLAN.md) for the complete architectural roadmap.*

---

## 18. FRONTEND INTEGRATION NOTES

For a frontend developer building against this API:

1. **Base URL (local):** `http://localhost:8081`
2. **Always use `Content-Type: application/json` header** (except multipart file uploads)
3. **Login flow:** `POST /api/auth/login` → response is a **raw string** (the JWT), store it as-is
4. **Auth header:** `Authorization: Bearer <token>` for all protected endpoints (including `/api/auth/me` and `/api/auth/update`)
5. **Login response is NOT JSON** - it's the token plain text. Parse accordingly.
6. **Swagger UI:** Available at `/swagger-ui.html` for testing
7. **CORS:** Enabled (`@CrossOrigin`) on all controllers + Spring Security filter chain
8. **Error handling:** All errors return `{ "error", "status", "path" }` JSON:
   - `400` → Business rule violations (`RuntimeException`, `IllegalArgumentException`)
   - `401` → Authentication failures (`AuthenticationException`)
   - `403` → Unauthorized ownership/membership (`@PreAuthorize` `AccessDeniedException`, `SecurityException`)
   - `404` → Missing entities (`ResourceNotFoundException`)
   - `500` → Unexpected server errors
9. **Validation errors:** Returned as HTTP `400` with `{ "error": "<summary>", "validationErrors": { "<field>": "<message>" }, "status": 400, "path": "..." }`
10. **Join group flow:** `POST /api/groups/join` with body `{ "groupName": "...", "password": "..." }` (NOT `/join/{id}`)
11. **AI Chat flow (new conversation):** `POST /api/chat` with body `{ "message": "...", "pageIds": [1, 2] }` (`pageIds` is optional) → response is `{ "conversationId": 1, "response": "..." }`. Store the `conversationId`.
12. **AI Chat flow (continue conversation):** `POST /api/chat` with body `{ "message": "...", "pageIds": [1, 2], "conversationId": 1 }` → response is `{ "conversationId": 1, "response": "..." }`
13. **Conversation management:** `GET /api/chat/conversations` (list all conversations), `GET /api/chat/conversations/{id}` (get message history), `DELETE /api/chat/conversations/{id}` (delete conversation). All require JWT and only the owner can access their conversations.
14. **File uploads:** `POST /api/pages/{pageId}/attachments` with `Content-Type: multipart/form-data`, field name: `file`. Max 10MB per file, 15MB per request. Files stored in Supabase S3.

---

*Document generated for LLM consumption - contains complete project architecture, all endpoints, business logic, security details, and integration notes.*