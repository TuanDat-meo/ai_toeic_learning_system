package com.toeic.ai.toeic_api.contentimport;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

class ContentPayloadValidatorTest {
    private final ContentPayloadValidator validator = new ContentPayloadValidator();

    @Test
    void normalizesListeningAliasesAndReportsMissingAndInvalidListeningFields() throws Exception {
        var valid = validator.validate(ContentType.LISTENING, new ObjectMapper().readTree("""
                {"mode":"DICTATION","type":"SENTENCE","title":" Morning news ","part":"2",
                 "questions":[{"transcript":"Where is the station?","audioUrl":"/media/audio.mp3"}],
                 "options":"[\\"A. At the station\\",\\"B. Tomorrow\\"]","rules":[" Listen ",""],"durationSeconds":60}
                """));
        assertThat(valid.normalizedData().path("recordType").asText()).isEqualTo("DICTATION");
        assertThat(valid.normalizedData().path("unitType").asText()).isEqualTo("SENTENCE");
        assertThat(valid.normalizedData().path("part").asText()).isEqualTo("PART_2");
        assertThat(valid.normalizedData().path("transcript").asText()).isEqualTo("Where is the station?");
        assertThat(valid.normalizedData().path("audioUrl").asText()).isEqualTo("/media/audio.mp3");
        assertThat(valid.normalizedData().path("rules")).hasSize(1);

        var invalid = validator.validate(ContentType.LISTENING, new ObjectMapper().readTree("""
                {"title":"Bad listening","part":"7","difficulty":"extreme","audioUrl":"not a url","durationSeconds":0}
                """));
        assertThat(invalid.errors()).anyMatch(e -> e.contains("transcript"))
                .anyMatch(e -> e.contains("audioUrl"))
                .anyMatch(e -> e.contains("Part 1"))
                .anyMatch(e -> e.contains("difficulty"))
                .anyMatch(e -> e.contains("durationSeconds"));
    }

    @Test
    void normalizesReadingPassagesAndGrammarFallbackAndFlagsBadFields() throws Exception {
        var reading = validator.validate(ContentType.READING, new ObjectMapper().readTree("""
                {"title":"Notices","category":"part7","passages":["First passage",{"text":"Second passage"}],
                 "sampleQuestions":[{"question":"When?"}],"vocabulary":[{"word":"notice"}],"difficulty":"hard"}
                """));
        assertThat(reading.normalizedData().path("part").asText()).isEqualTo("PART_7");
        assertThat(reading.normalizedData().path("content").asText()).contains("First passage", "Second passage");
        assertThat(reading.normalizedData().path("questions")).hasSize(1);
        assertThat(reading.normalizedData().path("vocabList")).hasSize(1);

        var grammar = validator.validate(ContentType.READING, new ObjectMapper().readTree("""
                {"title":"Fill the blank","part":"5","category":"grammar","difficulty":"easy"}
                """));
        assertThat(grammar.normalizedData().path("content").asText()).contains("Directions:");

        var invalid = validator.validate(ContentType.READING, new ObjectMapper().readTree("""
                {"title":"Bad","part":"2","content":"Text","imageUrl":"javascript:bad"}
                """));
        assertThat(invalid.errors()).anyMatch(e -> e.contains("Part 5"))
                .anyMatch(e -> e.contains("imageUrl"));
    }

    @Test
    void normalizesGrammarAliasesMetadataAndGradedQuestions() throws Exception {
        var result = validator.validate(ContentType.GRAMMAR, new ObjectMapper().readTree("""
                {"titleVi":"Subject verb agreement","titleEn":"Agreement","topicCode":"AGR-01",
                 "formula":"Subject + verb","summary":"Match the verb to the subject.","target_score":"650-750",
                 "part":"5","signal_words":["each","every"],"traps":["plural distractor"],
                 "grammar_group":"parts_of_speech","parent_title_vi":"Sentence structure",
                 "source_notes":"Imported notes","status":"draft","difficulty":"medium",
                 "theory":{"rule":"Singular subject takes singular verb."},"metadata":{"source":"test"},
                 "toeic_parts":["PART_5"],"word_family_words":[{"word":"analysis"}],
                 "gradedQuestions":[{"questionText":"Each student ___ ready. A. is B. are C. be","correctAnswer":"A"}]}
                """));

        assertThat(result.normalizedData().path("title").asText()).isEqualTo("Subject verb agreement");
        assertThat(result.normalizedData().path("englishTitle").asText()).isEqualTo("Agreement");
        assertThat(result.normalizedData().path("rule").asText()).isEqualTo("Subject + verb");
        assertThat(result.normalizedData().path("level").asText()).isEqualTo("650-750");
        assertThat(result.normalizedData().path("signalWords")).hasSize(2);
        assertThat(result.normalizedData().path("grammarGroup").asText()).isEqualTo("parts_of_speech");
        assertThat(result.normalizedData().path("toeicParts")).hasSize(1);
        assertThat(result.normalizedData().path("wordFamilyWords")).hasSize(1);
        assertThat(result.normalizedData().path("questions").get(0).path("part").asText()).isEqualTo("PART_5");
        assertThat(result.normalizedData().path("questions").get(0).path("options")).hasSize(3);
        assertThat(result.errors()).isEmpty();
    }

    @Test
    void reportsInvalidGrammarStatusPartsUrlsAndJsonShapes() throws Exception {
        var result = validator.validate(ContentType.GRAMMAR, new ObjectMapper().readTree("""
                {"title":"Bad grammar","formula":"A","summary":"Rule","part":"PART_9",
                 "status":"LIVE","difficulty":"impossible","imageUrl":"javascript:bad",
                 "questions":"not-json","theory":"not-an-object","unknownField":"value"}
                """));

        assertThat(result.errors()).isNotEmpty();
        assertThat(result.errors()).anyMatch(error -> error.contains("unknownField"));
        assertThat(result.errors()).anyMatch(error -> error.contains("status"));
        assertThat(result.errors()).anyMatch(error -> error.contains("Part 1"));
        assertThat(result.errors()).anyMatch(error -> error.contains("imageUrl"));
        assertThat(result.errors()).anyMatch(error -> error.contains("questions"));
        assertThat(result.errors()).anyMatch(error -> error.contains("theory"));
    }

