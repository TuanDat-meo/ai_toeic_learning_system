package com.toeic.ai.toeic_api.contentimport;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import jakarta.servlet.http.HttpServletRequest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.core.Authentication;
import org.springframework.web.multipart.MultipartFile;

import com.toeic.ai.toeic_api.audit.AuditLogService;
import com.toeic.ai.toeic_api.user.ManagedUser;
import com.toeic.ai.toeic_api.user.UserAccountService;

class ContentImportControllerTest {
    private final ContentImportService imports = mock(ContentImportService.class);
    private final ContentImportUploadService uploads = mock(ContentImportUploadService.class);
    private final UserAccountService users = mock(UserAccountService.class);
    private final AuditLogService audit = mock(AuditLogService.class);
    private final Authentication authentication = mock(Authentication.class);
    private final HttpServletRequest servletRequest = mock(HttpServletRequest.class);
    private final UUID actorId = UUID.randomUUID();
    private ContentImportController controller;

    @BeforeEach
    void setUp() {
        controller = new ContentImportController(imports, uploads, users, audit);
        when(authentication.getName()).thenReturn("admin@example.test");
        when(users.findManagedUser("admin@example.test"))
                .thenReturn(new ManagedUser(actorId, "admin@example.test", "Admin", "ADMIN", "ACTIVE", null));
        when(servletRequest.getRemoteAddr()).thenReturn("127.0.0.1");
    }

    @Test
    void delegatesReadOnlyBatchEndpointsAndPreservesFilters() {
        UUID batchId = UUID.randomUUID();
        when(imports.listBatches(10)).thenReturn(List.of());
        when(imports.listPublished(ContentType.GRAMMAR, 7)).thenReturn(List.of());
        when(imports.getBatch(batchId, 4, 8, "INVALID", "term", "category"))
                .thenReturn(mock(ContentImportService.BatchDetails.class));

        assertThat(controller.listBatches(10)).isEmpty();
        assertThat(controller.listPublished(ContentType.GRAMMAR, 7)).isEmpty();
        assertThat(controller.getBatch(batchId, 4, 8, "INVALID", "term", "category")).isNotNull();
        verify(imports).getBatch(batchId, 4, 8, "INVALID", "term", "category");
    }

    @Test
    void previewsFileAndWritesAuditWithActorAndRemoteAddress() {
        MultipartFile file = new MockMultipartFile("file", "words.json", "application/json", "{}".getBytes());
        var details = mock(ContentImportService.BatchDetails.class);
        var summary = mock(ContentImportService.BatchSummary.class);
        when(details.batch()).thenReturn(summary);
        when(summary.id()).thenReturn(UUID.randomUUID());
        when(summary.fileName()).thenReturn("words.json");
        when(imports.preview(ContentType.VOCABULARY, file, actorId, "set-1", "Office", "2026-12-01"))
                .thenReturn(details);

        assertThat(controller.preview(ContentType.VOCABULARY, file, "set-1", "Office", "2026-12-01",
                authentication, servletRequest)).isSameAs(details);
        verify(audit).record(eq(actorId), eq("PREVIEW_IMPORT"), eq("IMPORT_BATCH"), any(UUID.class), any(String.class), eq("127.0.0.1"));
    }

