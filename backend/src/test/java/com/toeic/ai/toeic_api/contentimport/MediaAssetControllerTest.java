package com.toeic.ai.toeic_api.contentimport;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.sql.ResultSet;
import java.util.Arrays;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.ResultSetExtractor;
import org.springframework.web.server.ResponseStatusException;

class MediaAssetControllerTest {
    private final UUID id = UUID.randomUUID();

    @Test
    void servesWholeAssetAndValidPartialRange() {
        StubJdbcTemplate jdbc = new StubJdbcTemplate(new byte[] {0, 1, 2, 3, 4}, true, true);
        MediaAssetController controller = new MediaAssetController(jdbc);

        var full = controller.getAsset(id, null);
        var partial = controller.getAsset(id, " bytes=1-3 ");
        var openEnded = controller.getAsset(id, "bytes=3-");

        assertThat(full.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(full.getBody()).containsExactly((byte) 0, (byte) 1, (byte) 2, (byte) 3, (byte) 4);
        assertThat(full.getHeaders().getFirst(HttpHeaders.ACCEPT_RANGES)).isEqualTo("bytes");
        assertThat(partial.getStatusCode()).isEqualTo(HttpStatus.PARTIAL_CONTENT);
        assertThat(partial.getBody()).containsExactly((byte) 1, (byte) 2, (byte) 3);
        assertThat(partial.getHeaders().getFirst(HttpHeaders.CONTENT_RANGE)).isEqualTo("bytes 1-3/5");
        assertThat(openEnded.getBody()).containsExactly((byte) 3, (byte) 4);
    }

    @Test
    void returnsNotFoundAndUnsatisfiableForMissingUnavailableOrInvalidRanges() {
        MediaAssetController missing = new MediaAssetController(new StubJdbcTemplate(new byte[0], false, false));
        MediaAssetController unavailable = new MediaAssetController(new StubJdbcTemplate(new byte[5], true, false));
        assertNotFound(() -> missing.getAsset(id, null));
        assertNotFound(() -> unavailable.getAsset(id, null));

        MediaAssetController present = new MediaAssetController(new StubJdbcTemplate(new byte[5], true, true));
        assertUnsatisfiable(present.getAsset(id, "items=1-2"));
        assertUnsatisfiable(present.getAsset(id, "bytes=8-"));
        assertUnsatisfiable(present.getAsset(id, "bytes=3-1"));
        var response = present.getAsset(id, "bytes=2-99");
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.PARTIAL_CONTENT);
        assertThat(response.getHeaders().getFirst(HttpHeaders.CONTENT_RANGE)).isEqualTo("bytes 2-4/5");
    }

    private void assertNotFound(Runnable action) {
        assertThatThrownBy(action::run).isInstanceOf(ResponseStatusException.class)
                .satisfies(error -> assertThat(((ResponseStatusException) error).getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND));
    }

    private void assertUnsatisfiable(org.springframework.http.ResponseEntity<byte[]> response) {
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.REQUESTED_RANGE_NOT_SATISFIABLE);
        assertThat(response.getHeaders().getFirst(HttpHeaders.CONTENT_RANGE)).isEqualTo("bytes */5");
    }

    private static final class StubJdbcTemplate extends JdbcTemplate {
        private final byte[] content;
        private final boolean found;
        private final boolean available;

        private StubJdbcTemplate(byte[] content, boolean found, boolean available) {
            this.content = content;
            this.found = found;
            this.available = available;
        }

        @Override
        public <T> T query(String sql, ResultSetExtractor<T> extractor, Object... args) {
            try {
                ResultSet resultSet = mock(ResultSet.class);
                when(resultSet.next()).thenReturn(found);
                if (found) {
                    when(resultSet.getString("content_type")).thenReturn("audio/mpeg");
                    when(resultSet.getLong("size_bytes")).thenReturn((long) content.length);
                    when(resultSet.getBoolean("available")).thenReturn(available);
                }
                return extractor.extractData(resultSet);
            } catch (Exception error) {
                throw new IllegalStateException(error);
            }
        }

        @Override
        @SuppressWarnings("unchecked")
        public <T> T queryForObject(String sql, Class<T> requiredType, Object... args) {
            if (args.length == 1) return (T) content;
            int start = (Integer) args[0] - 1;
            int length = (Integer) args[1];
            return (T) Arrays.copyOfRange(content, start, start + length);
        }
    }
}
