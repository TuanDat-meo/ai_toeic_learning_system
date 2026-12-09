package com.toeic.ai.toeic_api.contentimport;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

class DocumentContentRecognizerTest {
    private final DocumentContentRecognizer recognizer = new DocumentContentRecognizer("", "gemini-2.5-flash");
    private MockRestServiceServer geminiServer;

    @AfterEach
    void verifyGeminiRequests() {
        if (geminiServer != null) geminiServer.verify();
    }

    @Test
    void retriesTemporaryGeminiServiceUnavailableResponse() {
        String uri = "https://generativelanguage.googleapis.com/v1beta/models/gemini-test:generateContent";
        RestClient.Builder builder = RestClient.builder().baseUrl("https://generativelanguage.googleapis.com");
        geminiServer = MockRestServiceServer.bindTo(builder).build();
        geminiServer.expect(requestTo(uri)).andRespond(withStatus(HttpStatus.SERVICE_UNAVAILABLE));
        geminiServer.expect(requestTo(uri)).andRespond(withSuccess(
                """
                {"candidates":[{"content":{"parts":[{"text":"[{\\"word\\":\\"abundance\\",\\"meaning\\":\\"sự phong phú\\"}]"}]}}]}
                """,
                MediaType.APPLICATION_JSON));
        var geminiRecognizer = new DocumentContentRecognizer("test-key", "gemini-test", builder.build());

        var recognized = geminiRecognizer.recognize(
                ContentType.VOCABULARY, "unstructured source", "Map the source to vocabulary rows.", Map.of());

        assertThat(recognized).containsExactly(Map.of("word", "abundance", "meaning", "sự phong phú"));
    }

    @Test
    void combinesVocabularyParsingStrategiesToRecoverMixedLayoutRows() {
        String text = """
                1.
                ability
                n.
                năng lực
                benefit (n): lợi ích
                2.
                contribute
                v.
                đóng góp
                """;

        var recognized = recognizer.recognize(ContentType.VOCABULARY, text);

        assertThat(recognized).extracting(item -> item.get("word"))
                .containsExactly("ability", "contribute", "benefit");
    }

    @Test
    void reportsMissingGeminiConfigurationWhenCustomVocabularyRecognitionIsRequested() {
        assertThatThrownBy(() -> recognizer.recognize(
                ContentType.VOCABULARY,
                "English term\tVietnamese meaning\nabundance\tdồi dào",
                "Use the two columns as vocabulary and translation.",
                Map.of("word", "English term", "meaning", "Vietnamese meaning")))
                .isInstanceOf(org.springframework.web.server.ResponseStatusException.class)
                .hasMessageContaining("Gemini API key");
    }

