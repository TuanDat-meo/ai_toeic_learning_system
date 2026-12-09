package com.toeic.ai.toeic_api.questionbank;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class QuestionBankStatusResolverTest {
    @Test
    void publishedDirectSourceIsApproved() {
        var result = QuestionBankStatusResolver.resolveEffectiveStatus(
                false, "DRAFT", false, true, false, false, false);
        assertThat(result.approvalStatus()).isEqualTo("APPROVED");
    }

    @Test
    void draftSourceIsDraft() {
        var result = QuestionBankStatusResolver.resolveEffectiveStatus(
                false, "DRAFT", false, false, false, false, false);
        assertThat(result.approvalStatus()).isEqualTo("DRAFT");
    }

    @Test
    void adminDecisionIsNotOverridden() {
        var result = QuestionBankStatusResolver.resolveEffectiveStatus(
                true, "REJECTED", false, true, false, false, false);
        assertThat(result.approvalStatus()).isEqualTo("REJECTED");
    }

    @Test
    void missingRequiredDataKeepsDraft() {
        var result = QuestionBankStatusResolver.resolveEffectiveStatus(
                false, "APPROVED", false, true, true, false, false);
        assertThat(result.approvalStatus()).isEqualTo("DRAFT");
        assertThat(result.statusReason()).contains("Thiếu dữ liệu");
    }

    @Test
    void aiAndImportStayDraft() {
        var result = QuestionBankStatusResolver.resolveEffectiveStatus(
                false, "APPROVED", false, true, false, false, true);
        assertThat(result.approvalStatus()).isEqualTo("DRAFT");
    }
}
