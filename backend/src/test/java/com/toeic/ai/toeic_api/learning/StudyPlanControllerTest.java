package com.toeic.ai.toeic_api.learning;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.toeic.ai.toeic_api.user.ManagedUser;
import com.toeic.ai.toeic_api.user.UserAccountService;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.server.ResponseStatusException;

class StudyPlanControllerTest {

    @Test
    void delegatesAllEndpointsAndRejectsAnonymousUsers() {
        StudyPlanService service = mock(StudyPlanService.class);
        UserAccountService users = mock(UserAccountService.class);
        StudyPlanController controller = new StudyPlanController(service, users);

        assertThatThrownBy(() -> controller.getPlan(null))
                .isInstanceOf(ResponseStatusException.class)
                .extracting(ex -> ((ResponseStatusException) ex).getStatusCode())
                .isEqualTo(HttpStatus.UNAUTHORIZED);

        UUID userId = UUID.randomUUID();
        Authentication auth = mock(Authentication.class);
        when(auth.isAuthenticated()).thenReturn(true);
        when(auth.getName()).thenReturn("student@toeic.local");
        when(users.findManagedUser("student@toeic.local"))
                .thenReturn(new ManagedUser(userId, "student@toeic.local", "Student", "STUDENT", "ACTIVE", Instant.now()));

        var planResp = mock(StudyPlanService.StudyPlanResponse.class);
        var summary = mock(StudyPlanService.StudyPlanSummary.class);
        when(service.getStudyPlan(userId)).thenReturn(planResp);
        when(service.getStudyPlanSummary(userId)).thenReturn(summary);
        when(service.generateOrRefreshStudyPlan(userId)).thenReturn(planResp);

        var updateReq = mock(StudyPlanService.UpdateStudyPlanRequest.class);
        when(service.updateStudyPlan(userId, updateReq)).thenReturn(planResp);

        assertThat(controller.getPlan(auth)).isSameAs(planResp);
        assertThat(controller.getPlanSummary(auth)).isSameAs(summary);
        assertThat(controller.generatePlan(auth)).isSameAs(planResp);
        assertThat(controller.updatePlan(updateReq, auth)).isSameAs(planResp);

        var goalReq = new StudyPlanService.UpdateGoalRequest(800, null, false, 30, 600);
        when(service.updateGoal(userId, goalReq)).thenReturn(null, planResp);
        assertThat(controller.updateGoal(goalReq, auth).getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT);
        assertThat(controller.updateGoal(goalReq, auth).getStatusCode()).isEqualTo(HttpStatus.OK);
        verify(service).getStudyPlan(userId);
    }
}

