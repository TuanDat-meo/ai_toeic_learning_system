package com.toeic.ai.toeic_api.admin;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

@SpringBootTest
class AdminDashboardControllerIntegrationTest {
    @Autowired
    private AdminDashboardController controller;

    @Test
    void returnsDashboardSummaryAndSevenRegistrationDays() {
        var dashboard = controller.getDashboard();

        assertThat(dashboard.generatedAt()).isNotBlank();
        assertThat(dashboard.system().api()).isEqualTo("UP");
        assertThat(dashboard.system().database()).isEqualTo("UP");
        assertThat(dashboard.summary()).isNotNull();
        assertThat(dashboard.summary().weeklyRegistrations()).hasSize(7);
        assertThat(dashboard.summary().recentImports()).hasSizeLessThanOrEqualTo(5);
    }
}
