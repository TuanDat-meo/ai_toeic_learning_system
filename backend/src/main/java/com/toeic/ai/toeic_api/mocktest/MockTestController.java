package com.toeic.ai.toeic_api.mocktest;

import java.util.List;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.toeic.ai.toeic_api.user.UserAccountService;

@RestController
public class MockTestController {

    private final MockTestService mockTestService;
    private final UserAccountService userAccountService;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.toeic.ai.toeic_api.billing.ContentEntitlementGuard contentEntitlementGuard;

    public MockTestController(MockTestService mockTestService, UserAccountService userAccountService) {
        this.mockTestService = mockTestService;
        this.userAccountService = userAccountService;
    }

    @GetMapping("/api/mock-tests")
    public List<MockTestItem> listTests(@RequestParam(required = false) String volId, Authentication authentication) {
        UUID userId = extractUserId(authentication);
        return mockTestService.listPublishedTests(volId, userId);
    }

    @GetMapping("/api/admin/mock-tests")
    public List<MockTestItem> listAdminTests(@RequestParam(required = false) String volId, Authentication authentication) {
        UUID userId = extractUserId(authentication);
        return mockTestService.listTests(volId, userId);
    }

    @GetMapping("/api/mock-tests/{testId}/questions")
    public List<MockTestQuestion> getQuestions(
            @PathVariable int testId,
            @RequestParam(defaultValue = "PRACTICE") String mode,
            Authentication authentication) {
        if (contentEntitlementGuard != null) {
            contentEntitlementGuard.check(authentication, featureKeyForMode(mode));
        }
        return mockTestService.getTestQuestions(testId);
    }

    public List<MockTestQuestion> getQuestions(int testId) {
        return getQuestions(testId, "PRACTICE", null);
    }

    @PostMapping("/api/admin/mock-tests/import/check-duplicate")
    public MockTestDuplicateCheckResponse checkImportDuplicate(@RequestBody MockTestImportRequest request) {
        return mockTestService.checkImportDuplicates(request);
    }

    @PostMapping("/api/admin/mock-tests/import")
    @ResponseStatus(HttpStatus.CREATED)
    public MockTestImportResult importTest(@RequestBody MockTestImportRequest request) {
        return mockTestService.importMockTest(request);
    }

    @PostMapping("/api/admin/mock-tests")
    @ResponseStatus(HttpStatus.CREATED)
    public MockTestItem createTest(@RequestBody MockTestUpsertRequest request) {
        return mockTestService.createTest(request);
    }

    @PutMapping("/api/admin/mock-tests/{testId}")
    public MockTestItem updateTest(@PathVariable int testId, @RequestBody MockTestUpsertRequest request) {
        return mockTestService.updateTest(testId, request);
    }

    @DeleteMapping("/api/admin/mock-tests/{testId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteTest(@PathVariable int testId) {
        mockTestService.deleteTest(testId);
    }

    @PostMapping("/api/mock-tests/submit")
    @ResponseStatus(HttpStatus.CREATED)
    public MockTestAttempt submitAttempt(@RequestBody SubmitMockTestRequest request, Authentication authentication) {
        if (contentEntitlementGuard != null) {
            contentEntitlementGuard.check(authentication, "MOCK_TEST_EXAM");
        }
        UUID userId = extractUserId(authentication);
        return mockTestService.submitAttempt(userId, request);
    }

    @GetMapping("/api/admin/mock-tests/submissions")
    public List<MockTestSubmissionDto> listSubmissions(@RequestParam(required = false) Integer testId) {
        return mockTestService.listAllSubmissions(testId);
    }

    @DeleteMapping("/api/admin/mock-tests/submissions/{submissionId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteSubmission(@PathVariable UUID submissionId) {
        mockTestService.deleteSubmission(submissionId);
    }

    @DeleteMapping("/api/mock-tests/{testId}/attempts")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void clearMyAttempts(@PathVariable int testId, Authentication authentication) {
        UUID userId = extractUserId(authentication);
        mockTestService.clearUserAttempts(testId, userId);
    }

    @GetMapping("/api/mock-tests/collections")
    public List<MockTestCollectionDto> listVisibleCollections() {
        return mockTestService.listVisibleCollections();
    }

    @GetMapping("/api/admin/mock-tests/collections")
    public List<MockTestCollectionDto> listAdminCollections() {
        return mockTestService.listAllCollections();
    }

    @PostMapping("/api/admin/mock-tests/collections")
    @ResponseStatus(HttpStatus.CREATED)
    public MockTestCollectionDto createCollection(@RequestBody MockTestCollectionUpsertRequest request) {
        return mockTestService.createCollection(request);
    }

    @PutMapping("/api/admin/mock-tests/collections/{id}")
    public MockTestCollectionDto updateCollection(
            @PathVariable String id,
            @RequestBody MockTestCollectionUpsertRequest request) {
        return mockTestService.updateCollection(id, request);
    }

    @DeleteMapping("/api/admin/mock-tests/collections/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteCollection(
            @PathVariable String id,
            @RequestParam(required = false) String moveTestsToVolId) {
        mockTestService.deleteCollection(id, moveTestsToVolId);
    }

    @GetMapping("/api/mock-tests/scoring-config")
    public MockTestScoringConfigDto getScoringConfig() {
        return mockTestService.getScoringConfig();
    }

    @PutMapping("/api/admin/mock-tests/scoring-config")
    public MockTestScoringConfigDto updateScoringConfig(@RequestBody MockTestScoringConfigDto request) {
        return mockTestService.updateScoringConfig(request);
    }

    private UUID extractUserId(Authentication authentication) {
        if (authentication == null || !authentication.isAuthenticated() || "anonymousUser".equals(authentication.getName())) {
            return null;
        }
        try {
            return userAccountService.findManagedUser(authentication.getName()).id();
        } catch (Exception e) {
            return null;
        }
    }

    private String featureKeyForMode(String mode) {
        if ("EXAM".equalsIgnoreCase(mode)) {
            return "MOCK_TEST_EXAM";
        }
        if ("PRACTICE".equalsIgnoreCase(mode)) {
            return "MOCK_TEST_PRACTICE";
        }
        throw new org.springframework.web.server.ResponseStatusException(
                HttpStatus.BAD_REQUEST, "Chế độ đề thi không hợp lệ.");
    }
}
