import { apiRequest, writeAuthRequest } from './client';
import type { MockTestScoringConfig } from '../mockTestScoring';
import {
  TestItem,
  PracticeQuestion,
  HistoryAttempt,
  StudentSubmission,
  normalizeToeicPart,
} from '@/app/admin/content/mock-tests/types';
import { enrichPracticeQuestion } from '../toeicQuestionEnricher';

export interface MockTestCollectionItem {
  id: string;
  name: string;
  description: string;
  releaseYear: number | null;
  badgeColor: string;
  displayOrder: number;
  visibleToStudents: boolean;
  totalTests: number;
  publishedTests: number;
  draftTests: number;
  attemptCount: number;
}

export interface MockTestCollectionUpsertInput {
  id?: string;
  name: string;
  description?: string;
  releaseYear?: number | null;
  badgeColor?: string;
  displayOrder?: number;
  visibleToStudents?: boolean;
}

export interface MockTestInput {
  volId: string;
  title: string;
  difficulty: string;
  description: string;
  durationMinutes: number;
  status: 'DRAFT' | 'PUBLISHED' | 'ARCHIVED';
  keyVocab?: Record<string, unknown>[];
}

export interface MockTestImportQuestionInput {
  questionNum?: number;
  part: string;
  questionText: string;
  passage?: string | null;
  bilingualPassage?: string | null;
  audioUrl?: string | null;
  imageUrl?: string | null;
  options: Record<string, string>;
  optionTranslations?: Record<string, string> | null;
  correctAnswer: string;
  explanation?: string;
  transcript?: string | null;
  translation?: string | null;
  trapNote?: string | null;
  vocabList?: Record<string, unknown>[];
}

export interface MockTestImportInput {
  volId: string;
  title: string;
  difficulty: string;
  description?: string;
  durationMinutes?: number;
  status: 'DRAFT' | 'PUBLISHED' | 'ARCHIVED';
  overwriteExisting?: boolean;
  syncToReadingAndListening?: boolean;
  questions: MockTestImportQuestionInput[];
  keyVocab?: Record<string, unknown>[];
}

export interface MockTestDuplicateCheckResult {
  hasDuplicate: boolean;
  existingTestId: number | null;
  existingTestTitle: string | null;
  existingTestStatus: string | null;
  duplicateListeningTitles: string[];
  duplicateReadingTitles: string[];
  message: string;
}

export interface MockTestImportResponse {
  test: TestItem;
  importedQuestions: number;
  listeningSyncedCards: number;
  readingSyncedCards: number;
  syncedListeningTitles: string[];
  syncedReadingTitles: string[];
}

export async function fetchMockTests(volId?: string): Promise<TestItem[]> {
  const query = volId && volId !== 'all' ? `?volId=${encodeURIComponent(volId)}` : '';
  const items = await apiRequest<TestItem[]>(`/api/mock-tests${query}`);
  return Array.isArray(items) ? items : [];
}

export async function fetchAdminMockTests(volId?: string): Promise<TestItem[]> {
  const query = volId && volId !== 'all' ? `?volId=${encodeURIComponent(volId)}` : '';
  const items = await apiRequest<TestItem[]>(`/api/admin/mock-tests${query}`);
  return Array.isArray(items) ? items : [];
}

export function checkMockTestImportDuplicates(
  input: MockTestImportInput
): Promise<MockTestDuplicateCheckResult> {
  return writeAuthRequest<MockTestDuplicateCheckResult>(
    'POST',
    '/api/admin/mock-tests/import/check-duplicate',
    input
  );
}

export function importMockTest(input: MockTestImportInput): Promise<MockTestImportResponse> {
  return writeAuthRequest<MockTestImportResponse>('POST', '/api/admin/mock-tests/import', input);
}

export function createMockTest(input: MockTestInput): Promise<TestItem> {
  return writeAuthRequest<TestItem>('POST', '/api/admin/mock-tests', input);
}

