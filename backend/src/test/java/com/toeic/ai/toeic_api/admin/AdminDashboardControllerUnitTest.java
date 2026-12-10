package com.toeic.ai.toeic_api.admin;

import java.sql.Date;
import java.sql.ResultSet;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import org.junit.jupiter.api.Test;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;

class AdminDashboardControllerUnitTest {

    @Test
    @SuppressWarnings("unchecked")
    void getDashboardMapsSummaryAttemptsRegistrationsAndRecentImports() throws Exception {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        AdminDashboardController controller = new AdminDashboardController(jdbc);

        when(jdbc.queryForObject(anyString(), any(RowMapper.class))).thenAnswer(invocation -> {
            RowMapper<Object> mapper = invocation.getArgument(1);
            ResultSet rs = mock(ResultSet.class);
            when(rs.getInt("active_students")).thenReturn(42);
            when(rs.getInt("new_students_last_7_days")).thenReturn(5);
            when(rs.getInt("total_vocabularies")).thenReturn(1200);
            when(rs.getInt("published_vocabularies")).thenReturn(1000);
            when(rs.getInt("total_reading_passages")).thenReturn(80);
            when(rs.getInt("published_reading_passages")).thenReturn(65);
            when(rs.getInt("total_mock_tests")).thenReturn(12);
            when(rs.getInt("published_mock_tests")).thenReturn(10);
            when(rs.getInt("pending_reviews")).thenReturn(7);
            when(rs.getInt("imports_last_7_days")).thenReturn(4);
            when(rs.getInt("failed_import_batches_last_7_days")).thenReturn(1);
            when(rs.getInt("total_test_attempts")).thenReturn(350);
            when(rs.getInt("test_attempts_last_7_days")).thenReturn(45);
            when(rs.getInt("test_attempts_last_30_days")).thenReturn(180);
            return mapper.mapRow(rs, 0);
        });

        when(jdbc.query(anyString(), any(RowMapper.class), any())).thenAnswer(invocation -> {
            RowMapper<AdminDashboardController.AttemptCount> mapper = invocation.getArgument(1);
            ResultSet rs = mock(ResultSet.class);
            when(rs.getDate("attempt_date")).thenReturn(Date.valueOf(LocalDate.of(2026, 4, 10)));
            when(rs.getInt("attempt_count")).thenReturn(9);
            return List.of(mapper.mapRow(rs, 0));
        });

        Instant importInstant = Instant.parse("2026-04-10T09:15:30Z");
        when(jdbc.query(anyString(), any(RowMapper.class))).thenAnswer(invocation -> {
            String sql = invocation.getArgument(0);
            if (sql.contains("registration_date")) {
                RowMapper<AdminDashboardController.RegistrationCount> mapper = invocation.getArgument(1);
                ResultSet rs = mock(ResultSet.class);
                when(rs.getDate("registration_date")).thenReturn(Date.valueOf(LocalDate.of(2026, 4, 9)));
                when(rs.getInt("registration_count")).thenReturn(3);
                return List.of(mapper.mapRow(rs, 0));
            }

            RowMapper<AdminDashboardController.RecentImport> mapper = invocation.getArgument(1);
            ResultSet rsWithTime = mock(ResultSet.class);
            when(rsWithTime.getString("file_name")).thenReturn("toeic_vocab_apr.xlsx");
            when(rsWithTime.getString("status")).thenReturn("COMPLETED");
            when(rsWithTime.getInt("total_records")).thenReturn(100);
            when(rsWithTime.getInt("success_count")).thenReturn(98);
            when(rsWithTime.getInt("failed_count")).thenReturn(2);
            when(rsWithTime.getTimestamp("created_at")).thenReturn(Timestamp.from(importInstant));

            ResultSet rsWithoutTime = mock(ResultSet.class);
            when(rsWithoutTime.getString("file_name")).thenReturn("Lô nhập dữ liệu");
            when(rsWithoutTime.getString("status")).thenReturn("FAILED");
            when(rsWithoutTime.getInt("total_records")).thenReturn(10);
            when(rsWithoutTime.getInt("success_count")).thenReturn(0);
            when(rsWithoutTime.getInt("failed_count")).thenReturn(10);
            when(rsWithoutTime.getTimestamp("created_at")).thenReturn(null);

            return List.of(mapper.mapRow(rsWithTime, 0), mapper.mapRow(rsWithoutTime, 1));
        });

        AdminDashboardController.AdminDashboard dashboard = controller.getDashboard();

        assertThat(dashboard.generatedAt()).isNotBlank();
        assertThat(dashboard.system().api()).isEqualTo("UP");
        assertThat(dashboard.system().database()).isEqualTo("UP");

        AdminDashboardController.Summary summary = dashboard.summary();
        assertThat(summary.activeStudents()).isEqualTo(42);
        assertThat(summary.newStudentsLast7Days()).isEqualTo(5);
        assertThat(summary.totalVocabularies()).isEqualTo(1200);
        assertThat(summary.publishedVocabularies()).isEqualTo(1000);
        assertThat(summary.totalReadingPassages()).isEqualTo(80);
        assertThat(summary.publishedReadingPassages()).isEqualTo(65);
        assertThat(summary.totalMockTests()).isEqualTo(12);
        assertThat(summary.publishedMockTests()).isEqualTo(10);
        assertThat(summary.pendingReviews()).isEqualTo(7);
        assertThat(summary.importsLast7Days()).isEqualTo(4);
        assertThat(summary.failedImportBatchesLast7Days()).isEqualTo(1);
        assertThat(summary.totalTestAttempts()).isEqualTo(350);
        assertThat(summary.testAttemptsLast7Days()).isEqualTo(45);
        assertThat(summary.testAttemptsLast30Days()).isEqualTo(180);

        assertThat(summary.weeklyTestAttempts()).hasSize(1);
        assertThat(summary.weeklyTestAttempts().get(0).date()).isEqualTo("2026-04-10");
        assertThat(summary.weeklyTestAttempts().get(0).count()).isEqualTo(9);
        assertThat(summary.monthlyTestAttempts()).hasSize(1);

        assertThat(summary.weeklyRegistrations()).hasSize(1);
        assertThat(summary.weeklyRegistrations().get(0).date()).isEqualTo("2026-04-09");
        assertThat(summary.weeklyRegistrations().get(0).count()).isEqualTo(3);

        assertThat(summary.recentImports()).hasSize(2);
        AdminDashboardController.RecentImport first = summary.recentImports().get(0);
        assertThat(first.fileName()).isEqualTo("toeic_vocab_apr.xlsx");
        assertThat(first.status()).isEqualTo("COMPLETED");
        assertThat(first.totalRecords()).isEqualTo(100);
        assertThat(first.successCount()).isEqualTo(98);
        assertThat(first.failedCount()).isEqualTo(2);
        assertThat(first.createdAt()).isEqualTo("2026-04-10T09:15:30Z");

        AdminDashboardController.RecentImport second = summary.recentImports().get(1);
        assertThat(second.createdAt()).isEmpty();
    }
}

