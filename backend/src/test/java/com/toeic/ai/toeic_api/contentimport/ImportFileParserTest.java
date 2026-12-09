package com.toeic.ai.toeic_api.contentimport;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayOutputStream;
import java.util.List;

import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;

class ImportFileParserTest {
    private final ImportFileParser parser = new ImportFileParser();

    @Test
    void parsesJsonArrayAndKeepsSourceRowNumbers() {
        var file = new MockMultipartFile("file", "vocab.json", "application/json",
                """
                {"items":[{"word":"apple","meaning":"fruit"},{"word":"orange","meaning":"fruit"}]}
                """.getBytes(java.nio.charset.StandardCharsets.UTF_8));

        var rows = parser.parse(file);

        assertThat(rows).hasSize(2);
        assertThat(rows.get(1).rowNumber()).isEqualTo(2);
        assertThat(rows.get(1).data().path("word").asText()).isEqualTo("orange");
    }

    @Test
    void mapsVocabularySetJsonUsedByDataFolder() {
        var file = new MockMultipartFile("file", "vocabulary.json", "application/json",
                """
                {
                  "themeEn":"Office",
                  "words":[
                    {
                      "word":"schedule",
                      "partOfSpeech":"noun",
                      "meaningVi":"lịch trình",
                      "ipa":"/ˈskedʒuːl/",
                      "examples":[{"sentenceEn":"Check the schedule.","sentenceVi":"Kiểm tra lịch trình."}],
                      "audioFile":"Audio/Set_01/schedule.mp3",
                      "audioUrl":"/api/dictionary/audio?word=schedule"
                    }
                  ]
                }
                """.getBytes(java.nio.charset.StandardCharsets.UTF_8));

        var rows = parser.parse(file, ContentType.VOCABULARY);

        assertThat(rows).hasSize(1);
        assertThat(rows.getFirst().data().path("word").asText()).isEqualTo("schedule");
        assertThat(rows.getFirst().data().path("meaning").asText()).isEqualTo("lịch trình");
        assertThat(rows.getFirst().data().path("exampleEn").asText()).isEqualTo("Check the schedule.");
        assertThat(rows.getFirst().data().path("audioUrl").asText())
                .isEqualTo("/api/dictionary/audio?word=schedule");
        assertThat(new ContentPayloadValidator().validate(ContentType.VOCABULARY, rows.getFirst().data()).valid())
                .isTrue();
    }

    @Test
    void preservesVocabularySetMetadataOnEachWord() {
        var file = new MockMultipartFile("file", "vocabulary.json", "application/json",
                """
                {
                  "topic":"Office",
                  "setId":"office-set",
                  "words":[
                    {"word":"schedule","meaning":"lịch trình","topic":"Travel","setId":"travel-set"},
                    {"word":"meeting","meaning":"cuộc họp"}
                  ]
                }
                """.getBytes(java.nio.charset.StandardCharsets.UTF_8));

        var rows = parser.parse(file, ContentType.VOCABULARY);

        assertThat(rows.get(0).data().path("topic").asText()).isEqualTo("Travel");
        assertThat(rows.get(0).data().path("setId").asText()).isEqualTo("travel-set");
        assertThat(rows.get(1).data().path("topic").asText()).isEqualTo("Office");
        assertThat(rows.get(1).data().path("setId").asText()).isEqualTo("office-set");
    }

    @Test
    void mapsKnownDataShapesInsideItemsWrapper() {
        var file = new MockMultipartFile("file", "vocabulary.json", "application/json",
                """
                {
                  "items":[
                    {
                      "setName":"Business",
                      "words":[{"word":"schedule","meaningVi":"lịch trình"}]
                    }
                  ]
                }
                """.getBytes(java.nio.charset.StandardCharsets.UTF_8));

        var rows = parser.parse(file, ContentType.VOCABULARY);

        assertThat(rows).hasSize(1);
        assertThat(rows.getFirst().data().path("word").asText()).isEqualTo("schedule");
        assertThat(rows.getFirst().data().path("meaning").asText()).isEqualTo("lịch trình");
        assertThat(rows.getFirst().data().path("category").asText()).isEqualTo("Business");
    }