export function updateMockTest(testId: number, input: MockTestInput): Promise<TestItem> {
  return writeAuthRequest<TestItem>('PUT', `/api/admin/mock-tests/${testId}`, input);
}

export function deleteMockTest(testId: number): Promise<void> {
  return writeAuthRequest<void>('DELETE', `/api/admin/mock-tests/${testId}`);
}

export type MockTestAccessMode = "EXAM" | "PRACTICE";

export async function fetchMockTestQuestions(
  testId: number,
  mode: MockTestAccessMode = "PRACTICE"
): Promise<PracticeQuestion[]> {
  const list = await apiRequest<PracticeQuestion[]>(
    `/api/mock-tests/${testId}/questions?mode=${mode}`
  );
  return (Array.isArray(list) ? list : []).map((question) =>
    enrichPracticeQuestion({
      ...question,
      part: normalizeToeicPart(question.part),
    })
  );
}

export async function fetchMockTestSubmissions(testId?: number): Promise<StudentSubmission[]> {
  const query = testId && testId > 0 ? `?testId=${testId}` : '';
  const submissions = await apiRequest<StudentSubmission[]>(`/api/admin/mock-tests/submissions${query}`);
  return Array.isArray(submissions) ? submissions : [];
}

export function submitMockTestAttempt(req: {
  testId: number;
  score: number;
  listeningScore: number;
  readingScore: number;
  correctCount: number;
  totalCount: number;
  durationSeconds: number;
}): Promise<HistoryAttempt> {
  return writeAuthRequest<HistoryAttempt>('POST', '/api/mock-tests/submit', req);
}

export function deleteMockTestSubmission(submissionId: string): Promise<void> {
  return writeAuthRequest<void>(
    'DELETE',
    `/api/admin/mock-tests/submissions/${encodeURIComponent(submissionId)}`
  );
}

export function clearMyMockTestAttempts(testId: number): Promise<void> {
  return writeAuthRequest<void>('DELETE', `/api/mock-tests/${testId}/attempts`);
}

export async function fetchVisibleCollections(): Promise<MockTestCollectionItem[]> {
  const items = await apiRequest<MockTestCollectionItem[]>('/api/mock-tests/collections');
  return Array.isArray(items) ? items : [];
}

export async function fetchAdminCollections(): Promise<MockTestCollectionItem[]> {
  const items = await apiRequest<MockTestCollectionItem[]>('/api/admin/mock-tests/collections');
  return Array.isArray(items) ? items : [];
}

export function createCollection(input: MockTestCollectionUpsertInput): Promise<MockTestCollectionItem> {
  return writeAuthRequest<MockTestCollectionItem>('POST', '/api/admin/mock-tests/collections', input);
}

export function updateCollection(
  id: string,
  input: MockTestCollectionUpsertInput
): Promise<MockTestCollectionItem> {
  return writeAuthRequest<MockTestCollectionItem>(
    'PUT',
    `/api/admin/mock-tests/collections/${encodeURIComponent(id)}`,
    input
  );
}

export function deleteCollection(id: string, moveTestsToVolId?: string): Promise<void> {
  const qs =
    moveTestsToVolId && moveTestsToVolId.trim()
      ? `?moveTestsToVolId=${encodeURIComponent(moveTestsToVolId.trim())}`
      : '';
  return writeAuthRequest<void>(
    'DELETE',
    `/api/admin/mock-tests/collections/${encodeURIComponent(id)}${qs}`
  );
}

export async function fetchMockTestScoringConfig(): Promise<MockTestScoringConfig> {
  return apiRequest<MockTestScoringConfig>('/api/mock-tests/scoring-config');
}

export function updateMockTestScoringConfig(
  config: MockTestScoringConfig
): Promise<MockTestScoringConfig> {
  return writeAuthRequest<MockTestScoringConfig>('PUT', '/api/admin/mock-tests/scoring-config', config);
}
