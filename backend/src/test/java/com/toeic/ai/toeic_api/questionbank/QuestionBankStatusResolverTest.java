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

    @Test
    void coversLockedApprovedRejectedAndDifficultyNormalization() {
        assertThat(QuestionBankStatusResolver.resolveEffectiveStatus(
                true, "APPROVED", false, false, false, false, false).approvalStatus()).isEqualTo("APPROVED");
        assertThat(QuestionBankStatusResolver.resolveEffectiveStatus(
                true, "DRAFT", false, false, false, false, false).approvalStatus()).isEqualTo("DRAFT");
        assertThat(QuestionBankStatusResolver.resolveEffectiveStatus(
                false, "DRAFT", true, true, false, false, false).approvalStatus()).isEqualTo("REJECTED");
        assertThat(QuestionBankStatusResolver.resolveEffectiveStatus(
                false, "APPROVED", false, true, true, true, false).approvalStatus()).isEqualTo("APPROVED");
        assertThat(QuestionBankStatusResolver.resolveEffectiveStatus(
                false, "APPROVED", false, false, false, true, false).approvalStatus()).isEqualTo("APPROVED");

        assertThat(QuestionBankStatusResolver.isValidDifficulty(null)).isFalse();
        assertThat(QuestionBankStatusResolver.isValidDifficulty("650-750")).isTrue();
        assertThat(QuestionBankStatusResolver.isValidDifficulty("BAD")).isFalse();

        assertThat(QuestionBankStatusResolver.normalizeDifficultySource(null)).isEqualTo("RULE_BASED");
        assertThat(QuestionBankStatusResolver.normalizeDifficultySource("source")).isEqualTo("SOURCE");
        assertThat(QuestionBankStatusResolver.normalizeDifficultySource("ai_estimated")).isEqualTo("AI_ESTIMATED");
        assertThat(QuestionBankStatusResolver.normalizeDifficultySource("manual")).isEqualTo("MANUAL");
        assertThat(QuestionBankStatusResolver.normalizeDifficultySource("other")).isEqualTo("RULE_BASED");
    }
}
