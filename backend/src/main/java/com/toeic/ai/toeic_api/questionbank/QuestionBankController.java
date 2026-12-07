package com.toeic.ai.toeic_api.questionbank;

import java.util.List;
import java.util.UUID;

import com.toeic.ai.toeic_api.user.UserAccountService;
import jakarta.validation.Valid;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/api/admin/question-bank/questions")
public class QuestionBankController {
    private final QuestionBankService questionBankService;
    private final UserAccountService userAccountService;

    public QuestionBankController(QuestionBankService questionBankService) {
        this(questionBankService, null);
    }

    @Autowired
    public QuestionBankController(
            QuestionBankService questionBankService,
            @Autowired(required = false) UserAccountService userAccountService) {
        this.questionBankService = questionBankService;
        this.userAccountService = userAccountService;
    }

    @GetMapping
    public List<QuestionBankQuestion> listQuestions(
            @RequestParam(required = false) String origin,
            @RequestParam(required = false) String approvalStatus,
            @RequestParam(required = false) String sourceStatus,
            @RequestParam(required = false) String part,
            @RequestParam(defaultValue = "false") boolean includeDeleted,
            @RequestParam(defaultValue = "false") boolean duplicatesOnly,
            @RequestParam(required = false) String keyword) {
        if (origin == null && approvalStatus == null && sourceStatus == null && part == null
                && !includeDeleted && !duplicatesOnly && keyword == null) {
            return questionBankService.listQuestions();
        }
        return questionBankService.listQuestions(
                origin, approvalStatus, sourceStatus, part, includeDeleted, duplicatesOnly, keyword);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public QuestionBankQuestion createQuestion(
            @Valid @RequestBody QuestionBankQuestionRequest request,
            Authentication authentication) {
        return questionBankService.createQuestion(request, resolveAdminId(authentication));
    }

    @PostMapping(value = "/media", consumes = "multipart/form-data")
    @ResponseStatus(HttpStatus.CREATED)
    public QuestionBankService.UploadedMedia uploadMedia(@RequestParam("file") MultipartFile file) {
        return questionBankService.uploadMedia(file);
    }

    @PutMapping("/{id}")
    public QuestionBankQuestion updateQuestion(
            @PathVariable long id,
            @Valid @RequestBody QuestionBankQuestionRequest request,
            Authentication authentication) {
        return questionBankService.updateQuestion(id, request, resolveAdminId(authentication));
    }

    @PostMapping("/{id}/new-version")
    @ResponseStatus(HttpStatus.CREATED)
    public QuestionBankQuestion createNewVersion(
            @PathVariable long id,
            @RequestBody(required = false) QuestionBankQuestionRequest request,
            Authentication authentication) {
        return questionBankService.createNewVersion(id, request, resolveAdminId(authentication));
    }

    @PostMapping("/{id}/approve")
    public QuestionBankQuestion approveQuestion(
            @PathVariable long id,
            Authentication authentication) {
        return questionBankService.approveQuestion(id, resolveAdminId(authentication));
    }

    @PostMapping("/{id}/reject")
    public QuestionBankQuestion rejectQuestion(
            @PathVariable long id,
            Authentication authentication) {
        return questionBankService.rejectQuestion(id, resolveAdminId(authentication));
    }

    @PostMapping("/{id}/unapprove")
    public QuestionBankQuestion unapproveQuestion(
            @PathVariable long id,
            Authentication authentication) {
        return questionBankService.unapproveQuestion(id, resolveAdminId(authentication));
    }

    @PostMapping("/approve")
    public QuestionBankService.BulkActionResult bulkApprove(
            @RequestBody BulkIdsRequest request,
            Authentication authentication) {
        return questionBankService.bulkApprove(
                request == null ? null : request.ids(),
                resolveAdminId(authentication));
    }

    @PostMapping("/reject")
    public QuestionBankService.BulkActionResult bulkReject(
            @RequestBody BulkIdsRequest request,
            Authentication authentication) {
        return questionBankService.bulkReject(
                request == null ? null : request.ids(),
                resolveAdminId(authentication));
    }

    @PostMapping("/unapprove")
    public QuestionBankService.BulkActionResult bulkUnapprove(
            @RequestBody BulkIdsRequest request,
            Authentication authentication) {
        return questionBankService.bulkUnapprove(
                request == null ? null : request.ids(),
                resolveAdminId(authentication));
    }

    @PostMapping("/approve-by-source")
    public QuestionBankService.BulkActionResult approveBySource(
            @RequestBody ApproveBySourceRequest request,
            Authentication authentication) {
        return questionBankService.approveBySource(
                request == null ? null : request.sourceType(),
                request == null ? null : request.sourceId(),
                resolveAdminId(authentication));
    }

    @PostMapping("/hash-backfill")
    public QuestionBankService.HashBackfillResult backfillHashes(
            @RequestParam(defaultValue = "true") boolean dryRun,
            Authentication authentication) {
        return questionBankService.backfillContentHashes(dryRun, resolveAdminId(authentication));
    }

    @GetMapping("/groups/backfill-preview")
    public QuestionBankService.LegacyGroupBackfillPreviewResult previewLegacyGroups() {
        return questionBankService.previewLegacyGroupBackfill();
    }

    @PutMapping("/stimuli/{stimulusId}")
    public QuestionBankService.StimulusDto updateStimulus(
            @PathVariable long stimulusId,
            @RequestBody QuestionBankService.StimulusUpdateRequest request,
            Authentication authentication) {
        return questionBankService.updateStimulus(stimulusId, request, resolveAdminId(authentication));
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteQuestion(@PathVariable long id, Authentication authentication) {
        questionBankService.deleteQuestion(id, resolveAdminId(authentication));
    }

    @DeleteMapping
    public DeleteQuestionsResponse deleteQuestions(
            @RequestBody List<Long> ids,
            Authentication authentication) {
        return new DeleteQuestionsResponse(questionBankService.deleteQuestions(ids, resolveAdminId(authentication)));
    }

    private UUID resolveAdminId(Authentication authentication) {
        if (authentication == null || userAccountService == null) {
            return null;
        }
        try {
            return userAccountService.findManagedUser(authentication.getName()).id();
        } catch (Exception ex) {
            return null;
        }
    }

    public record DeleteQuestionsResponse(int deletedCount) {}

    public record BulkIdsRequest(List<Long> ids) {}

    public record ApproveBySourceRequest(String sourceType, String sourceId) {}
}
