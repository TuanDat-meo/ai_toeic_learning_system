package com.toeic.ai.toeic_api.contentimport;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.containsString;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;
import org.apache.poi.xwpf.usermodel.XWPFDocument;

import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;

class ContentImportUploadServiceTest {
    private final S3Client s3Client = mock(S3Client.class);
    private final ContentImportUploadService service = new ContentImportUploadService(
            s3Client, RestClient.builder(), "toeic-content", "https://cdn.example.com", "http://localhost:8001");

    @Test
    void uploadsOnlyMediaSupportedForTheSelectedContentType() {
        var file = new MockMultipartFile("file", "pronunciation.mp3", "audio/mpeg", new byte[] { 1, 2, 3 });

        var result = service.uploadMedia(ContentType.VOCABULARY, file);

        assertThat(result.url()).startsWith("https://cdn.example.com/content-import/vocabulary/");
        assertThat(result.url()).endsWith(".mp3");
        verify(s3Client).putObject(any(PutObjectRequest.class), any(RequestBody.class));
    }

    @Test
    void questionImagesAreUploadedForTheImageUrlField() {
        var file = new MockMultipartFile("file", "question.webp", "image/webp", new byte[] { 1, 2, 3 });

        var result = service.uploadMedia(ContentType.QUESTION, file);

        assertThat(result.fieldName()).isEqualTo("imageUrl");
        verify(s3Client).putObject(any(PutObjectRequest.class), any(RequestBody.class));
    }

    @Test
    void rejectsMediaFormatNotAllowedForTheSelectedContentType() {
        var file = new MockMultipartFile("file", "lesson.m4a", "audio/mp4", new byte[] { 1 });

        assertThatThrownBy(() -> service.uploadMedia(ContentType.GRAMMAR, file))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Định dạng không được hỗ trợ");
        verify(s3Client, never()).putObject(any(PutObjectRequest.class), any(RequestBody.class));
    }

    @Test
    void reportsUnavailablePlaybackLinkWithoutExposingStorageConfiguration() {
        var serviceWithoutPublicUrl = new ContentImportUploadService(
                s3Client, RestClient.builder(), "toeic-content", "", "http://localhost:8001");
        var file = new MockMultipartFile("file", "pronunciation.mp3", "audio/mpeg", new byte[] { 1 });

        assertThatThrownBy(() -> serviceWithoutPublicUrl.uploadMedia(ContentType.VOCABULARY, file))
                .isInstanceOf(org.springframework.web.server.ResponseStatusException.class)
                .hasMessageContaining("liên kết phát media")
                .hasMessageNotContaining("CONTENT_IMPORT_S3_PUBLIC_BASE_URL");
        verify(s3Client, never()).putObject(any(PutObjectRequest.class), any(RequestBody.class));
    }

    @Test
    void rejectsDocumentFormatNotAllowedForTheSelectedContentType() {
        var file = new MockMultipartFile("file", "vocabulary.exe", "application/octet-stream",
                new byte[] { 0, 1, 2, 3 });

        assertThatThrownBy(() -> service.extract(ContentType.VOCABULARY, file))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Định dạng không được hỗ trợ");
        verify(s3Client, never()).putObject(any(PutObjectRequest.class), any(RequestBody.class));
    }

