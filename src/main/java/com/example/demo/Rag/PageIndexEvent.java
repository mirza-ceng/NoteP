package com.example.demo.Rag;

/**
 * Domain event published whenever a Page is created, updated, or deleted
 * so RAG vectors stay in sync asynchronously. (Group sharing changes take effect
 * immediately via the group_pages join table without re-indexing.)
 */
public record PageIndexEvent(Long pageId, Action action) {

    public enum Action {
        UPSERT,
        DELETE
    }
}
