package com.toeic.ai.toeic_api;

import static org.assertj.core.api.Assertions.assertThat;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;
import org.mockito.Mockito;
import org.springframework.boot.SpringApplication;
import org.springframework.context.ConfigurableApplicationContext;

class ToeicApiApplicationUnitTest {

    @Test
    void mainDelegatesToSpringApplicationRunAndSetsIpv4Properties() {
        ToeicApiApplication app = new ToeicApiApplication();
        assertThat(app).isNotNull();
        assertThat(System.getProperty("java.net.preferIPv4Stack")).isEqualTo("true");
        assertThat(System.getProperty("java.net.preferIPv4Addresses")).isEqualTo("true");

        String[] args = new String[] { "--spring.main.banner-mode=off" };
        ConfigurableApplicationContext context = Mockito.mock(ConfigurableApplicationContext.class);
        try (MockedStatic<SpringApplication> mocked = Mockito.mockStatic(SpringApplication.class)) {
            mocked.when(() -> SpringApplication.run(ToeicApiApplication.class, args)).thenReturn(context);

            ToeicApiApplication.main(args);

            mocked.verify(() -> SpringApplication.run(ToeicApiApplication.class, args));
        }
    }
}

