package com.toeic.ai.toeic_api.billing;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.toeic.ai.toeic_api.user.ManagedUser;
import com.toeic.ai.toeic_api.user.UserAccountService;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.security.core.Authentication;

class StudentBillingControllerTest {

    @Test
    void returnsBillingOverviewWithAndWithoutSePaySyncService() {
        SubscriptionService subscriptions = mock(SubscriptionService.class);
        PaymentTransactionService transactions = mock(PaymentTransactionService.class);
        UserAccountService users = mock(UserAccountService.class);
        SePayTransactionSyncService sePaySync = mock(SePayTransactionSyncService.class);

        UUID userId = UUID.randomUUID();
        when(users.findManagedUser("student@toeic.local"))
                .thenReturn(new ManagedUser(userId, "student@toeic.local", "Student", "STUDENT", "ACTIVE", Instant.now()));
        StudentSubscription sub = mock(StudentSubscription.class);
        when(subscriptions.findCurrentSubscription(userId)).thenReturn(sub);
        when(subscriptions.listUpcomingSubscriptions(userId)).thenReturn(List.of());
        when(transactions.listTransactionsForUser(userId)).thenReturn(List.of());

        Authentication auth = mock(Authentication.class);
        when(auth.getName()).thenReturn("student@toeic.local");

        StudentBillingController threeArg = new StudentBillingController(subscriptions, transactions, users);
        var ov1 = threeArg.overview(auth);
        assertThat(ov1.currentSubscription()).isSameAs(sub);

        StudentBillingController fourArg = new StudentBillingController(subscriptions, transactions, users, sePaySync);
        var ov2 = fourArg.overview(auth);
        assertThat(ov2.currentSubscription()).isSameAs(sub);
        verify(sePaySync).syncPendingIfThrottled();
    }
}

