package com.toeic.ai.toeic_api.learning;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@SpringBootTest
@Transactional
class StudyPlanServiceIntegrationTest {
    private static final ZoneId VIETNAM_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");

    @Autowired private StudyPlanService service;
    @Autowired private JdbcTemplate jdbc;

    @Test
    void generatesPlanFromOnboardingAndPersistsWeeklyTargetsAndGoal() {
        UUID user = createUserAndProfile(900, 650, 60, LocalDate.now(VIETNAM_ZONE).plusDays(28),
                List.of("LISTENING", "VOCABULARY", "GRAMMAR"));

        var plan = service.generateOrRefreshStudyPlan(user);

        assertThat(plan.planId()).isNotNull();
        assertThat(plan.targetScore()).isEqualTo(900);
        assertThat(plan.baselineScore()).isEqualTo(650);
        assertThat(plan.baselineSource()).isEqualTo("SELF_REPORTED");
        assertThat(plan.daysRemaining()).isEqualTo(28);
        assertThat(plan.recommendedMockTestsPerWeek()).isEqualTo(2);
        assertThat(plan.recommendedListeningMinutes()).isGreaterThan(plan.recommendedReadingMinutes());
        assertThat(plan.weeklyTargets()).isNotEmpty();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM vocabulary_daily_goals WHERE user_id = ?", Integer.class, user)).isEqualTo(1);

        var summary = service.getStudyPlanSummary(user);
        assertThat(summary.targetScore()).isEqualTo(900);
        assertThat(summary.progressPercent()).isZero();
    }

    @Test
    void updatesPlanWithClampedValuesAndRecordsAdjustment() {
        UUID user = createUserAndProfile(750, 500, 45, LocalDate.now(VIETNAM_ZONE).plusDays(180), List.of("READING"));
        var created = service.generateOrRefreshStudyPlan(user);

        var updated = service.updateStudyPlan(user, new StudyPlanService.UpdateStudyPlanRequest(
                500, -10, 100, 999, 181, 9));

        assertThat(updated.planId()).isEqualTo(created.planId());
        assertThat(updated.recommendedNewWords()).isEqualTo(100);
        assertThat(updated.recommendedReview()).isZero();
        assertThat(updated.recommendedGrammar()).isEqualTo(50);
        assertThat(updated.recommendedListeningMinutes()).isEqualTo(180);
        assertThat(updated.recommendedReadingMinutes()).isEqualTo(180);
        assertThat(updated.recommendedMockTestsPerWeek()).isEqualTo(7);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM study_plan_adjustments WHERE plan_id = ? AND reason = 'USER_EDIT'", Integer.class, created.planId()))
                .isEqualTo(1);
    }

    @Test
    void returnsEmptySummaryAndNotFoundWhenNoPlanOrOnboardingExists() {
        UUID user = createUser();
        assertThatThrownBy(() -> service.getStudyPlan(user)).isInstanceOf(ResponseStatusException.class);
        assertThat(service.getStudyPlanSummary(user).targetScore()).isZero();
        assertThatThrownBy(() -> service.generateOrRefreshStudyPlan(user)).isInstanceOf(ResponseStatusException.class);
    }

    private UUID createUserAndProfile(int target, int recent, int minutes, LocalDate examDate, List<String> interests) {
        UUID user = createUser();
        UUID profile = jdbc.queryForObject("""
                INSERT INTO learning_profiles (user_id, target_score, recent_score, current_level, daily_study_minutes,
                                               exam_date, onboarding_completed)
                VALUES (?, ?, ?, 'INTERMEDIATE', ?, ?, TRUE)
                RETURNING id
                """, UUID.class, user, target, recent, minutes, java.sql.Date.valueOf(examDate));
        for (String interest : interests) {
            jdbc.update("INSERT INTO learning_profile_interests (learning_profile_id, interest) VALUES (?, ?)", profile, interest);
        }
        jdbc.update("INSERT INTO learning_profile_study_days (learning_profile_id, day_of_week) VALUES (?, 1), (?, 3), (?, 5)", profile, profile, profile);
        return user;
    }

    private UUID createUser() {
        return jdbc.queryForObject("""
                INSERT INTO users (email, password_hash, full_name, role, status)
                VALUES (?, 'unused', 'Study plan test student', 'STUDENT', 'ACTIVE')
                RETURNING id
                """, UUID.class, UUID.randomUUID() + "@example.test");
    }
}
