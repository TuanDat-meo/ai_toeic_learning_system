package com.toeic.ai.toeic_api.learning;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest
@Transactional
class LearningOnboardingServiceIntegrationTest {
    @Autowired private LearningOnboardingService onboarding;
    @Autowired private JdbcTemplate jdbc;

    @Test
    void returnsDefaultEmptyStateWhenProfileDoesNotExist() {
        UUID userId = createUser();

        assertThat(onboarding.isOnboardingCompleted(userId)).isFalse();
        var state = onboarding.getOnboardingState(userId);

        assertThat(state.profileId()).isNull();
        assertThat(state.completed()).isFalse();
        assertThat(state.currentStep()).isZero();
        assertThat(state.dailyStudyMinutes()).isPositive();
        assertThat(state.studyDays()).isEmpty();
        assertThat(state.interests()).isEmpty();
    }

    @Test
    void savesDraftWithNullableFieldsAndDeduplicatesPreferences() {
        UUID userId = createUser();
        var request = new LearningOnboardingDraftRequest(
                null, null, "CAREER", "BEGINNER", null, null,
                List.of(1, 1, 3, 3), List.of("LISTENING", "LISTENING", "GRAMMAR"), 2);

        onboarding.saveDraft(userId, request);

        var state = onboarding.getOnboardingState(userId);
        assertThat(state.profileId()).isNotNull();
        assertThat(state.targetScore()).isNull();
        assertThat(state.examDate()).isNull();
        assertThat(state.dailyStudyMinutes()).isPositive();
        assertThat(state.currentStep()).isEqualTo(2);
        assertThat(state.completed()).isFalse();
        assertThat(state.studyDays()).containsExactly(1, 3);
        assertThat(state.interests()).containsExactly("GRAMMAR", "LISTENING");
    }

    @Test
    void completesOnboardingAndCreatesPersonalizedPlan() {
        UUID userId = createUser();
        var request = new LearningOnboardingRequest(
                800, LocalDate.now(ZoneId.of("Asia/Ho_Chi_Minh")).plusDays(60), "CAREER", "INTERMEDIATE", 650, 45,
                List.of(2, 4, 6), List.of("READING", "VOCABULARY"));

        onboarding.completeOnboarding(userId, request);

        var state = onboarding.getOnboardingState(userId);
        assertThat(onboarding.isOnboardingCompleted(userId)).isTrue();
        assertThat(state.completed()).isTrue();
        assertThat(state.currentStep()).isEqualTo(4);
        assertThat(state.targetScore()).isEqualTo(800);
        assertThat(state.dailyStudyMinutes()).isEqualTo(45);
        assertThat(state.studyDays()).containsExactly(2, 4, 6);
        assertThat(state.interests()).containsExactly("READING", "VOCABULARY");
    }

    private UUID createUser() {
        UUID id = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO users (id, email, password_hash, full_name, role, status)
                VALUES (?, ?, 'test-hash', 'Onboarding Test', 'STUDENT', 'ACTIVE')
                """, id, "onboarding-" + id + "@example.test");
        return id;
    }
}