    @Test
    void mapsEtsQuestionsJsonToQuestionRows() {
        var file = new MockMultipartFile("file", "ets-test.json", "application/json",
                """
                {
                  "testCode":"ETS_2022_TEST_01",
                  "questions":[
                    {
                      "questionNumber":1,
                      "id":"ETS_2022_TEST_01_Q1",
                      "part":"Part 1: Photographs",
                      "questionEn":"A person is working.",
                      "sourceDocumentVersion":"2022",
                      "pageNumber":7,
                      "imageUrl":"https://example.test/photo.jpg",
                      "audioUrl":"https://example.test/audio.mp3",
                      "options":{"A":"First","B":"Second","C":"Third","D":"Fourth"},
                      "correctAnswer":"B",
                      "explanation":"Choice B is correct.",
                      "difficultyLevel":{"level":1}
                    }
                  ]
                }
                """.getBytes(java.nio.charset.StandardCharsets.UTF_8));

        var rows = parser.parse(file, ContentType.QUESTION);
        var validation = new ContentPayloadValidator().validate(ContentType.QUESTION, rows.getFirst().data());

        assertThat(rows).hasSize(1);
        assertThat(rows.getFirst().data().path("part").asText()).isEqualTo("PART_1");
        assertThat(rows.getFirst().data().path("questionText").asText()).isEqualTo("A person is working.");
        assertThat(rows.getFirst().data().path("options")).hasSize(4);
        assertThat(rows.getFirst().data().path("code").asText()).isEqualTo("ETS_2022_TEST_01_1");
        assertThat(rows.getFirst().data().path("sourceQuestionKey").asText()).isEqualTo("ETS_2022_TEST_01_Q1");
        assertThat(rows.getFirst().data().path("sourceDocumentVersion").asText()).isEqualTo("2022");
        assertThat(rows.getFirst().data().path("sourcePage").asText()).isEqualTo("7");
        assertThat(validation.valid()).isTrue();
    }

    @Test
    void mapsGrammarTopicJsonToOneGrammarRow() {
        var file = new MockMultipartFile("file", "grammar.json", "application/json",
                """
                {
                  "topicCode":"CD_01",
                  "codeName":"Phat_Am",
                  "titleVi":"Thì hiện tại đơn",
                  "titleEn":"Present Simple",
                  "category":"Ngữ Pháp TOEIC",
                  "description":"Dùng cho thói quen và sự thật.",
                  "coreTheory":"S + V(s/es)",
                  "signalClues":"always|usually",
                  "tipsAndTricks":"Thêm s/es.",
                  "commonTraps":"Bẫy chia động từ.",
                  "gradedQuestions":[{"question":"Example","options":{"A":"go","B":"goes"}}],
                  "summaryTable":"| Subject | Verb |",
                  "reference":"Grammar reference"
                }
                """.getBytes(java.nio.charset.StandardCharsets.UTF_8));

        var rows = parser.parse(file, ContentType.GRAMMAR);

        assertThat(rows).hasSize(1);
        assertThat(rows.getFirst().data().path("title").asText()).isEqualTo("Thì hiện tại đơn");
        assertThat(rows.getFirst().data().path("rule").asText()).isEqualTo("S + V(s/es)");
        assertThat(rows.getFirst().data().path("coreTheory").asText()).isEqualTo("S + V(s/es)");
        assertThat(rows.getFirst().data().path("explanation").asText()).isEqualTo("Dùng cho thói quen và sự thật.");
        assertThat(rows.getFirst().data().path("code").asText()).isEqualTo("CD_01");
        assertThat(rows.getFirst().data().path("codeName").asText()).isEqualTo("Phat_Am");
        assertThat(rows.getFirst().data().path("category").asText()).isEqualTo("Ngữ Pháp TOEIC");
        assertThat(rows.getFirst().data().path("signalClues").asText()).isEqualTo("always|usually");
        assertThat(rows.getFirst().data().path("tipsAndTricks").asText()).isEqualTo("Thêm s/es.");
        assertThat(rows.getFirst().data().path("commonTraps").asText()).isEqualTo("Bẫy chia động từ.");
        assertThat(rows.getFirst().data().path("questions")).hasSize(1);
        assertThat(rows.getFirst().data().path("questions").get(0).path("options").path("B").asText())
                .isEqualTo("goes");
        assertThat(rows.getFirst().data().path("summaryTable").asText()).isEqualTo("| Subject | Verb |");
        assertThat(rows.getFirst().data().path("reference").asText()).isEqualTo("Grammar reference");
    }

