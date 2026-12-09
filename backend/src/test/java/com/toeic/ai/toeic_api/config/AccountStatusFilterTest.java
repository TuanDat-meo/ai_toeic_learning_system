package com.toeic.ai.toeic_api.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import jakarta.servlet.FilterChain;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UsernameNotFoundException;

import com.toeic.ai.toeic_api.user.UserAccountService;

class AccountStatusFilterTest {

    private final UserAccountService userAccountService = mock(UserAccountService.class);
    private final AccountStatusFilter filter = new AccountStatusFilter(userAccountService);

    @org.junit.jupiter.api.BeforeEach
    void setUp() {
        SecurityContextHolder.clearContext();
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void passesThroughUnauthenticatedRequests() throws Exception {
        MockHttpServletRequest req = new MockHttpServletRequest();
        MockHttpServletResponse res = new MockHttpServletResponse();
        FilterChain chain = mock(FilterChain.class);

        filter.doFilter(req, res, chain);

        verify(chain).doFilter(req, res);
    }

    @Test
    void expiresSessionWhenUserMissingDisabledOrSessionVersionMismatched() throws Exception {
        UserDetails active = User.withUsername("u@test.com").password("h").roles("STUDENT").build();
        UserDetails disabled = User.withUsername("u@test.com").password("h").roles("STUDENT").disabled(true).build();
        FilterChain chain = mock(FilterChain.class);

        // Missing user
        SecurityContextHolder.getContext().setAuthentication(
                UsernamePasswordAuthenticationToken.authenticated(active, null, active.getAuthorities()));
        when(userAccountService.loadUserByUsername("u@test.com")).thenThrow(new UsernameNotFoundException("missing"));
        MockHttpServletRequest req1 = new MockHttpServletRequest();
        req1.getSession(true);
        MockHttpServletResponse res1 = new MockHttpServletResponse();
        filter.doFilter(req1, res1, chain);
        assertThat(res1.getStatus()).isEqualTo(401);
        assertThat(res1.getContentAsString()).contains("Tài khoản không còn hoạt động");

        // Disabled user
        SecurityContextHolder.getContext().setAuthentication(
                UsernamePasswordAuthenticationToken.authenticated(active, null, active.getAuthorities()));
        org.mockito.Mockito.doReturn(disabled).when(userAccountService).loadUserByUsername("u@test.com");
        MockHttpServletResponse res2 = new MockHttpServletResponse();
        filter.doFilter(new MockHttpServletRequest(), res2, chain);
        assertThat(res2.getStatus()).isEqualTo(401);

        // Session version mismatch
        SecurityContextHolder.getContext().setAuthentication(
                UsernamePasswordAuthenticationToken.authenticated(active, null, active.getAuthorities()));
        org.mockito.Mockito.doReturn(active).when(userAccountService).loadUserByUsername("u@test.com");
        when(userAccountService.getSessionVersion("u@test.com")).thenReturn(5L);
        MockHttpServletRequest req3 = new MockHttpServletRequest();
        req3.getSession(true).setAttribute(UserAccountService.SESSION_VERSION_ATTRIBUTE, 4L);
        MockHttpServletResponse res3 = new MockHttpServletResponse();
        filter.doFilter(req3, res3, chain);
        assertThat(res3.getStatus()).isEqualTo(401);
        verify(chain, never()).doFilter(req3, res3);
    }

    @Test
    void initializesSessionVersionAndRefreshesAuthenticationForActiveUser() throws Exception {
        UserDetails active = User.withUsername("ok@test.com").password("h").roles("STUDENT").build();
        SecurityContextHolder.getContext().setAuthentication(
                UsernamePasswordAuthenticationToken.authenticated(active, null, active.getAuthorities()));
        when(userAccountService.loadUserByUsername("ok@test.com")).thenReturn(active);
        when(userAccountService.getSessionVersion("ok@test.com")).thenReturn(2L);

        MockHttpServletRequest req = new MockHttpServletRequest();
        MockHttpServletResponse res = new MockHttpServletResponse();
        FilterChain chain = mock(FilterChain.class);

        filter.doFilter(req, res, chain);

        assertThat(req.getSession(false).getAttribute(UserAccountService.SESSION_VERSION_ATTRIBUTE)).isEqualTo(2L);
        assertThat(SecurityContextHolder.getContext().getAuthentication().getName()).isEqualTo("ok@test.com");
        verify(chain).doFilter(req, res);
    }
}
