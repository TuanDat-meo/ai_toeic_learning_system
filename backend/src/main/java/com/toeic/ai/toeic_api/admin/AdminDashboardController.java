package com.toeic.ai.toeic_api.admin;

import java.sql.Timestamp;
import java.time.OffsetDateTime;
import java.util.List;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class AdminDashboardController {
    private final JdbcTemplate jdbc;

    public AdminDashboardController(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @GetMapping("/api/admin/dashboard")
    public AdminDashboard getDashboard() {
        SummaryBase base = jdbc.queryForObject("""
                SELECT
                    (SELECT count(*) FROM users WHERE role = 'STUDENT' AND status = 'ACTIVE') AS active_students,
                    (SELECT count(*) FROM users
                     WHERE role = 'STUDENT' AND created_at >= now() - interval '7 days') AS new_students_last_7_days,
                    (SELECT count(*) FROM vocabulary_items WHERE deleted_at IS NULL) AS total_vocabularies,
                    (SELECT count(DISTINCT item.id) FROM vocabulary_items item
                     JOIN vocabulary_set_words sw ON sw.word_id = item.id AND sw.deleted_at IS NULL
                     JOIN vocabulary_test_sets vocab_set ON vocab_set.id = sw.set_id AND vocab_set.deleted_at IS NULL
                     WHERE item.deleted_at IS NULL
                       AND item.approval_status = 'APPROVED'
                       AND vocab_set.status = 'PUBLISHED'
                       AND (vocab_set.release_at IS NULL OR vocab_set.release_at <= now())) AS published_vocabularies,
                    (SELECT count(*) FROM reading_exercise_cards) AS total_reading_passages,
                    (SELECT count(*) FROM reading_exercise_cards WHERE status = 'published') AS published_reading_passages,
                    (SELECT count(*) FROM mock_test_items) AS total_mock_tests,
                    (SELECT count(*) FROM mock_test_items WHERE status = 'PUBLISHED') AS published_mock_tests,
                    ((SELECT count(*) FROM reading_passages WHERE status = 'PENDING_REVIEW')
                     + (SELECT count(*) FROM questions WHERE status = 'PENDING_REVIEW')
                     + (SELECT count(*) FROM grammar_topics WHERE status = 'IN_REVIEW')) AS pending_reviews,
                    (SELECT count(*) FROM import_batches
                     WHERE created_at >= now() - interval '7 days') AS imports_last_7_days,
                    (SELECT count(*) FROM import_batches
                     WHERE created_at >= now() - interval '7 days'
                       AND status IN ('FAILED', 'NO_VALID_ROWS')) AS failed_import_batches_last_7_days,
                    (SELECT count(*) FROM (
                        SELECT completed_at AS created_at FROM user_mock_test_attempts
                        UNION ALL
                        SELECT updated_at AS created_at FROM user_reading_progress WHERE studied_questions > 0
                        UNION ALL
                        SELECT updated_at AS created_at FROM user_listening_progress WHERE completed_questions > 0
                        UNION ALL
                        SELECT updated_at AS created_at FROM user_grammar_progress WHERE completed_questions > 0
                    ) attempts_all) AS total_test_attempts,
                    (SELECT count(*) FROM (
                        SELECT completed_at AS created_at FROM user_mock_test_attempts
                        UNION ALL
                        SELECT updated_at AS created_at FROM user_reading_progress WHERE studied_questions > 0
                        UNION ALL
                        SELECT updated_at AS created_at FROM user_listening_progress WHERE completed_questions > 0
                        UNION ALL
                        SELECT updated_at AS created_at FROM user_grammar_progress WHERE completed_questions > 0
                    ) attempts_7d WHERE created_at >= now() - interval '7 days') AS test_attempts_last_7_days,
                    (SELECT count(*) FROM (
                        SELECT completed_at AS created_at FROM user_mock_test_attempts
                        UNION ALL
                        SELECT updated_at AS created_at FROM user_reading_progress WHERE studied_questions > 0
                        UNION ALL
                        SELECT updated_at AS created_at FROM user_listening_progress WHERE completed_questions > 0
                        UNION ALL
                        SELECT updated_at AS created_at FROM user_grammar_progress WHERE completed_questions > 0
                    ) attempts_30d WHERE created_at >= now() - interval '30 days') AS test_attempts_last_30_days
                """, (rs, rowNum) -> new SummaryBase(
                rs.getInt("active_students"),
                rs.getInt("new_students_last_7_days"),
                rs.getInt("total_vocabularies"),
                rs.getInt("published_vocabularies"),
                rs.getInt("total_reading_passages"),
                rs.getInt("published_reading_passages"),
                rs.getInt("total_mock_tests"),
                rs.getInt("published_mock_tests"),
                rs.getInt("pending_reviews"),
                rs.getInt("imports_last_7_days"),
                rs.getInt("failed_import_batches_last_7_days"),
                rs.getInt("total_test_attempts"),
                rs.getInt("test_attempts_last_7_days"),
                rs.getInt("test_attempts_last_30_days")));
        List<AttemptCount> weeklyAttempts = loadDailyTestAttempts(7);
        List<AttemptCount> monthlyAttempts = loadDailyTestAttempts(30);
        Summary summary = new Summary(
                base.activeStudents(),
                base.newStudentsLast7Days(),
                base.totalVocabularies(),
                base.publishedVocabularies(),
                base.totalReadingPassages(),
                base.publishedReadingPassages(),
                base.totalMockTests(),
                base.publishedMockTests(),
                base.pendingReviews(),
                base.importsLast7Days(),
                base.failedImportBatchesLast7Days(),
                base.totalTestAttempts(),
                base.testAttemptsLast7Days(),
                base.testAttemptsLast30Days(),
                weeklyAttempts,
                monthlyAttempts,
                loadWeeklyRegistrations(),
                loadRecentImports());
        return new AdminDashboard(
                OffsetDateTime.now().toString(),
                new SystemStatus("UP", "UP"),
                summary);
    }

    private List<AttemptCount> loadDailyTestAttempts(int days) {
        int offsetDays = Math.max(0, days - 1);
        return jdbc.query("""
                SELECT calendar.day::date AS attempt_date, count(attempts.created_at) AS attempt_count
                FROM generate_series(current_date - CAST(? AS integer), current_date, interval '1 day') calendar(day)
                LEFT JOIN (
                    SELECT completed_at AS created_at FROM user_mock_test_attempts
                    UNION ALL
                    SELECT updated_at AS created_at FROM user_reading_progress WHERE studied_questions > 0
                    UNION ALL
                    SELECT updated_at AS created_at FROM user_listening_progress WHERE completed_questions > 0
                    UNION ALL
                    SELECT updated_at AS created_at FROM user_grammar_progress WHERE completed_questions > 0
                ) attempts ON attempts.created_at >= calendar.day
                    AND attempts.created_at < calendar.day + interval '1 day'
                GROUP BY calendar.day
                ORDER BY calendar.day
                """, (rs, rowNum) -> new AttemptCount(
                rs.getDate("attempt_date").toLocalDate().toString(),
                rs.getInt("attempt_count")), offsetDays);
    }

    private List<RegistrationCount> loadWeeklyRegistrations() {
        return jdbc.query("""
                SELECT calendar.day::date AS registration_date, count(users.id) AS registration_count
                FROM generate_series(current_date - 6, current_date, interval '1 day') calendar(day)
                LEFT JOIN users ON users.role = 'STUDENT'
                    AND users.created_at >= calendar.day
                    AND users.created_at < calendar.day + interval '1 day'
                GROUP BY calendar.day
                ORDER BY calendar.day
                """, (rs, rowNum) -> new RegistrationCount(
                rs.getDate("registration_date").toLocalDate().toString(),
                rs.getInt("registration_count")));
    }

    private List<RecentImport> loadRecentImports() {
        return jdbc.query("""
                SELECT COALESCE(NULLIF(batch.file_name, ''), source.name, 'Lô nhập dữ liệu') AS file_name,
                       batch.status, batch.total_records, batch.success_count, batch.failed_count,
                       batch.created_at
                FROM import_batches batch
                LEFT JOIN content_sources source ON source.id = batch.source_id
                ORDER BY batch.created_at DESC
                LIMIT 5
                """, (rs, rowNum) -> new RecentImport(
                rs.getString("file_name"),
                rs.getString("status"),
                rs.getInt("total_records"),
                rs.getInt("success_count"),
                rs.getInt("failed_count"),
                timestampToString(rs.getTimestamp("created_at"))));
    }

    private static String timestampToString(Timestamp timestamp) {
        return timestamp == null ? "" : timestamp.toInstant().toString();
    }

    public record AdminDashboard(String generatedAt, SystemStatus system, Summary summary) { }

    public record SystemStatus(String api, String database) { }

    public record Summary(
            int activeStudents,
            int newStudentsLast7Days,
            int totalVocabularies,
            int publishedVocabularies,
            int totalReadingPassages,
            int publishedReadingPassages,
            int totalMockTests,
            int publishedMockTests,
            int pendingReviews,
            int importsLast7Days,
            int failedImportBatchesLast7Days,
            int totalTestAttempts,
            int testAttemptsLast7Days,
            int testAttemptsLast30Days,
            List<AttemptCount> weeklyTestAttempts,
            List<AttemptCount> monthlyTestAttempts,
            List<RegistrationCount> weeklyRegistrations,
            List<RecentImport> recentImports) { }

    public record AttemptCount(String date, int count) { }

    public record RegistrationCount(String date, int count) { }

    public record RecentImport(
            String fileName,
            String status,
            int totalRecords,
            int successCount,
            int failedCount,
            String createdAt) { }

    private record SummaryBase(
            int activeStudents,
            int newStudentsLast7Days,
            int totalVocabularies,
            int publishedVocabularies,
            int totalReadingPassages,
            int publishedReadingPassages,
            int totalMockTests,
            int publishedMockTests,
            int pendingReviews,
            int importsLast7Days,
            int failedImportBatchesLast7Days,
            int totalTestAttempts,
            int testAttemptsLast7Days,
            int testAttemptsLast30Days) { }
}
