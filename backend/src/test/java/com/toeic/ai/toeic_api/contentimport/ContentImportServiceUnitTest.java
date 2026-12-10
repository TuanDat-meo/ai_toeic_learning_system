package com.toeic.ai.toeic_api.contentimport;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.nio.charset.StandardCharsets;
import java.sql.ResultSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentMatchers;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.web.server.ResponseStatusException;

class ContentImportServiceUnitTest {

    private final JdbcTemplate jdbc = mock(JdbcTemplate.class);
    private final ImportFileParser parser = mock(ImportFileParser.class);
    private final ContentPayloadValidator validator = new ContentPayloadValidator();
    private final ContentImportUploadService uploadService = mock(ContentImportUploadService.class);
    private final DocumentContentRecognizer recognizer = mock(DocumentContentRecognizer.class);

    private final ContentImportService service = new ContentImportService(
            jdbc, parser, validator, null, null, null, null, null, uploadService, recognizer);

    @Test
    void rejectsInvalidPreviewAndParseVocabularyFileInputs() {
        MockMultipartFile empty = new MockMultipartFile("file", "a.csv", "text/csv", new byte[0]);
        MockMultipartFile csv = new MockMultipartFile("file", "a.csv", "text/csv", "word,meaning\na,b".getBytes(StandardCharsets.UTF_8));
        MockMultipartFile txt = new MockMultipartFile("file", "a.txt", "text/plain", "hello".getBytes(StandardCharsets.UTF_8));
        MockMultipartFile docx = new MockMultipartFile("file", "a.docx", "application/vnd.openxmlformats-officedocument.wordprocessingml.document", "word".getBytes(StandardCharsets.UTF_8));

        assertThatThrownBy(() -> service.preview(null, csv, UUID.randomUUID(), null, null, null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.preview(ContentType.VOCABULARY, empty, UUID.randomUUID(), null, null, null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.previewExtractedText(null, "doc.txt", "text", UUID.randomUUID()))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.previewExtractedText(ContentType.VOCABULARY, "doc.txt", "  ", UUID.randomUUID()))
                .isInstanceOf(IllegalArgumentException.class);

        when(recognizer.recognize(eq(ContentType.VOCABULARY), eq("no match"), any(), any())).thenReturn(List.of());
        assertThatThrownBy(() -> service.previewExtractedText(ContentType.VOCABULARY, "doc.txt", "no match", UUID.randomUUID()))
                .isInstanceOf(IllegalArgumentException.class);

        assertThatThrownBy(() -> service.parseVocabularyFile(empty)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.parseVocabularyFile(txt)).isInstanceOf(IllegalArgumentException.class);

        when(uploadService.extractTextOnly(ContentType.VOCABULARY, docx)).thenReturn("extracted text");
        List<ParsedImportRow> docRows = service.parseVocabularyFile(docx);
        assertThat(docRows).hasSize(1);
        assertThat(docRows.getFirst().data().path("extractedText").asText()).isEqualTo("extracted text");

        when(parser.parse(csv, ContentType.VOCABULARY)).thenReturn(List.of());
        assertThat(service.parseVocabularyFile(csv)).isEmpty();
    }

    @Test
    void rejectsInvalidVocabularyTargetArgumentsAndMissingSet() {
        when(recognizer.recognize(eq(ContentType.GRAMMAR), anyString(), any(), any()))
                .thenReturn(List.of(Map.of("title", "T", "rule", "R", "explanation", "E")));
        assertThatThrownBy(() -> service.previewExtractedText(ContentType.GRAMMAR, "g.txt", "body", UUID.randomUUID(), "set-1", null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Chỉ nội dung từ vựng");

        when(recognizer.recognize(eq(ContentType.VOCABULARY), anyString(), any(), any()))
                .thenReturn(List.of(Map.of("word", "budget", "meaning", "ngân sách")));
        assertThatThrownBy(() -> service.previewExtractedText(ContentType.VOCABULARY, "v.txt", "body", UUID.randomUUID(), "set-1", "New Set"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.previewExtractedText(ContentType.VOCABULARY, "v.txt", "body", UUID.randomUUID(), null, "A".repeat(256)))
                .isInstanceOf(IllegalArgumentException.class);

        when(jdbc.query(contains("SELECT title FROM vocabulary_test_sets"), ArgumentMatchers.<RowMapper<String>>any(), eq("missing")))
                .thenReturn(List.of());
        assertThatThrownBy(() -> service.previewExtractedText(ContentType.VOCABULARY, "v.txt", "body", UUID.randomUUID(), "missing", null))
                .isInstanceOf(IllegalArgumentException.class);

        assertThatThrownBy(() -> service.previewExtractedText(ContentType.VOCABULARY, "v.txt", "body", UUID.randomUUID(), null, null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("setId/topic");
    }

    @Test
    void handlesDeleteBatchNotFoundPublishedConflictAndDraftDeletion() {
        UUID batchId = UUID.randomUUID();
        when(jdbc.query(contains("FROM import_batches WHERE id = ? FOR UPDATE"), ArgumentMatchers.<RowMapper<Object>>any(), eq(batchId)))
                .thenReturn(List.of());
        assertThatThrownBy(() -> service.deleteBatch(batchId))
                .isInstanceOf(ResponseStatusException.class).hasMessageContaining("404");

        when(jdbc.query(contains("FROM import_batches WHERE id = ? FOR UPDATE"), ArgumentMatchers.<RowMapper<Object>>any(), eq(batchId)))
                .thenAnswer(inv -> {
                    RowMapper<?> rm = inv.getArgument(1);
                    ResultSet rs = mock(ResultSet.class);
                    when(rs.getString("content_type")).thenReturn("VOCABULARY");
                    when(rs.getString("status")).thenReturn("PUBLISHED");
                    return List.of(rm.mapRow(rs, 0));
                });
        assertThatThrownBy(() -> service.deleteBatch(batchId))
                .isInstanceOf(ResponseStatusException.class).hasMessageContaining("400");

        when(jdbc.query(contains("FROM import_batches WHERE id = ? FOR UPDATE"), ArgumentMatchers.<RowMapper<Object>>any(), eq(batchId)))
                .thenAnswer(inv -> {
                    RowMapper<?> rm = inv.getArgument(1);
                    ResultSet rs = mock(ResultSet.class);
                    when(rs.getString("content_type")).thenReturn("VOCABULARY");
                    when(rs.getString("status")).thenReturn("PREVIEW");
                    return List.of(rm.mapRow(rs, 0));
                });
        service.deleteBatch(batchId);
        verify(jdbc).update("DELETE FROM import_items WHERE import_batch_id = ?", batchId);
        verify(jdbc).update("DELETE FROM import_batches WHERE id = ?", batchId);
    }

    @Test
    void validatesPreviewItemUpdateAndBatchUpdateErrorPaths() {
        UUID batchId = UUID.randomUUID();
        UUID itemId = UUID.randomUUID();
        when(jdbc.query(contains("FROM import_batches WHERE id = ? FOR UPDATE"), ArgumentMatchers.<RowMapper<Object>>any(), eq(batchId)))
                .thenAnswer(inv -> {
                    RowMapper<?> rm = inv.getArgument(1);
                    ResultSet rs = mock(ResultSet.class);
                    when(rs.getString("content_type")).thenReturn("VOCABULARY");
                    when(rs.getString("status")).thenReturn("PREVIEW");
                    return List.of(rm.mapRow(rs, 0));
                });

        assertThatThrownBy(() -> service.updateVocabularyPreviewItem(batchId, itemId, null))
                .isInstanceOf(ResponseStatusException.class).hasMessageContaining("400");

        when(jdbc.update(contains("UPDATE import_items SET raw_data"), anyString(), eq(itemId), eq(batchId))).thenReturn(0);
        assertThatThrownBy(() -> service.updateVocabularyPreviewItem(batchId, itemId, Map.of("word", "a")))
                .isInstanceOf(ResponseStatusException.class).hasMessageContaining("404");

        assertThatThrownBy(() -> service.updateVocabularyPreviewItems(batchId, List.of()))
                .isInstanceOf(ResponseStatusException.class).hasMessageContaining("400");
        assertThatThrownBy(() -> service.updateVocabularyPreviewItems(batchId, List.of(
                new ContentImportService.VocabularyPreviewItemUpdate(itemId, Map.of("word", "a")))))
                .isInstanceOf(ResponseStatusException.class).hasMessageContaining("404");
        when(jdbc.update(contains("UPDATE import_items SET raw_data"), anyString(), eq(itemId), eq(batchId))).thenReturn(1);
        assertThatThrownBy(() -> service.updateVocabularyPreviewItems(batchId, List.of(
                new ContentImportService.VocabularyPreviewItemUpdate(itemId, Map.of("word", "a")),
                new ContentImportService.VocabularyPreviewItemUpdate(itemId, Map.of("word", "b")))))
                .isInstanceOf(ResponseStatusException.class).hasMessageContaining("400");
    }

    @Test
    void listsScheduledAndPublishedContentAndRejectsMissingScheduledBatch() {
        UUID missingId = UUID.randomUUID();
        when(jdbc.queryForObject(contains("FROM import_batches WHERE id = ? FOR UPDATE"),
                ArgumentMatchers.<RowMapper<Object>>any(), eq(missingId)))
                .thenThrow(new org.springframework.dao.EmptyResultDataAccessException(1));
        assertThatThrownBy(() -> service.publishScheduledBatch(missingId))
                .isInstanceOf(ResponseStatusException.class).hasMessageContaining("404");

        when(jdbc.query(contains("SELECT id FROM import_batches WHERE status = 'SCHEDULED'"),
                ArgumentMatchers.<RowMapper<UUID>>any()))
                .thenReturn(List.of(missingId));
        assertThat(service.listScheduledBatches()).containsExactly(missingId);

        when(jdbc.query(contains("FROM imported_content ORDER BY published_at DESC LIMIT ?"),
                ArgumentMatchers.<RowMapper<Object>>any(), eq(1))).thenReturn(List.of());
        when(jdbc.query(contains("WHERE content_type = ? ORDER BY published_at DESC LIMIT ?"),
                ArgumentMatchers.<RowMapper<Object>>any(), eq("GRAMMAR"), eq(100))).thenReturn(List.of());
        assertThat(service.listPublished(null, 0)).isEmpty();
        assertThat(service.listPublished(ContentType.GRAMMAR, 500)).isEmpty();
    }
}
