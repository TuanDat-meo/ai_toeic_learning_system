package com.toeic.ai.toeic_api.community;

import static org.mockito.Mockito.*;

import java.time.Instant;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.core.Authentication;

import com.toeic.ai.toeic_api.user.ManagedUser;
import com.toeic.ai.toeic_api.user.UserAccountService;

class CommunityControllerTest {
    private CommunityService community;
    private UserAccountService users;
    private CommunityController controller;
    private final UUID userId = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        community = mock(CommunityService.class);
        users = mock(UserAccountService.class);
        controller = new CommunityController(community, users);
    }

    @Test
    void allowsPublicReadAndDelegatesPostAndCommentCreationToAuthenticatedUser() {
        Authentication auth = mock(Authentication.class);
        when(auth.getName()).thenReturn("student@test.local");
        when(users.findManagedUser("student@test.local"))
                .thenReturn(new ManagedUser(userId, "student@test.local", "Student", "STUDENT", "ACTIVE", Instant.now()));
        CreateCommunityPostRequest post = new CreateCommunityPostRequest("Question", "A valid community question", "QUESTION", null);

        controller.list();
        controller.get(UUID.randomUUID());
        controller.comments(UUID.randomUUID());
        controller.create(post, auth);
        controller.comment(UUID.randomUUID(), new CreateCommunityCommentRequest("Useful reply"), auth);

        verify(community).list();
        verify(community).create(post, userId);
        verify(community).addComment(any(), eq(userId), eq("Useful reply"));
    }

    @Test
    void passesAdminPrivilegeOnlyForAdminOrTeacherWhenDeleting() {
        Authentication auth = mock(Authentication.class);
        when(auth.getName()).thenReturn("student@test.local");
        when(users.findManagedUser("student@test.local"))
                .thenReturn(new ManagedUser(userId, "student@test.local", "Student", "STUDENT", "ACTIVE", Instant.now()));
        UUID postId = UUID.randomUUID();

        controller.delete(postId, auth);

        verify(community).delete(postId, userId, false);
        when(users.findManagedUser("student@test.local"))
                .thenReturn(new ManagedUser(userId, "student@test.local", "Teacher", "TEACHER", "ACTIVE", Instant.now()));
        controller.delete(postId, auth);
        verify(community).delete(postId, userId, true);
    }
}
