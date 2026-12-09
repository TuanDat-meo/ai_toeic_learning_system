package com.toeic.ai.toeic_api.config;

import java.util.ArrayList;
import java.util.Arrays;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.config.annotation.authentication.configuration.AuthenticationConfiguration;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.HttpStatusEntryPoint;
import org.springframework.security.web.context.SecurityContextHolderFilter;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

import com.toeic.ai.toeic_api.user.UserAccountService;
import com.toeic.ai.toeic_api.auth.GoogleLoginSuccessHandler;

@Configuration
public class SecurityConfig {
    @Bean
    PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    @Bean
    SecurityContextRepository securityContextRepository() {
        return new HttpSessionSecurityContextRepository();
    }

    @Bean
    FilterRegistrationBean<AccountStatusFilter> accountStatusFilterRegistration(AccountStatusFilter filter) {
        FilterRegistrationBean<AccountStatusFilter> registration = new FilterRegistrationBean<>(filter);
        registration.setEnabled(false);
        return registration;
    }

    @Bean
    AuthenticationManager authenticationManager(AuthenticationConfiguration configuration) throws Exception {
        return configuration.getAuthenticationManager();
    }

    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http, UserAccountService userAccountService,
            AccountStatusFilter accountStatusFilter,
            SecurityContextRepository contextRepository, CorsConfigurationSource corsConfigurationSource,
            ObjectProvider<ClientRegistrationRepository> clientRegistrationRepositories,
            GoogleLoginSuccessHandler googleLoginSuccessHandler) throws Exception {
        http
                .userDetailsService(userAccountService)
                .securityContext(context -> context.securityContextRepository(contextRepository))
                .cors(cors -> cors.configurationSource(corsConfigurationSource))
                .csrf(csrf -> csrf.ignoringRequestMatchers("/api/webhooks/sepay", "/api/webhooks/payos"))
                .exceptionHandling(exceptions -> exceptions.defaultAuthenticationEntryPointFor(
                        new HttpStatusEntryPoint(HttpStatus.UNAUTHORIZED),
                        request -> request.getServletPath().startsWith("/api/")))
                .authorizeHttpRequests(authorize -> authorize
                        .requestMatchers(HttpMethod.OPTIONS, "/**").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/settings/public").permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/webhooks/sepay", "/api/webhooks/payos").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/media-assets/**").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/community/**").permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/mock-tests/submit").hasRole("STUDENT")
                        .requestMatchers(HttpMethod.POST, "/api/grammar/progress").authenticated()
                        .requestMatchers("/api/admin/grammar/**").hasAnyRole("ADMIN", "TEACHER", "AUTHOR", "REVIEWER")
                        .requestMatchers(HttpMethod.POST,
                            "/api/listening/progress",
                            "/api/listening/units/progress",
                            "/api/listening/attempts")
                            .authenticated()
                        .requestMatchers("/api/auth/csrf", "/api/auth/login", "/api/auth/register",
                            "/api/auth/logout",
                            "/api/auth/google/**",
                            "/api/auth/password/forgot", "/api/auth/password/reset",
                            "/api/listening/**",
                            "/api/vocabulary/**",
                            "/api/grammar/**",
                            "/api/reading/**",
                            "/api/mock-tests/**",
                            "/oauth2/**", "/login/oauth2/**").permitAll()
                        .requestMatchers("/api/billing/**").hasRole("STUDENT")
                        .requestMatchers("/api/learning-profile/**", "/api/study-plan/**").hasRole("STUDENT")
                        .requestMatchers(HttpMethod.GET, "/api/chat/discussion").permitAll()
                        .requestMatchers("/api/chat/ai").permitAll()
                        .requestMatchers("/api/chat/**").authenticated()
                        .requestMatchers("/api/support-reports/**").authenticated()
                        .requestMatchers("/api/notifications/**").authenticated()
                        .requestMatchers("/api/community/**").authenticated()
                        .requestMatchers("/api/announcements/**").authenticated()
                        .requestMatchers("/api/question-corrections/**").authenticated()
                        .requestMatchers("/api/admin/mock-tests/compose/**",
                                "/api/admin/question-bank/v2/**",
                                "/api/admin/question-bank/aggregation/**",
                                "/api/admin/question-bank/vocabulary-links/**",
                                "/api/admin/question-bank/questions/*/new-version",
                                "/api/admin/question-bank/questions/*/approve",
                                "/api/admin/question-bank/questions/*/reject",
                                "/api/admin/question-bank/questions/approve",
                                "/api/admin/question-bank/questions/reject",
                                "/api/admin/question-bank/questions/approve-by-source",
                                "/api/admin/question-bank/questions/hash-backfill",
                                "/api/admin/question-bank/questions/groups/backfill-preview",
                                "/api/admin/question-bank/questions/stimuli/*").hasRole("ADMIN")
                        .requestMatchers(HttpMethod.GET, "/api/admin/question-bank/questions")
                            .hasAnyRole("ADMIN", "TEACHER")
                        .requestMatchers(HttpMethod.POST, "/api/admin/question-bank/questions",
                                "/api/admin/question-bank/questions/media")
                            .hasAnyRole("ADMIN", "TEACHER")
                        .requestMatchers(HttpMethod.PUT, "/api/admin/question-bank/questions/*")
                            .hasAnyRole("ADMIN", "TEACHER")
                        .requestMatchers(HttpMethod.DELETE, "/api/admin/question-bank/questions",
                                "/api/admin/question-bank/questions/*")
                            .hasAnyRole("ADMIN", "TEACHER")
                        .requestMatchers("/api/admin/question-bank/**").hasRole("ADMIN")
                        .requestMatchers("/api/admin/dashboard", "/api/admin/support/**", "/api/admin/chat/support",
                            "/api/admin/announcements", "/api/admin/announcements/**",
                            "/api/admin/settings", "/api/admin/settings/**",
                            "/api/admin/mock-tests/**", "/api/admin/reading/**",
                            "/api/admin/ai-review/**")
                            .hasAnyRole("ADMIN", "TEACHER")
                        .requestMatchers(HttpMethod.POST, "/api/admin/data/import/preview")
                            .hasAnyRole("ADMIN", "TEACHER")
                        .requestMatchers(HttpMethod.POST, "/api/admin/data/import/batches/*/items")
                            .hasAnyRole("ADMIN", "TEACHER")
                        .requestMatchers(HttpMethod.GET, "/api/admin/data/import/batches",
                            "/api/admin/data/import/batches/**")
                            .hasAnyRole("ADMIN", "TEACHER")
                        .requestMatchers(HttpMethod.PUT, "/api/admin/data/import/batches/*/items/*")
                            .hasAnyRole("ADMIN", "TEACHER")
                        .requestMatchers(HttpMethod.DELETE, "/api/admin/data/import/batches/*/items/*")
                            .hasAnyRole("ADMIN", "TEACHER")
                        .requestMatchers("/api/admin/**").hasRole("ADMIN")
                        .requestMatchers("/api/auth/**").authenticated()
                        .anyRequest().permitAll());
        if (clientRegistrationRepositories.getIfAvailable() != null) {
            http.oauth2Login(oauth -> oauth
                    .successHandler(googleLoginSuccessHandler)
                    .failureHandler(googleLoginSuccessHandler));
        }
        http.addFilterAfter(accountStatusFilter, SecurityContextHolderFilter.class);
        return http.build();
    }

    @Bean
    CorsConfigurationSource corsConfigurationSource(@Value("${app.cors.allowed-origins}") String allowedOrigins) {
        CorsConfiguration configuration = new CorsConfiguration();
        var origins = new ArrayList<String>();
        for (String origin : allowedOrigins.split(",")) {
            if (!origin.isBlank()) {
                origins.add(origin.trim());
            }
        }
        configuration.setAllowedOrigins(origins);
        configuration.setAllowedMethods(Arrays.asList("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS"));
        configuration.setAllowedHeaders(Arrays.asList("Accept", "Content-Type", "X-CSRF-TOKEN"));
        configuration.setAllowCredentials(true);

        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/**", configuration);
        return source;
    }
}