    @Test
    void mapsGrammarTopicsFromNestedAndAliasedJsonLayouts() {
        var file = new MockMultipartFile("file", "grammar-topics.json", "application/json",
                """
                {
                  "data": {
                    "chapters": [
                      {
                        "topicName": "Thì hiện tại đơn",
                        "structure": "S + V(s/es)",
                        "content": {
                          "usage": "Diễn tả thói quen và sự thật.",
                          "example": "She works every day."
                        },
                        "signals": ["usually", "every day"]
                      },
                      {
                        "heading": "Câu bị động",
                        "ruleText": "S + be + V3",
                        "body": "Dùng khi nhấn mạnh đối tượng chịu tác động."
                      },
                      {
                        "tên chuyên đề": "Mệnh đề quan hệ",
                        "cấu trúc": "N + who/which/that",
                        "nội dung": "Bổ nghĩa cho danh từ."
                      }
                    ]
                  }
                }
                """.getBytes(java.nio.charset.StandardCharsets.UTF_8));

        var rows = parser.parse(file, ContentType.GRAMMAR);
        var validator = new ContentPayloadValidator();

        assertThat(rows).hasSize(3);
        assertThat(rows.get(0).data().path("title").asText()).isEqualTo("Thì hiện tại đơn");
        assertThat(rows.get(0).data().path("rule").asText()).isEqualTo("S + V(s/es)");
        assertThat(rows.get(0).data().path("explanation").asText())
                .contains("usage: Diễn tả thói quen và sự thật.")
                .contains("example: She works every day.");
        assertThat(rows.get(0).data().path("signalClues").asText()).contains("usually");
        assertThat(rows.get(1).data().path("title").asText()).isEqualTo("Câu bị động");
        assertThat(rows.get(1).data().path("rule").asText()).isEqualTo("S + be + V3");
        assertThat(rows.get(2).data().path("title").asText()).isEqualTo("Mệnh đề quan hệ");
        assertThat(rows.get(2).data().path("rule").asText()).isEqualTo("N + who/which/that");
        assertThat(rows.get(2).data().path("explanation").asText()).isEqualTo("Bổ nghĩa cho danh từ.");
        assertThat(validator.validate(ContentType.GRAMMAR, rows.get(0).data()).valid()).isTrue();
        assertThat(validator.validate(ContentType.GRAMMAR, rows.get(1).data()).valid()).isTrue();
        assertThat(validator.validate(ContentType.GRAMMAR, rows.get(2).data()).valid()).isTrue();
    }

    @Test
    void mapsGrammarTopicsFromRootArrayJson() {
        var file = new MockMultipartFile("file", "grammar-array.json", "application/json",
                """
                [
                  {"name":"Mệnh đề quan hệ","formula":"N + who/which/that","summary":"Bổ nghĩa cho danh từ."},
                  {"title":"So sánh hơn","theory":{"form":"adj-er + than","usage":"So sánh hai đối tượng."}}
                ]
                """.getBytes(java.nio.charset.StandardCharsets.UTF_8));

        var rows = parser.parse(file, ContentType.GRAMMAR);

        assertThat(rows).hasSize(2);
        assertThat(rows.get(0).data().path("title").asText()).isEqualTo("Mệnh đề quan hệ");
        assertThat(rows.get(0).data().path("rule").asText()).isEqualTo("N + who/which/that");
        assertThat(rows.get(0).data().path("explanation").asText()).isEqualTo("Bổ nghĩa cho danh từ.");
        assertThat(rows.get(1).data().path("explanation").asText())
                .contains("form: adj-er + than")
                .contains("usage: So sánh hai đối tượng.");
    }

