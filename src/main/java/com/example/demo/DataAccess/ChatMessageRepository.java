package com.example.demo.DataAccess;

import com.example.demo.Entities.ChatMessage;
import java.util.List;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

/**
 * Repository for multi-turn chat message history.
 */
@Repository
public interface ChatMessageRepository extends JpaRepository<ChatMessage, Long> {

    /** Fetches the MOST RECENT N messages (newest first; reverse before sending to LLM). */
    List<ChatMessage> findByConversationIdOrderByCreatedDateDescIdDesc(Long conversationId, Pageable pageable);

    /** Full conversation history in deterministic chronological order. */
    List<ChatMessage> findByConversationIdOrderByCreatedDateAscIdAsc(Long conversationId);
}
