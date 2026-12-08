package com.toeic.ai.toeic_api.contentimport;

import java.util.Map;
import java.util.List;
import java.util.UUID;

import jakarta.servlet.http.HttpServletRequest;

import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.ContentDisposition;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import com.toeic.ai.toeic_api.audit.AuditLogService;
import com.toeic.ai.toeic_api.user.ManagedUser;
import com.toeic.ai.toeic_api.user.UserAccountService;

@RestController
@RequestMapping("/api/admin/data/import")
public class ContentImportController {
    private final ContentImportService importService;
    private final ContentImportUploadService uploadService;
    private final UserAccountService userAccountService;
    private final AuditLogService auditLogService;

    public ContentImportController(ContentImportService importService, ContentImportUploadService uploadService,
            UserAccountService userAccountService, AuditLogService auditLogService) {
        this.importService = importService;
        this.uploadService = uploadService;
        this.userAccountService = userAccountService;
        this.auditLogService = auditLogService;
    }

    @PostMapping("/preview")
    @ResponseStatus(HttpStatus.CREATED)
    ContentImportService.BatchDetails preview(@RequestParam ContentType type,
            @RequestParam("file") MultipartFile file,
            @RequestParam(value = "vocabularySetId", required = false) String vocabularySetId,
            @RequestParam(value = "vocabularySetName", required = false) String vocabularySetName,
            @RequestParam(value = "releaseAt", required = false) String releaseAt,
            Authentication authentication,
            HttpServletRequest servletRequest) {
        ManagedUser actor = userAccountService.findManagedUser(authentication.getName());
        ContentImportService.BatchDetails result = importService.preview(
                type, file, actor.id(), vocabularySetId, vocabularySetName, releaseAt);
        auditLogService.record(actor.id(), "PREVIEW_IMPORT", "IMPORT_BATCH", result.batch().id(),
                "Tạo bản xem trước import " + result.batch().fileName() + " (" + type + ").",
                servletRequest.getRemoteAddr());
        return result;
    }

    @PostMapping("/parse-vocabulary-file")
    List<ParsedImportRow> parseVocabularyFile(@RequestParam("file") MultipartFile file,
            Authentication authentication, HttpServletRequest servletRequest) {
        ManagedUser actor = userAccountService.findManagedUser(authentication.getName());
        List<ParsedImportRow> result = importService.parseVocabularyFile(file);
        auditLogService.record(actor.id(), "PARSE_VOCABULARY_QUICK_IMPORT", "CONTENT_IMPORT_FILE", null,
                "Đọc " + result.size() + " dòng từ file " + file.getOriginalFilename() + " để nhập nhanh từ vựng.",
                servletRequest.getRemoteAddr());
        return result;
    }

    @PostMapping("/parse-text-preview")
    @ResponseStatus(HttpStatus.CREATED)
    ContentImportService.BatchDetails parseTextPreview(@RequestParam ContentType type,
            @RequestBody Map<String, Object> payload, Authentication authentication,
            HttpServletRequest servletRequest) {
        ManagedUser actor = userAccountService.findManagedUser(authentication.getName());
        String text = payload.get("text") instanceof String value ? value : "";
        String fileName = payload.get("fileName") instanceof String value ? value : "extracted-document.json";
        String recognitionInstructions = payload.get("recognitionInstructions") instanceof String value ? value : null;
        Map<String, String> vocabularyFieldMapping = new java.util.LinkedHashMap<>();
        if (payload.get("vocabularyFieldMapping") instanceof Map<?, ?> mapping) {
            mapping.forEach((key, value) -> {
                if (key instanceof String field && value instanceof String sourceLabel
                        && !sourceLabel.isBlank()) {
                    vocabularyFieldMapping.put(field, sourceLabel);
                }
            });
        }
        ContentImportService.BatchDetails result = importService.previewExtractedText(
                type, fileName, text, actor.id(),
                payload.get("vocabularySetId") instanceof String value ? value : null,
                payload.get("vocabularySetName") instanceof String value ? value : null,
                payload.get("releaseAt") instanceof String value ? value : null,
                recognitionInstructions, vocabularyFieldMapping);
        auditLogService.record(actor.id(), "PREVIEW_IMPORT_TEXT", "IMPORT_BATCH", result.batch().id(),
                "Tạo bản xem trước từ văn bản trích xuất " + fileName + " (" + type + ") gồm " + result.batch().totalRecords() + " mục.",
                servletRequest.getRemoteAddr());
        return result;
    }