    @Test
    void mapsListeningAudioUnitsAndReportsLocalMediaAsMissingUrl() {
        var file = new MockMultipartFile("file", "listening.json", "application/json",
                """
                {
                  "audioUnits":[
                    {
                      "unitId":"ETS_T01_P1_Q01",
                      "testCode":"ETS_2022_TEST_01",
                      "partNumber":1,
                      "audioFile":"Audio_Cat_Tung_Cau/Test_01/q1.mp3",
                      "transcriptEn":"A person is working."
                    }
                  ]
                }
                """.getBytes(java.nio.charset.StandardCharsets.UTF_8));

        var rows = parser.parse(file, ContentType.LISTENING);
        var validation = new ContentPayloadValidator().validate(ContentType.LISTENING, rows.getFirst().data());

        assertThat(rows).hasSize(1);
        assertThat(rows.getFirst().data().path("part").asText()).isEqualTo("PART_1");
        assertThat(rows.getFirst().data().path("transcript").asText()).isEqualTo("A person is working.");
        assertThat(rows.getFirst().data().path("source").asText())
                .isEqualTo("Audio_Cat_Tung_Cau/Test_01/q1.mp3");
        assertThat(validation.errors()).anyMatch(error -> error.contains("audioUrl"));
    }

    @Test
    void rejectsEtsQuestionOnlyJsonWhenImportedAsReading() {
        var file = new MockMultipartFile("file", "ets-reading.json", "application/json",
                """
                {
                  "testCode":"ETS_2022_TEST_01",
                  "reading":{"part5":[{"questionNumber":101,"questionEn":"Choose the word."}]}
                }
                """.getBytes(java.nio.charset.StandardCharsets.UTF_8));

        assertThatThrownBy(() -> parser.parse(file, ContentType.READING))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("không có nội dung đoạn văn Reading")
                .hasMessageContaining("chọn loại Câu hỏi");
    }

    @Test
    void keepsSingleReadingCardJsonWithPassagesQuestionsAndVocabList() {
        var file = new MockMultipartFile("file", "reading-card.json", "application/json",
                """
                {
                  "id": "part7-memo-01",
                  "title": "Internal Cloud Maintenance Notice",
                  "category": "part7",
                  "passages": [{"label": "Memo", "text": "The cloud server will undergo maintenance."}],
                  "questions": [
                    {
                      "questionNum": "147",
                      "question": "What is the purpose of the memo?",
                      "options": ["To announce maintenance", "To hire staff", "To relocate", "To cancel orders"],
                      "correctIndex": 0
                    }
                  ],
                  "vocabList": [
                    {"word": "maintenance", "pos": "n", "ipa": "/ˈmeɪntənəns/", "meaning": "sự bảo trì"}
                  ]
                }
                """.getBytes(java.nio.charset.StandardCharsets.UTF_8));

        var rows = parser.parse(file, ContentType.READING);

        assertThat(rows).hasSize(1);
        assertThat(rows.getFirst().data().path("title").asText()).isEqualTo("Internal Cloud Maintenance Notice");
        assertThat(rows.getFirst().data().path("passages")).hasSize(1);
        assertThat(rows.getFirst().data().path("questions")).hasSize(1);
        assertThat(rows.getFirst().data().path("vocabList")).hasSize(1);
    }

