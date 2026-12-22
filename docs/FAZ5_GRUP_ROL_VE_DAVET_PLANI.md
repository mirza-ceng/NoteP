# NoteP – Faz 5 Planı: Grup Rol/Yetki Sistemi (RBAC), Moderasyon, Not Kopyalama (Fork) ve QR Davet

> **Durum:** ✅ Tamamlandı *(Faz 5.1–5.5 `AddFileStorage` branch'inde kodlandı, **42/42** birim testiyle doğrulandı ve tüm canlı dokümanlarla senkronize edildi. Ek olarak Fork aşamasında **Yöntem A — Referans Sayımlı S3 Dosya Paylaşımı** uygulandı.)*
> **Ön Koşul:** Faz 1–4 (`AddFileStorage` branch'i) tamamlanmış ve `Page ↔ Group` `N:M` (`group_pages`) yapısı kurulmuştur.
> **Temel İlke:** Mevcut **K6 kuralı** (*"Grup içi salt-okunur paylaşım; başkasının notu düzenlenemez veya silinemez"*) kesinlikle korunur.

---

## 1. Güncelleme Paketinin Kapsamı (4 Ana Modül)

1. **Grup Üyelik Rol Sistemi (`GroupMember` & `GroupRole`):**
   - Mevcut saf `@ManyToMany` `group_members` tablosu gerçek bir JPA Entity'sine (`GroupMember`) dönüştürülür.
   - 4 rol tanımlanır: `OWNER`, `ADMIN`, `MEMBER`, `VIEWER`.
   - **Seçenek A (Kurucu Ayrılma Kuralı):** `OWNER`, sahipliği başka bir üyeye devretmeden (`transfer-ownership`) gruptan ayrılamaz. Grupta tek üye kendisiyse grubu silebilir (`DELETE /api/groups/{id}/delete` veya `leave` akışında açık kontrol).
2. **Grup İçi Moderasyon (K6 Korunarak):**
   - `OWNER` ve `ADMIN`, gruptaki uygunsuz veya alakasız bir notu **gruptan çıkarabilir** (`DELETE /api/groups/{id}/pages/{pageId}`).
   - Bu işlem yalnızca `group_pages` paylaşım bağını koparır; not sahibinin kişisel notu ve dosyaları kesinlikle silinmez/değişmez.
3. **"Kendi Notlarıma Kopyala" (Fork / Duplicate):**
   - Gruptaki herhangi bir üye (`OWNER`, `ADMIN`, `MEMBER`, `VIEWER`), grupta paylaşılan bir notu tek tıkla kendi hesabına yeni bir kişisel not olarak kopyalayabilir (`POST /api/groups/{id}/pages/{pageId}/copy`).
   - Kopyalanan not artık kullanıcının kendi mülkiyetindedir; üzerinde özgürce düzenleme yapılabilir, çakışma veya başka grupları etkileme riski yoktur.
4. **QR / Süreli Davet Linki (`GroupInvite`):**
   - QR kod içine asla grup şifresi veya ham `groupId` konulmaz; backend süreli (`expiresAt`) ve opsiyonel kullanım limitli (`maxUses`) rastgele `inviteToken` üretir.
   - Frontend/Flutter bu token'ı QR koda çevirir; okutan kullanıcı `POST /api/groups/join-by-invite` ile gruba katılır.
   - `OWNER`, `ADMIN` ve `MEMBER` davet üretebilir (`VIEWER` üretemez). Davet oluşturulurken katılan kişinin alacağı başlangıç rolü (`MEMBER` veya `VIEWER`, varsayılan `MEMBER`) seçilebilir; davetleri listeleme ve iptal etme yetkisi `OWNER`/`ADMIN`'e (ek olarak kendi ürettiği daveti iptal etme opsiyonuyla) aittir.

---

## 2. Kesinleştirilmiş Rol & Yetki Matrisi

| Yetki / Aksiyon | `OWNER` (Kurucu) | `ADMIN` (Yönetici) | `MEMBER` (Üye) | `VIEWER` (İzleyici) |
| --- | :---: | :---: | :---: | :---: |
| Gruptaki notları ve üyeleri görüntüleme | ✅ | ✅ | ✅ | ✅ |
| Gruptaki notları AI Chat / RAG bağlamında sorma | ✅ | ✅ | ✅ | ✅ |
| Gruptaki bir notu kendi notlarına kopyalama (**Fork**) | ✅ | ✅ | ✅ | ✅ |
| Kendi notunu gruba paylaşma (`add-to-group`) | ✅ | ✅ | ✅ | ❌ |
| Kendi notunu gruptan çıkarma / kendi notunu düzenleme | ✅ | ✅ | ✅ | ❌ *(not paylaşamaz)* |
| **Başkasının notunu düzenleme / silme (K6)** | ❌ | ❌ | ❌ | ❌ |
| **Başkasının notunu gruptan çıkarma (Moderasyon)** | ✅ | ✅ | ❌ | ❌ |
| QR / Davet token'ı üretme (`MEMBER`/`VIEWER` rolüyle) | ✅ | ✅ | ✅ | ❌ |
| Aktif davetleri listeleme / iptal etme | ✅ | ✅ | ❌ | ❌ |
| Üye atma (Kick) | ✅ *(ADMIN, MEMBER, VIEWER)* | ✅ *(sadece MEMBER, VIEWER)* | ❌ | ❌ |
| Üye rolü değiştirme (`ADMIN` / `MEMBER` / `VIEWER`) | ✅ | ❌ | ❌ | ❌ |
| Grup kuruculuğunu devretme (`transfer-ownership`) | ✅ | ❌ | ❌ | ❌ |
| Grup şifresini sıfırlama / güncelleme | ✅ | ❌ | ❌ | ❌ |
| Grubu tamamen silme | ✅ | ❌ | ❌ | ❌ |
| Gruptan ayrılma (`leave`) | ⚠️ *(Sadece devir sonrası)* | ✅ | ✅ | ✅ |

> **Not (QR Davet Güvenliği):** `OWNER`, `ADMIN` ve `MEMBER` süreli QR/davet kodu üretebilir; `VIEWER` üretemez. Davet ile katılan kullanıcıya asla `OWNER` veya `ADMIN` rolü verilemez (yalnızca `MEMBER` veya `VIEWER`). Tüm aktif davetleri görüntüleme ve iptal etme yetkisi `OWNER` ve `ADMIN`'dedir.

---

## 3. Veri Modeli Değişiklikleri

### 3.1 Yeni Enum: `GroupRole` (`Entities/GroupRole.java`)
```java
public enum GroupRole {
    OWNER,
    ADMIN,
    MEMBER,
    VIEWER
}
```

### 3.2 Yeni Entity: `GroupMember` (`Entities/GroupMember.java`)
Mevcut `group_members` tablosunun yerini alır (aynı tablo adı korunur):
```text
group_members
├── id         (PK, BIGSERIAL / AUTO_INCREMENT)
├── group_id   (FK → app_group.group_id, NOT NULL)
├── user_id    (FK → app_user.user_id, NOT NULL)
├── role       (VARCHAR(20), NOT NULL, default 'MEMBER')
└── joined_at  (TIMESTAMP, @CreationTimestamp)
UNIQUE CONSTRAINT: (group_id, user_id)
```

- **Mevcut Verilerle Uyumluluk:**
  - `Group.owner` alanı (`owner_id`) geriye dönük uyumluluk için tutulabilir veya `GroupMember(role = OWNER)` ile senkronize kalır (`GroupResponse.ownerId` ve `ownerName` kırılmaz).
  - Mevcut `group_members` satırları için uygulama açılışında / migration aşamasında: `group.owner_id == user_id` olanlara `OWNER`, diğerlerine `MEMBER` rolü atanır.
  - `PageRepository` JPQL sorgularındaki `LEFT JOIN g.members m` ifadeleri `LEFT JOIN g.memberships gm WHERE gm.user.id = :userId` şeklinde güncellenir.
  - `DocumentChunkRepository` SQL sorgusu `group_members (group_id, user_id)` kolon adlarını kullandığı için **RAG SQL sorgusu bozulmadan çalışmaya devam eder!**

### 3.3 Yeni Entity: `GroupInvite` (`Entities/GroupInvite.java`)
```text
group_invite
├── id           (PK)
├── token        (VARCHAR(64), UNIQUE, NOT NULL — rastgele güvenli token)
├── group_id     (FK → app_group.group_id, NOT NULL)
├── created_by   (FK → app_user.user_id, NOT NULL)
├── default_role (VARCHAR(20), NOT NULL — MEMBER veya VIEWER; asla OWNER/ADMIN değil)
├── expires_at   (TIMESTAMP, NOT NULL — ör. varsayılan 24 saat)
├── max_uses     (INT, nullable — null ise sınırsız)
├── used_count   (INT, NOT NULL, default 0)
├── revoked      (BOOLEAN, NOT NULL, default false)
└── created_at   (TIMESTAMP, @CreationTimestamp)
```

---

## 4. `AppSecurity` ve `@PreAuthorize` Güncellemeleri

`Bussiness/AppSecurity.java` içine `GroupMemberRepository` eklenir:
- `isGroupMember(Long groupId, String userEMail)` → `groupMemberRepository.existsByGroupIdAndUserEMail(groupId, userEMail)`
- `isGroupOwner(Long groupId, String userEMail)` → `hasGroupRole(groupId, userEMail, "OWNER")`
- `hasGroupRole(Long groupId, String userEMail, String... roles)` → Kullanıcının o gruptaki rolünün verilen rollerden biri olup olmadığını tek sorguda kontrol eder.
- `canShareToGroup(Long groupId, String userEMail)` → `hasGroupRole(groupId, userEMail, "OWNER", "ADMIN", "MEMBER")` (`VIEWER` not ekleyemez).

---

## 5. Planlanan API Uç Noktaları

### 5.1 Rol, Üye Yönetimi ve Sahiplik Devri (`/api/groups`)
| Method | Endpoint | Yetki | Açıklama |
| --- | --- | --- | --- |
| `PUT` | `/api/groups/{id}/members/{userId}/role` | `OWNER` | Üyenin rolünü değiştirir (`ADMIN`, `MEMBER`, `VIEWER`). `OWNER` rolü bu uçtan verilmez. |
| `DELETE` | `/api/groups/{id}/members/{userId}` | `OWNER` veya `ADMIN` | Üyeyi gruptan atar (`ADMIN` başka bir `ADMIN`'i veya `OWNER`'ı atamaz; kimse kendini bu uçtan atmaz). |
| `PUT` | `/api/groups/{id}/transfer-ownership/{newOwnerUserId}` | `OWNER` | Kuruculuğu hedef grup üyesine devreder; eski kurucu `ADMIN` olur. |
| `DELETE` | `/api/groups/{id}` *(güncelleme)* | Grup Üyesi | Gruptan ayrılır. **Seçenek A:** Kullanıcı `OWNER` ise ve grupta başka üye varsa `400` döner (*"Ayrılmadan önce kuruculuğu başka bir üyeye devretmelisiniz."*). |
| `DELETE` | `/api/groups/{id}/delete` *(opsiyonel)* | `OWNER` | Grubu tamamen siler (`@PreRemove` ile notlar güvende kalır, sadece `group_pages` / `group_members` / `group_invite` temizlenir). |

### 5.2 Moderasyon ve Not Kopyalama (Fork) (`/api/groups`)
| Method | Endpoint | Yetki | Açıklama |
| --- | --- | --- | --- |
| `DELETE` | `/api/groups/{id}/pages/{pageId}` | `OWNER`, `ADMIN` | **Moderasyon:** Başkasının notunu gruptan çıkarır (`group_pages` bağını koparır; not silinmez). |
| `POST` | `/api/groups/{id}/pages/{pageId}/copy` | Tüm grup üyeleri (`VIEWER` dahil) | **Fork / Kopyala:** Gruptaki notun başlık ve içeriğini (opsiyonel olarak ek dosya bağlantıları/referansları not edilerek) giriş yapan kullanıcı adına yeni bir `Page` olarak kaydeder ve `PageResponse` döner; yeni not otomatik RAG'a indekslenir. |

### 5.3 QR / Davet Sistemi (`/api/groups`)
| Method | Endpoint | Yetki | Açıklama |
| --- | --- | --- | --- |
| `POST` | `/api/groups/{id}/invites` | `OWNER`, `ADMIN`, `MEMBER` | Yeni davet token'ı üretir (`{ "defaultRole": "MEMBER", "expiresInMinutes": 60, "maxUses": 20 }`). |
| `GET` | `/api/groups/{id}/invites` | `OWNER`, `ADMIN` | Grubun aktif (süresi dolmamış, iptal edilmemiş) davetlerini listeler. |
| `DELETE` | `/api/groups/{id}/invites/{inviteId}` | `OWNER`, `ADMIN` | Davet/QR kodunu anında iptal eder (`revoked = true`). |
| `POST` | `/api/groups/join-by-invite` | JWT (tüm kullanıcılar) | `{ "token": "..." }` ile süresi/limiti geçerli daveti kullanarak kullanıcıyı `defaultRole` ile gruba ekler. |

---

## 6. DTO Değişiklikleri ve Frontend Etkisi

- **`GroupMemberResponse`** (yeni): `{ id, name, surName, eMail, role, joinedAt }`
- **`GroupResponse`**:
  - `ownerId`, `ownerName` alanları korunur.
  - `members` listesi `List<GroupMemberResponse>` olarak genişletilir (mevcut `id, name, surName, eMail` alanları aynen kalır, sadece `role` ve `joinedAt` eklenir — **geriye dönük uyumlu**).
- **`PageService.addToGroup` Güncellemesi:**
  - `@PreAuthorize("@appSecurity.isPageOwner(#pageId, authentication.name) and @appSecurity.canShareToGroup(#groupId, authentication.name)")` — böylece `VIEWER` rolündeki üye gruba not ekleyemez (`403`).

---

## 7. Adım Adım Uygulama Sırası

1. **Faz 5.1 — RBAC Altyapısı:** `GroupRole`, `GroupMember`, `GroupMemberRepository`, `Group` & `User` ilişki geçişi, `AppSecurity` (`hasGroupRole`, `canShareToGroup`), `PageRepository` JPQL güncellemesi.
2. **Faz 5.2 — Üye & Sahiplik Yönetimi:** Rol değiştirme, üye atma (kick), sahiplik devri (`transfer-ownership`) ve Seçenek A `leaveFromGroup` kuralı.
3. **Faz 5.3 — Moderasyon & Fork:** `DELETE /api/groups/{id}/pages/{pageId}` (moderasyon) ve `POST /api/groups/{id}/pages/{pageId}/copy` (kopyalama + `PageIndexEvent`).
4. **Faz 5.4 — QR / Davet Sistemi:** `GroupInvite`, `GroupInviteRepository`, davet oluşturma/listeleme/iptal ve `join-by-invite`.
5. **Faz 5.5 — Testler & Doküman Senkronizasyonu:** Tüm yeni kurallar için birim testleri (`GroupRoleAndModerationTest`, `GroupInviteTest`) ve canlı kod dokümanlarının (`IS_MANTIGI.md`, `PROJECT_DOCUMENTATION.md`, `project_schema.puml`, `README.md`) güncellenmesi.
