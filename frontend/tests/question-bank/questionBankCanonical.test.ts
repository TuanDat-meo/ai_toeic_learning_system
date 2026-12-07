import test from 'node:test';
import assert from 'node:assert/strict';

import {
  formatTagsInput,
  getPartFieldRequirements,
  parseTagsInput,
  validateCanonicalQuestionForm,
} from '../../lib/question-bank-canonical.ts';

test('getPartFieldRequirements enforces Part 1 image+audio, Part 2-4 audio, Part 6-7 passage', () => {
  const p1 = getPartFieldRequirements('Part 1');
  assert.equal(p1.requiresImage, true);
  assert.equal(p1.requiresAudio, true);
  assert.equal(p1.minOptions, 4);

  const p2 = getPartFieldRequirements('Part 2');
  assert.equal(p2.requiresImage, false);
  assert.equal(p2.requiresAudio, true);
  assert.equal(p2.minOptions, 3);

  const p5 = getPartFieldRequirements('Part 5');
  assert.equal(p5.requiresImage, false);
  assert.equal(p5.requiresAudio, false);
  assert.equal(p5.requiresPassage, false);

  const p7 = getPartFieldRequirements('Part 7');
  assert.equal(p7.requiresPassage, true);
  assert.equal(p7.allowsBilingualPassage, true);
});

test('validateCanonicalQuestionForm catches missing Part-specific fields and accepts valid inputs', () => {
  const p1Errors = validateCanonicalQuestionForm({
    part: 'Part 1',
    skill: 'Listening',
    questionText: 'Look at the photo',
    optA: 'A',
    optB: 'B',
    optC: 'C',
    optD: 'D',
    correctAnswer: 'A',
  });
  assert.ok(p1Errors.imageUrl);
  assert.ok(p1Errors.audioUrl);

  const p2Valid = validateCanonicalQuestionForm({
    part: 'Part 2',
    skill: 'Listening',
    questionText: 'Where is the office?',
    audioUrl: '/audio/q2.mp3',
    optA: 'Downstairs',
    optB: 'Tomorrow',
    optC: 'Yes, I did',
    optD: '',
    correctAnswer: 'A',
  });
  assert.deepEqual(p2Valid, {});

  const p7MissingPassage = validateCanonicalQuestionForm({
    part: 'Part 7',
    skill: 'Reading',
    questionText: 'What is announced?',
    optA: 'A',
    optB: 'B',
    optC: 'C',
    optD: 'D',
    correctAnswer: 'A',
  });
  assert.ok(p7MissingPassage.passage);
});

test('parseTagsInput and formatTagsInput deduplicate and trim tags', () => {
  assert.deepEqual(parseTagsInput(' grammar, passive , grammar,  , part5 '), [
    'grammar',
    'passive',
    'part5',
  ]);
  assert.equal(formatTagsInput(['a', 'b']), 'a, b');
});