    @PostMapping("/extract")
    @ResponseStatus(HttpStatus.OK)
    ContentImportUploadService.DocumentExtraction extract(@RequestParam ContentType type,
            @RequestParam("file") MultipartFile file, Authentication authentication,
            HttpServletRequest servletRequest) {
        ManagedUser actor = userAccountService.findManagedUser(authentication.getName());
        ContentImportUploadService.DocumentExtraction result = uploadService.extract(type, file);
        auditLogService.record(actor.id(), "EXTRACT_IMPORT_DOCUMENT", "CONTENT_IMPORT_FILE", null,
                "Trích xuất tài liệu " + result.fileName() + " (" + type + "), S3 key: " + result.storageKey() + ".",
                servletRequest.getRemoteAddr());
        return result;
    }

    @PostMapping("/assets")
    @ResponseStatus(HttpStatus.CREATED)
    ContentImportUploadService.MediaAsset uploadAsset(@RequestParam ContentType type,
            @RequestParam("file") MultipartFile file, Authentication authentication,
            HttpServletRequest servletRequest) {
        ManagedUser actor = userAccountService.findManagedUser(authentication.getName());
        ContentImportUploadService.MediaAsset result = uploadService.uploadMedia(type, file);
        auditLogService.record(actor.id(), "UPLOAD_IMPORT_ASSET", "CONTENT_IMPORT_FILE", null,
                "Tải media " + result.fileName() + " (" + type + ") lên Object Storage, S3 key: "
                        + result.storageKey() + ".",
                servletRequest.getRemoteAddr());
        return result;
    }

    @GetMapping("/batches")
    List<ContentImportService.BatchSummary> listBatches(
            @RequestParam(defaultValue = "20") int limit) {
        return importService.listBatches(limit);
    }

    @GetMapping("/batches/{batchId}")
    ContentImportService.BatchDetails getBatch(@PathVariable UUID batchId,
            @RequestParam(defaultValue = "0") int offset,
            @RequestParam(defaultValue = "20") int limit,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String search,
            @RequestParam(required = false) String category) {
        return importService.getBatch(batchId, offset, limit, status, search, category);
    }

    @GetMapping(value = "/batches/{batchId}/review-report", produces = "text/csv")
    ResponseEntity<String> downloadReviewReport(@PathVariable UUID batchId,
            Authentication authentication, HttpServletRequest servletRequest) {
        ManagedUser actor = userAccountService.findManagedUser(authentication.getName());
        String report = importService.exportBatchReviewCsv(batchId);
        auditLogService.record(actor.id(), "DOWNLOAD_IMPORT_REVIEW_REPORT", "IMPORT_BATCH", batchId,
                "Tải báo cáo rà soát toàn bộ lô import " + batchId + ".",
                servletRequest.getRemoteAddr());
        return ResponseEntity.ok()
                .contentType(new MediaType("text", "csv", java.nio.charset.StandardCharsets.UTF_8))
                .header("Content-Disposition", ContentDisposition.attachment()
                        .filename("import-review-" + batchId + ".csv").build().toString())
                .body(report);
    }

    @PostMapping("/batches/{batchId}/items")
    @ResponseStatus(HttpStatus.CREATED)
    ContentImportService.BatchDetails addVocabularyItem(@PathVariable UUID batchId,
            @RequestBody Map<String, Object> data, Authentication authentication,
            HttpServletRequest servletRequest) {
        ManagedUser actor = userAccountService.findManagedUser(authentication.getName());
        ContentImportService.BatchDetails result = importService.addVocabularyPreviewItem(batchId, data);
        auditLogService.record(actor.id(), "ADD_IMPORT_PREVIEW_ITEM", "IMPORT_BATCH", batchId,
                "Thêm từ vựng vào bản xem trước import " + result.batch().fileName() + ".",
                servletRequest.getRemoteAddr());
        return result;
    }

