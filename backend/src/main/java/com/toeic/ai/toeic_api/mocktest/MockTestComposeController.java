package com.toeic.ai.toeic_api.mocktest;

import com.toeic.ai.toeic_api.user.UserAccountService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

@RestController
@RequestMapping("/api/admin/mock-tests/compose")
public class MockTestComposeController {

    private final MockTestComposeService composeService;
    private final UserAccountService userAccountService;

    @Autowired
    public MockTestComposeController(
            MockTestComposeService composeService,
            @Autowired(required = false) UserAccountService userAccountService) {
        this.composeService = composeService;
        this.userAccountService = userAccountService;
    }

    @GetMapping("/candidates")
    public MockTestComposeService.CandidatesResponse searchCandidates(
            @RequestParam(required = false) String part,
            @RequestParam(required = false) String difficulty,
            @RequestParam(required = false) String skill,
            @RequestParam(required = false) String origin,
            @RequestParam(required = false) String linkedVocabularyId,
            @RequestParam(required = false) String usage,
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) String sourceId,
            @RequestParam(required = false) UUID importBatchId,
            @RequestParam(defaultValue = "false") boolean groupByStimulus,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        return composeService.searchCandidates(
                part, difficulty, skill, origin, linkedVocabularyId, usage, keyword,
                sourceId, importBatchId, groupByStimulus, page, size);
    }

    @GetMapping("/{testId}")
    public MockTestComposeService.ComposedTestDetailDto getComposedTest(@PathVariable int testId) {
        return composeService.getComposedTest(testId);
    }

    @PostMapping("/draft")
    @ResponseStatus(HttpStatus.CREATED)
    public MockTestComposeService.ComposedTestDetailDto createDraft(
            @RequestBody MockTestComposeService.ComposeDraftRequest request,
            Authentication authentication) {
        return composeService.createDraft(request, resolveAdminId(authentication));
    }

    @PutMapping("/{testId}")
    public MockTestComposeService.ComposedTestDetailDto updateDraft(
            @PathVariable int testId,
            @RequestBody MockTestComposeService.ComposeDraftRequest request,
            Authentication authentication) {
        return composeService.updateDraft(testId, request, resolveAdminId(authentication));
    }

    @PostMapping("/{testId}/validate")
    public MockTestComposeService.ValidationReport validateTest(@PathVariable int testId) {
        return composeService.validateComposedTest(testId);
    }

    @PostMapping("/{testId}/publish")
    public MockTestComposeService.ComposedTestDetailDto publishTest(
            @PathVariable int testId,
            @RequestBody(required = false) MockTestComposeService.PublishComposeRequest request,
            Authentication authentication) {
        return composeService.publishComposedTest(testId, request, resolveAdminId(authentication));
    }

    @PostMapping("/{testId}/unpublish")
    public MockTestComposeService.ComposedTestDetailDto unpublishTest(
            @PathVariable int testId,
            @RequestParam(required = false) Integer expectedVersion,
            Authentication authentication) {
        return composeService.unpublishComposedTest(testId, expectedVersion, resolveAdminId(authentication));
    }

    @PostMapping("/{testId}/clone")
    @ResponseStatus(HttpStatus.CREATED)
    public MockTestComposeService.ComposedTestDetailDto cloneTest(
            @PathVariable int testId,
            Authentication authentication) {
        return composeService.cloneTestToDraft(testId, resolveAdminId(authentication));
    }

    @PostMapping("/{testId}/questions/{questionId}/upgrade-version")
    public MockTestComposeService.ComposedTestDetailDto upgradeQuestionVersion(
            @PathVariable int testId,
            @PathVariable long questionId,
            @RequestParam Integer expectedVersion,
            Authentication authentication) {
        return composeService.upgradeQuestionToLatestVersion(
                testId, questionId, expectedVersion, resolveAdminId(authentication));
    }

    @PostMapping("/auto-suggest")
    public MockTestComposeService.AutoSuggestResponse autoSuggest(
            @RequestBody(required = false) MockTestComposeService.AutoSuggestRequest request) {
        return composeService.autoSuggest(request);
    }

    private UUID resolveAdminId(Authentication authentication) {
        if (authentication == null || userAccountService == null) return null;
        try {
            return userAccountService.findManagedUser(authentication.getName()).id();
        } catch (Exception e) {
            return null;
        }
    }
}
