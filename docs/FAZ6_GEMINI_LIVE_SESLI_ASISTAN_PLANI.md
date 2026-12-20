# NoteP – Faz 6 Planı: Gemini 4 Live Gerçek Zamanlı Sesli Asistan (Seçenek B — Hibrit Ephemeral Token)

> **Durum:** Backend ✅ Tamamlandı *(Faz 6.1 & 6.2 `AddFileStorage` branch'inde kodlandı, **51/51** birim testiyle doğrulandı)* | Frontend ⏳ Hazır *(Faz 6.3–6.4 bu sözleşmeyle `NoteP-Web` ajanına verilebilir)*
> **Mimari:** **Seçenek B — Hibrit Ephemeral Token** (`NoteP-Web` tarayıcısı ses akışını doğrudan Google `gemini-4-live` WebSocket'ine bağlar; `GOOGLE_GENAI_API_KEY`, sistem promptu, seçili notlar, `pgvector` RAG araması ve `ChatMessage` veritabanı senkronu **Spring Boot** sunucusunda kalır.)
> **Hedef İstemci:** `NoteP-Web` (Vite + React + TypeScript + TanStack Query, **GitHub Pages** `https://mirza-ceng.github.io/NoteP_Web/` üzerinde statik deploy uyumlu)

---

## 1. Mimari Özet ve Uçtan Uca Veri Akışı

Bu mimaride **ses paketleri (16kHz / 24kHz PCM) Spring Boot sunucusundan geçmez** (sıfır bant genişliği yükü, minimum gecikme); buna karşın **güvenlik, ortak hafıza ve yetkili RAG** %100 backend kontrolündedir:

```mermaid
sequenceDiagram
    participant U as Kullanıcı (Tarayıcı / GitHub Pages)
    participant FE as NoteP-Web (@google/genai v1beta)
    participant BE as NoteP Backend (Spring Boot)
    participant G as Google Gemini 4 Live (WSS)

    U->>FE: "Sesli Konuş" butonuna basar (conversationId, pageIds)
    FE->>BE: POST /api/chat/live/session (Bearer JWT)
    BE->>BE: Yetki kontrolü + Seçili notlar + Son 20 ChatMessage + Sistem Promptu hazırla
    BE->>G: POST /v1beta/auth_tokens (x-goog-api-key + kilitli bidiGenerateContentSetup)
    G-->>BE: Ephemeral Token (uses=1, 60sn bağlantı ömrü)
    BE-->>FE: { conversationId, ephemeralToken, model, initialHistory }

    FE->>G: ai.live.connect(ephemeralToken, model="gemini-4-live")
    FE->>G: sendClientContent(turns=initialHistory, turnComplete=false)
    loop Gerçek Zamanlı Sesli Diyalog
        U->>FE: Mikrofon (16kHz 16-bit mono PCM)
        FE->>G: sendRealtimeInput({ audio })
        opt Model notlarda arama yapmak isterse (Async Tool Call)
            G-->>FE: toolCall: search_notes({ query })
            FE->>BE: POST /api/chat/live/tool/search-notes (Bearer JWT)
            BE->>BE: RagRetrievalService (user_id + group_members yetkili pgvector)
            BE-->>FE: { chunks }
            FE->>G: sendToolResponse({ functionResponses })
        end
        G-->>FE: 24kHz PCM Ses + inputTranscription + outputTranscription
        FE-->>U: Hoparlör Çıktısı + Canlı Altyazı (Barge-in / Söz kesme destekli)
        FE->>BE: POST /api/chat/conversations/{id}/live-turns (Tur bitiminde metin kaydı)
        BE-->>FE: Kaydedilen ChatMessageResponse[]
    end
```

### Neden `bidiGenerateContentSetup` Sunucuda Kilitleniyor?
Google `POST /v1beta/auth_tokens` çağrısında `bidiGenerateContentSetup` alanı sunucu tarafından doldurulduğunda (`fieldMask` boş bırakılarak), Google WebSocket bağlantısında **yalnızca sunucunun kilitlediği modeli (`models/gemini-4-live`), sistem promptunu ("çatlak/samimi not kankası" + seçili notlar) ve `search_notes` aracını** kabul eder. GitHub Pages üzerindeki istemci F12'den modeli veya sistem talimatını değiştiremez.

---

## 2. Ortak API Sözleşmesi (Backend ↔ Frontend Kesin Kontrat)

Tüm uç noktalar mevcut güvenlik politikasına uygun olarak `Authorization: Bearer <jwt>` gerektirir (`401` oturum sonu, `403` yetkisiz erişim, `400` validasyon/iş kuralı hatası).

### 2.1 TypeScript Tipleri (`NoteP-Web` → `src/types/api.ts`)

```typescript
// ===================== LIVE VOICE CHAT (FAZ 6) =====================
export interface LiveSessionRequest {
  conversationId?: number | null; // null/undefined => yeni Conversation açar | sayı => mevcut sohbete devam eder
  pageIds?: number[] | null;      // O an seçili olan not ID'leri (K10 kuralıyla uyumlu)
  voiceName?: string | null;      // Opsiyonel prebuilt ses adı (varsayılan: "Puck")
}

export interface LiveHistoryTurn {
  role: "user" | "model";         // ChatMessage Role.USER -> "user", Role.ASSISTANT -> "model"
  text: string;
}

export interface LiveSessionResponse {
  conversationId: number;         // Yeni veya mevcut oturum ID'si
  ephemeralToken: string;         // Google auth_tokens.create çıktısındaki token.name ("auth_tokens/...")
  model: string;                  // "gemini-4-live"
  expiresAt: string;              // ISO-8601 (token bitiş zamanı)
  initialHistory: LiveHistoryTurn[]; // Bağlantı açılınca sendClientContent(turnComplete: false) ile yüklenecek son 20 mesaj
}

export interface LiveToolSearchRequest {
  query: string;                  // Zorunlu (@NotBlank), max 500 karakter
  excludedPageIds?: number[] | null; // Zaten seçili notlarda olanları tekrar getirmemek için opsiyonel liste
}

export interface LiveRetrievedChunkDto {
  pageId: number;
  pageTitle: string;
  chunkIndex: number;
  content: string;
  similarity: number;
}

export interface LiveToolSearchResponse {
  chunks: LiveRetrievedChunkDto[];
}

export interface LiveTurnSyncRequest {
  userTranscript?: string | null;      // Kullanıcının konuşma metni (boşsa kaydedilmez)
  assistantTranscript?: string | null; // Asistanın konuşma metni (söz kesildiyse o ana kadarki kısım)
  interrupted?: boolean;               // Kullanıcı söz kestiyse true (opsiyonel bilgi)
}
```

### 2.2 Yeni REST Uç Noktaları Özeti

| Method | Endpoint | Amaç | İstek | Yanıt (`200 OK`) | Olası Hatalar |
| --- | --- | --- | --- | --- | --- |
| `POST` | `/api/chat/live/session` | Kilitli Ephemeral Token üretir, `Conversation` açar/yükler ve son 20 mesajı döner | `LiveSessionRequest` | `LiveSessionResponse` | `400`, `401`, `403` (başkasının sohbeti/notu), `429` (rate limit), `502` (Google token hatası) |
| `POST` | `/api/chat/live/tool/search-notes` | Sesli konuşma sırasında `search_notes` tool çağrısı için yetkili `pgvector` RAG araması yapar | `LiveToolSearchRequest` | `LiveToolSearchResponse` | `400`, `401` |
| `POST` | `/api/chat/conversations/{id}/live-turns` | Tamamlanan (veya kesilen) sesli konuşma turunun transkripsiyonlarını `ChatMessage` tablosuna yazar | `LiveTurnSyncRequest` | `ChatMessageResponse[]` | `400`, `401`, `403` (oturum sahibi değil), `404` |

---

## 3. BACKEND GÖREVLERİ (`NoteP` — Spring Boot)

### B1. Konfigürasyon ve Sistem Promptu Ortaklaştırma
1. **`application.properties`:**
   - `notep.live.enabled=${LIVE_CHAT_ENABLED:true}`
   - `notep.live.model=${GEMINI_LIVE_MODEL:gemini-4-live}`
   - `notep.live.default-voice=${GEMINI_LIVE_VOICE:Puck}`
   - `notep.live.max-sessions-per-minute=${LIVE_MAX_SESSIONS_PER_MIN:5}`
2. **Ortak Kişilik ("Çatlak/Samimi Not Kankası"):**
   - `GeminiServiceImpl` (yazılı sohbet) ve yeni `GeminiLiveSessionService` (sesli sohbet) aynı temel karakter kurallarını paylaşır.
   - Sesli mod için ek kural: *"Şu an kullanıcıyla CANLI SESLİ konuşuyorsun. Yanıtlarını doğal konuşma dilinde, kısa ve akıcı tut; markdown sembolleri (`*`, `#`, tablo) okuma. Seçili notlarda olmayan her kişisel/grup notu sorusunda `search_notes` aracını çağır; notlarda yoksa asla uydurma."*

### B2. `GeminiLiveSessionService` & Google `v1beta/auth_tokens` Entegrasyonu
1. **Kullanıcı Başına Hız Sınırı (Rate Limiter):**
   - Bellekte (`ConcurrentHashMap<Long, Deque<Instant>>`) kullanıcı başına dakikada en fazla `5` yeni ses oturumu izni (aşılırsa `429 Too Many Requests`).
2. **Bağlam Hazırlama:**
   - `conversationId` verilmişse sahiplik kontrolü (`findByIdAndUserId`), verilmemişse yeni `Conversation` oluşturulması.
   - `pageIds` doluysa `pageRepository.findAllAuthorizedWithAttachments` ile yetki doğrulaması, `conversation.setPages(...)` güncellenmesi ve seçili notların metin + düz metin eklerinin (`MAX_TOTAL_CONTEXT_CHARS` bütçesiyle) `systemInstruction` sonuna eklenmesi.
   - `chatMessageRepository.findByConversationIdOrderByCreatedDateDescIdDesc` + `Collections.reverse` ile son 20 mesajın `LiveHistoryTurn` listesine dönüştürülmesi.
3. **Google Ephemeral Token Çağrısı (Java `HttpClient` / `RestClient`):**
   - `POST https://generativelanguage.googleapis.com/v1beta/auth_tokens`
   - Header: `x-goog-api-key: ${GOOGLE_GENAI_API_KEY}`
   - Gövde (`AuthToken`):
     - `uses: 1`
     - `newSessionExpireTime`: `Instant.now().plusSeconds(60)`
     - `expireTime`: `Instant.now().plusSeconds(1800)` (30 dk)
     - `bidiGenerateContentSetup`:
       - `model`: `"models/gemini-4-live"`
       - `generationConfig`: `responseModalities: ["AUDIO"]`, `speechConfig` (`voiceName`)
       - `inputAudioTranscription: {}`, `outputAudioTranscription: {}`
       - `sessionResumption: {}`, `contextWindowCompression: { slidingWindow: {} }`
       - `systemInstruction`: `{ parts: [{ text: fullVoiceSystemPrompt }] }`
       - `tools`: `[{ functionDeclarations: [{ name: "search_notes", behavior: "NON_BLOCKING", description: "...", parameters: { type: "OBJECT", properties: { query: { type: "STRING" } }, required: ["query"] } }] }]`

### B3. Canlı RAG Tool Ucu & `ChatMessage` Senkron Ucu (`ChatController` / `ChatService`)
1. **`POST /api/chat/live/tool/search-notes`:**
   - Giriş yapan kullanıcının `userId` değeriyle `ragRetrievalService.retrieveRelevantChunks(userId, req.query(), excludedIds)` çağrılır ve bulunan parçalar `LiveToolSearchResponse` olarak döner.
2. **`POST /api/chat/conversations/{id}/live-turns`:**
   - Oturum sahipliği doğrulanır (`403` / `404`).
   - `userTranscript` doluysa `Role.USER` olarak kaydedilir; oturum başlığı hâlâ varsayılansa ilk 30 karakterden otomatik başlık üretilir.
   - `assistantTranscript` doluysa `Role.ASSISTANT` olarak kaydedilir.
   - Kaydedilen mesajlar `List<ChatMessageResponse>` olarak döndürülür.
3. **Birim Testleri:**
   - `LiveChatServiceTest`: Ephemeral token payload doğrulaması, rate-limit (`429`), yetkisiz `conversationId`/`pageIds` (`403`), RAG tool delegasyonu ve `live-turns` kayıt/başlık güncelleme testleri.

---

## 4. FRONTEND GÖREVLERİ (`NoteP-Web` — React + TypeScript + GitHub Pages)

> **Frontend Ajanı İçin Not:** Uygulamaya geçerken `NoteP-Web — Backend-to-Frontend Sync Workflow` kurallarına (Faz 1 Sözleşme → Faz 2 `types/api.ts` + `npm run typecheck` → Faz 3 4-Durum UI Planı → Faz 4 Uygulama & Test) sadık kal.

### F1. Paket ve GitHub Pages `/NoteP_Web/` Uyumluluğu
1. **SDK Kurulumu:** `npm install @google/genai` (**sürüm `>= 3.2.0`** zorunlu; eski `@google/generative-ai` kesinlikle kullanılmamalıdır).
2. **`v1beta` Zorunluluğu:** `@google/genai >= 3.0.0` varsayılan olarak `v1` kullanır; Live API ve Ephemeral Token yalnızca **`v1beta`** üzerinde çalışır:
   ```typescript
   import { GoogleGenAI } from "@google/genai";

   const ai = new GoogleGenAI({
     apiKey: sessionData.ephemeralToken,
     httpOptions: { apiVersion: "v1beta" },
   });
   ```
3. **GitHub Pages Alt Dizin (`/NoteP_Web/`) Kuralı (`AudioWorklet`):**
   - Mikrofon PCM yakalayıcı `AudioWorkletProcessor` dosyası yüklenirken asla sabit `"/pcm-worklet.js"` yolu kullanılmaz (GitHub Pages'te `404` verir).
   - Vite uyumlu `new URL("./pcmCapture.worklet.ts", import.meta.url)` veya Blob URL yaklaşımı kullanılmalıdır.

### F2. Ses Yakalama, Çalma ve Söz Kesme (Barge-In) Kuralları
1. **Mikrofon Girişi (16kHz PCM):**
   - `navigator.mediaDevices.getUserMedia({ audio: { sampleRate: 16000, channelCount: 1, echoCancellation: true, noiseSuppression: true, autoGainControl: true } })`
   - `AudioWorklet` içinde `Float32` örnekleri **16-bit little-endian signed PCM**'e dönüştürülüp ~100ms dilimler (`3200 byte`) halinde base64 kodlanarak gönderilir:
     ```typescript
     // DİKKAT: 'media' anahtarı kullanımdan kaldırıldı, 'audio' anahtarı zorunludur!
     session.sendRealtimeInput({
       audio: { data: base64PcmChunk, mimeType: "audio/pcm;rate=16000" },
     });
     ```
2. **Hoparlör Çıkışı (24kHz PCM) & Çoklu Part İşleme:**
   - Tek bir `onmessage` olayında hem ses parçası, hem transkripsiyon, hem `toolCall` aynı anda gelebilir; tüm alanlar kontrol edilmelidir.
   - Gelen ses `message.serverContent?.modelTurn?.parts` içindeki `part.inlineData.data` (base64 **24kHz 16-bit mono PCM**) kuyruğa alınıp `AudioContext(24000)` üzerinde kesintisiz (gapless scheduled buffer) çalınır.
3. **Söz Kesme (`interrupted === true`):**
   - `message.serverContent?.interrupted === true` geldiği anda aktif çalan ve kuyrukta bekleyen tüm ses buffer'ları **anında durdurulup temizlenmelidir**.

### F3. Ortak Hafıza (`sendClientContent`), RAG Tool Köprüsü ve DB Senkronu
1. **Geçmiş 20 Mesajı Yükleme (`onopen` hemen sonrasında):**
   > **Resmi `v1beta` `HistoryConfig` Kuralı:** Backend, `initialHistory` boş değilse Ephemeral Token içine `historyConfig: { initialHistoryInClientContent: true }` kilidini ekler. Bu sayede `turnComplete: true` ile gönderilen geçmiş (son mesaj `"model"` rolünde olsa bile) sessizce hafızaya alınır, model kendiliğinden konuşmaya başlamaz ve ardından gerçek zamanlı mikrofon akışını (`sendRealtimeInput`) bekler.
   ```typescript
   if (sessionData.initialHistory.length > 0) {
     session.sendClientContent({
       turns: sessionData.initialHistory.map((turn) => ({
         role: turn.role,
         parts: [{ text: turn.text }],
       })),
       turnComplete: true, // Backend historyConfig.initialHistoryInClientContent=true kilitlediği için model yanıt üretmeden geçmişi kapatır!
     });
   }
   ```
2. **Canlı RAG Tool Çağrısı (`message.toolCall`):**
   ```typescript
   if (message.toolCall?.functionCalls) {
     for (const call of message.toolCall.functionCalls) {
       if (call.name === "search_notes") {
         const query = String(call.args?.query ?? "");
         const ragRes = await chatApi.liveSearchNotes({
           query,
           excludedPageIds: selectedPageIds,
         });
         session.sendToolResponse({
           functionResponses: [
             {
               id: call.id,
               name: call.name,
               response: { results: ragRes.chunks },
             },
           ],
         });
       }
     }
   }
   ```
3. **Transkripsiyon Biriktirme ve `live-turns` Senkronu:**
   - Oturum boyunca `message.serverContent?.inputTranscription?.text` ve `message.serverContent?.outputTranscription?.text` akışları ekranda canlı altyazı olarak gösterilir ve tur tamponunda biriktirilir.
   - `message.serverContent?.turnComplete === true`, `interrupted === true` veya oturum kapatıldığında biriken `userTranscript` + `assistantTranscript` `POST /api/chat/conversations/{id}/live-turns` ucuna gönderilir ve TanStack Query'de `conversations` + `conversationMessages(id)` anahtarları güncellenir.
4. **120 Saniye Boşta Kalma (Inactivity) ve `GoAway` Yönetimi:**
   - Gemini Live API 120 saniye hiç ses/mesaj gitmezse bağlantıyı `1008` koduyla kapatır (Ping/Pong bu sayacı sıfırlamaz). Kullanıcı mikrofonu sessize aldığında (`mute`) önce `session.sendRealtimeInput({ audioStreamEnd: true })` gönderilmeli; uzun süreli duraklamada veya `message.goAway` geldiğinde oturum temizce kapatılıp konuşmaya dönüldüğünde yeni token ile devam edilmelidir (tüm turlar DB'ye yazıldığı için hafıza korunur).

### F4. UI / UX 4-Durum Gereksinimleri (`src/features/assistant/`)
1. **Success (Aktif Ses Oturumu):** Sohbet ekranında mikrofon dalga animasyonu, durum etiketi (*"Dinliyor..."*, *"Notlarında arıyor..."*, *"Konuşuyor..."*), canlı akan transkripsiyon balonu, Mikrofon Sessize Al (Mute) ve Sesli Sohbeti Bitir butonları.
2. **Empty (Yeni Sohbet):** Seçili not yoksa *"Tüm kişisel ve grup notlarında sesli RAG araması aktif"*, seçili not varsa seçili not rozetleri gösterilir.
3. **Loading:** `POST /api/chat/live/session` ve WebSocket el sıkışması süresince *"Sesli asistan bağlanıyor..."* durumu ve çift tıklama (`isPending`) kilidi.
4. **Error:** Mikrofon izni reddedildi (`NotAllowedError`), `429` kota uyarısı, `1008` boşta kalma kapanışı veya ağ kopması için anlaşılır Türkçe bildirim ve tek tıkla *"Yeniden Bağlan"* aksiyonu.

---

## 5. Uygulama Yol Haritası (`/plan` ile Faz Faz İlerleme)

1. **Faz 6.1 (Backend — Sistem Promptu & Ephemeral Token Servisi):**
   - `/plan` ile ortak "not kankası" kişiliği, `LiveSessionRequest/Response`, rate-limiter ve Google `POST /v1beta/auth_tokens` (`bidiGenerateContentSetup` kilitli) servisinin kodlanması.
2. **Faz 6.2 (Backend — Canlı RAG Tool & `ChatMessage` Senkron Uçları + Testler):**
   - `/plan` ile `POST /api/chat/live/tool/search-notes`, `POST /api/chat/conversations/{id}/live-turns`, `LiveChatServiceTest` ve canlı dokümanların güncellenmesi.
3. **Faz 6.3 (Frontend — Veri/Tip Katmanı & Ses Motoru):**
   - Bu doküman frontend ajanına verilir → `types/api.ts`, `chatApi.ts`, `@google/genai` + `AudioWorklet` (16kHz yakalama / 24kHz oynatma + barge-in) katmanı kurulur.
4. **Faz 6.4 (Frontend — Asistan Ekranı Canlı Ses Arayüzü & Uçtan Uca Test):**
   - Sesli sohbet UI bileşenleri, canlı altyazı, RAG arama göstergesi ve yazılı sohbet zaman çizelgesiyle anlık senkron doğrulaması yapılır.