    @PutMapping("/batches/{batchId}/items/{itemId}")
    ContentImportService.BatchDetails updateVocabularyItem(@PathVariable UUID batchId, @PathVariable UUID itemId,
            @RequestBody Map<String, Object> data, Authentication authentication,
            HttpServletRequest servletRequest) {
        ManagedUser actor = userAccountService.findManagedUser(authentication.getName());
        ContentImportService.BatchDetails result = importService.updateVocabularyPreviewItem(batchId, itemId, data);
        auditLogService.record(actor.id(), "UPDATE_IMPORT_PREVIEW_ITEM", "IMPORT_ITEM", itemId,
                "Cập nhật từ vựng trong bản xem trước import " + result.batch().fileName() + ".",
                servletRequest.getRemoteAddr());
        return result;
    }

    @PutMapping("/batches/{batchId}/items/bulk")
    ContentImportService.BatchDetails updateVocabularyItems(@PathVariable UUID batchId,
            @RequestBody List<ContentImportService.VocabularyPreviewItemUpdate> updates,
            Authentication authentication, HttpServletRequest servletRequest) {
        ManagedUser actor = userAccountService.findManagedUser(authentication.getName());
        ContentImportService.BatchDetails result = importService.updateVocabularyPreviewItems(batchId, updates);
        auditLogService.record(actor.id(), "BULK_UPDATE_IMPORT_PREVIEW_ITEMS", "IMPORT_BATCH", batchId,
                "Cập nhật hàng loạt " + (updates == null ? 0 : updates.size())
                        + " dòng từ vựng trong bản xem trước import "
                        + result.batch().fileName() + ".",
                servletRequest.getRemoteAddr());
        return result;
    }

    @PutMapping("/batches/{batchId}/items/{itemId}/approve")
    ContentImportService.BatchDetails approveVocabularyItem(@PathVariable UUID batchId,
            @PathVariable UUID itemId, Authentication authentication, HttpServletRequest servletRequest) {
        ManagedUser actor = userAccountService.findManagedUser(authentication.getName());
        ContentImportService.BatchDetails result = importService.approveVocabularyPreviewItem(batchId, itemId);
        auditLogService.record(actor.id(), "MANUALLY_APPROVE_IMPORT_ITEM", "IMPORT_ITEM", itemId,
                "Duyệt thủ công dòng từ vựng có cảnh báo trong lô import " + result.batch().fileName() + ".",
                servletRequest.getRemoteAddr());
        return result;
    }

    @PutMapping("/batches/{batchId}/items/approve-auto-filled")
    ContentImportService.BatchDetails approveAutoFilledVocabularyItems(@PathVariable UUID batchId,
            Authentication authentication, HttpServletRequest servletRequest) {
        ManagedUser actor = userAccountService.findManagedUser(authentication.getName());
        ContentImportService.BatchDetails result = importService.approveAutoFilledInvalidVocabularyItems(batchId);
        auditLogService.record(actor.id(), "BULK_APPROVE_AUTO_FILLED_IMPORT_ITEMS", "IMPORT_BATCH", batchId,
                "Duyệt thủ công toàn bộ mục auto điền đang lỗi trong lô import "
                        + result.batch().fileName() + ".",
                servletRequest.getRemoteAddr());
        return result;
    }

    @PutMapping("/batches/{batchId}/items/approve-uncertain")
    ContentImportService.BatchDetails approveUncertainVocabularyItems(@PathVariable UUID batchId,
            Authentication authentication, HttpServletRequest servletRequest) {
        ManagedUser actor = userAccountService.findManagedUser(authentication.getName());
        ContentImportService.BatchDetails result = importService.approveUncertainVocabularyItems(batchId);
        auditLogService.record(actor.id(), "BULK_APPROVE_UNCERTAIN_IMPORT_ITEMS", "IMPORT_BATCH", batchId,
                "Duyệt thủ công toàn bộ mục từ vựng không chắc chắn sau rà soát trong lô import "
                        + result.batch().fileName() + ".",
                servletRequest.getRemoteAddr());
        return result;
    }

