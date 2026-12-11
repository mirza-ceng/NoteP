package com.example.demo.Rag;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Externalized configuration properties for the NoteP RAG module (prefix: notep.rag).
 */
@ConfigurationProperties(prefix = "notep.rag")
public class RagProperties {

    /** Master switch for RAG indexing and retrieval. */
    private boolean enabled = true;

    /** Vector dimension of the configured embedding model (text-embedding-004 = 768). */
    private int embeddingDimension = 768;

    /** Target maximum characters per chunk (~300-400 tokens). */
    private int chunkSize = 1200;

    /** Character overlap between consecutive chunks (~15%). */
    private int chunkOverlap = 180;

    /** Maximum number of chunks retrieved per user query. */
    private int topK = 5;

    /** Minimum cosine similarity score (0.0 - 1.0) required to include a chunk. */
    private double similarityThreshold = 0.55;

    /** Whether to backfill existing unindexed pages automatically on startup. */
    private boolean backfillOnStartup = true;

    /**
     * Whether to also run RAG retrieval when the user manually selected pageIds.
     * Defaults to false so manual selection stays strictly focused on chosen notes.
     */
    private boolean combineWithManual = false;

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public int getEmbeddingDimension() {
        return embeddingDimension;
    }

    public void setEmbeddingDimension(int embeddingDimension) {
        this.embeddingDimension = embeddingDimension;
    }

    public int getChunkSize() {
        return chunkSize;
    }

    public void setChunkSize(int chunkSize) {
        this.chunkSize = chunkSize;
    }

    public int getChunkOverlap() {
        return chunkOverlap;
    }

    public void setChunkOverlap(int chunkOverlap) {
        this.chunkOverlap = chunkOverlap;
    }

    public int getTopK() {
        return topK;
    }

    public void setTopK(int topK) {
        this.topK = topK;
    }

    public double getSimilarityThreshold() {
        return similarityThreshold;
    }

    public void setSimilarityThreshold(double similarityThreshold) {
        this.similarityThreshold = similarityThreshold;
    }

    public boolean isBackfillOnStartup() {
        return backfillOnStartup;
    }

    public void setBackfillOnStartup(boolean backfillOnStartup) {
        this.backfillOnStartup = backfillOnStartup;
    }

    public boolean isCombineWithManual() {
        return combineWithManual;
    }

    public void setCombineWithManual(boolean combineWithManual) {
        this.combineWithManual = combineWithManual;
    }
}