    @Test
    void groupsTabularReadingCsvQuestionRowsIntoSingleCardWithVocab() {
        String csv = "Câu số,Đề bài tiếng Anh,Đáp án A,Đáp án B,Đáp án C,Đáp án D,Đáp án đúng,Giải thích,Từ vựng\n"
                + "101,Ms. Park will _______ the new policy soon.,implement,implementation,implemented,implementing,A,Sau will + V nguyên mẫu,implement (v) /ˈɪmplɪment/: thực thi\n"
                + "102,All _______ must submit reports by Friday.,employees,employ,employment,employed,A,Sau All cần danh từ số nhiều,submit (v): nộp\n";
        var file = new MockMultipartFile("file", "part5-test.csv", "text/csv",
                csv.getBytes(java.nio.charset.StandardCharsets.UTF_8));

        var rows = parser.parse(file, ContentType.READING);

        assertThat(rows).hasSize(1);
        assertThat(rows.getFirst().data().path("part").asText()).isEqualTo("PART_5");
        assertThat(rows.getFirst().data().path("questions")).hasSize(2);
        assertThat(rows.getFirst().data().path("questions").get(0).path("vocabList").get(0).path("word").asText())
                .isEqualTo("implement");
        assertThat(rows.getFirst().data().path("questions").get(0).path("vocabList").get(0).path("ipa").asText())
                .isEqualTo("/ˈɪmplɪment/");
    }

    @Test
    void mapsEtsTestJsonToMockTestAndKeepsQuestionCodesConsistent() {
        var file = new MockMultipartFile("file", "ets-mock.json", "application/json",
                """
                {
                  "testCode":"ETS_2022_TEST_01",
                  "title":"ETS Test 01",
                  "description":"Full TOEIC test",
                  "questions":[{"questionNumber":1},{"questionNumber":2}]
                }
                """.getBytes(java.nio.charset.StandardCharsets.UTF_8));

        var rows = parser.parse(file, ContentType.MOCK_TEST);

        assertThat(rows).hasSize(1);
        assertThat(rows.getFirst().data().path("title").asText()).isEqualTo("ETS Test 01");
        assertThat(rows.getFirst().data().path("durationMinutes").asInt()).isEqualTo(120);
        assertThat(rows.getFirst().data().path("questionCodes").toString())
                .isEqualTo("[\"ETS_2022_TEST_01_1\",\"ETS_2022_TEST_01_2\"]");
    }

    @Test
    void parsesCsvWithUtf8BomAndQuotedCommas() {
        var file = new MockMultipartFile("file", "grammar.csv", "text/csv",
                ("\uFEFFtitle,rule,explanation\nPresent Simple,Use for routines,\"A, B and C\"\n")
                        .getBytes(java.nio.charset.StandardCharsets.UTF_8));

        var rows = parser.parse(file);

        assertThat(rows).hasSize(1);
        assertThat(rows.getFirst().data().path("explanation").asText()).isEqualTo("A, B and C");
    }

    @Test
    void parsesFirstSheetFromXlsx() throws Exception {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        try (XSSFWorkbook workbook = new XSSFWorkbook()) {
            var sheet = workbook.createSheet("Vocabulary");
            var header = sheet.createRow(0);
            header.createCell(0).setCellValue("word");
            header.createCell(1).setCellValue("meaning");
            var row = sheet.createRow(1);
            row.createCell(0).setCellValue("schedule");
            row.createCell(1).setCellValue("a plan");
            workbook.write(output);
        }
        var file = new MockMultipartFile("file", "vocabulary.xlsx",
                "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", output.toByteArray());

        var rows = parser.parse(file);

        assertThat(rows).hasSize(1);
        assertThat(rows.getFirst().data().path("meaning").asText()).isEqualTo("a plan");
    }

    @Test
    void rejectsUnsupportedFileExtensions() {
        var file = new MockMultipartFile("file", "content.pdf", "application/pdf", new byte[] { 1 });

        assertThatThrownBy(() -> parser.parse(file))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("CSV, XLSX hoặc JSON");
    }


