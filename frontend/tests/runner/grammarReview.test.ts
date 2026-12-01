import test from "node:test";
import assert from "node:assert/strict";
import type { GrammarTopicItem } from "../../app/admin/content/grammar/types.ts";
import { analyzeGrammarTopic } from "../../lib/grammarReview.ts";
import { getGrammarTopicDisplayStats } from "../../lib/grammarDisplayStats.ts";

function createTopic(examples: GrammarTopicItem["examples"]): GrammarTopicItem {
  return {
    id: "topic-1",
    code: "GT-001",
    titleVi: "Thì hiện tại đơn",
    titleEn: "Simple Present",
    part: "PART_5",
    targetScore: "ALL",
    status: "DRAFT",
    summary: "Tóm tắt",
    formula: "S + V",
    grammarGroup: "verb_tenses",
    signalWords: ["every day"],
    traps: ["Nhầm lẫn chia động từ"],
    examples,
    questions: [],
  };
}

function createQuestion(
  id: number,
  options: GrammarTopicItem["questions"][number]["options"],
): GrammarTopicItem["questions"][number] {
  return {
    id,
    part: "PART_5",
    questionText: "Choose the word with a different pronunciation.",
    options,
    correctAnswer: "A",
    explanation: "Kiểm tra cách phát âm.",
  };
}

test("Grammar review reports missing examples once", () => {
  const topic = createTopic([]);
  const exampleFindings = analyzeGrammarTopic(topic, [topic]).filter((finding) => finding.id === "examples");

  assert.equal(exampleFindings.length, 1);
  assert.equal(exampleFindings[0].severity, "warning");
});

test("Grammar review allows topics without a formula", () => {
  const topic = createTopic([]);
  topic.formula = "";

  const findings = analyzeGrammarTopic(topic, [topic], "PUBLISHED");

  assert.equal(findings.some((finding) => finding.id === "formula"), false);
});

test("Grammar review recognizes topics waiting for review", () => {
  const topic = createTopic([]);
  topic.status = "IN_REVIEW";

  const findings = analyzeGrammarTopic(topic, [topic]);

  assert.equal(findings.some((finding) => finding.id === "status"), false);
});

test("Grammar review reports incomplete examples without duplicating the missing-example warning", () => {
  const topic = createTopic([{ sentence: "She works every day.", translation: "" }]);
  const exampleFindings = analyzeGrammarTopic(topic, [topic]).filter(
    (finding) => finding.id === "examples" || finding.id.startsWith("example-"),
  );

  assert.equal(exampleFindings.length, 1);
  assert.equal(exampleFindings[0].id, "example-0");
  assert.match(exampleFindings[0].message, /chưa đủ câu tiếng Anh và bản dịch/);
});

test("Grammar review accepts questions with the same prompt but different choices", () => {
  const topic = createTopic([]);
  topic.questions = [
    createQuestion(1, { A: "worked", B: "played", C: "opened", D: "cleaned" }),
    createQuestion(2, { A: "wanted", B: "needed", C: "visited", D: "started" }),
  ];

  const duplicateFindings = analyzeGrammarTopic(topic, [topic]).filter(
    (finding) => finding.id.startsWith("duplicate-question-"),
  );

  assert.equal(duplicateFindings.length, 0);
});

test("Grammar review reports an exact duplicate question including its choices", () => {
  const topic = createTopic([]);
  const question = createQuestion(1, { A: "worked", B: "played", C: "opened", D: "cleaned" });
  topic.questions = [question, { ...question, id: 2 }];

  const duplicateFindings = analyzeGrammarTopic(topic, [topic]).filter(
    (finding) => finding.id.startsWith("duplicate-question-"),
  );

  assert.equal(duplicateFindings.length, 1);
  assert.equal(duplicateFindings[0].id, "duplicate-question-1");
});

test("Grammar topic display stats aggregate child content like the admin view", () => {
  const parent = createTopic([]);
  parent.id = "parent";
  const child = createTopic([{ sentence: "She works every day.", translation: "Cô ấy làm việc mỗi ngày." }]);
  child.id = "child";
  child.parentTopicId = parent.id;
  child.questions = [createQuestion(1, { A: "works", B: "work", C: "working", D: "worked" })];
  child.metadata = {
    traps: {
      commonMistakes: ["Quên chia động từ"],
      confusingStructures: ["Nhầm chủ ngữ số ít"],
    },
  };

  assert.deepEqual(getGrammarTopicDisplayStats(parent, [parent, child]), {
    questionCount: 1,
    exampleCount: 1,
    trapCount: 3,
    hasQuestions: true,
    hasExamples: true,
  });
});
