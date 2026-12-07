package com.toeic.ai.toeic_api.billing;

import java.util.UUID;

import com.toeic.ai.toeic_api.user.UserAccountService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Component;

@Component
public class ContentEntitlementGuard {

    private final EntitlementService entitlementService;
    private final UserAccountService userAccountService;
    private boolean enforceContent;

    @Autowired
    public ContentEntitlementGuard(
            EntitlementService entitlementService,
            UserAccountService userAccountService,
            @Value("${entitlements.enforce-content:false}") boolean enforceContent) {
        this.entitlementService = entitlementService;
        this.userAccountService = userAccountService;
        this.enforceContent = enforceContent;
    }

    public boolean isEnforceContent() {
        return enforceContent;
    }

    public void check(Authentication authentication, String featureKey) {
        if (!enforceContent || authentication == null || !authentication.isAuthenticated()) {
            return;
        }
        boolean isAdmin = authentication.getAuthorities().stream()
                .anyMatch(a -> "ROLE_ADMIN".equals(a.getAuthority()));
        if (isAdmin) {
            return;
        }
        UUID userId = userAccountService.findManagedUser(authentication.getName()).id();
        entitlementService.assertEntitled(userId, featureKey);
    }
}