    @Test
    void forwardsPdfToOcrAsFileMultipartField() {
        RestClient.Builder restClientBuilder = RestClient.builder();
        MockRestServiceServer ocrServer = MockRestServiceServer.bindTo(restClientBuilder).build();
        var ocrService = new ContentImportUploadService(
                s3Client, restClientBuilder.build(), "toeic-content", "https://cdn.example.com", "http://ocr.example");
        var file = new MockMultipartFile("file", "toeic-words.pdf", "application/pdf",
                new byte[] { 1, 2, 3 });
        ocrServer.expect(requestTo("http://ocr.example/extract"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(content().contentTypeCompatibleWith(MediaType.MULTIPART_FORM_DATA))
                .andExpect(content().string(containsString("name=\"file\"")))
                .andExpect(content().string(containsString("filename=\"toeic-words.pdf\"")))
                .andRespond(withSuccess("{\"text\":\"schedule\"}", MediaType.APPLICATION_JSON));

        var result = ocrService.extract(ContentType.VOCABULARY, file);

        assertThat(result.text()).isEqualTo("schedule");
        ocrServer.verify();
    }

    @Test
    void extractsMarkdownTextWithoutCallingOcr() {
        var markdown = new MockMultipartFile("file", "lesson.md", "text/markdown",
                "# Grammar lesson\nSubject and verb.".getBytes(java.nio.charset.StandardCharsets.UTF_8));

        assertThat(service.extractTextOnly(ContentType.GRAMMAR, markdown))
                .isEqualTo("# Grammar lesson\nSubject and verb.");
        verify(s3Client, never()).putObject(any(PutObjectRequest.class), any(RequestBody.class));
    }

    @Test
    void mapsOcrUnavailableResponseAndMissingTextToServiceErrors() {
        RestClient.Builder unavailableBuilder = RestClient.builder();
        MockRestServiceServer unavailableServer = MockRestServiceServer.bindTo(unavailableBuilder).build();
        var unavailableService = new ContentImportUploadService(
                s3Client, unavailableBuilder.build(), "toeic-content", "https://cdn.example.com", "http://ocr.example");
        unavailableServer.expect(requestTo("http://ocr.example/extract"))
                .andRespond(org.springframework.test.web.client.response.MockRestResponseCreators.withStatus(
                        org.springframework.http.HttpStatus.SERVICE_UNAVAILABLE));
        var pdf = new MockMultipartFile("file", "scan.pdf", "application/pdf", new byte[] { 1, 2, 3 });
        assertThatThrownBy(() -> unavailableService.extractTextOnly(ContentType.READING, pdf))
                .isInstanceOf(org.springframework.web.server.ResponseStatusException.class)
                .extracting(error -> ((org.springframework.web.server.ResponseStatusException) error).getStatusCode())
                .isEqualTo(org.springframework.http.HttpStatus.SERVICE_UNAVAILABLE);
        unavailableServer.verify();

        RestClient.Builder invalidBuilder = RestClient.builder();
        MockRestServiceServer invalidServer = MockRestServiceServer.bindTo(invalidBuilder).build();
        var invalidService = new ContentImportUploadService(
                s3Client, invalidBuilder.build(), "toeic-content", "https://cdn.example.com", "http://ocr.example");
        invalidServer.expect(requestTo("http://ocr.example/extract"))
                .andRespond(withSuccess("{}", MediaType.APPLICATION_JSON));
        assertThatThrownBy(() -> invalidService.extractTextOnly(ContentType.READING, pdf))
                .isInstanceOf(org.springframework.web.server.ResponseStatusException.class)
                .extracting(error -> ((org.springframework.web.server.ResponseStatusException) error).getStatusCode())
                .isEqualTo(org.springframework.http.HttpStatus.BAD_GATEWAY);
        invalidServer.verify();
    }

    @Test
    void detectsWordDocumentRenamedWithPdfExtensionAndExtractsItWithoutOcr() throws Exception {
        byte[] docxBytes;
        try (var document = new XWPFDocument(); var output = new java.io.ByteArrayOutputStream()) {
            document.createParagraph().createRun().setText("abundance plentiful; dồi dào");
            document.write(output);
            docxBytes = output.toByteArray();
        }
        var file = new MockMultipartFile("file", "Danh-sach-3000-tu-vung-TOEIC.docx.pdf",
                "application/pdf", docxBytes);

        var result = service.extract(ContentType.VOCABULARY, file);

        assertThat(result.text()).contains("abundance plentiful; dồi dào");
        verify(s3Client).putObject(any(PutObjectRequest.class), any(RequestBody.class));
    }

    @Test
    void detectsWordDocumentContentEvenWhenItsFilenameExtensionIsUnknown() throws Exception {
        byte[] docxBytes;
        try (var document = new XWPFDocument(); var output = new java.io.ByteArrayOutputStream()) {
            document.createParagraph().createRun().setText("reliable đáng tin cậy");
            document.write(output);
            docxBytes = output.toByteArray();
        }
        var file = new MockMultipartFile("file", "vocabulary.upload", "application/octet-stream", docxBytes);

        var text = service.extractTextOnly(ContentType.VOCABULARY, file);

        assertThat(text).contains("reliable đáng tin cậy");
    }

    @Test
    void extractsMarkdownForVocabularyAndStoresTheSource() {
        var file = new MockMultipartFile("file", "words.md", "text/markdown", "# TOEIC words".getBytes());

        var result = service.extract(ContentType.VOCABULARY, file);

        assertThat(result.text()).isEqualTo("# TOEIC words");
        verify(s3Client).putObject(any(PutObjectRequest.class), any(RequestBody.class));
    }

    @Test
    void rejectsExecutableAndArchiveUploads() {
        var executable = new MockMultipartFile("file", "tool.exe", "application/octet-stream", new byte[] { 1 });
        var archive = new MockMultipartFile("file", "audio.zip", "application/zip", new byte[] { 1 });

        assertThatThrownBy(() -> service.uploadMedia(ContentType.MOCK_TEST, executable))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.uploadMedia(ContentType.MOCK_TEST, archive))
                .isInstanceOf(IllegalArgumentException.class);
        verify(s3Client, never()).putObject(any(PutObjectRequest.class), any(RequestBody.class));
    }

    @Test
    void extractsPlainTextAndStoresTheOriginalDocument() {
        var file = new MockMultipartFile("file", "reading.txt", "text/plain",
                "A notice for all employees.".getBytes(java.nio.charset.StandardCharsets.UTF_8));

        var result = service.extract(ContentType.READING, file);

        assertThat(result.text()).isEqualTo("A notice for all employees.");
        assertThat(result.storageKey()).startsWith("content-import/reading/");
        verify(s3Client).putObject(any(PutObjectRequest.class), any(RequestBody.class));
    }

    @Test
    void extractsPlainTextForListeningAndStoresTheOriginalDocument() {
        var file = new MockMultipartFile("file", "listening-answer-key.txt", "text/plain",
                "1. A\n2. C".getBytes(java.nio.charset.StandardCharsets.UTF_8));

        var result = service.extract(ContentType.LISTENING, file);

        assertThat(result.text()).isEqualTo("1. A\n2. C");
        assertThat(result.storageKey()).startsWith("content-import/listening/");
        verify(s3Client).putObject(any(PutObjectRequest.class), any(RequestBody.class));
    }

    @Test
    void rejectsQuestionImagesAsDocumentsBecauseTheyMustBeUploadedAsMedia() {
        var file = new MockMultipartFile("file", "question.webp", "image/webp", new byte[] { 1, 2, 3 });

        assertThatThrownBy(() -> service.extract(ContentType.QUESTION, file))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Định dạng không được hỗ trợ");
        verify(s3Client, never()).putObject(any(PutObjectRequest.class), any(RequestBody.class));
    }

    @Test
    void coversUploadValidationErrorsOcrFailuresS3ErrorsAndDocxTables() throws Exception {
        // Null type, empty file, blank filename for both uploadMedia & extract
        var empty = new MockMultipartFile("file", "a.mp3", "audio/mpeg", new byte[0]);
        var blankName = new MockMultipartFile("file", " ", "audio/mpeg", new byte[] { 1 });
        var validAudio = new MockMultipartFile("file", "a.mp3", "audio/mpeg", new byte[] { 1 });
        assertThatThrownBy(() -> service.uploadMedia(null, validAudio)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.uploadMedia(ContentType.VOCABULARY, empty)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.uploadMedia(ContentType.VOCABULARY, blankName)).isInstanceOf(IllegalArgumentException.class);

        var validTxt = new MockMultipartFile("file", "a.txt", "text/plain", "hello".getBytes());
        assertThatThrownBy(() -> service.extract(null, validTxt)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.extract(ContentType.READING, empty)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.extract(ContentType.READING, blankName)).isInstanceOf(IllegalArgumentException.class);

        // Blank bucket: uploadMedia -> 503, extract -> returns null storageKey
        var noBucket = new ContentImportUploadService(s3Client, RestClient.builder(), "", "https://cdn.example.com", "");
        assertThatThrownBy(() -> noBucket.uploadMedia(ContentType.VOCABULARY, validAudio))
                .isInstanceOf(org.springframework.web.server.ResponseStatusException.class);
        assertThat(noBucket.extract(ContentType.READING, validTxt).storageKey()).isNull();

        // Blank OCR URL -> 503
        var pdf = new MockMultipartFile("file", "scan.pdf", "application/pdf", new byte[] { 1, 2, 3 });
        assertThatThrownBy(() -> noBucket.extract(ContentType.VOCABULARY, pdf))
                .isInstanceOf(org.springframework.web.server.ResponseStatusException.class);

        // OCR HTTP error & null text response
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        var ocrSvc = new ContentImportUploadService(s3Client, builder.build(), "", "", "http://ocr.test");
        server.expect(requestTo("http://ocr.test/extract"))
                .andRespond(org.springframework.test.web.client.response.MockRestResponseCreators.withBadRequest().body("bad pdf"));
        assertThatThrownBy(() -> ocrSvc.extract(ContentType.VOCABULARY, pdf))
                .isInstanceOf(org.springframework.web.server.ResponseStatusException.class);

        server.reset();
        server.expect(requestTo("http://ocr.test/extract"))
                .andRespond(withSuccess("{}", MediaType.APPLICATION_JSON));
        assertThatThrownBy(() -> ocrSvc.extract(ContentType.VOCABULARY, pdf))
                .isInstanceOf(org.springframework.web.server.ResponseStatusException.class);

        // DOCX with table + HTML extraction
        byte[] docxWithTable;
        try (var doc = new XWPFDocument(); var out = new java.io.ByteArrayOutputStream()) {
            var table = doc.createTable(1, 2);
            table.getRow(0).getCell(0).setText("budget");
            table.getRow(0).getCell(1).setText("ngân sách");
            doc.write(out);
            docxWithTable = out.toByteArray();
        }
        var docxFile = new MockMultipartFile("file", "table.docx",
                "application/vnd.openxmlformats-officedocument.wordprocessingml.document", docxWithTable);
        assertThat(noBucket.extractTextOnly(ContentType.VOCABULARY, docxFile)).contains("budget\tngân sách");

        var htmlFile = new MockMultipartFile("file", "page.html", "text/html", "<h1>TOEIC</h1><p>Guide</p>".getBytes());
        assertThatThrownBy(() -> noBucket.extractTextOnly(ContentType.GRAMMAR, htmlFile))
                .isInstanceOf(IllegalArgumentException.class);

        // S3 SdkException -> 502
        S3Client failingS3 = mock(S3Client.class);
        org.mockito.Mockito.when(failingS3.putObject(any(PutObjectRequest.class), any(RequestBody.class)))
                .thenThrow(software.amazon.awssdk.core.exception.SdkClientException.create("s3 down"));
        var failingSvc = new ContentImportUploadService(failingS3, RestClient.builder(), "bucket", "https://cdn.test", "");
        assertThatThrownBy(() -> failingSvc.uploadMedia(ContentType.VOCABULARY, validAudio))
                .isInstanceOf(org.springframework.web.server.ResponseStatusException.class);
    }
}
