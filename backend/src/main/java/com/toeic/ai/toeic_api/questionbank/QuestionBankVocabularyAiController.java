package com.toeic.ai.toeic_api.questionbank;

import java.util.UUID;

import com.toeic.ai.toeic_api.user.UserAccountService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/admin/question-bank/vocabulary-ai/jobs")
public class QuestionBankVocabularyAiController {
    private final QuestionBankVocabularyAiJobService jobService;
    private final UserAccountService userAccountService;

    public QuestionBankVocabularyAiController(
            QuestionBankVocabularyAiJobService jobService,
            @Autowired(required = false) UserAccountService userAccountService) {
        this.jobService = jobService;
        this.userAccountService = userAccountService;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.ACCEPTED)
    public QuestionBankVocabularyAiJobService.JobDto start(
            @RequestBody QuestionBankVocabularyAiJobService.StartRequest request,
            Authentication authentication) {
        return jobService.start(request, resolveAdminId(authentication));
    }

    @GetMapping("/{id}")
    public QuestionBankVocabularyAiJobService.JobDto get(@PathVariable UUID id) {
        return jobService.get(id);
    }

    private UUID resolveAdminId(Authentication authentication) {
        if (authentication == null || userAccountService == null) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Không xác định được quản trị viên.");
        }
        boolean isAdmin = authentication.getAuthorities().stream()
                .map(GrantedAuthority::getAuthority)
                .anyMatch("ROLE_ADMIN"::equals);
        if (!isAdmin) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Chỉ quản trị viên mới được thao tác.");
        }
        try {
            return userAccountService.findManagedUser(authentication.getName()).id();
        } catch (Exception exception) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN,
                    "Không xác định được quản trị viên.", exception);
        }
    }
}