    @Test
    void rejectsEmptyMalformedJsonAndCsvWithoutHeaders() {
        var empty = new MockMultipartFile("file", "empty.json", "application/json", new byte[0]);
        var malformed = new MockMultipartFile("file", "broken.json", "application/json", "{".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        var csvWithoutHeader = new MockMultipartFile("file", "blank.csv", "text/csv", "\n".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        assertThatThrownBy(() -> parser.parse(empty)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> parser.parse(malformed)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> parser.parse(csvWithoutHeader)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void rejectsCsvWithMoreThanMaximumRows() {
        StringBuilder csv = new StringBuilder("word,meaning\n");
        for (int i = 1; i <= ImportFileParser.MAX_ROWS + 1; i++) {
            csv.append("word").append(i).append(",meaning\n");
        }
        var file = new MockMultipartFile("file", "large.csv", "text/csv",
                csv.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));
        assertThatThrownBy(() -> parser.parse(file))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("5000");
    }

    @Test
    void rejectsJsonArraysContainingNonObjectRowsWithRowNumber() {
        var file = new MockMultipartFile("file", "mixed.json", "application/json",
                "[{\"word\":\"invoice\"},\"invalid\"]".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        assertThatThrownBy(() -> parser.parse(file))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("2");
    }

    @Test
    void rejectsCsvWithBlankOrDuplicateHeadersAfterNormalization() {
        var blankHeader = new MockMultipartFile("file", "blank-header.csv", "text/csv",
                ",meaning\ninvoice,bill\n".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        var duplicateHeader = new MockMultipartFile("file", "duplicate.csv", "text/csv",
                "word, word \ninvoice,bill\n".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        assertThatThrownBy(() -> parser.parse(blankHeader)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> parser.parse(duplicateHeader))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("trùng");
    }

    @Test
    void rejectsJsonArrayOverMaximumRowsWithoutReturningPartialRows() {
        StringBuilder json = new StringBuilder("[");
        for (int i = 0; i <= ImportFileParser.MAX_ROWS; i++) {
            if (i > 0) json.append(',');
            json.append("{\"word\":\"word").append(i).append("\"}");
        }
        json.append(']');
        var file = new MockMultipartFile("file", "too-many.json", "application/json",
                json.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));
        assertThatThrownBy(() -> parser.parse(file))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("5000");
    }

    @Test
    void parsesQuestionCsvAfterMetadataAndNormalizesQuestionAliasesAndOptions() {
        var file = new MockMultipartFile("file", "questions.csv", "text/csv",
                ("TOEIC question bank export\n"
                        + "Part,Question text,Option A,Option B,Answer\n"
                        + "Part 5,Choose the correct form.,has,have,A\n"
                        + "\n"
                        + "Part 6,Choose the next sentence.,then,there,B\n")
                                .getBytes(java.nio.charset.StandardCharsets.UTF_8));

        var rows = parser.parse(file, ContentType.QUESTION);

        assertThat(rows).hasSize(2);
        assertThat(rows.getFirst().rowNumber()).isEqualTo(3);
        assertThat(rows.getFirst().data().path("part").asText()).isEqualTo("Part 5");
        assertThat(rows.getFirst().data().path("questionText").asText()).isEqualTo("Choose the correct form.");
        assertThat(rows.getFirst().data().path("options")).hasSize(2);
        assertThat(rows.getFirst().data().path("options").get(0).path("id").asText()).isEqualTo("A");
        assertThat(rows.getFirst().data().path("correctAnswer").asText()).isEqualTo("A");
        assertThat(rows.get(1).rowNumber()).isEqualTo(4);
    }

    @Test
    void rejectsQuestionCsvWithoutHeaderAndRowsWithExcessColumns() {
        var missingHeader = new MockMultipartFile("file", "missing.csv", "text/csv",
                "question,answer\nPick one,A\n".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        var excessColumns = new MockMultipartFile("file", "excess.csv", "text/csv",
                "Part,Question\nPart 5,Pick one,unexpected\n".getBytes(java.nio.charset.StandardCharsets.UTF_8));

        assertThatThrownBy(() -> parser.parse(missingHeader, ContentType.QUESTION))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> parser.parse(excessColumns, ContentType.QUESTION))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void parsesLegacyHtmlQuestionTableWithXlsExtension() {
        var file = new MockMultipartFile("file", "legacy.xls", "application/vnd.ms-excel",
                ("<html><body><table><tr><th>Part</th><th>Question</th><th>Option A</th><th>Answer</th></tr>"
                        + "<tr><td>Part 1</td><td>Who is speaking?</td><td>A visitor</td><td>A</td></tr>"
                        + "</table></body></html>")
                                .getBytes(java.nio.charset.StandardCharsets.UTF_8));

        var rows = parser.parse(file, ContentType.QUESTION);

        assertThat(rows).hasSize(1);
        assertThat(rows.getFirst().rowNumber()).isEqualTo(2);
        assertThat(rows.getFirst().data().path("questionText").asText()).isEqualTo("Who is speaking?");
        assertThat(rows.getFirst().data().path("options").get(0).path("text").asText()).isEqualTo("A visitor");
    }

    @Test
    void normalizesListeningCsvAliasesAcrossQuestionVocabularyAndTheoryFields() {
        var file = new MockMultipartFile("file", "lesson.csv", "text/csv",
                ("Tiêu đề,Phần thi,Hình thức,Loại,Test số,Năm,Mục tiêu,Transcript,Dịch nghĩa,Link audio,Ảnh,Câu hỏi,Đáp án A,Đáp án B,Đáp án đúng,Giải thích,Lưu ý bẫy,Tóm tắt,Quy tắc,Thời lượng,Độ khó,Nguồn,Từ vựng\n"
                        + "Office lesson,Part 2,UNIT,level,3,2026,450-600,Where is the meeting?,Cuộc họp ở đâu?,https://example.test/a.mp3,https://example.test/a.jpg,Where are they?,At work,At home,A,Listen for location,Preposition clue,Location questions,Listen to prepositions,45,MEDIUM,ETS," +
                        "\"agenda: schedule; venue: meeting place\"\n")
                                .getBytes(java.nio.charset.StandardCharsets.UTF_8));

        var rows = parser.parse(file, ContentType.LISTENING);

        assertThat(rows).hasSize(1);
        var data = rows.getFirst().data();
        assertThat(data.path("title").asText()).isEqualTo("Office lesson");
        assertThat(data.path("recordType").asText()).isEqualTo("UNIT");
        assertThat(data.path("unitType").asText()).isEqualTo("level");
        assertThat(data.path("transcript").asText()).isEqualTo("Where is the meeting?");
        assertThat(data.path("options").path("A").asText()).isEqualTo("At work");
        assertThat(data.path("options").path("B").asText()).isEqualTo("At home");
        assertThat(data.path("correctAnswer").asText()).isEqualTo("A");
        assertThat(data.path("audioUrl").asText()).isEqualTo("https://example.test/a.mp3");
        assertThat(data.path("vocabList")).hasSize(2);
        assertThat(data.path("theorySummary").asText()).isEqualTo("Location questions");
    }

    @Test
    void mapsReadingPassageAliasesAndNestedLearningContent() {
        var file = new MockMultipartFile("file", "reading.json", "application/json",
                """
                {
                  "testCode":"READING-01",
                  "reading":{"passages":[{
                    "id":"P7-01", "title":"Company notice", "body":"The office will close Friday.",
                    "image":"https://example.test/notice.png", "part":"PART_7", "difficulty":"MEDIUM",
                    "sampleQuestions":[{"question":"When will it close?"}],
                    "theory":{"strategy":"Find the date"},
                    "vocabulary":[{"word":"close","meaning":"đóng cửa"}]
                  }]}
                }
                """.getBytes(java.nio.charset.StandardCharsets.UTF_8));

        var rows = parser.parse(file, ContentType.READING);

        assertThat(rows).hasSize(1);
        var data = rows.getFirst().data();
        assertThat(data.path("title").asText()).isEqualTo("Company notice");
        assertThat(data.path("content").asText()).isEqualTo("The office will close Friday.");
        assertThat(data.path("imageUrl").asText()).isEqualTo("https://example.test/notice.png");
        assertThat(data.path("questions")).hasSize(1);
        assertThat(data.path("theory").path("strategy").asText()).isEqualTo("Find the date");
        assertThat(data.path("vocabList")).hasSize(1);
    }

    @Test
    void normalizesVietnameseQuestionCsvHeadersIntoCanonicalOptionsAndFields() {
        String csv = """
                STT,Ma cau,Phan thi,Ky nang,Do kho,Noi dung cau hoi,Doan van,Lua chon A,Lua chon B,Lua chon C,Lua chon D,Dap an dung,Giai thich,Trang thai,Anh,Am thanh
                1,Q-101,PART_5,READING,MEDIUM,Choose the best word.,,alpha,beta,gamma,delta,B,Because grammar,PUBLISHED,https://cdn.test/img.png,https://cdn.test/aud.mp3
                """;
        var file = new MockMultipartFile("file", "questions.csv", "text/csv",
                csv.getBytes(java.nio.charset.StandardCharsets.UTF_8));

        var rows = parser.parse(file, ContentType.QUESTION);

        assertThat(rows).hasSize(1);
        var data = rows.getFirst().data();
        assertThat(data.path("code").asText()).isEqualTo("Q-101");
        assertThat(data.path("part").asText()).isEqualTo("PART_5");
        assertThat(data.path("skill").asText()).isEqualTo("READING");
        assertThat(data.path("difficulty").asText()).isEqualTo("MEDIUM");
        assertThat(data.path("questionText").asText()).isEqualTo("Choose the best word.");
        assertThat(data.path("correctAnswer").asText()).isEqualTo("B");
        assertThat(data.path("explanation").asText()).isEqualTo("Because grammar");
        assertThat(data.path("imageUrl").asText()).isEqualTo("https://cdn.test/img.png");
        assertThat(data.path("audioUrl").asText()).isEqualTo("https://cdn.test/aud.mp3");
        assertThat(data.path("options")).hasSize(4);
        assertThat(data.path("options").get(1).path("text").asText()).isEqualTo("beta");
    }

    @Test
    void normalizesQuestionWorkbookHeadersAndConvertsSeparateOptions() throws Exception {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        try (XSSFWorkbook workbook = new XSSFWorkbook()) {
            var sheet = workbook.createSheet("Questions");
            var header = sheet.createRow(0);
            List<String> headers = List.of("No", "Part", "Question", "Option A", "Option B", "Answer", "Skill");
            for (int column = 0; column < headers.size(); column++) {
                header.createCell(column).setCellValue(headers.get(column));
            }
            var row = sheet.createRow(1);
            List<String> values = List.of("1", "Part 5", "They ___ early.", "arrive", "arrives", "A", "Grammar");
            for (int column = 0; column < values.size(); column++) {
                row.createCell(column).setCellValue(values.get(column));
            }
            workbook.write(output);
        }
        var file = new MockMultipartFile("file", "questions.xlsx",
                "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", output.toByteArray());

        var rows = parser.parse(file, ContentType.QUESTION);

        assertThat(rows).hasSize(1);
        var data = rows.getFirst().data();
        assertThat(data.path("part").asText()).isEqualTo("Part 5");
        assertThat(data.path("skill").asText()).isEqualTo("Grammar");
        assertThat(data.path("questionText").asText()).isEqualTo("They ___ early.");
        assertThat(data.path("correctAnswer").asText()).isEqualTo("A");
        assertThat(data.path("options")).hasSize(2);
        assertThat(data.path("options").get(0).path("text").asText()).isEqualTo("arrive");
    }
}
