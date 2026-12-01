package com.toeic.ai.toeic_api.learning;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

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
        verifyNoInteractions(jdbc);
    }

    @Test
    void rejectsNullUpdateRequestBeforeReadingDatabase() {
        assertThatThrownBy(() -> service.updateStudyPlan(java.util.UUID.randomUUID(), null))
                .isInstanceOf(ResponseStatusException.class);
        verifyNoInteractions(jdbc);
    }
}