    @Test
    void mapsTextPreviewFieldsAndIgnoresInvalidVocabularyMappingEntries() {
        UUID batchId = UUID.randomUUID();
        var details = mock(ContentImportService.BatchDetails.class);
        var summary = mock(ContentImportService.BatchSummary.class);
        when(details.batch()).thenReturn(summary);
        when(summary.id()).thenReturn(batchId);
        when(summary.fileName()).thenReturn("lesson.txt");
        when(summary.totalRecords()).thenReturn(2);
        when(imports.previewExtractedText(eq(ContentType.VOCABULARY), eq("lesson.txt"), eq("schedule"), eq(actorId),
                eq("set-1"), eq("Office"), eq("2026-12-01"), eq("keep English terms"), eq(Map.of("word", "English"))))
                .thenReturn(details);
        Map<String, Object> payload = Map.of(
                "text", "schedule", "fileName", "lesson.txt", "vocabularySetId", "set-1",
                "vocabularySetName", "Office", "releaseAt", "2026-12-01", "recognitionInstructions", "keep English terms",
                "vocabularyFieldMapping", Map.of("word", "English", "meaning", " ", 5, "ignored"));

        assertThat(controller.parseTextPreview(ContentType.VOCABULARY, payload, authentication, servletRequest)).isSameAs(details);
        verify(imports).previewExtractedText(eq(ContentType.VOCABULARY), eq("lesson.txt"), eq("schedule"), eq(actorId),
                eq("set-1"), eq("Office"), eq("2026-12-01"), eq("keep English terms"), eq(Map.of("word", "English")));
    }

    @Test
    void parsesVocabularyFileAndAuditsRowCount() {
        MultipartFile file = new MockMultipartFile("file", "vocab.csv", "text/csv", "word,meaning\n".getBytes());
        var parsed = List.of(mock(ParsedImportRow.class));
        when(imports.parseVocabularyFile(file)).thenReturn(parsed);
        assertThat(controller.parseVocabularyFile(file, authentication, servletRequest)).hasSize(1);
        verify(audit).record(eq(actorId), eq("PARSE_VOCABULARY_QUICK_IMPORT"), eq("CONTENT_IMPORT_FILE"), isNull(),
                any(String.class), eq("127.0.0.1"));
    }

    @Test
    void deletesBatchAndAuditsAfterServiceCompletes() {
        UUID batchId = UUID.randomUUID();
        controller.deleteBatch(batchId, authentication, servletRequest);
        verify(imports).deleteBatch(batchId);
        verify(audit).record(eq(actorId), eq("DELETE_IMPORT_BATCH"), eq("IMPORT_BATCH"), eq(batchId),
                any(String.class), eq("127.0.0.1"));
    }

