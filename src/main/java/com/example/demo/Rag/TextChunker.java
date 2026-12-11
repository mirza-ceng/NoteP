package com.example.demo.Rag;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import org.springframework.stereotype.Component;

/**
 * Splits note title + content into semantically coherent, overlapping text chunks
 * suitable for vector embedding.
 */
@Component
public class TextChunker {

    private final RagProperties ragProperties;

    public TextChunker(RagProperties ragProperties) {
        this.ragProperties = ragProperties;
    }

    public List<String> chunkNote(String title, String content) {
        return chunkText(title, content, ragProperties.getChunkSize(), ragProperties.getChunkOverlap());
    }

    public static List<String> chunkText(String title, String content, int maxChunkSize, int overlapSize) {
        String cleanTitle = (title != null && !title.isBlank()) ? title.trim() : "(Başlıksız)";
        String cleanContent = (content != null) ? content.replace("\r\n", "\n").trim() : "";

        if (cleanContent.isEmpty()) {
            return Collections.singletonList("Not Başlığı: " + cleanTitle);
        }

        int safeMax = Math.max(200, maxChunkSize);
        int safeOverlap = Math.max(0, Math.min(overlapSize, safeMax / 2));
        String headerPrefix = "Not Başlığı: " + cleanTitle + "\n";
        int bodyBudget = Math.max(100, safeMax - headerPrefix.length());
        int bodyOverlap = Math.min(safeOverlap, bodyBudget / 2);

        List<String> units = splitIntoSemanticUnits(cleanContent, bodyBudget);
        List<String> chunks = new ArrayList<>();
        StringBuilder current = new StringBuilder();

        for (String unit : units) {
            String trimmedUnit = unit.trim();
            if (trimmedUnit.isEmpty()) {
                continue;
            }

            int separatorLen = current.isEmpty() ? 0 : 1;
            if (!current.isEmpty() && current.length() + separatorLen + trimmedUnit.length() > bodyBudget) {
                String completedBody = current.toString().trim();
                chunks.add(headerPrefix + completedBody);

                // Carry trailing overlap into next chunk
                current.setLength(0);
                if (bodyOverlap > 0 && completedBody.length() > bodyOverlap) {
                    String tail = extractCleanTail(completedBody, bodyOverlap);
                    current.append(tail);
                } else if (bodyOverlap > 0) {
                    current.append(completedBody);
                }
            }

            if (!current.isEmpty()) {
                current.append("\n");
            }
            // Guard in case overlap + single oversized unit still exceeds bodyBudget
            if (current.length() + trimmedUnit.length() > bodyBudget && current.length() > 0 && trimmedUnit.length() <= bodyBudget) {
                current.setLength(0);
            }
            current.append(trimmedUnit);
        }

        if (!current.isEmpty()) {
            String lastBody = current.toString().trim();
            if (!lastBody.isEmpty()) {
                String candidate = headerPrefix + lastBody;
                if (chunks.isEmpty() || !chunks.get(chunks.size() - 1).equals(candidate)) {
                    chunks.add(candidate);
                }
            }
        }

        return chunks.isEmpty() ? Collections.singletonList(headerPrefix + cleanContent) : chunks;
    }

    private static List<String> splitIntoSemanticUnits(String text, int maxUnitLen) {
        List<String> units = new ArrayList<>();
        String[] paragraphs = text.split("\\n{2,}");
        for (String paragraph : paragraphs) {
            String p = paragraph.trim();
            if (p.isEmpty()) {
                continue;
            }
            if (p.length() <= maxUnitLen) {
                units.add(p);
            } else {
                splitLinesOrSentences(p, maxUnitLen, units);
            }
        }
        return units;
    }

    private static void splitLinesOrSentences(String block, int maxUnitLen, List<String> out) {
        String[] lines = block.split("\\n");
        for (String line : lines) {
            String l = line.trim();
            if (l.isEmpty()) {
                continue;
            }
            if (l.length() <= maxUnitLen) {
                out.add(l);
            } else {
                String[] sentences = l.split("(?<=[.!?])\\s+");
                for (String sentence : sentences) {
                    String s = sentence.trim();
                    if (s.isEmpty()) {
                        continue;
                    }
                    if (s.length() <= maxUnitLen) {
                        out.add(s);
                    } else {
                        hardSplit(s, maxUnitLen, out);
                    }
                }
            }
        }
    }

    private static void hardSplit(String text, int maxUnitLen, List<String> out) {
        int idx = 0;
        while (idx < text.length()) {
            int end = Math.min(idx + maxUnitLen, text.length());
            if (end < text.length()) {
                int lastSpace = text.lastIndexOf(' ', end);
                if (lastSpace > idx + (maxUnitLen / 2)) {
                    end = lastSpace;
                }
            }
            out.add(text.substring(idx, end).trim());
            idx = end;
            while (idx < text.length() && Character.isWhitespace(text.charAt(idx))) {
                idx++;
            }
        }
    }

    private static String extractCleanTail(String body, int overlapChars) {
        int start = Math.max(0, body.length() - overlapChars);
        if (start > 0) {
            int nextSpace = body.indexOf(' ', start);
            if (nextSpace > start && nextSpace < body.length() - 10) {
                start = nextSpace + 1;
            }
        }
        return body.substring(start).trim();
    }
}