    @Test
    void validatesQuestionOptionShapesPartRequirementsAndAliases() throws Exception {
        var valid = validator.validate(ContentType.QUESTION, new ObjectMapper().readTree("""
                {"part":"part 2","questionText":"Where is the station?","correctAnswer":"a",
                 "skill":"Listening","difficulty":"medium","options":{"A":"At the station","B":"Tomorrow"},"tags":"[\\"travel\\"]"}
                """));
        assertThat(valid.normalizedData().path("part").asText()).isEqualTo("PART_2");
        assertThat(valid.normalizedData().path("options")).hasSize(2);
        assertThat(valid.normalizedData().path("options").get(0).path("isCorrect").asBoolean()).isTrue();

        var invalid = validator.validate(ContentType.QUESTION, new ObjectMapper().readTree("""
                {"part":"PART_9","questionText":"Q","correctAnswer":"Z","skill":"","difficulty":"impossible",
                 "options":"not-json"}
                """));
        assertThat(invalid.errors()).anyMatch(e -> e.contains("part") && e.contains("Part 1"))
                .anyMatch(e -> e.contains("skill"))
                .anyMatch(e -> e.contains("khó") || e.contains("khÃ³"))
                .anyMatch(e -> e.contains("options"));

        var missingMedia = validator.validate(ContentType.QUESTION, new ObjectMapper().readTree("""
                {"part":"1","questionText":"What do you see?","correctAnswer":"A","skill":"Photo",
                 "difficulty":"easy","options":[{"id":"A","text":"A desk"},{"id":"B","text":"A car"}]}
                """));
        assertThat(missingMedia.errors()).anyMatch(e -> e.contains("ảnh"))
                .anyMatch(e -> e.contains("âm thanh"));
    }

    @Test
    void reportsMalformedQuestionOptionCollectionsAndDuplicateIds() throws Exception {
        var mapper = new ObjectMapper();
        var base = mapper.readTree("""
                {"part":"5","questionText":"Choose an answer.","correctAnswer":"Z",
                 "skill":"Grammar","difficulty":"easy"}
                """);
        assertThat(validator.validate(ContentType.QUESTION, base).errors())
                .anyMatch(error -> error.contains("options"));

        ObjectNode invalidJson = ((ObjectNode) base).deepCopy();
        invalidJson.put("options", "not-json");
        assertThat(validator.validate(ContentType.QUESTION, invalidJson).errors())
                .anyMatch(error -> error.contains("options"));

        ObjectNode duplicates = ((ObjectNode) base).deepCopy();
        duplicates.set("options", mapper.readTree("""
                ["bad option",{"id":"A","text":""},{"id":"A","text":"duplicate"}]
                """));
        var result = validator.validate(ContentType.QUESTION, duplicates);
        assertThat(result.errors()).anyMatch(error -> error.contains("object"))
                .anyMatch(error -> error.contains("trùng" ) || error.contains("trÃ¹ng"))
                .anyMatch(error -> error.contains("khớp") || error.contains("khá»›p"));
    }