    @Test
    void extractsDocumentsUploadsMediaAndDownloadsReviewCsv() {
        MultipartFile file = new MockMultipartFile("file", "lesson.pdf", "application/pdf", "content".getBytes());
        var extraction = new ContentImportUploadService.DocumentExtraction(
                "lesson.pdf", ContentType.READING, "extracted text", "s3/documents/lesson.pdf");
        var asset = new ContentImportUploadService.MediaAsset(
                "diagram.png", ContentType.READING, "/api/media/asset-1", "imageUrl", "s3/media/asset-1");
        when(uploads.extract(ContentType.READING, file)).thenReturn(extraction);
        when(uploads.uploadMedia(ContentType.READING, file)).thenReturn(asset);
        UUID batchId = UUID.randomUUID();
        when(imports.exportBatchReviewCsv(batchId)).thenReturn("row,status\n1,VALID\n");

        assertThat(controller.extract(ContentType.READING, file, authentication, servletRequest)).isEqualTo(extraction);
        assertThat(controller.uploadAsset(ContentType.READING, file, authentication, servletRequest)).isEqualTo(asset);
        var report = controller.downloadReviewReport(batchId, authentication, servletRequest);

        assertThat(report.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(report.getBody()).contains("1,VALID");
        assertThat(report.getHeaders().getFirst("Content-Disposition")).contains("import-review-" + batchId + ".csv");
        verify(uploads).extract(ContentType.READING, file);
        verify(uploads).uploadMedia(ContentType.READING, file);
        verify(audit).record(eq(actorId), eq("EXTRACT_IMPORT_DOCUMENT"), eq("CONTENT_IMPORT_FILE"), isNull(), any(String.class), eq("127.0.0.1"));
        verify(audit).record(eq(actorId), eq("UPLOAD_IMPORT_ASSET"), eq("CONTENT_IMPORT_FILE"), isNull(), any(String.class), eq("127.0.0.1"));
        verify(audit).record(eq(actorId), eq("DOWNLOAD_IMPORT_REVIEW_REPORT"), eq("IMPORT_BATCH"), eq(batchId), any(String.class), eq("127.0.0.1"));
    }

    @Test
    void managesVocabularyPreviewItemsAndPublishesWithAudit() {
        UUID batchId = UUID.randomUUID();
        UUID itemId = UUID.randomUUID();
        var summary = new ContentImportService.BatchSummary(batchId, "vocab.csv", ContentType.VOCABULARY,
                3, 2, 1, 0, 0, "PREVIEW", null, null, null);
        var details = new ContentImportService.BatchDetails(summary, List.of(), 0, 20, 3, false,
                new ContentImportService.PreviewFilterCounts(3, 1, 1, 0, 1));
        var data = Map.<String, Object>of("word", "abundant");
        var updates = List.of(new ContentImportService.VocabularyPreviewItemUpdate(itemId, data));
        when(imports.addVocabularyPreviewItem(batchId, data)).thenReturn(details);
        when(imports.updateVocabularyPreviewItem(batchId, itemId, data)).thenReturn(details);
        when(imports.updateVocabularyPreviewItems(batchId, updates)).thenReturn(details);
        when(imports.updateVocabularyPreviewItems(batchId, null)).thenReturn(details);
        when(imports.approveVocabularyPreviewItem(batchId, itemId)).thenReturn(details);
        when(imports.approveAutoFilledInvalidVocabularyItems(batchId)).thenReturn(details);
        when(imports.approveUncertainVocabularyItems(batchId)).thenReturn(details);
        when(imports.revalidateBatch(batchId)).thenReturn(details);
        when(imports.resolveVocabularyDuplicate(batchId, itemId, "KEEP_EXISTING")).thenReturn(details);
        when(imports.deleteVocabularyPreviewItem(batchId, itemId)).thenReturn(details);
        when(imports.publish(batchId, actorId, true)).thenReturn(new ContentImportService.BatchSummary(
                batchId, "vocab.csv", ContentType.VOCABULARY, 3, 2, 1, 0, 2, "PUBLISHED", null, null, null));

        controller.addVocabularyItem(batchId, data, authentication, servletRequest);
        controller.updateVocabularyItem(batchId, itemId, data, authentication, servletRequest);
        controller.updateVocabularyItems(batchId, updates, authentication, servletRequest);
        controller.updateVocabularyItems(batchId, null, authentication, servletRequest);
        controller.approveVocabularyItem(batchId, itemId, authentication, servletRequest);
        controller.approveAutoFilledVocabularyItems(batchId, authentication, servletRequest);
        controller.approveUncertainVocabularyItems(batchId, authentication, servletRequest);
        controller.revalidateBatch(batchId, authentication, servletRequest);
        controller.resolveVocabularyDuplicate(batchId, itemId, Map.of("resolution", "KEEP_EXISTING"), authentication, servletRequest);
        controller.deleteVocabularyItem(batchId, itemId, authentication, servletRequest);
        assertThat(controller.publish(batchId, authentication, true, servletRequest).status()).isEqualTo("PUBLISHED");

        verify(imports).updateVocabularyPreviewItems(batchId, updates);
        verify(imports).updateVocabularyPreviewItems(batchId, null);
        verify(imports).resolveVocabularyDuplicate(batchId, itemId, "KEEP_EXISTING");
        verify(imports).publish(batchId, actorId, true);
        verify(audit, org.mockito.Mockito.times(2)).record(eq(actorId), eq("BULK_UPDATE_IMPORT_PREVIEW_ITEMS"), eq("IMPORT_BATCH"), eq(batchId), any(String.class), eq("127.0.0.1"));
        verify(audit).record(eq(actorId), eq("PUBLISH_IMPORT"), eq("IMPORT_BATCH"), eq(batchId), any(String.class), eq("127.0.0.1"));
    }
}
