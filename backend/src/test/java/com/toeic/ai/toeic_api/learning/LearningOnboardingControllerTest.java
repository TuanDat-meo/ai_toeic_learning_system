package com.toeic.ai.toeic_api.learning;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

import java.time.Instant;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.core.Authentication;
import org.springframework.web.server.ResponseStatusException;

import com.toeic.ai.toeic_api.user.ManagedUser;
import com.toeic.ai.toeic_api.user.UserAccountService;

class LearningOnboardingControllerTest {
    private LearningOnboardingService onboarding;
    private UserAccountService users;
    private LearningOnboardingController controller;
    private Authentication auth;
    private final UUID userId = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        onboarding = mock(LearningOnboardingService.class);
        users = mock(UserAccountService.class);
        controller = new LearningOnboardingController(onboarding, users);
        auth = mock(Authentication.class);
        when(auth.getName()).thenReturn("student@test.local");
        when(users.findManagedUser("student@test.local"))
                .thenReturn(new ManagedUser(userId, "student@test.local", "Student", "STUDENT", "ACTIVE", Instant.now()));
    }

    @Test
    void allowsStudentToReadSaveDraftAndCompleteOnboarding() {
        controller.status(auth);
        controller.saveDraft(null, auth);
        controller.complete(null, auth);
        verify(onboarding).getOnboardingState(userId);
        verify(onboarding).saveDraft(userId, null);
        verify(onboarding).completeOnboarding(userId, null);
    }

    @Test
    void rejectsNonStudentRoles() {
        when(users.findManagedUser("student@test.local"))
                .thenReturn(new ManagedUser(userId, "staff@test.local", "Staff", "ADMIN", "ACTIVE", Instant.now()));
        assertThatThrownBy(() -> controller.status(auth)).isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(() -> controller.saveDraft(null, auth)).isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(() -> controller.complete(null, auth)).isInstanceOf(ResponseStatusException.class);
        verifyNoInteractions(onboarding);
    }
}
