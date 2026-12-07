package com.toeic.ai.toeic_api.mocktest;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.util.ReflectionTestUtils;

import com.toeic.ai.toeic_api.billing.ContentEntitlementGuard;
import com.toeic.ai.toeic_api.user.ManagedUser;
import com.toeic.ai.toeic_api.user.UserAccountService;

class MockTestControllerTest {
    private final MockTestService service = mock(MockTestService.class);
    private final UserAccountService users = mock(UserAccountService.class);
    private final MockTestController controller = new MockTestController(service, users);
    private final UUID userId = UUID.randomUUID();
    private final Authentication student = UsernamePasswordAuthenticationToken.authenticated(
            "student@example.test", "", List.of(new SimpleGrantedAuthority("ROLE_STUDENT")));

    @Test
    void routesStudentAndAdminMockTestEndpoints() {
        when(users.findManagedUser("student@example.test"))
                .thenReturn(new ManagedUser(userId, "student@example.test", "Student", "STUDENT", "ACTIVE", Instant.now()));

        controller.listTests("ETS-1", student);
        controller.listTests(null, null);
        controller.listAdminTests("ETS-1", student);
        controller.getQuestions(3);
        controller.createTest(null);
        controller.updateTest(3, null);
        controller.deleteTest(3);
        controller.checkImportDuplicate(null);
        controller.importTest(null);
        controller.submitAttempt(null, student);
        controller.submitAttempt(null, null);
        controller.listSubmissions(3);
        controller.deleteSubmission(userId);
        controller.clearMyAttempts(3, student);
        controller.listVisibleCollections();
        controller.listAdminCollections();
        controller.createCollection(null);
        controller.updateCollection("vol1", null);
        controller.deleteCollection("vol1", null);
        controller.getScoringConfig();
        controller.updateScoringConfig(null);

        verify(service).listPublishedTests("ETS-1", userId);
        verify(service).listPublishedTests(null, null);
        verify(service).listTests("ETS-1", userId);
        verify(service).getTestQuestions(3);
        verify(service).createTest(null);
        verify(service).updateTest(3, null);
        verify(service).deleteTest(3);
        verify(service).checkImportDuplicates(null);
        verify(service).importMockTest(null);
        verify(service).submitAttempt(userId, null);
        verify(service).submitAttempt(null, null);
        verify(service).listAllSubmissions(3);
        verify(service).deleteSubmission(userId);
        verify(service).clearUserAttempts(3, userId);
        verify(service).listVisibleCollections();
        verify(service).listAllCollections();
        verify(service).createCollection(null);
        verify(service).updateCollection("vol1", null);
        verify(service).deleteCollection("vol1", null);
        verify(service).getScoringConfig();
        verify(service).updateScoringConfig(null);
    }

    @Test
    void guardsQuestionReadsAndSubmissionsWithTheMatchingMockTestFeature() {
        ContentEntitlementGuard guard = mock(ContentEntitlementGuard.class);
        ReflectionTestUtils.setField(controller, "contentEntitlementGuard", guard);

        controller.getQuestions(3, "EXAM", student);
        controller.getQuestions(3, "PRACTICE", student);
        controller.submitAttempt(null, student);

        verify(guard, org.mockito.Mockito.times(2)).check(student, "MOCK_TEST_EXAM");
        verify(guard).check(student, "MOCK_TEST_PRACTICE");
        verify(service, org.mockito.Mockito.times(2)).getTestQuestions(3);
    }
}