    @PostMapping("/batches/{batchId}/revalidate")
    ContentImportService.BatchDetails revalidateBatch(@PathVariable UUID batchId, Authentication authentication,
            HttpServletRequest servletRequest) {
        ManagedUser actor = userAccountService.findManagedUser(authentication.getName());
        ContentImportService.BatchDetails result = importService.revalidateBatch(batchId);
        auditLogService.record(actor.id(), "REVALIDATE_IMPORT", "IMPORT_BATCH", batchId,
                "Kiểm tra lại lô import " + result.batch().fileName() + ".",
                servletRequest.getRemoteAddr());
        return result;
    }

    @PutMapping("/batches/{batchId}/items/{itemId}/duplicate-resolution")
    ContentImportService.BatchDetails resolveVocabularyDuplicate(@PathVariable UUID batchId,
            @PathVariable UUID itemId, @RequestBody Map<String, String> payload,
            Authentication authentication, HttpServletRequest servletRequest) {
        ManagedUser actor = userAccountService.findManagedUser(authentication.getName());
        String resolution = payload.getOrDefault("resolution", "");
        ContentImportService.BatchDetails result =
                importService.resolveVocabularyDuplicate(batchId, itemId, resolution);
        auditLogService.record(actor.id(), "RESOLVE_IMPORT_DUPLICATE", "IMPORT_ITEM", itemId,
                "Chọn xử lý từ trùng: " + resolution + " trong lô import " + result.batch().fileName() + ".",
                servletRequest.getRemoteAddr());
        return result;
    }

    @DeleteMapping("/batches/{batchId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteBatch(@PathVariable UUID batchId, Authentication authentication,
            HttpServletRequest servletRequest) {
        ManagedUser actor = userAccountService.findManagedUser(authentication.getName());
        importService.deleteBatch(batchId);
        auditLogService.record(actor.id(), "DELETE_IMPORT_BATCH", "IMPORT_BATCH", batchId,
                "Xóa lô import chưa publish: " + batchId + ".",
                servletRequest.getRemoteAddr());
    }

    @DeleteMapping("/batches/{batchId}/items/{itemId}")
    ContentImportService.BatchDetails deleteVocabularyItem(@PathVariable UUID batchId, @PathVariable UUID itemId,
            Authentication authentication, HttpServletRequest servletRequest) {
        ManagedUser actor = userAccountService.findManagedUser(authentication.getName());
        ContentImportService.BatchDetails result = importService.deleteVocabularyPreviewItem(batchId, itemId);
        auditLogService.record(actor.id(), "DELETE_IMPORT_PREVIEW_ITEM", "IMPORT_ITEM", itemId,
                "Xóa từ vựng khỏi bản xem trước import " + result.batch().fileName() + ".",
                servletRequest.getRemoteAddr());
        return result;
    }

    ContentImportService.BatchSummary publish(UUID batchId, Authentication authentication,
            boolean alsoSyncListeningQuestionsToBank, HttpServletRequest servletRequest) {
        return publish(batchId, authentication, alsoSyncListeningQuestionsToBank, false, servletRequest);
    }

    @PostMapping("/batches/{batchId}/publish")
    ContentImportService.BatchSummary publish(@PathVariable UUID batchId, Authentication authentication,
            @RequestParam(defaultValue = "false") boolean alsoSyncListeningQuestionsToBank,
            @RequestParam(defaultValue = "false") boolean overwriteDuplicates,
            HttpServletRequest servletRequest) {
        ManagedUser actor = userAccountService.findManagedUser(authentication.getName());
        ContentImportService.BatchSummary result = overwriteDuplicates
                ? importService.publish(batchId, actor.id(), alsoSyncListeningQuestionsToBank, true)
                : importService.publish(batchId, actor.id(), alsoSyncListeningQuestionsToBank);
        auditLogService.record(actor.id(), "PUBLISH_IMPORT", "IMPORT_BATCH", batchId,
                "Publish lô import " + result.fileName() + ": " + result.publishedCount() + " dòng.",
                servletRequest.getRemoteAddr());
        return result;
    }

    @GetMapping("/published")
    List<ContentImportService.PublishedContent> listPublished(
            @RequestParam(required = false) ContentType type,
            @RequestParam(defaultValue = "50") int limit) {
        return importService.listPublished(type, limit);
    }
}
