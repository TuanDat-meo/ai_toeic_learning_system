package com.toeic.ai.toeic_api.learning;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.time.LocalDate;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.server.ResponseStatusException;

class StudyPlanServiceTest {
    private final JdbcTemplate jdbc = mock(JdbcTemplate.class);
    private final StudyPlanService service = new StudyPlanService(jdbc);

    @Test
    void rejectsMissingUserForAllPlanOperations() {
        assertThatThrownBy(() -> service.generateOrRefreshStudyPlan(null)).isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(() -> service.getStudyPlan(null)).isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(() -> service.getStudyPlanSummary(null)).isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(() -> service.updateStudyPlan(null, null)).isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(() -> service.updateGoal(null, null)).isInstanceOf(ResponseStatusException.class);
        verifyNoInteractions(jdbc);
    }

    @Test
    void rejectsNullUpdateRequestBeforeReadingDatabase() {
        assertThatThrownBy(() -> service.updateStudyPlan(UUID.randomUUID(), null))
                .isInstanceOf(ResponseStatusException.class);
        verifyNoInteractions(jdbc);
    }

    @Test
    void updateGoalClampsValuesAndHandlesMissingProfile() {
        UUID userId = UUID.randomUUID();
        assertThat(service.updateGoal(userId, null)).isNull();

        when(jdbc.queryForObject(contains("FROM learning_profiles"), eq(Boolean.class), eq(userId)))
                .thenReturn(false, true);
        assertThat(service.updateGoal(userId, new StudyPlanService.UpdateGoalRequest(750, LocalDate.now().plusDays(30), false, 30, 500)))
                .isNull();

        when(jdbc.queryForList(contains("FROM learning_profiles"), eq(userId))).thenReturn(java.util.List.of());
        assertThatThrownBy(() -> service.updateGoal(
                userId, new StudyPlanService.UpdateGoalRequest(1200, LocalDate.now().plusDays(10), true, 1, -50)))
                .isInstanceOf(ResponseStatusException.class);
        verify(jdbc).update(contains("UPDATE learning_profiles"), eq(990), eq(true), any(), eq(5), eq(0), eq(userId));
    }
}