    @Test
    void reportsWhenFileSchemaDoesNotMatchSelectedContentType() throws Exception {
        var wrongDomainRow = new ParsedImportRow(1,
                new ObjectMapper().readTree("""
                        {"title":"Present Simple","rule":"S + V"}
                        """));

        assertThatThrownBy(() -> validator.validateFileShape(ContentType.VOCABULARY, List.of(wrongDomainRow)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Nội dung file không đúng chuẩn")
                .hasMessageContaining("Từ vựng");
    }


    @Test
    void keepsMissingFieldValidationForRowsWithMatchingContentTypeShape() throws Exception {
        var partialVocabularyRow = new ParsedImportRow(1,
                new ObjectMapper().readTree("""
                        {"word":"schedule"}
                        """));

        validator.validateFileShape(ContentType.VOCABULARY, List.of(partialVocabularyRow));
        var result = validator.validate(ContentType.VOCABULARY, partialVocabularyRow.data());

        assertThat(result.errors()).anyMatch(error -> error.contains("meaning"));
    }

    @Test
    void reportsOverlongTitleButReturnsDatabaseSafeTitle() throws Exception {
        String title = "T".repeat(499) + "😀x";
        var raw = new ObjectMapper().createObjectNode()
                .put("title", title)
                .put("rule", "A validation rule");

        var result = validator.validate(ContentType.GRAMMAR, raw);

        assertThat(result.errors()).contains("Tiêu đề không được vượt quá 500 ký tự.");
        assertThat(result.title().codePointCount(0, result.title().length())).isEqualTo(500);
        assertThat(result.title()).doesNotEndWith("\uD83D");

        var supplementaryTitle = validator.validate(
                ContentType.GRAMMAR,
                new ObjectMapper().createObjectNode().put("title", "😀".repeat(300)).put("rule", "A rule"));
        assertThat(supplementaryTitle.errors()).doesNotContain("Tiêu đề không được vượt quá 500 ký tự.");
        assertThat(supplementaryTitle.title().codePointCount(0, supplementaryTitle.title().length())).isEqualTo(300);
    }

    @Test
    void normalizesVocabularyAndItsArrayFields() throws Exception {
        var raw = new ObjectMapper().readTree("""
                {
                  "word": "  Schedule ",
                  "meaning": " A plan of activities ",
                  "partOfSpeech": " noun ",
                  "synonyms": "[\\"timetable\\", \\" agenda \\"]",
                  "audioUrl": "https://cdn.example.com/schedule.mp3"
                }
                """);

        var result = validator.validate(ContentType.VOCABULARY, raw);

        assertThat(result.valid()).isTrue();
        assertThat(result.normalizedData().path("word").asText()).isEqualTo("Schedule");
        assertThat(result.normalizedData().path("pos").asText()).isEqualTo("Noun");
        assertThat(result.normalizedData().path("synonyms").get(1).asText()).isEqualTo("agenda");
        assertThat(result.normalizedData().path("audioUrl").asText()).isEqualTo("https://cdn.example.com/schedule.mp3");
        assertThat(result.dedupeKey()).hasSize(64);
    }

    @Test
    void acceptsVocabularyAudioReferencesThatAreNotHttpUrls() throws Exception {
        var raw = new ObjectMapper().readTree("""
                {
                  "word": "schedule",
                  "meaning": "lịch trình",
                  "audioUrl": "generated-audio/schedule/pronunciation.wav"
                }
                """);

        var result = validator.validate(ContentType.VOCABULARY, raw);

        assertThat(result.valid()).isTrue();
        assertThat(result.errors()).noneMatch(error -> error.contains("audioUrl"));
        assertThat(result.normalizedData().path("audioUrl").asText())
                .isEqualTo("generated-audio/schedule/pronunciation.wav");
    }

    @Test
    void preservesVocabularySetName() throws Exception {
        var raw = new ObjectMapper().readTree("""
                {"word":"schedule","meaning":"lịch trình","setId":"import-custom","setName":"TOEIC Office"}
                """);

        var result = validator.validate(ContentType.VOCABULARY, raw);

        assertThat(result.valid()).isTrue();
        assertThat(result.normalizedData().path("setId").asText()).isEqualTo("import-custom");
        assertThat(result.normalizedData().path("setName").asText()).isEqualTo("TOEIC Office");
    }

    @Test
    void flagsVocabularyFieldsThatExceedDatabaseColumnLimits() throws Exception {
        var raw = new ObjectMapper().createObjectNode()
                .put("word", "schedule")
                .put("meaning", "lịch trình")
                .put("ipa", "ɪ".repeat(129));

        var result = validator.validate(ContentType.VOCABULARY, raw);

        assertThat(result.errors())
                .contains("Trường \"ipa\" vượt giới hạn lưu trữ 128 ký tự.");
    }

    @Test
    void flagsVocabularyRowsWithLikelyMisassignedTextColumns() throws Exception {
        var raw = new ObjectMapper().readTree("""
                {
                  "word":"aboard",
                  "meaning":"(adv) ở nước ngoài; (n) nước ngoài",
                  "exampleEn":"Go to aboard",
                  "exampleVi":"Đi nước ngoài"
                }
                """);

        var result = validator.validate(ContentType.VOCABULARY, raw);

        assertThat(result.valid()).isFalse();
        assertThat(result.errors())
                .anyMatch(error -> error.contains("nhãn từ loại lẫn trong nội dung"));
    }

    @Test
    void flagsEnglishSentenceFragmentsMixedIntoVietnameseVocabularyColumns() throws Exception {
        var raw = new ObjectMapper().readTree("""
                {
                  "word":"abuse",
                  "meaning":"lạm dụng quyền hạn of the company",
                  "exampleVi":"Công ty have xử lý vi phạm"
                }
                """);

        var result = validator.validate(ContentType.VOCABULARY, raw);

        assertThat(result.valid()).isFalse();
        assertThat(result.errors())
                .anyMatch(error -> error.contains("meaning") && error.contains("câu tiếng Anh"))
                .anyMatch(error -> error.contains("exampleVi") && error.contains("nội dung tiếng Anh"));
    }

    @Test
    void acceptsVietnameseMeaningAndExampleColumnsWithoutQualityErrors() throws Exception {
        var raw = new ObjectMapper().readTree("""
                {
                  "word":"abandon",
                  "meaning":"Từ bỏ, bỏ",
                  "exampleEn":"Drivers caught in the snowstorm had to abandon their vehicles.",
                  "exampleVi":"Những người tài xế bị kẹt trong bão tuyết phải bỏ xe lại."
                }
                """);

        var result = validator.validate(ContentType.VOCABULARY, raw);

        assertThat(result.valid()).isTrue();
    }

    @Test
    void normalizesVocabularyWithMultipleSensesAndWordFamily() throws Exception {
        var raw = new ObjectMapper().readTree("""
                {
                  "word": "work",
                  "senses": [
                    {"part_of_speech":"danh từ","sub_category":"Abstract noun","meaning_vi":"công việc","example_en":"The work is complete."},
                    {"pos":"v.","meaning":"làm việc"}
                  ],
                  "word_family": "worker, workplace"
                }
                """);

        var result = validator.validate(ContentType.VOCABULARY, raw);

        assertThat(result.valid()).isTrue();
        assertThat(result.normalizedData().path("pos").asText()).isEqualTo("Noun");
        assertThat(result.normalizedData().path("meaning").asText()).isEqualTo("công việc");
        assertThat(result.normalizedData().path("wordFamily").asText()).isEqualTo("worker, workplace");
        assertThat(result.normalizedData().path("senses")).hasSize(2);
        assertThat(result.normalizedData().path("senses").get(0).path("subCategory").asText())
                .isEqualTo("Abstract noun");
        assertThat(result.normalizedData().path("senses").get(1).path("partOfSpeech").asText())
                .isEqualTo("Verb");
    }

    @Test
    void normalizesVocabularyPartOfSpeechAliasesToCanonicalLabels() throws Exception {
        var raw = new ObjectMapper().readTree("""
                {
                  "word": "record",
                  "senses": [
                    {"partOfSpeech": "Động từ (Verb)", "meaning": "ghi lại"},
                    {"partOfSpeech": "v.", "meaning": "lưu lại"},
                    {"partOfSpeech": "Danh từ / N", "meaning": "bản ghi"}
                  ]
                }
                """);

        var result = validator.validate(ContentType.VOCABULARY, raw);

        assertThat(result.valid()).isTrue();
        assertThat(result.normalizedData().path("senses").get(0).path("partOfSpeech").asText())
                .isEqualTo("Verb");
        assertThat(result.normalizedData().path("senses").get(1).path("partOfSpeech").asText())
                .isEqualTo("Verb");
        assertThat(result.normalizedData().path("senses").get(2).path("partOfSpeech").asText())
                .isEqualTo("Noun");
    }

    @Test
    void normalizesQuestionPartDifficultyAndCorrectOption() throws Exception {
        var raw = new ObjectMapper().readTree("""
                {
                  "part": "Part 5",
                  "questionText": " Choose the correct word. ",
                  "correctAnswer": "b",
                  "skill": "Grammar",
                  "difficulty": "medium",
                  "options": [
                    {"id":"A","text":"option one"},
                    {"id":"B","text":"option two"}
                  ],
                  "explanation": "Reason"
                }
                """);

        var result = validator.validate(ContentType.QUESTION, raw);

        assertThat(result.valid()).isTrue();
        assertThat(result.normalizedData().path("part").asText()).isEqualTo("PART_5");
        assertThat(result.normalizedData().path("difficulty").asText()).isEqualTo("MEDIUM");
        assertThat(result.normalizedData().path("options").get(1).path("isCorrect").asBoolean()).isTrue();
    }

    @Test
    void reportsMissingFieldsAndUnsupportedColumns() throws Exception {
        var raw = new ObjectMapper().readTree("""
                {"word":"", "meaning":"Meaning", "typoColumn":"value"}
                """);

        var result = validator.validate(ContentType.VOCABULARY, raw);

        assertThat(result.valid()).isFalse();
        assertThat(result.errors()).anyMatch(error -> error.contains("word"));
        assertThat(result.errors()).anyMatch(error -> error.contains("typoColumn"));
    }

    @Test
    void validatesQuestionMediaRequirementsByToeicPart() throws Exception {
        var mapper = new ObjectMapper();
        var partOne = new ObjectMapper().readTree("""
                {"part":"PART_1","questionText":"A person is working.","correctAnswer":"A",
                 "skill":"Listening","difficulty":"EASY","options":[{"id":"A","text":"At a desk."},{"id":"B","text":"Outside."}]}
                """);
        var partOneResult = validator.validate(ContentType.QUESTION, partOne);
        assertThat(partOneResult.errors()).anyMatch(error -> error.contains("Part 1 cần có ảnh"));
        assertThat(partOneResult.errors()).anyMatch(error -> error.contains("Part 1–4 cần có file âm thanh"));

        var partTwo = new ObjectMapper().readTree("""
                {"part":"PART_2","questionText":"Where is the meeting?","correctAnswer":"A",
                 "skill":"Listening","difficulty":"EASY","options":[{"id":"A","text":"At noon."},{"id":"B","text":"Tomorrow."}]}
                """);
        assertThat(validator.validate(ContentType.QUESTION, partTwo).errors())
                .anyMatch(error -> error.contains("Part 1–4 cần có file âm thanh"));

        var partFive = new ObjectMapper().readTree("""
                {"part":"PART_5","questionText":"She ___ to work.","correctAnswer":"A",
                 "skill":"Grammar","difficulty":"EASY","options":[{"id":"A","text":"walks"},{"id":"B","text":"walk"}]}
                """);
        assertThat(validator.validate(ContentType.QUESTION, partFive).valid()).isTrue();
    }

    @Test
    void rejectsQuestionWhenCorrectAnswerDoesNotMatchOption() throws Exception {
        var raw = new ObjectMapper().readTree("""
                {
                  "part":"PART_2",
                  "questionText":"Question",
                  "correctAnswer":"C",
                  "skill":"Listening",
                  "difficulty":"EASY",
                  "audioUrl":"https://example.test/audio.mp3",
                  "explanation":"Reason",
                  "options":[{"id":"A","text":"First"},{"id":"B","text":"Second"}]
                }
                """);

        var result = validator.validate(ContentType.QUESTION, raw);

        assertThat(result.errors()).hasSize(1);
    }

    @Test
    void normalizesGrammarPayloadWithExtendedFields() throws Exception {
        var raw = new ObjectMapper().readTree("""
                {
                  "title": " Present Simple ",
                  "rule": " S + V(s/es) ",
                  "explanation": " Diễn tả thói quen hoặc sự thật. ",
                  "part": "Part 5",
                  "level": "350-500",
                  "examples": [
                    "She works every day.",
                    {"sentence":"He plays tennis.","translation":"Anh ấy chơi tennis."}
                  ],
                  "signalWords": "always|usually|often",
                  "traps": ["Bẫy chia động từ ngôi thứ 3 số ít"]
                }
                """);

        var result = validator.validate(ContentType.GRAMMAR, raw);

        assertThat(result.valid()).isTrue();
        assertThat(result.normalizedData().path("title").asText()).isEqualTo("Present Simple");
        assertThat(result.normalizedData().path("rule").asText()).isEqualTo("S + V(s/es)");
        assertThat(result.normalizedData().path("explanation").asText()).isEqualTo("Diễn tả thói quen hoặc sự thật.");
        assertThat(result.normalizedData().path("part").asText()).isEqualTo("PART_5");
        assertThat(result.normalizedData().path("examples")).hasSize(2);
        assertThat(result.normalizedData().path("signalWords")).hasSize(3);
        assertThat(result.normalizedData().path("traps")).hasSize(1);
    }

    @Test
    void acceptsAndPreservesGrammarSourceFieldsAndGradedQuestions() throws Exception {
        var parsed = new ImportFileParser().parse(new org.springframework.mock.web.MockMultipartFile(
                "file", "grammar-topic.json", "application/json",
                """
                {
                  "topicCode":"CD_01",
                  "codeName":"Phat_Am",
                  "titleVi":"Phát Âm",
                  "titleEn":"Pronunciation",
                  "category":"Ngữ Âm",
                  "description":"Nền tảng phát âm.",
                  "coreTheory":"### Quy tắc\\nNội dung lý thuyết.",
                  "signalClues":"Dấu hiệu nhận biết.",
                  "tipsAndTricks":"Mẹo ghi nhớ.",
                  "commonTraps":"Các lỗi dễ nhầm.",
                  "gradedQuestions":[{
                    "id":1,
                    "question":"Chọn đáp án đúng.",
                    "options":{"A":"A","B":"B","C":"C","D":"D"},
                    "correctAnswer":"B",
                    "translation":{"questionVi":"Chọn đáp án đúng."},
                    "solutionMethod":"Giải thích đáp án."
                  }],
                  "summaryTable":"| Quy tắc | Ví dụ |",
                  "reference":"Tài liệu tham khảo"
                }
                """.getBytes(java.nio.charset.StandardCharsets.UTF_8)), ContentType.GRAMMAR);

        assertThat(parsed).hasSize(1);
        var result = validator.validate(ContentType.GRAMMAR, parsed.getFirst().data());

        assertThat(result.valid()).isTrue();
        assertThat(result.normalizedData().path("title").asText()).isEqualTo("Phát Âm");
        assertThat(result.normalizedData().path("englishTitle").asText()).isEqualTo("Pronunciation");
        assertThat(result.normalizedData().path("code").asText()).isEqualTo("CD_01");
        assertThat(result.normalizedData().path("codeName").asText()).isEqualTo("Phat_Am");
        assertThat(result.normalizedData().path("category").asText()).isEqualTo("Ngữ Âm");
        assertThat(result.normalizedData().path("rule").asText()).contains("Nội dung lý thuyết");
        assertThat(result.normalizedData().path("explanation").asText()).isEqualTo("Nền tảng phát âm.");
        assertThat(result.normalizedData().path("signalClues").asText()).isEqualTo("Dấu hiệu nhận biết.");
        assertThat(result.normalizedData().path("tipsAndTricks").asText()).isEqualTo("Mẹo ghi nhớ.");
        assertThat(result.normalizedData().path("commonTraps").asText()).isEqualTo("Các lỗi dễ nhầm.");
        assertThat(result.normalizedData().path("questions")).hasSize(1);
        assertThat(result.normalizedData().path("questions").get(0).path("part").asText()).isEqualTo("PART_5");
        assertThat(result.normalizedData().path("questions").get(0).path("translation").path("questionVi").asText())
                .isEqualTo("Chọn đáp án đúng.");
        assertThat(result.normalizedData().path("summaryTable").asText()).contains("Quy tắc");
        assertThat(result.normalizedData().path("reference").asText()).isEqualTo("Tài liệu tham khảo");
    }

    @Test
    void extractsInlineGrammarOptionsFromQuestionTextWithoutOverwritingStructuredOptions() throws Exception {
        var raw = new ObjectMapper().readTree("""
                {
                  "title":"Giới từ chỉ thời gian",
                  "rule":"Dùng giới từ chỉ thời gian.",
                  "questions":[
                    {
                      "question":"The meeting will commence promptly ____ 9:00 AM. A. in B. on C. at D. to",
                      "options":{"A":"in","B":"on","C":"at","D":"to"},
                      "correctAnswer":"C"
                    },
                    {
                      "questionText":"Choose the correct word. A. has B. have C. had D. having",
                      "correctAnswer":"A"
                    }
                  ]
                }
                """);

        var result = validator.validate(ContentType.GRAMMAR, raw);

        assertThat(result.normalizedData().path("questions").get(0).path("question").asText())
                .isEqualTo("The meeting will commence promptly ____ 9:00 AM.");
        assertThat(result.normalizedData().path("questions").get(0).path("options").path("C").asText())
                .isEqualTo("at");
        assertThat(result.normalizedData().path("questions").get(0).path("correctAnswer").asText()).isEqualTo("C");
        assertThat(result.normalizedData().path("questions").get(1).path("questionText").asText())
                .isEqualTo("Choose the correct word.");
        assertThat(result.normalizedData().path("questions").get(1).path("options").path("A").asText())
                .isEqualTo("has");
        assertThat(result.normalizedData().path("questions").get(1).path("options").path("D").asText())
                .isEqualTo("having");
    }

    @Test
    void infersPronunciationUnderlineSegmentsAndFlagsUnclearTargetsForReview() throws Exception {
        var raw = new ObjectMapper().readTree("""
                {
                  "title":"Phát âm",
                  "rule":"Nhận diện âm trong từ.",
                  "questions":[
                    {
                      "question":"Chọn từ có phần gạch chân phát âm khác.",
                      "options":{"A":"invited","B":"visited","C":"needed","D":"worked"},
                      "signalInQuestion":"Các từ tận cùng bằng đuôi '-ed'."
                    },
                    {
                      "question":"Chọn từ có phần gạch chân phát âm khác.",
                      "options":{"A":"see","B":"free","C":"meet","D":"bread"},
                      "signalInQuestion":"Nguyên âm đôi 'ee' và 'ea'."
                    },
                    {
                      "question":"Chọn từ có phần gạch chân phát âm khác.",
                      "options":{"A":"hour","B":"house","C":"horse","D":"heavy"},
                      "signalInQuestion":"Chữ cái đầu 'h'."
                    },
                    {
                      "question":"Chọn từ có phần gạch chân phát âm khác.",
                      "options":{"A":"books","B":"cats","C":"maps","D":"dogs"},
                      "signalInQuestion":"Đuôi '-s' đứng sau các âm."
                    },
                    {
                      "question":"Chọn từ có phần gạch chân phát âm khác.",
                      "options":{"A":"think","B":"thank","C":"thin","D":"this"},
                      "signalInQuestion":"Cặp âm /θ/ và /ð/."
                    },
                    {
                      "question":"Chọn từ có phần gạch chân phát âm khác.",
                      "options":{"A":"debt","B":"doubt","C":"climb","D":"timber"},
                      "signalInQuestion":"Chữ 'b' đứng sau 'm' hoặc trước 't'."
                    },
                    {
                      "question":"Chọn từ có phần gạch chân phát âm khác.",
                      "options":{"A":"invited","B":"visited","C":"needed","D":"worked"}
                    },
                    {
                      "question":"Chọn từ có phần gạch chân phát âm khác.",
                      "options":{"A":"invited","B":"invited","C":"needed","D":"worked"},
                      "signalInQuestion":"Các từ tận cùng bằng đuôi '-ed'."
                    },
                    {
                      "question":"Chọn từ có phần gạch chân phát âm khác.",
                      "options":{"A":"invited","B":"visited","C":"needed","D":"worked"},
                      "underlinedParts":{"A":"ed","B":"ed","C":"ed","D":"ed"},
                      "underliningSource":"INFERRED"
                    },
                    {
                      "question":"Chọn từ có phần gạch chân phát âm khác.",
                      "options":{"A":"alpha","B":"bravo","C":"hotel","D":"zulu"}
                    }
                  ]
                }
                """);

        var result = validator.validate(ContentType.GRAMMAR, raw);
        var questions = result.normalizedData().path("questions");

        assertThat(questions.get(0).path("underlinedParts").path("A").asText()).isEqualTo("ed");
        assertThat(questions.get(0).path("underlinedParts").path("B").asText()).isEqualTo("ed");
        assertThat(questions.get(0).path("underlinedParts").path("C").asText()).isEqualTo("ed");
        assertThat(questions.get(0).path("underlinedParts").path("D").asText()).isEqualTo("ed");
        assertThat(questions.get(0).path("underliningSource").asText()).isEqualTo("INFERRED");
        assertThat(questions.get(1).path("underlinedParts").path("A").asText()).isEqualTo("ee");
        assertThat(questions.get(1).path("underlinedParts").path("D").asText()).isEqualTo("ea");
        assertThat(questions.get(2).path("underlinedParts").path("A").asText()).isEqualTo("h");
        assertThat(questions.get(3).path("underlinedParts").path("A").asText()).isEqualTo("s");
        assertThat(questions.get(4).path("underlinedParts").path("D").asText()).isEqualTo("th");
        assertThat(questions.get(5).path("underlinedParts").path("A").asText()).isEqualTo("b");
        assertThat(questions.get(6).path("underliningSource").asText()).isEqualTo("NEEDS_REVIEW");
        assertThat(questions.get(6).path("underlinedParts").isMissingNode()).isTrue();
        assertThat(questions.get(7).path("underliningSource").asText()).isEqualTo("NEEDS_REVIEW");
        assertThat(questions.get(7).path("underlinedParts").isMissingNode()).isTrue();
        assertThat(questions.get(8).path("underliningSource").asText()).isEqualTo("NEEDS_REVIEW");
        assertThat(questions.get(8).path("underlinedParts").isMissingNode()).isTrue();
        assertThat(questions.get(9).path("underliningSource").asText()).isEqualTo("NEEDS_REVIEW");
    }

    @Test
    void preservesExplicitUnderlinedMarkupInPronunciationOptions() throws Exception {
        var raw = new ObjectMapper().readTree("""
                {
                  "title":"Phát âm",
                  "rule":"Nhận diện âm trong từ.",
                  "questions":[{
                    "question":"Chọn từ có phần gạch chân phát âm khác.",
                    "options":{"A":"invit<u>ed</u>","B":"visit<u>ed</u>"},
                    "correctAnswer":"A"
                  }]
                }
                """);

        var result = validator.validate(ContentType.GRAMMAR, raw);
        var question = result.normalizedData().path("questions").get(0);

        assertThat(question.path("options").path("A").asText()).isEqualTo("invited");
        assertThat(question.path("underlinedParts").path("A").asText()).isEqualTo("ed");
        assertThat(question.path("underliningSource").asText()).isEqualTo("SOURCE");
    }

    @Test
    void preservesStructuredGrammarHierarchyAndTopicFields() throws Exception {
        var raw = new ObjectMapper().readTree("""
                {
                  "code": "NOUN-01",
                  "title": "Danh từ đếm được và không đếm được",
                  "englishTitle": "Countable and Uncountable Nouns",
                  "parentTitleVi": "Danh từ",
                  "grammarGroup": "parts_of_speech",
                  "targetScore": "ALL",
                  "part": "Part 5",
                  "toeicParts": ["Part 5", "Part 6"],
                  "difficulty": "EASY",
                  "status": "DRAFT",
                  "sourceNotes": "Imported from the nouns grammar source.",
                  "summary": "Phân biệt danh từ đếm được và không đếm được.",
                  "rule": "Determiner + Countable Noun",
                  "theory": {"definition": "A noun names a person, place, thing, or idea."},
                  "metadata": {"groupValues": {"parts_of_speech": {"wordType": "Noun"}}},
                  "signalWords": ["many", "much"],
                  "traps": ["Do not use much with countable nouns."],
                  "examples": [{
                    "sentence": "The manager reviewed the proposal.",
                    "translation": "Người quản lý đã xem xét bản đề xuất.",
                    "analysis": "Manager là danh từ làm chủ ngữ."
                  }]
                }
                """);

        var result = validator.validate(ContentType.GRAMMAR, raw);

        assertThat(result.valid()).isTrue();
        assertThat(result.normalizedData().path("parentTitleVi").asText()).isEqualTo("Danh từ");
        assertThat(result.normalizedData().path("grammarGroup").asText()).isEqualTo("parts_of_speech");
        assertThat(result.normalizedData().path("targetScore").asText()).isEqualTo("ALL");
        assertThat(result.normalizedData().path("status").asText()).isEqualTo("DRAFT");
        assertThat(result.normalizedData().path("sourceNotes").asText())
                .isEqualTo("Imported from the nouns grammar source.");
        assertThat(result.normalizedData().path("toeicParts")).hasSize(2);
        assertThat(result.normalizedData().path("theory").path("definition").asText()).contains("noun");
        assertThat(result.normalizedData().path("metadata").path("groupValues")
                .path("parts_of_speech").path("wordType").asText()).isEqualTo("Noun");
        assertThat(result.normalizedData().path("examples").get(0).path("analysis").asText())
                .contains("danh từ");
    }

    @Test
    void normalizesReadingPayloadWithPassagesTheorySampleQuestionsAndVocabularyAliases() throws Exception {
        var raw = new ObjectMapper().readTree("""
                {
                  "id": "rc-part7-test",
                  "title": "  Quarterly Shipping Update  ",
                  "category": "part7",
                  "subtitle": "  Email & Invoice  ",
                  "passages": [{"label": "Email", "text": "Your shipment has been dispatched."}],
                  "passageTextVi": "Lô hàng của bạn đã được gửi đi.",
                  "sampleQuestions": [
                    {
                      "questionNum": "153",
                      "question": "What is confirmed about the order?",
                      "options": ["It was shipped", "It was canceled", "It is delayed", "It needs payment"],
                      "correctIndex": 0
                    }
                  ],
                  "theory": {"summary": "Đọc tiêu đề và dòng đầu tiên email."},
                  "vocabulary": [{"word": "dispatch", "pos": "v", "meaning": "gửi đi"}]
                }
                """);

        validator.validateFileShape(ContentType.READING, List.of(new ParsedImportRow(1, raw)));
        var result = validator.validate(ContentType.READING, raw);

        assertThat(result.valid()).isTrue();
        assertThat(result.normalizedData().path("id").asText()).isEqualTo("rc-part7-test");
        assertThat(result.normalizedData().path("part").asText()).isEqualTo("PART_7");
        assertThat(result.normalizedData().path("content").asText()).isEqualTo("Your shipment has been dispatched.");
        assertThat(result.normalizedData().path("subtitle").asText()).isEqualTo("Email & Invoice");
        assertThat(result.normalizedData().path("questions")).hasSize(1);
        assertThat(result.normalizedData().path("theory").path("summary").asText()).contains("tiêu đề");
        assertThat(result.normalizedData().path("vocabList")).hasSize(1);
        assertThat(result.normalizedData().path("vocabList").get(0).path("word").asText()).isEqualTo("dispatch");
    }

    @Test
    void normalizesVocabularySensesAndFlagsMalformedSenses() throws Exception {
        ObjectMapper om = new ObjectMapper();
        var notArray = validator.validate(ContentType.VOCABULARY, om.readTree("""
                {"word":"budget","meaning":"ngân sách","senses":"bad"}
                """));
        assertThat(notArray.errors()).anyMatch(e -> e.contains("senses"));

        var badElements = validator.validate(ContentType.VOCABULARY, om.readTree("""
                {
                  "word":"budget",
                  "meaning":"ngân sách",
                  "senses":["not-obj", {"partOfSpeech":"","meaning":""}, {"part_of_speech":"n","meaning_vi":"ngân sách","sub_category":"Finance","example_en":"Set a budget."}]
                }
                """));
        assertThat(badElements.errors()).anyMatch(e -> e.contains("object"))
                .anyMatch(e -> e.contains("partOfSpeech"))
                .anyMatch(e -> e.contains("meaning"));
        assertThat(badElements.normalizedData().path("senses")).hasSize(2);
    }

    @Test
    void normalizesGrammarAliasesExamplesAndReportsInvalidStatusAndMissingFields() throws Exception {
        ObjectMapper om = new ObjectMapper();
        var aliasRes = validator.validate(ContentType.GRAMMAR, om.readTree("""
                {
                  "titleVi":"Thì hiện tại đơn",
                  "english_title":"Present Simple",
                  "formula":"S + V(s/es)",
                  "description":"Diễn tả thói quen",
                  "target_score":"600+",
                  "signal_words":"always|usually",
                  "toeic_parts":["Part 5"],
                  "word_family_words":[{"vocabularyItemId":"w1"}],
                  "examples":"She works daily.|He runs fast.",
                  "gradedQuestions":[{"question":"He ___ here.","options":["A","B"],"correctIndex":0,"part":"5"}],
                  "status":"DRAFT"
                }
                """));
        assertThat(aliasRes.valid()).isTrue();
        assertThat(aliasRes.normalizedData().path("title").asText()).isEqualTo("Thì hiện tại đơn");
        assertThat(aliasRes.normalizedData().path("englishTitle").asText()).isEqualTo("Present Simple");
        assertThat(aliasRes.normalizedData().path("rule").asText()).isEqualTo("S + V(s/es)");
        assertThat(aliasRes.normalizedData().path("explanation").asText()).isEqualTo("Diễn tả thói quen");
        assertThat(aliasRes.normalizedData().path("signalWords")).hasSize(2);
        assertThat(aliasRes.normalizedData().path("examples")).hasSize(2);
        assertThat(aliasRes.normalizedData().path("questions")).hasSize(1);

        var secondAliases = validator.validate(ContentType.GRAMMAR, om.readTree("""
                {
                  "title":"Động từ",
                  "titleEn":"Verbs",
                  "coreTheory":"Core theory",
                  "summary":"Summary text",
                  "explanation":"Expl text",
                  "targetScore":"700+",
                  "level":"700+",
                  "status":"INVALID_STATUS",
                  "part":"Part 9",
                  "examples":"[invalid json",
                  "toeicParts":"[invalid",
                  "signalWords":{"bad":true}
                }
                """));
        assertThat(secondAliases.valid()).isFalse();
        assertThat(secondAliases.errors())
                .anyMatch(e -> e.contains("status"))
                .anyMatch(e -> e.contains("Part 1 đến Part 7"))
                .anyMatch(e -> e.contains("examples"))
                .anyMatch(e -> e.contains("toeicParts"))
                .anyMatch(e -> e.contains("signalWords"));

        var missingGrammar = validator.validate(ContentType.GRAMMAR, om.readTree("{}"));
        assertThat(missingGrammar.errors())
                .anyMatch(e -> e.contains("title"))
                .anyMatch(e -> e.contains("rule"))
                .anyMatch(e -> e.contains("explanation"));
    }

    @Test
    void validatesMockTestAndQuestionOptionBoundaries() throws Exception {
        ObjectMapper om = new ObjectMapper();
        var validMock = validator.validate(ContentType.MOCK_TEST, om.readTree("""
                {
                  "title":"ETS 2024 Test 1",
                  "description":"Full test",
                  "durationMinutes":"120",
                  "questionCodes":["Q1","Q2"]
                }
                """));
        assertThat(validMock.valid()).isTrue();

        var invalidMock = validator.validate(ContentType.MOCK_TEST, om.readTree("""
                {
                  "title":"ETS Bad",
                  "description":"Full test",
                  "durationMinutes":"abc",
                  "questionCodes":["Q1","q1"]
                }
                """));
        assertThat(invalidMock.valid()).isFalse();
        assertThat(invalidMock.errors())
                .anyMatch(e -> e.contains("số nguyên"))
                .anyMatch(e -> e.contains("bị lặp"));

        var outOfRangeMock = validator.validate(ContentType.MOCK_TEST, om.readTree("""
                {"title":"ETS 0","description":"Desc","durationMinutes":999,"questionCodes":[]}
                """));
        assertThat(outOfRangeMock.errors())
                .anyMatch(e -> e.contains("1–600"))
                .anyMatch(e -> e.contains("ít nhất một mã câu hỏi"));

        var badQuestion = validator.validate(ContentType.QUESTION, om.readTree("""
                {
                  "code":"Q-1",
                  "part":"PART_5",
                  "stem":"Choose best answer",
                  "correctAnswer":"D",
                  "options":[{"id":"A","text":"One"},{"id":"A","text":""},"not-obj"]
                }
                """));
        assertThat(badQuestion.valid()).isFalse();
        assertThat(badQuestion.errors())
                .anyMatch(e -> e.contains("object"))
                .anyMatch(e -> e.contains("bị trùng"))
                .anyMatch(e -> e.contains("Đáp án đúng"));

        var missingOptions = validator.validate(ContentType.QUESTION, om.readTree("""
                {"code":"Q-2","part":"PART_5","stem":"Choose","correctAnswer":"A"}
                """));
        assertThat(missingOptions.errors()).anyMatch(e -> e.contains("options"));

        var invalidJsonOptions = validator.validate(ContentType.QUESTION, om.readTree("""
                {"code":"Q-3","part":"PART_5","stem":"Choose","correctAnswer":"A","options":"[bad"}
                """));
        assertThat(invalidJsonOptions.errors()).anyMatch(e -> e.contains("mảng JSON hợp lệ"));
    }

    @Test
    void acceptsCanonicalQuestionWithArrayAndObjectOptions() throws Exception {
        var mapper = new ObjectMapper();
        var arrayPayload = new ObjectMapper().readTree("""
                {
                  "part": "PART_5",
                  "questionText": "She ___ the contract yesterday.",
                  "options": [
                    {"id": "A", "text": "signed"},
                    {"id": "B", "text": "signs"}
                  ],
                  "correctAnswer": "A",
                  "skill": "Reading",
                  "difficulty": "650-750",
                  "questionTranslation": "Cô ấy đã ký hợp đồng hôm qua.",
                  "optionTranslations": {"A": "đã ký", "B": "ký"},
                  "vocabList": [{"word": "contract", "pos": "n", "meaning": "hợp đồng"}],
                  "tags": ["part5", "past-tense"]
                }
                """);
        var arrayRes = validator.validate(ContentType.QUESTION, arrayPayload);
        assertThat(arrayRes.valid()).isTrue();
        assertThat(arrayRes.normalizedData().path("options")).hasSize(2);
        assertThat(arrayRes.normalizedData().path("questionTranslation").asText()).contains("hợp đồng");
        assertThat(arrayRes.normalizedData().path("optionTranslations").path("A").asText()).isEqualTo("đã ký");
        assertThat(arrayRes.normalizedData().path("vocabList")).hasSize(1);
        assertThat(arrayRes.normalizedData().path("tags")).hasSize(2);

        var objectPayload = new ObjectMapper().readTree("""
                {
                  "part": "PART_5",
                  "questionText": "They will ___ tomorrow.",
                  "options": {"A": "collaborate", "B": "collaborated"},
                  "correctAnswer": "A",
                  "skill": "Reading",
                  "difficulty": "550-650",
                  "tags": "part5|future"
                }
                """);
        var objectRes = validator.validate(ContentType.QUESTION, objectPayload);
        assertThat(objectRes.valid()).isTrue();
        assertThat(objectRes.normalizedData().path("options")).hasSize(2);
        assertThat(objectRes.normalizedData().path("options").get(0).path("id").asText()).isEqualTo("A");
        assertThat(objectRes.normalizedData().path("options").get(0).path("isCorrect").asBoolean()).isTrue();
        assertThat(objectRes.normalizedData().path("tags")).hasSize(2);
    }

    @Test
    void validatesReadingPassageAliases() throws Exception {
        var payload = new ObjectMapper().readTree("""
                {"title":"Reading","part":"Part 7","passages":[{"content":"First."},"Second."]}
                """);
        var result = validator.validate(ContentType.READING, payload);
        assertThat(result.normalizedData().path("content").asText()).contains("First.", "Second.");
    }

    @Test
    void validatesListeningTranscriptAndQuestionAliases() throws Exception {
        var payload = new ObjectMapper().readTree("""
                {"title":"Listening","part":"Part 2","fullTranscript":"  Hello  ","audioUrl":"https://example.com/a.mp3",
                 "questions":[{"questionText":"Where?","options":{"A":"Here","B":"There"},"correctAnswer":"A"}]}
                """);
        var result = validator.validate(ContentType.LISTENING, payload);
        assertThat(result.normalizedData().path("transcript").asText()).isEqualTo("Hello");
        assertThat(result.normalizedData().path("transcript").asText()).isEqualTo("Hello");
    }

    @Test
    void validatesMockTestInvalidDurationAndDuplicateCodes() throws Exception {
        var payload = new ObjectMapper().readTree("""
                {"title":" ","description":42,"durationMinutes":0,"questionCodes":["q1","q1"]}
                """);
        var result = validator.validate(ContentType.MOCK_TEST, payload);
        assertThat(result.valid()).isFalse();
        assertThat(result.errors()).isNotEmpty();
    }

    @Test
    void validatesVocabularyMeaningFallbackFromSense() throws Exception {
        var payload = new ObjectMapper().readTree("""
                {"word":"example","senses":[{"meaning":"sample","partOfSpeech":"noun"}]}
                """);
        var result = validator.validate(ContentType.VOCABULARY, payload);
        assertThat(result.normalizedData().path("meaning").asText()).isEqualTo("sample");
        assertThat(result.normalizedData().path("senses")).hasSize(1);
    }
    @Test
    void normalizesGrammarAliasesAndJsonEncodedFields() throws Exception {
        var payload = new ObjectMapper().readTree("""
                {
                  "titleVi":"Present simple", "english_title":"Present Simple",
                  "formula":"S + V", "summary":"Use for routines", "target_score":"650",
                  "signal_words":"always|usually", "grammar_group":"Tenses",
                  "parent_title_vi":"Verb tense", "parent_topic_id":"parent-1", "source_notes":"Imported",
                  "difficulty":"medium", "status":"published", "theory":"{\\"rule\\":\\"x\\"}",
                  "metadata":"{\\"source\\":\\"book\\"}", "toeic_parts":"[5,6]",
                  "word_family_words":["go","goes"], "examples":"first|second"
                }
                """);

        var result = validator.validate(ContentType.GRAMMAR, payload);

        assertThat(result.normalizedData().path("title").asText()).isEqualTo("Present simple");
        assertThat(result.normalizedData().path("rule").asText()).isEqualTo("S + V");
        assertThat(result.normalizedData().path("level").asText()).isEqualTo("650");
        assertThat(result.normalizedData().path("signalWords")).hasSize(2);
        assertThat(result.normalizedData().path("toeicParts")).hasSize(2);
        assertThat(result.normalizedData().path("wordFamilyWords")).hasSize(2);
        assertThat(result.normalizedData().path("examples")).hasSize(2);
        assertThat(result.normalizedData().path("theory").path("rule").asText()).isEqualTo("x");
    }

    @Test
    void reportsInvalidGrammarArraysObjectsUrlsAndDifficulty() throws Exception {
        var payload = new ObjectMapper().readTree("""
                {"title":"Grammar", "formula":"S + V", "description":"Text", "difficulty":"expert",
                 "status":"archived", "examples":"[broken", "theory":"[1]", "metadata":"not-json",
                 "toeicParts":"{}", "wordFamilyWords":"bad", "imageUrl":"ftp://example.test/image.png"}
                """);

        var result = validator.validate(ContentType.GRAMMAR, payload);

        assertThat(result.errors()).isNotEmpty();
        assertThat(result.normalizedData().path("title").asText()).isEqualTo("Grammar");
    }
}