    @Test
    void rejectsRecognitionInstructionsThatExceedTheSupportedLength() {
        assertThatThrownBy(() -> recognizer.recognize(
                ContentType.VOCABULARY, "abundance dồi dào", "x".repeat(4_001), Map.of()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("4.000 ký tự");
    }

    @Test
    void handlesEmptyJsonAndUnsupportedRecognitionInputsWithoutCallingGemini() {
        assertThat(recognizer.recognize(ContentType.GRAMMAR, " \n ")).isEmpty();
        assertThat(recognizer.recognize(ContentType.VOCABULARY,
                "[{\"word\":\"abundance\",\"meaning\":\"plenty\"}]"))
                .containsExactly(Map.of("word", "abundance", "meaning", "plenty"));

        assertThatThrownBy(() -> recognizer.recognize(ContentType.VOCABULARY, "abundance plenty",
                "", Map.of("unknown", "Column")))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> recognizer.recognize(ContentType.VOCABULARY, "abundance plenty",
                "", Map.of("word", "x".repeat(101))))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(recognizer.recognize(ContentType.MOCK_TEST, "test text")).isEmpty();
    }

    @Test
    void parsesNumberedVocabularyRowsWithInlinePartOfSpeechAndIpa() {
        String text = """
                Danh sách từ vựng TOEIC
                STT
                Từ vựng
                1
                abandon v. /ə'bændən/ bỏ, từ bỏ
                2
                about adv., prep. /ə'baut/ khoảng, về
                3
                unacceptable adj. /'ʌnək'septəbl/
                """;

        var recognized = recognizer.recognize(ContentType.VOCABULARY, text);

        assertThat(recognized).hasSize(3);
        assertThat(recognized.get(0))
                .containsEntry("word", "abandon")
                .containsEntry("pos", "v.")
                .containsEntry("ipa", "/ə'bændən/")
                .containsEntry("meaning", "bỏ, từ bỏ");
        assertThat(recognized.get(1))
                .containsEntry("word", "about")
                .containsEntry("pos", "adv., prep.")
                .containsEntry("meaning", "khoảng, về");
        var validator = new ContentPayloadValidator();
        assertThat(validator.validate(ContentType.VOCABULARY, new com.fasterxml.jackson.databind.ObjectMapper()
                .valueToTree(recognized.get(0))).valid()).isTrue();
        assertThat(validator.validate(ContentType.VOCABULARY, new com.fasterxml.jackson.databind.ObjectMapper()
                .valueToTree(recognized.get(2))).errors())
                .contains("Thiếu trường bắt buộc \"meaning\" hoặc một nghĩa trong \"senses\".");
    }

    @Test
    void parsesNumberedVocabularyBlocksWithSeparateHeadwordsAndExamples() {
        String text = """
                TỪ VỰNG DÀNH CHO PHẦN ĐỌC HIỂU PART 7 TOEIC
                TT
                Từ vựng
                1
                Abandon (v)
                /ə'bændən/
                Drivers caught in the snowstorm had to abandon their vehicles.
                Từ bỏ, bỏ
                Những người tài xế bị kẹt trong bão tuyết phải bỏ xe lại để thoát thân.
                2
                Abandonment (n)
                /ə'bændənmən/
                sự bỏ rơi, tình trạng ruồng bỏ
                """;

        var recognized = recognizer.recognize(ContentType.VOCABULARY, text);

        assertThat(recognized).hasSize(2);
        assertThat(recognized.getFirst())
                .containsEntry("word", "Abandon")
                .containsEntry("pos", "v")
                .containsEntry("ipa", "/ə'bændən/")
                .containsEntry("meaning", "Từ bỏ, bỏ");
        assertThat(recognized.get(1))
                .containsEntry("word", "Abandonment")
                .containsEntry("pos", "n")
                .containsEntry("meaning", "sự bỏ rơi, tình trạng ruồng bỏ");
    }

    @Test
    void parsesStackedOcrVocabularyRowsAndSeparatesExamplesFromMeanings() {
        String text = """
                TỪVỰNG DÀNH CHO PHẦN ĐỌC HIỂU PART 7 TOEIC
                TT
                Từvựng
                Phiên âm
                Ví dụ
                1
                Abandon (v)
                /ə'bændən/
                Drivers caught in the snowstorm had to
                abandon their vehicles.
                Từbỏ, bỏ
                Những người tài xếbịkẹt trong bão
                tuyết phải bỏ xe lại để thoát thân.
                2
                Abandonment (n)
                /ə'bændənmən
                t/
                sựbỏrơi, tình trạng ruồng
                bỏ
                """;

        var recognized = recognizer.recognize(ContentType.VOCABULARY, text);

        assertThat(recognized).hasSize(2);
        assertThat(recognized.getFirst())
                .containsEntry("word", "Abandon")
                .containsEntry("meaning", "Từ bỏ, bỏ")
                .containsEntry("exampleEn", "Drivers caught in the snowstorm had to abandon their vehicles.")
                .containsEntry("exampleVi",
                        "Những người tài xế bị kẹt trong bão tuyết phải bỏ xe lại để thoát thân.");
        assertThat(recognized.get(1))
                .containsEntry("word", "Abandonment")
                .containsEntry("meaning", "sự bỏ rơi, tình trạng ruồng bỏ");
    }

    @Test
    void parsesInlinePosMeaningsAndVietnameseExampleTranslations() {
        String text = """
                TỪ VỰNG  PHIÊN ÂM  VÍ DỤ
                346. Countermand /ˌkaʊntəˈmɑːnd/ (v) : hủy bỏ
                An order to arrest the strike leaders had been countermanded
                Lệnh bắt giữ các nhà lãnh đạo đình công đã được hủy bỏ
                347. Aboard /ə'bɔ:d/ (adv) ởnước ngoài; (n) nước ngoài
                Go to aboard
                Đi nước ngoài
                348. Credit /ˈkrɛdɪt/ (v): công nhận
                (n) : lòng tin, uy tín, tín dụng
                The letter of credit: thư tín dụng
                The rumour is gaining credit
                Tin đồn ngày càng có nhiều người tin
                """;

        var recognized = recognizer.recognize(ContentType.VOCABULARY, text);

        assertThat(recognized).hasSize(3);
        assertThat(recognized.getFirst())
                .containsEntry("word", "Countermand")
                .containsEntry("pos", "v")
                .containsEntry("meaning", "hủy bỏ")
                .containsEntry("exampleEn", "An order to arrest the strike leaders had been countermanded")
                .containsEntry("exampleVi", "Lệnh bắt giữ các nhà lãnh đạo đình công đã được hủy bỏ");
        assertThat(recognized.get(1))
                .containsEntry("word", "Aboard")
                .containsEntry("pos", "adv, n")
                .containsEntry("meaning", "ở nước ngoài; nước ngoài")
                .containsEntry("exampleVi", "Đi nước ngoài");
        assertThat(recognized.get(2))
                .containsEntry("word", "Credit")
                .containsEntry("pos", "v, n")
                .containsEntry("exampleEn", "The letter of credit; The rumour is gaining credit")
                .containsEntry("exampleVi", "thư tín dụng; Tin đồn ngày càng có nhiều người tin");
    }

    @Test
    void skipsMalformedNumberedTableRowWithoutTreatingNestedSensesAsNewWords() {
        String text = """
                Từ vựng    Phiên âm    Ví dụ
                1267 pay(v/n) [pei]
                (v) trả, thanh toán
                (n) tiền lương
                1. Pay something back: trả lại tiền
                2. Pay off a debt: trả hết nợ
                3. Pay attention: chú ý
                4. Pay something off: trả nợ
                1268 Payable /ˈpeɪəbəl/ có thể trả
                """;

        var recognized = recognizer.recognize(ContentType.VOCABULARY, text);

        assertThat(recognized).hasSize(2);
        assertThat(recognized.getFirst())
                .containsEntry("word", "pay")
                .containsKey(DocumentContentRecognizer.RECOGNITION_ISSUE_FIELD);
        assertThat(recognized.getFirst().get(DocumentContentRecognizer.RECOGNITION_SOURCE_FIELD))
                .asString()
                .contains("1. Pay something back")
                .contains("4. Pay something off");
        assertThat(recognized.get(1))
                .containsEntry("word", "Payable")
                .containsEntry("meaning", "có thể trả")
                .doesNotContainKey(DocumentContentRecognizer.RECOGNITION_ISSUE_FIELD);

        var validator = new ContentPayloadValidator();
        assertThat(validator.validate(ContentType.VOCABULARY,
                new com.fasterxml.jackson.databind.ObjectMapper().valueToTree(recognized.getFirst()))
                .errors()).noneMatch(error -> error.contains("recognition"));
    }

    @Test
    void mergesInlineAndStackedRowsWithoutRecognizingNestedSenseNumbers() {
        String text = """
                Từ vựng    Phiên âm    Ví dụ
                1267
                Abandon (v)
                /ə'bændən/
                từ bỏ
                1. abandon something
                bỏ một thứ gì đó
                1268 Acceptance (n) sự chấp nhận
                """;

        var recognized = recognizer.recognize(ContentType.VOCABULARY, text);

        assertThat(recognized).extracting(item -> item.get("word"))
                .containsExactly("Abandon", "Acceptance");
    }

    @Test
    void ignoresStandaloneYearInTranslationSoLaterNumberedRowsArePreserved() {
        String text = """
                Từ vựng    Phiên âm    Ví dụ
                121
                Attempt (v)
                attempt something
                Cố gắng
                Vd: Cô đã cố gắng trở lại vào năm
                2001
                Tôi đã thông qua kiểm tra xe máy của tôi
                2002 I passed my motorcycle test at the age of 17
                122
                Attend (v)
                attend the conference
                Dự, có mặt
                """;

        var recognized = recognizer.recognize(ContentType.VOCABULARY, text);

        assertThat(recognized).extracting(item -> item.get("word"))
                .containsExactly("Attempt", "Attend");
    }

    @Test
    void restoresJoinedVietnameseSyllablesInTranslatedExamples() {
        String text = """
                1
                Ability (n)
                /ə'biliti/
                Applicants are sufficiently qualified.
                Khảnăng, năng lực
                Các ứng viên đủkhảnăng cho vị trí này.
                """;

        var recognized = recognizer.recognize(ContentType.VOCABULARY, text);

        assertThat(recognized.getFirst())
                .containsEntry("meaning", "Khả năng, năng lực")
                .containsEntry("exampleVi", "Các ứng viên đủ khả năng cho vị trí này.");
    }

    @Test
    void parsesVocabularyTableColumnsWithoutMixingMeaningsAndExamples() {
        String text = """
                TỪ VỰNG DÀNH CHO PHẦN ĐỌC HIỂU PART 7 TOEIC
                TT Từ vựng Phiên âm Ví dụ
                1 Abandon (v) /ə'bændən/ Drivers caught in the snowstorm had to
                abandon their vehicles.
                 Từ bỏ, bỏ  Những người tài xếbịkẹt trong bão
                tuyết phải bỏ xe lại để thoát thân.
                2 Abandonment (n) /ə'bændənmən
                t/
                 sự bỏ rơi, tình trạng ruồng
                bỏ
                3 Absence (n) 'æbsəns/ Absence without leave
                 Sự vắng mặt  Sự vắng mặt không xin phép
                """;

        var recognized = recognizer.recognize(ContentType.VOCABULARY, text);

        assertThat(recognized).hasSize(3);
        assertThat(recognized.getFirst())
                .containsEntry("word", "Abandon")
                .containsEntry("pos", "v")
                .containsEntry("meaning", "Từ bỏ, bỏ")
                .containsEntry("exampleEn", "Drivers caught in the snowstorm had to abandon their vehicles.")
                .containsEntry("exampleVi", "Những người tài xế bị kẹt trong bão tuyết phải bỏ xe lại để thoát thân.");
        assertThat(recognized.get(1))
                .containsEntry("word", "Abandonment")
                .containsEntry("meaning", "sự bỏ rơi, tình trạng ruồng bỏ");
        assertThat(recognized.get(2))
                .containsEntry("word", "Absence")
                .containsEntry("meaning", "Sự vắng mặt")
                .containsEntry("exampleVi", "Sự vắng mặt không xin phép");

        var collapsedColumns = recognizer.recognize(
                ContentType.VOCABULARY,
                text.replace("Từ bỏ, bỏ  Những", "Từ bỏ, bỏ Những"));
        assertThat(collapsedColumns.getFirst())
                .containsEntry("meaning", "Từ bỏ, bỏ")
                .containsEntry("exampleVi", "Những người tài xế bị kẹt trong bão tuyết phải bỏ xe lại để thoát thân.");
    }

    @Test
    void extractsMultiplePartOfSpeechLabelsFromVocabularyMeaning() {
        String text = """
                TỪ VỰNG DÀNH CHO PHẦN ĐỌC HIỂU PART 7 TOEIC
                TT Từ vựng Phiên âm Ví dụ
                1 Aboard /ə'bɔ:d/ Go to aboard
                 (adv) ở nước ngoài; (n)
                nước ngoài
                 Đi nước ngoài
                """;

        var recognized = recognizer.recognize(ContentType.VOCABULARY, text);
        var result = new ContentPayloadValidator().validate(
                ContentType.VOCABULARY, new com.fasterxml.jackson.databind.ObjectMapper().valueToTree(recognized.getFirst()));

        assertThat(recognized.getFirst())
                .containsEntry("pos", "adv, n")
                .containsEntry("meaning", "ở nước ngoài; nước ngoài")
                .containsEntry("exampleVi", "Đi nước ngoài");
        assertThat(result.valid()).isTrue();
    }

    @Test
    void usesNativeVocabularyParserBeforeGeminiForFieldMappingOnly() {
        var recognized = recognizer.recognize(
                ContentType.VOCABULARY,
                """
                        1
                        Abandon (v)
                        /ə'bændən/
                        Từ bỏ, bỏ
                        """,
                null,
                Map.of("word", "Từ vựng"));

        assertThat(recognized.getFirst())
                .containsEntry("word", "Abandon")
                .containsEntry("meaning", "Từ bỏ, bỏ");
    }

    @Test
    void parsesGrammarQAWithInlineOptionsAndArrowAnswer() {
        String text = """
                CHUYÊN ĐỀ 1
                PHÁT ÂM - PRONUNCIATION
                Chọn từ có phần gạch chân được phát âm khác so với các từ còn lại.
                Exercise 1:
                1. A. head B. please C. heavy D. measure
                 /hed/ / pliːz / /'hevi/ /ˈmeʒə (r)/
                ⭢ Đáp án: B
                2. A. note B. gloves C. some D. other
                 / nəʊt / / ɡlʌvz / / sʌm / /ˈʌðə(r)/
                ⭢ Đáp án: A
                3. A. comb B. climb C. bomb D. baby
                 / kəʊm / / klaɪm / / ˈbɒm / / ˈbeɪbi /
                ⭢ Đáp án: D (âm /b/ luôn bị nuốt sau âm /m/)
                """;

        var recognized = recognizer.recognize(ContentType.GRAMMAR, text);

        assertThat(recognized).isNotEmpty();
        Map<String, Object> topic = recognized.get(0);
        assertThat(topic.get("title")).asString().contains("CHUYÊN ĐỀ 1");

        @SuppressWarnings("unchecked")
        List<Map<String, Object>> questions = (List<Map<String, Object>>) topic.get("gradedQuestions");
        assertThat(questions).hasSize(3);

        // Câu 1
        assertThat(questions.get(0).get("correctAnswer")).isEqualTo("B");
        @SuppressWarnings("unchecked")
        Map<String, String> opts1 = (Map<String, String>) questions.get(0).get("options");
        assertThat(opts1.get("A")).isEqualTo("head");
        assertThat(opts1.get("B")).isEqualTo("please");
        assertThat(opts1.get("C")).isEqualTo("heavy");
        assertThat(opts1.get("D")).isEqualTo("measure");

        // Câu 2
        assertThat(questions.get(1).get("correctAnswer")).isEqualTo("A");

        // Câu 3: có giải thích
        assertThat(questions.get(2).get("correctAnswer")).isEqualTo("D");
        assertThat(questions.get(2).get("solutionMethod")).asString().contains("âm /b/ luôn bị nuốt");
    }

    @Test
    void parsesParenthesizedGrammarChoicesLevelsAndMultipleTopics() {
        var recognized = recognizer.recognize(ContentType.GRAMMAR, """
                Level 2: Application
                Topic 1: Verb Agreement
                Question 1. The manager ___ every report.
                (A) review
                (B) reviews
                (C) reviewed
                (D) reviewing
                Answer: B
                Explanation: A singular subject uses the third-person form.
                Topic 2: Verb Tenses
                Q2. They ___ the office yesterday.
                A) visit
                B) visited
                C) visits
                D) visiting
                -> C
                """);

        assertThat(recognized).hasSize(2);
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> firstQuestions = (List<Map<String, Object>>) recognized.get(0).get("gradedQuestions");
        assertThat(firstQuestions).hasSize(1);
        assertThat(firstQuestions.getFirst().get("correctAnswer")).isEqualTo("B");
        assertThat(firstQuestions.getFirst().get("level")).isEqualTo("Level 2: application");
        @SuppressWarnings("unchecked")
        Map<String, String> firstOptions = (Map<String, String>) firstQuestions.getFirst().get("options");
        assertThat(firstOptions).containsEntry("B", "reviews");
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> secondQuestions = (List<Map<String, Object>>) recognized.get(1).get("gradedQuestions");
        assertThat(secondQuestions).hasSize(1);
        assertThat(secondQuestions.getFirst().get("correctAnswer")).isEqualTo("C");
    }

    @Test
    void parsesTabDelimitedVocabularyAndRejectsRowsWithoutEnglishWord() {
        var recognized = recognizer.recognize(ContentType.VOCABULARY, """
                1\tallocate\tv.\t/ˈæləkeɪt/\tphân bổ
                benefit | n. | /ˈbenɪfɪt/ | lợi ích
                """);

        assertThat(recognized).hasSize(2);
        assertThat(recognized).extracting(item -> item.get("word")).containsExactly("allocate", "benefit");
        assertThat(recognized.getFirst()).containsEntry("pos", "v.").containsEntry("ipa", "/ˈæləkeɪt/");
    }

    @Test
    void parsesGrammarQATableFormat() {
        String text = """
                CHUYÊN ĐỀ 2
                TRỌNG ÂM – STRESS
                1. Trọng âm theo phiên âm
                Đáp án và giải thích
                STT Đáp án Giải thích chi tiết đáp án
                1 D A. writer /ˈraɪtə/: trọng âm rơi vào âm tiết thứ nhất. B. carefully: ... C. industry: ... D. comply: ... => Đáp án D trọng âm rơi vào âm tiết thứ hai.
                2 C A. enter: ... B. country: ... C. canal: ... D. cover: ... => Đáp án C trọng âm rơi vào âm thứ hai.
                """;

        var recognized = recognizer.recognize(ContentType.GRAMMAR, text);

        assertThat(recognized).isNotEmpty();
        Map<String, Object> topic = recognized.get(0);

        @SuppressWarnings("unchecked")
        List<Map<String, Object>> questions = (List<Map<String, Object>>) topic.get("gradedQuestions");
        assertThat(questions).hasSize(2);
        assertThat(questions.get(0).get("correctAnswer")).isEqualTo("D");
        assertThat(questions.get(1).get("correctAnswer")).isEqualTo("C");
    }

    @Test
    void parsesGrammarFillInBlankAnswers() {
        String text = """
                CHUYÊN ĐỀ 3
                THÌ ĐỘNG TỪ - VERB TENSES
                I. Thì hiện tại đơn - The present simple tense
                Đáp án
                1. He (go) __________ to school every day.
                => Đáp án: goes, do chủ ngữ là ngôi thứ ba số ít “He”.
                2. She (come) __________ from Germany.
                => Đáp án: comes, do chủ ngữ là ngôi thứ ba số ít “She”.
                """;

        var recognized = recognizer.recognize(ContentType.GRAMMAR, text);

        assertThat(recognized).isNotEmpty();
        Map<String, Object> topic = recognized.get(0);

        @SuppressWarnings("unchecked")
        List<Map<String, Object>> questions = (List<Map<String, Object>>) topic.get("gradedQuestions");
        assertThat(questions).hasSize(2);
        assertThat(questions.get(0).get("correctAnswer")).isEqualTo("goes");
        assertThat(questions.get(0).get("solutionMethod")).asString().contains("ngôi thứ ba số ít");
        assertThat(questions.get(1).get("correctAnswer")).isEqualTo("comes");
    }

    @Test
    void parsesRealPdfExtractedTextForPronunciationAndStress() {
        String page1Text = """
                Page 1
                CHUYÊN ĐỀ 1
                PHÁT ÂM - PRONUNCIATION
                Chọn từ có phần gạch chân được phát âm khác so với các từ còn lại.
                I. Cách làm bài tập chọn từ có phần gạch chân được phát âm khác so với các từ còn lại
                Đáp án
                Exercise 1:
                1. A. head        B. please        C. heavy        D. measure
                        /hed/        / pliːz /        /'hevi/        /ˈmeʒə (r)/
                ⭢ Đáp án: B
                2. A. note        B. gloves        C. some        D. other
                        / nəʊt /        / ɡlʌvz /        / sʌm /        /ˈʌðə(r)/
                ⭢ Đáp án: A
                3. A. now        B. how        C. blow        D. amount
                        /naʊ /        /haʊ/        / bləʊ /        / əˈmaʊnt /
                ⭢ Đáp án: C
                """;

        var recognized = recognizer.recognize(ContentType.GRAMMAR, page1Text);

        assertThat(recognized).isNotEmpty();
        Map<String, Object> topic = recognized.get(0);
        assertThat(topic.get("title")).asString().contains("CHUYÊN ĐỀ 1");

        @SuppressWarnings("unchecked")
        List<Map<String, Object>> questions = (List<Map<String, Object>>) topic.get("gradedQuestions");
        assertThat(questions).hasSize(3);

        assertThat(questions.get(0).get("correctAnswer")).isEqualTo("B");
        @SuppressWarnings("unchecked")
        Map<String, String> opts0 = (Map<String, String>) questions.get(0).get("options");
        assertThat(opts0.get("A")).isEqualTo("head");
        assertThat(opts0.get("B")).isEqualTo("please");
        assertThat(opts0.get("C")).isEqualTo("heavy");
        assertThat(opts0.get("D")).isEqualTo("measure");

        assertThat(questions.get(1).get("correctAnswer")).isEqualTo("A");
        assertThat(questions.get(2).get("correctAnswer")).isEqualTo("C");
    }

    @Test
    void parsesGrammarQuestionNumberedRevision() {
        String text = """
                REVISION 2 (Chuyên đề 6 -10)
                Đáp án
                Question 1 A
                Kiến thức: Cụm động từ
                throw away: vứt bỏ, bỏ phí
                Tạm dịch: Steve đã bỏ qua cơ hội.
                Question 2 B
                Kiến thức: Câu hỏi đuôi
                Tạm dịch: Không ai thích cách hành xử của anh ấy.
                """;

        var recognized = recognizer.recognize(ContentType.GRAMMAR, text);

        assertThat(recognized).isNotEmpty();
        Map<String, Object> topic = recognized.get(0);

        @SuppressWarnings("unchecked")
        List<Map<String, Object>> questions = (List<Map<String, Object>>) topic.get("gradedQuestions");
        assertThat(questions).hasSize(2);
        assertThat(questions.get(0).get("correctAnswer")).isEqualTo("A");
        assertThat(questions.get(1).get("correctAnswer")).isEqualTo("B");
    }

    @Test
    void recognizesNumberedRomanAndVietnameseGrammarTheorySections() {
        String text = """
                # Ngữ pháp tiếng Anh
                CHUYÊN ĐỀ 3
                THÌ ĐỘNG TỪ
                Tổng quan: Các thì diễn tả thời điểm và tính chất của hành động.
                1. Thì hiện tại đơn (Present Simple)
                Cấu trúc: S + V(s/es).
                Dấu hiệu: usually, every day.
                2. Thì quá khứ đơn (Past Simple)
                Cấu trúc: S + V2/ed.
                I. Câu điều kiện
                Loại 1: If + hiện tại đơn, S + will + V.
                1. Cấu trúc câu điều kiện loại 1 ........ 12
                """;

        var recognized = recognizer.recognize(ContentType.GRAMMAR, text);

        assertThat(recognized).hasSize(4);
        assertThat(recognized.get(0).get("title").toString())
                .contains("Ngữ pháp tiếng Anh")
                .contains("CHUYÊN ĐỀ 3")
                .contains("THÌ ĐỘNG TỪ");
        assertThat(recognized.get(1).get("title")).isEqualTo("1. Thì hiện tại đơn (Present Simple)");
        assertThat(recognized.get(1).get("explanation").toString())
                .contains("S + V(s/es)")
                .contains("usually, every day");
        assertThat(recognized.get(2).get("title")).isEqualTo("2. Thì quá khứ đơn (Past Simple)");
        assertThat(recognized.get(3).get("title")).isEqualTo("I. Câu điều kiện");
        assertThat(recognized).noneMatch(item -> item.get("title").toString().contains("........ 12"));
    }

    @Test
    void recognizesStructuredReadingPassageQuestionsAndVocabulary() {
        String text = """
                [Tiêu đề] Building Maintenance Notice
                [Phần thi] Part 6
                [Đoạn văn]
                Water service will be temporarily [131]------ throughout the building.
                [Bản dịch đoạn văn]
                Dịch vụ nước sẽ tạm thời gián đoạn trên toàn tòa nhà.
                [Từ vựng]
                - schedule /ˈskedʒuːl/ (n): lịch trình
                131. Choose the best word to complete blank [131].
                (A) suspend (B) suspended (C) suspension (D) suspending
                Đáp án: B
                Giải thích: Cần phân từ bị động sau be.
                Từ vựng: temporarily (adv) /ˌtempəˈrerəli/: tạm thời
                """;

        var recognized = recognizer.recognize(ContentType.READING, text);

        assertThat(recognized).hasSize(1);
        Map<String, Object> card = recognized.getFirst();
        assertThat(card.get("title")).isEqualTo("Building Maintenance Notice");
        assertThat(card.get("part")).isEqualTo("PART_6");
        assertThat(card.get("content")).asString().contains("Water service will be temporarily [131]");
        assertThat(card.get("passageTextVi")).asString().contains("tạm thời gián đoạn");

        @SuppressWarnings("unchecked")
        List<Map<String, Object>> cardVocab = (List<Map<String, Object>>) card.get("vocabList");
        assertThat(cardVocab).hasSize(1);
        assertThat(cardVocab.getFirst().get("word")).isEqualTo("schedule");

        @SuppressWarnings("unchecked")
        List<Map<String, Object>> questions = (List<Map<String, Object>>) card.get("questions");
        assertThat(questions).hasSize(1);
        assertThat(questions.getFirst().get("correctAnswer")).isEqualTo("B");
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> qVocab = (List<Map<String, Object>>) questions.getFirst().get("vocabList");
        assertThat(qVocab).hasSize(1);
        assertThat(qVocab.getFirst().get("word")).isEqualTo("temporarily");
        assertThat(qVocab.getFirst().get("ipa")).isEqualTo("/ˌtempəˈrerəli/");
    }

    @Test
    void recognizesPart5SingleQuestionPart7AndPlainPassageFallback() {
        // Part 5 single question with inline options, translation, bullet vocab, no passage
        String part5 = """
                Question 101: The manager ___ the report yesterday.
                A. submit
                B. submitted
                C. submitting
                D. submission
                Dịch: Người quản lý đã nộp báo cáo hôm qua.
                Đáp án: B
                Giải thích: Quá khứ đơn vì có yesterday.
                - submit (v): nộp
                """;
        var p5 = recognizer.recognize(ContentType.READING, part5);
        assertThat(p5).hasSize(1);
        assertThat(p5.getFirst().get("part")).isEqualTo("PART_5");
        assertThat(p5.getFirst().get("content")).asString().contains("Directions:");

        // Plain passage with no questions and no explicit title
        String plain = """
                [100]
                This is a long notice that has no questions at all and should still be recognized as reading content.
                """;
        var plainRes = recognizer.recognize(ContentType.READING, plain);
        assertThat(plainRes).hasSize(1);
        assertThat(plainRes.getFirst().get("content")).asString().contains("long notice");
    }

    @Test
    void mapsGeminiHttpErrorStatusesAndInvalidResponsesDuringCustomRecognition() {
        for (int status : List.of(400, 401, 404, 429, 500)) {
            var builder = org.springframework.web.client.RestClient.builder();
            var server = org.springframework.test.web.client.MockRestServiceServer.bindTo(builder).build();
            var aiRecognizer = new DocumentContentRecognizer("test-key", "gemini-test", builder.build());
            server.expect(org.springframework.test.web.client.match.MockRestRequestMatchers.anything())
                    .andRespond(org.springframework.test.web.client.response.MockRestResponseCreators.withStatus(
                            org.springframework.http.HttpStatusCode.valueOf(status)));

            assertThatThrownBy(() -> aiRecognizer.recognize(ContentType.VOCABULARY, "some raw text", "Extract words", Map.of()))
                    .isInstanceOf(org.springframework.web.server.ResponseStatusException.class);
        }

        // Invalid JSON from Gemini
        var builder = org.springframework.web.client.RestClient.builder();
        var server = org.springframework.test.web.client.MockRestServiceServer.bindTo(builder).build();
        var aiRecognizer = new DocumentContentRecognizer("test-key", "gemini-test", builder.build());
        server.expect(org.springframework.test.web.client.match.MockRestRequestMatchers.anything())
                .andRespond(org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess(
                        "not-json", org.springframework.http.MediaType.APPLICATION_JSON));
        assertThatThrownBy(() -> aiRecognizer.recognize(ContentType.VOCABULARY, "some raw text", "Extract words", Map.of()))
                .isInstanceOf(org.springframework.web.server.ResponseStatusException.class);

        // Empty candidate list from Gemini
        server.reset();
        server.expect(org.springframework.test.web.client.match.MockRestRequestMatchers.anything())
                .andRespond(org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess(
                        "{\"candidates\":[{\"content\":{\"parts\":[{\"text\":\"[]\"}]}}]}",
                        org.springframework.http.MediaType.APPLICATION_JSON));
        assertThatThrownBy(() -> aiRecognizer.recognize(ContentType.VOCABULARY, "some raw text", "Extract words", Map.of()))
                .isInstanceOf(org.springframework.web.server.ResponseStatusException.class);
    }
}
    @Test
    void recognizesReadingQuestionSectionsAndMetadataAliases() {
        String text = """
                [title] Office notice
                [part] Part 7
                [tag] workplace
                [passage]
                The office will open at nine.
                [passage vi]
                Van phong mo cua luc chin gio.
                [vocabulary]
                - schedule /ˈskedʒuːl/ (n): timetable
                Question 1. When does the office open?
                (A) At eight.
                (B) At nine.
                (C) At ten.
                (D) At eleven.
                Answer: B
                Explanation: The notice states nine.
                Translation: Van phong mo luc may gio?
                Vocabulary: notice (n): announcement
                """;

        var recognized = recognizer.recognize(ContentType.READING, text);

        assertThat(recognized).hasSize(1);
        var card = recognized.getFirst();
        assertThat(card).containsEntry("title", "Office notice")
                .containsEntry("part", "PART_7")
                .containsEntry("tag", "workplace");
        assertThat(card.get("content").toString()).contains("open at nine");
        assertThat(card.get("passageTextVi").toString()).contains("Van phong");
        @SuppressWarnings("unchecked")
        var questions = (List<Map<String, Object>>) card.get("questions");
        assertThat(questions).hasSize(1);
        assertThat(questions.getFirst()).containsEntry("correctAnswer", "B")
                .containsEntry("explanation", "The notice states nine.")
                .containsEntry("bilingual", "Van phong mo luc may gio?");
        @SuppressWarnings("unchecked")
        var questionOptions = (Map<String, String>) questions.getFirst().get("options");
        assertThat(questionOptions).containsEntry("B", "At nine.");
        @SuppressWarnings("unchecked")
        var questionVocab = (List<Map<String, Object>>) questions.getFirst().get("vocabList");
        assertThat(questionVocab).hasSize(1);
        assertThat(questionVocab.getFirst().get("word")).isEqualTo("notice");
        @SuppressWarnings("unchecked")
        var passageVocab = (List<Map<String, Object>>) card.get("vocabList");
        assertThat(passageVocab).hasSize(1);
        assertThat(passageVocab.getFirst().get("word")).isEqualTo("schedule");
    }

    @Test
    void infersReadingPartFromQuestionCount() {
        var recognized = recognizer.recognize(ContentType.READING, """
                Question 1. Choose a word.
                (A) one
                (B) two
                Answer: A
                Question 2. Choose another word.
                (A) three
                (B) four
                Answer: B
                """);

        assertThat(recognized).hasSize(1);
        assertThat(recognized.getFirst()).containsEntry("part", "PART_7");
        assertThat(recognized.getFirst().get("questions")).asList().hasSize(2);
    }

    @Test
    void keepsPlainReadingTextWhenNoQuestionOrPassageMarkerExists() {
        var recognized = recognizer.recognize(ContentType.READING, "A short article without section labels.");

        assertThat(recognized).hasSize(1);
        assertThat(recognized.getFirst()).containsEntry("title", "A short article without section labels.")
                .containsEntry("content", "A short article without section labels.");
    }
}
