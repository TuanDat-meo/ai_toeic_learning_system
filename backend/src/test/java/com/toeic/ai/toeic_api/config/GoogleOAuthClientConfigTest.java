package com.toeic.ai.toeic_api.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.ConditionContext;
import org.springframework.core.type.AnnotatedTypeMetadata;
import org.springframework.mock.env.MockEnvironment;

class GoogleOAuthClientConfigTest {

    @Test
    void matchesOnlyWhenBothGoogleCredentialsAreConfiguredAndBuildsRepository() {
        var condition = new GoogleOAuthClientConfig.GoogleCredentialsConfigured();
        ConditionContext context = mock(ConditionContext.class);
        AnnotatedTypeMetadata metadata = mock(AnnotatedTypeMetadata.class);

        MockEnvironment env = new MockEnvironment();
        when(context.getEnvironment()).thenReturn(env);
        assertThat(condition.matches(context, metadata)).isFalse();

        env.setProperty("GOOGLE_CLIENT_ID", "client-id");
        assertThat(condition.matches(context, metadata)).isFalse();

        env.setProperty("GOOGLE_CLIENT_SECRET", "client-secret");
        assertThat(condition.matches(context, metadata)).isTrue();

        var repo = new GoogleOAuthClientConfig().clientRegistrationRepository("client-id", "client-secret");
        assertThat(repo.findByRegistrationId("google")).isNotNull();
    }
}

