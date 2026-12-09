package com.toeic.ai.toeic_api.grammar;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Objects;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@SpringBootTest
@Transactional
class GrammarOperationsServiceIntegrationTest {
    @Autowired private GrammarOperationsService service;
    @Autowired private JdbcTemplate jdbc;

    @Test
    void createsListsAndHandlesQuestionReport() {
        UUID reporter = createUser("reporter");
        UUID reviewer = createUser("reviewer");
        var request = new GrammarOperationsService.QuestionReportRequest("COV-GRAMMAR-Q1", "WRONG_ANSWER", "Expected option B");
        var report = service.createReport(reporter, request);

        assertThat(report.id()).isPositive();
        assertThat(report.status()).isEqualTo("NEW");
        assertThat(service.mineReports(reporter)).extracting(reportItem -> Objects.requireNonNull(reportItem).id())
                .contains(report.id());
        assertThat(service.adminReports()).extracting(reportItem -> Objects.requireNonNull(reportItem).id())
                .contains(report.id());
        assertThatThrownBy(() -> service.createReport(reporter, request)).isInstanceOf(ResponseStatusException.class);

        var handled = service.handleReport(report.id(), reviewer, new GrammarOperationsService.UpdateReportRequest("IN_REVIEW"));
        assertThat(handled.status()).isEqualTo("IN_REVIEW");
        assertThat(handled.handledBy()).isEqualTo(reviewer);
    }

    @Test
    void upsertsBookmarksAndClampsSettingsAndProvidesEmptyAnalytics() {
        UUID user = createUser("student");
        service.setBookmark(user, new GrammarOperationsService.BookmarkRequest("QUESTION", "COV-Q2", "first"));
        service.setBookmark(user, new GrammarOperationsService.BookmarkRequest("QUESTION", "COV-Q2", "updated"));
        service.setBookmark(user, new GrammarOperationsService.BookmarkRequest("TOPIC", "COV-T1", null));
        assertThat(service.bookmarks(user)).hasSize(2).anySatisfy(bookmark -> {
            if (bookmark.targetId().equals("COV-Q2")) assertThat(bookmark.note()).isEqualTo("updated");
        });
        service.removeBookmark(user, "TOPIC", "COV-T1");
        assertThat(service.bookmarks(user)).hasSize(1);

        service.putUserSettings(user, new GrammarOperationsService.UserSettingsRequest(999, true, "09:15", "UTC", false, 200));
        assertThat(service.getUserSettings(user)).containsEntry("dailyTargetMinutes", 240).containsEntry("fontScale", 140);
        assertThat(service.trapAnalysis(user)).containsEntry("hasData", false);
        assertThat(service.analytics(user).attempts()).isZero();
        assertThat(service.dueReviews(user)).isEmpty();
    }

    @Test
    void createsPassageAndReturnsEmptySearchAndLearningPathStates() {
        UUID user = createUser("learner");
        var passage = service.createPassage(user,
                new GrammarOperationsService.PassageRequest("PART7", "A company notice.", "Thông báo công ty."));
        assertThat(service.passages()).extracting(passageItem -> Objects.requireNonNull(passageItem).id())
                .contains(passage.id());
        assertThat(service.search(user, "  ")).containsEntry("topics", java.util.List.of());
        assertThat(service.pathSummary(user)).containsEntry("masteredCount", 0).containsEntry("inProgressCount", 0);
        assertThat(service.today(user)).containsEntry("newLearner", true);
    }

    @Test
    void startsSubmitsAndPreventsResubmissionOfGrammarExam() {
        UUID user = createUser("exam-learner");

        var started = service.startExam(user, new GrammarOperationsService.ExamStartRequest(null, 0));
        assertThat(started.status()).isEqualTo("IN_PROGRESS");
        assertThat(started.deadlineAt()).isAfter(started.startedAt());

        var submitted = service.submitExam(started.id(), user,
                new GrammarOperationsService.ExamSubmitRequest(82.5, true));
        assertThat(submitted.status()).isEqualTo("SUBMITTED");
        assertThat(submitted.score()).isEqualTo(82.5);
        assertThat(submitted.suspicious()).isTrue();
        assertThatThrownBy(() -> service.submitExam(started.id(), user,
                new GrammarOperationsService.ExamSubmitRequest(90, false)))
                .isInstanceOf(ResponseStatusException.class);
    }

    @Test
    void createsListsAndRestoresGrammarContentRevisions() {
        UUID actor = createUser("revision-admin");
        var first = service.createRevision(actor,
                new GrammarOperationsService.RevisionRequest("TOPIC", "COV-REV-1", java.util.Map.of("title", "First")));
        service.createRevision(actor,
                new GrammarOperationsService.RevisionRequest("TOPIC", "COV-REV-1", java.util.Map.of("title", "Second")));

        assertThat(first.version()).isEqualTo(1);
        assertThat(service.revisions("TOPIC", "COV-REV-1")).hasSize(2);
        var restored = service.restoreRevision(actor, "TOPIC", "COV-REV-1", 1);

        assertThat(restored.content()).containsEntry("title", "First");
        assertThat(service.revisions("TOPIC", "COV-REV-1")).hasSize(3);
        assertThatThrownBy(() -> service.restoreRevision(actor, "TOPIC", "COV-REV-1", 99))
                .isInstanceOf(ResponseStatusException.class);
    }

    @Test
    void commitsAndUndoesGrammarImportBatchWithStateChecks() {
        UUID actor = createUser("import-admin");
        var batch = service.createImportBatch(actor,
                new GrammarOperationsService.ImportBatchRequest("GRAMMAR", "grammar.json"));
        assertThat(batch.status()).isEqualTo("PREVIEW");

        var committed = service.commitImportBatch(actor, batch.id());
        assertThat(committed.status()).isEqualTo("COMMITTED");
        assertThatThrownBy(() -> service.commitImportBatch(actor, batch.id()))
                .isInstanceOf(ResponseStatusException.class);

        var undone = service.undoImportBatch(actor, batch.id());
        assertThat(undone.status()).isEqualTo("UNDONE");
        assertThat(service.findImportBatch(batch.id())).isEqualTo(undone);
    }

    private UUID createUser(String role) {
        return jdbc.queryForObject("""
                INSERT INTO users (email, password_hash, full_name, role, status)
                VALUES (?, 'unused', ?, 'STUDENT', 'ACTIVE') RETURNING id
                """, UUID.class, UUID.randomUUID() + "-" + role + "@example.test", role);
    }
}
