package com.toeic.ai.toeic_api.questionbank;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ActiveProfiles;

import com.toeic.ai.toeic_api.contentimport.ContentImportService;
import com.toeic.ai.toeic_api.contentimport.ContentType;

@SpringBootTest
@ActiveProfiles("test")
class QuestionBankNativeSampleIntegrationTest {
    private static final UUID AUDIT_ADMIN_ID = UUID.randomUUID();

    @Autowired
    private ContentImportService contentImportService;

    @Autowired
    private QuestionBankAggregationService aggregationService;

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    @EnabledIfSystemProperty(named = "qb.vocabulary.sample.path", matches = ".+")
    @EnabledIfSystemProperty(named = "qb.grammar.sample.path", matches = ".+")
    void importsVocabularyAndGrammarSamplesThroughTheirNativeImportFlow() throws Exception {
        validateNativeSample(
                ContentType.VOCABULARY,
                Path.of(System.getProperty("qb.vocabulary.sample.path")).toRealPath());
        validateNativeSample(
                ContentType.GRAMMAR,
                Path.of(System.getProperty("qb.grammar.sample.path")).toRealPath());
    }

    private void validateNativeSample(ContentType type, Path sample) throws Exception {
        byte[] source = Files.readAllBytes(sample);
        MockMultipartFile file = new MockMultipartFile(
                "file", sample.getFileName().toString(), "application/json", source);
        String nativeTable = type == ContentType.VOCABULARY ? "vocabulary_items" : "grammar_topics";
        String origin = type == ContentType.VOCABULARY ? "VOCABULARY" : "GRAMMAR";
        int nativeCountBefore = jdbc.queryForObject("SELECT count(*) FROM " + nativeTable, Integer.class);

        var preview = contentImportService.preview(type, file, null);

        assertThat(preview.batch().validCount()).as("%s preview", type).isPositive();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM " + nativeTable, Integer.class))
                .isEqualTo(nativeCountBefore);
        var published = contentImportService.publish(preview.batch().id(), null);
        assertThat(published.publishedCount()).as("%s published rows", type).isPositive();

        int nativeCountAfterPublish = jdbc.queryForObject("SELECT count(*) FROM " + nativeTable, Integer.class);
        assertThat(nativeCountAfterPublish).isGreaterThan(nativeCountBefore);
        int publishedItems = jdbc.queryForObject("""
                SELECT count(*) FROM import_items
                WHERE import_batch_id = ? AND status = 'PUBLISHED'
                """, Integer.class, preview.batch().id());
        assertThat(publishedItems).isEqualTo(published.publishedCount());
        int questionCountBeforeBackfill = questionCountForOrigin(origin);
        int sourceCountBeforeBackfill = sourceCountForOrigin(origin);
        ensureAuditAdmin();

        var firstBackfill = aggregationService.backfillOrigin(origin, false, 500, 0, AUDIT_ADMIN_ID);
        int questionCountAfterBackfill = questionCountForOrigin(origin);
        int sourceCountAfterBackfill = sourceCountForOrigin(origin);
        var repeatedBackfill = aggregationService.backfillOrigin(origin, false, 500, 0, AUDIT_ADMIN_ID);

        assertThat(questionCountAfterBackfill).isGreaterThanOrEqualTo(questionCountBeforeBackfill);
        assertThat(sourceCountAfterBackfill).isGreaterThanOrEqualTo(sourceCountBeforeBackfill);
        assertThat(questionCountForOrigin(origin)).isEqualTo(questionCountAfterBackfill);
        assertThat(sourceCountForOrigin(origin)).isEqualTo(sourceCountAfterBackfill);
        assertThat(repeatedBackfill.createdCount()).isZero();
        assertThat(repeatedBackfill.updatedCount()).isZero();
        System.out.printf(
                "Native %s sample: previewValid=%d, published=%d, moduleRowsAdded=%d, firstBackfillCreated=%d, firstBackfillRejected=%d, repeatedBackfillCreated=%d, repeatedBackfillUpdated=%d, questionCount=%d, sourceCount=%d%n",
                type, preview.batch().validCount(), published.publishedCount(),
                nativeCountAfterPublish - nativeCountBefore, firstBackfill.createdCount(),
                firstBackfill.rejectedTotal(), repeatedBackfill.createdCount(), repeatedBackfill.updatedCount(),
                questionCountAfterBackfill, sourceCountAfterBackfill);
    }

    private int questionCountForOrigin(String origin) {
        return jdbc.queryForObject("""
                SELECT count(*) FROM toeic_question_bank
                WHERE origin = ? AND is_current = TRUE AND deleted_at IS NULL
                """, Integer.class, origin);
    }

    private int sourceCountForOrigin(String origin) {
        return jdbc.queryForObject("""
                SELECT count(*) FROM question_bank_sources
                WHERE origin = ? AND source_status = 'ACTIVE' AND deleted_at IS NULL
                """, Integer.class, origin);
    }

    private void ensureAuditAdmin() {
        jdbc.update("""
                INSERT INTO users (id, email, password_hash, full_name, role, status)
                VALUES (?, ?, 'test-only', 'Question Bank Sample Admin', 'ADMIN', 'ACTIVE')
                ON CONFLICT (id) DO NOTHING
                """, AUDIT_ADMIN_ID, "qb-native-sample-" + AUDIT_ADMIN_ID + "@example.test");
    }
}
