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
                    (SELECT count(*) FROM vocabulary_items) AS total_vocabularies,
                    (SELECT count(*) FROM vocabulary_items item
                     JOIN vocabulary_test_sets vocab_set ON vocab_set.id = item.set_id
                     WHERE vocab_set.status = 'PUBLISHED') AS published_vocabularies,
                    (SELECT count(*) FROM reading_passages) AS total_reading_passages,
                    (SELECT count(*) FROM reading_passages WHERE status = 'PUBLISHED') AS published_reading_passages,
                    ((SELECT count(*) FROM reading_passages WHERE status = 'PENDING_REVIEW')
                     + (SELECT count(*) FROM questions WHERE status = 'PENDING_REVIEW')
                     + (SELECT count(*) FROM grammar_topics WHERE status = 'IN_REVIEW')) AS pending_reviews,
                    (SELECT count(*) FROM import_batches
                     WHERE created_at >= now() - interval '7 days') AS imports_last_7_days,
                    (SELECT count(*) FROM import_batches
                     WHERE created_at >= now() - interval '7 days'
                       AND status IN ('FAILED', 'NO_VALID_ROWS')) AS failed_import_batches_last_7_days
                """, (rs, rowNum) -> new SummaryBase(
                rs.getInt("active_students"),
                rs.getInt("new_students_last_7_days"),
                rs.getInt("total_vocabularies"),
                rs.getInt("published_vocabularies"),
                rs.getInt("total_reading_passages"),
                rs.getInt("published_reading_passages"),
                rs.getInt("pending_reviews"),
                rs.getInt("imports_last_7_days"),
                rs.getInt("failed_import_batches_last_7_days")));
        Summary summary = new Summary(
                base.activeStudents(),
                base.newStudentsLast7Days(),
                base.totalVocabularies(),
                base.publishedVocabularies(),
                base.totalReadingPassages(),
                base.publishedReadingPassages(),
                base.pendingReviews(),
                base.importsLast7Days(),
                base.failedImportBatchesLast7Days(),
                loadWeeklyRegistrations(),
                loadRecentImports());
        return new AdminDashboard(
                OffsetDateTime.now().toString(),
                new SystemStatus("UP", "UP"),
                summary);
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
                SELECT COALESCE(NULLIF(batch.file_name, ''), source.name) AS file_name,
                       batch.status, batch.total_records, batch.success_count, batch.failed_count,
                       batch.created_at
                FROM import_batches batch
                JOIN content_sources source ON source.id = batch.source_id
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
            int pendingReviews,
            int importsLast7Days,
            int failedImportBatchesLast7Days,
            List<RegistrationCount> weeklyRegistrations,
            List<RecentImport> recentImports) { }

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
            int pendingReviews,
            int importsLast7Days,
            int failedImportBatchesLast7Days) { }
}
