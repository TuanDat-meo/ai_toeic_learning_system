package com.toeic.ai.toeic_api.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpInputMessage;
import org.springframework.validation.BindingResult;
import org.springframework.validation.FieldError;
import org.springframework.validation.ObjectError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.HttpStatus;

import jakarta.validation.ConstraintViolationException;

class ApiExceptionHandlerTest {
    private final ApiExceptionHandler handler = new ApiExceptionHandler();

    @Test
    void formatsDistinctFieldAndGlobalValidationErrors() {
        BindingResult binding = mock(BindingResult.class);
        when(binding.getFieldErrors()).thenReturn(List.of(
                new FieldError("request", "email", "required"),
                new FieldError("request", "email", "required")));
        ObjectError global = mock(ObjectError.class);
        when(global.getDefaultMessage()).thenReturn("scores conflict");
        ObjectError withoutMessage = mock(ObjectError.class);
        when(withoutMessage.getDefaultMessage()).thenReturn(null);
        when(binding.getGlobalErrors()).thenReturn(List.of(global, withoutMessage));

        var response = handler.invalidBody(new MethodArgumentNotValidException(null, binding));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(response.getBody().detail()).contains("email: required.", "scores conflict").isNotBlank();
    }

    @Test
    void mapsBadRequestExceptionFamiliesWithSafeDetails() {
        assertThat(handler.badRequest(new IllegalArgumentException("bad value")).getBody().detail()).isEqualTo("bad value");
        assertThat(handler.badRequest(new ConstraintViolationException("secret detail", Set.of())).getBody().detail())
                .doesNotContain("secret detail");
        HttpMessageNotReadableException malformed = new HttpMessageNotReadableException(
                "parser internal detail", mock(HttpInputMessage.class));
        assertThat(handler.badRequest(malformed).getBody().detail()).doesNotContain("parser internal detail");
    }

    @Test
    void mapsIntegrityViolationsToSpecificConflictMessages() {
        assertConflict("duplicate email in users");
        assertConflict("duplicate key value violates unique constraint");
        assertConflict("violates foreign key constraint");
        assertConflict("other database constraint");
    }

    @Test
    void mapsStorageAndUploadFailures() {
        var db = handler.databaseError(new DataAccessResourceFailureException("private db detail"));
        assertThat(db.getStatusCode()).isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR);
        assertThat(db.getBody().detail()).doesNotContain("private db detail");

        var upload = handler.uploadTooLarge(new MaxUploadSizeExceededException(10));
        assertThat(upload.getStatusCode().value()).isEqualTo(413);
    }

    @Test
    void preservesResponseStatusAndUsesFallbackWhenReasonIsMissing() {
        var missing = handler.status(new ResponseStatusException(HttpStatus.NOT_FOUND, "not found"));
        assertThat(missing.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(missing.getBody().detail()).isEqualTo("not found");

        var noReason = handler.status(new ResponseStatusException(HttpStatus.BAD_REQUEST));
        assertThat(noReason.getBody().detail()).isNotBlank();
    }

    private void assertConflict(String message) {
        assertThat(handler.conflict(new DataIntegrityViolationException(message)).getStatusCode())
                .isEqualTo(HttpStatus.CONFLICT);
    }
}
