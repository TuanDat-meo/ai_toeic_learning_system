package com.toeic.ai.toeic_api.questionbank;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.toeic.ai.toeic_api.user.ManagedUser;
import com.toeic.ai.toeic_api.user.UserAccountService;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.web.server.ResponseStatusException;

class QuestionBankVocabularyAiControllerTest {

    @Test
    void authorizesAdminsAndDelegatesStartAndGet() {
        QuestionBankVocabularyAiJobService jobService = mock(QuestionBankVocabularyAiJobService.class);
        UserAccountService userAccountService = mock(UserAccountService.class);
        QuestionBankVocabularyAiController controller =
                new QuestionBankVocabularyAiController(jobService, userAccountService);

        var req = new QuestionBankVocabularyAiJobService.StartRequest("set-1", List.of("w-1"), 5);
        assertThatThrownBy(() -> controller.start(req, null))
                .isInstanceOf(ResponseStatusException.class)
                .extracting(ex -> ((ResponseStatusException) ex).getStatusCode())
                .isEqualTo(HttpStatus.FORBIDDEN);

        Authentication studentAuth = mock(Authentication.class);
        doReturn(List.of(new SimpleGrantedAuthority("ROLE_USER"))).when(studentAuth).getAuthorities();
        assertThatThrownBy(() -> controller.start(req, studentAuth))
                .isInstanceOf(ResponseStatusException.class)
                .extracting(ex -> ((ResponseStatusException) ex).getStatusCode())
                .isEqualTo(HttpStatus.FORBIDDEN);

        Authentication adminAuth = mock(Authentication.class);
        doReturn(List.of(new SimpleGrantedAuthority("ROLE_ADMIN"))).when(adminAuth).getAuthorities();
        when(adminAuth.getName()).thenReturn("missing@toeic.local");
        when(userAccountService.findManagedUser("missing@toeic.local")).thenThrow(new RuntimeException("not found"));
        assertThatThrownBy(() -> controller.start(req, adminAuth))
                .isInstanceOf(ResponseStatusException.class)
                .extracting(ex -> ((ResponseStatusException) ex).getStatusCode())
                .isEqualTo(HttpStatus.FORBIDDEN);

        UUID adminId = UUID.randomUUID();
        ManagedUser admin = mock(ManagedUser.class);
        when(admin.id()).thenReturn(adminId);
        when(adminAuth.getName()).thenReturn("admin@toeic.local");
        when(userAccountService.findManagedUser("admin@toeic.local")).thenReturn(admin);

        var job = mock(QuestionBankVocabularyAiJobService.JobDto.class);
        when(jobService.start(req, adminId)).thenReturn(job);
        assertThat(controller.start(req, adminAuth)).isSameAs(job);

        UUID jobId = UUID.randomUUID();
        when(jobService.get(jobId)).thenReturn(job);
        assertThat(controller.get(jobId)).isSameAs(job);
        verify(jobService).get(jobId);
    }
}

