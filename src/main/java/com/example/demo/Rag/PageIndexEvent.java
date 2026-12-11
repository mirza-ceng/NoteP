package com.example.demo.Rag;

/**
 * Domain event published whenever a Page is created, updated, deleted,
 * or moved into/out of a Group so RAG vectors stay in sync asynchronously.
 */
public record PageIndexEvent(Long pageId, Action action) {

    public enum Action {
        UPSERT,
        GROUP_CHANGED,
        DELETE
    }
}
