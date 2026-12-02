import test from "node:test";
import assert from "node:assert/strict";
import {
  DEFAULT_SCORING_CONFIG,
  gradeMockTestSubmission,
  isListeningQuestion,
  roundToeicScoreTo5,
  type MockTestScorableQuestion,
} from "../../lib/mockTestScoring.ts";

function makeQuestion(id: number, part: string, correctAnswer = "A"): MockTestScorableQuestion {
  return {
    id,
    part,
    correctAnswer,
  };
}

test("isListeningQuestion detects Parts 1-4 and excludes Parts 5-7", () => {
  assert.equal(isListeningQuestion("Part 1"), true);
  assert.equal(isListeningQuestion("part 2"), true);
  assert.equal(isListeningQuestion("PART 3"), true);
  assert.equal(isListeningQuestion("Part 4"), true);
  assert.equal(isListeningQuestion("Part 5"), false);
  assert.equal(isListeningQuestion("Part 6"), false);
  assert.equal(isListeningQuestion("Part 7"), false);
});

test("gradeMockTestSubmission awards 5 points per correct answer and separates Listening & Reading breakdown", () => {
  const questions: MockTestScorableQuestion[] = [
    makeQuestion(1, "Part 1", "A"),
    makeQuestion(2, "Part 2", "B"),
    makeQuestion(3, "Part 3", "C"),
    makeQuestion(4, "Part 4", "D"),
    makeQuestion(5, "Part 5", "A"),
    makeQuestion(6, "Part 6", "B"),
    makeQuestion(7, "Part 7", "C"),
  ];

  // Listening: 2 correct (Q1, Q3), 1 wrong (Q2=A), 1 unanswered (Q4) => 10 pts, 2 correct, 2 wrong
  // Reading: 2 correct (Q5, Q7), 1 wrong (Q6=D) => 10 pts, 2 correct, 1 wrong
  const res = gradeMockTestSubmission(questions, {
    1: "A",
    2: "A",
    3: "C",
    5: "A",
    6: "D",
    7: "C",
  });

  assert.equal(res.listening, 10);
  assert.equal(res.reading, 10);
  assert.equal(res.total, 20);
  assert.equal(res.correctCount, 4);
  assert.equal(res.wrongCount, 3);
  assert.equal(res.listeningTotal, 4);
  assert.equal(res.listeningCorrect, 2);
  assert.equal(res.listeningWrong, 2);
  assert.equal(res.readingTotal, 3);
  assert.equal(res.readingCorrect, 2);
  assert.equal(res.readingWrong, 1);
  assert.equal(res.answeredCount, 6);
  assert.equal(res.answeredWrongCount, 2);
});

test("gradeMockTestSubmission caps full 200-question TOEIC score at 495 per section and 990 total", () => {
  const questions: MockTestScorableQuestion[] = [];
  const answers: Record<number, string> = {};
  for (let i = 1; i <= 100; i += 1) {
    const part = i <= 6 ? "Part 1" : i <= 31 ? "Part 2" : i <= 70 ? "Part 3" : "Part 4";
    questions.push(makeQuestion(i, part, "A"));
    answers[i] = "A";
  }
  for (let i = 101; i <= 200; i += 1) {
    const part = i <= 130 ? "Part 5" : i <= 146 ? "Part 6" : "Part 7";
    questions.push(makeQuestion(i, part, "B"));
    answers[i] = "B";
  }

  const res = gradeMockTestSubmission(questions, answers);
  assert.equal(res.listeningCorrect, 100);
  assert.equal(res.readingCorrect, 100);
  assert.equal(res.listening, 495);
  assert.equal(res.reading, 495);
  assert.equal(res.total, 990);
  assert.equal(res.wrongCount, 0);
});

test("gradeMockTestSubmission returns 0 points when no answers are provided", () => {
  const questions = [makeQuestion(1, "Part 1", "A"), makeQuestion(101, "Part 5", "B")];
  const res = gradeMockTestSubmission(questions, {});
  assert.equal(res.listening, 0);
  assert.equal(res.reading, 0);
  assert.equal(res.total, 0);
  assert.equal(res.correctCount, 0);
  assert.equal(res.wrongCount, 2);
});

test("gradeMockTestSubmission applies ETS_CONVERSION_TABLE when configured by admin", () => {
  const questions: MockTestScorableQuestion[] = [];
  const answers: Record<number, string> = {};
  for (let i = 1; i <= 100; i += 1) {
    questions.push(makeQuestion(i, "Part 1", "A"));
    if (i <= 50) answers[i] = "A";
  }
  for (let i = 101; i <= 200; i += 1) {
    questions.push(makeQuestion(i, "Part 5", "B"));
    if (i <= 150) answers[i] = "B";
  }

  const res = gradeMockTestSubmission(questions, answers, {
    ...DEFAULT_SCORING_CONFIG,
    scoringMode: "ETS_CONVERSION_TABLE",
  });
  // From DEFAULT_ETS_LISTENING_CONVERSION[50] = 235, DEFAULT_ETS_READING_CONVERSION[50] = 210
  assert.equal(res.listening, 235);
  assert.equal(res.reading, 210);
  assert.equal(res.total, 445);
});

test("roundToeicScoreTo5 snaps averages cleanly to multiples of 5 (ending 0 or 5)", () => {
  assert.equal(roundToeicScoreTo5(0), 0);
  assert.equal(roundToeicScoreTo5(3), 5);
  assert.equal(roundToeicScoreTo5(320), 320);
  assert.equal(roundToeicScoreTo5(321), 320);
  assert.equal(roundToeicScoreTo5(322), 320);
  assert.equal(roundToeicScoreTo5(323), 325);
  assert.equal(roundToeicScoreTo5(324), 325);
  assert.equal(roundToeicScoreTo5(325), 325);
  assert.equal(roundToeicScoreTo5(326), 325);
  assert.equal(roundToeicScoreTo5(328), 330);
  assert.equal(roundToeicScoreTo5(992), 990);
});
