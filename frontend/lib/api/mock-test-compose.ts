import { apiRequest, writeAuthRequest } from './client';

export interface CandidateQuestionDto {
  id: string;
  code: string | null;
  part: string;
  questionText: string;
  passage: string | null;
  audioUrl: string | null;
  imageUrl: string | null;
  options?: Array<{ id: string; text: string; isCorrect?: boolean }>;
  correctAnswer: string;
  transcript?: string | null;
  difficulty: string | null;
  skill: string | null;
  origin: string | null;
  sourceStatus: string | null;
  version: number;
  stimulusId: string | null;
  groupOrder: number | null;
  locked: boolean;
  usedInTestsCount: number;
  linkedVocabularyCount: number;
}

export interface CandidateGroupDto {
  stimulusId: string;
  part: string;
  passage: string | null;
  audioUrl: string | null;
  imageUrl: string | null;
  questionCount: number;
  anyOrphaned: boolean;
  anyLocked: boolean;
  usedInTestsCount: number;
  questions: CandidateQuestionDto[];
}

export interface CandidatesResponse {
  groupByStimulus: boolean;
  items: CandidateQuestionDto[];
  groups: CandidateGroupDto[];
  page: number;
  size: number;
  totalItems: number;
  totalPages: number;
}

export interface ValidationIssueDto {
  code: string;
  severity: 'BLOCKING' | 'WARNING' | string;
  message: string;
  part: string | null;
  questionNum: number | null;
  questionId: string | null;
  stimulusId: string | null;
}

export interface ValidationReportDto {
  canPublish: boolean;
  customStructure: boolean;
  totalQuestions: number;
  expectedTotalQuestions: number;
  countsByPart: Record<string, number>;
  targetByPart: Record<string, number>;
  blockingErrors: ValidationIssueDto[];
  warnings: ValidationIssueDto[];
}

export interface ComposedQuestionDto {
  questionNum: number;
  questionId: string;
  code: string | null;
  part: string;
  questionText: string;
  passage: string | null;
  audioUrl: string | null;
  imageUrl: string | null;
  options: Array<{ id: string; text: string; isCorrect?: boolean }>;
  correctAnswer: string;
  difficulty: string | null;
  skill: string | null;
  origin: string | null;
  approvalStatus: string;
  sourceStatus: string | null;
  version: number;
  current: boolean;
  stimulusId: string | null;
  groupOrder: number | null;
  locked: boolean;
  hasNewerVersion: boolean;
  latestQuestionId: string | null;
  latestVersion: number | null;
}

export interface ComposedTestMetadataDto {
  id: number;
  volId: string;
  title: string;
  difficulty: string;
  description: string;
  durationMinutes: number;
  status: string;
  version: number;
  creationSource: string;
  customStructure: boolean;
  lockedForEditing: boolean;
  attemptCount: number;
  targetStructure: Record<string, number>;
}

export interface ComposedTestDetailDto {
  test: ComposedTestMetadataDto;
  items: ComposedQuestionDto[];
  validation: ValidationReportDto;
}

export interface ComposeEntryInput {
  questionId?: number;
  stimulusId?: number;
}

export interface AutoSuggestResponseDto {
  previewOnly: boolean;
  suggestedQuestions: CandidateQuestionDto[];
  partSummaries: Array<{
    part: string;
    needed: number;
    suggested: number;
    exactMatch: boolean;
    note: string;
  }>;
}

export async function searchComposeCandidates(params: {
  part?: string;
  difficulty?: string;
  skill?: string;
  origin?: string;
  linkedVocabularyId?: string;
  usage?: string;
  keyword?: string;
  sourceId?: string;
  importBatchId?: string;
  groupByStimulus?: boolean;
  page?: number;
  size?: number;
}): Promise<CandidatesResponse> {
  const qs = new URLSearchParams();
  if (params.part && params.part !== 'ALL') qs.set('part', params.part);
  if (params.difficulty && params.difficulty !== 'ALL') qs.set('difficulty', params.difficulty);
  if (params.skill && params.skill !== 'ALL') qs.set('skill', params.skill);
  if (params.origin && params.origin !== 'ALL') qs.set('origin', params.origin);
  if (params.linkedVocabularyId) qs.set('linkedVocabularyId', params.linkedVocabularyId);
  if (params.usage) qs.set('usage', params.usage);
  if (params.keyword?.trim()) qs.set('keyword', params.keyword.trim());
  if (params.sourceId?.trim()) qs.set('sourceId', params.sourceId.trim());
  if (params.importBatchId?.trim()) qs.set('importBatchId', params.importBatchId.trim());
  qs.set('groupByStimulus', String(Boolean(params.groupByStimulus)));
  qs.set('page', String(params.page ?? 0));
  qs.set('size', String(params.size ?? 15));
  return apiRequest<CandidatesResponse>(`/api/admin/mock-tests/compose/candidates?${qs.toString()}`);
}

export async function getComposedTestDetail(testId: number): Promise<ComposedTestDetailDto> {
  return apiRequest<ComposedTestDetailDto>(`/api/admin/mock-tests/compose/${testId}`);
}

export async function createComposedDraft(payload: {
  title: string;
  volId: string;
  difficulty: string;
  description?: string;
  durationMinutes?: number;
  targetStructure?: Record<string, number>;
  items: ComposeEntryInput[];
}): Promise<ComposedTestDetailDto> {
  return writeAuthRequest<ComposedTestDetailDto>(
    'POST',
    '/api/admin/mock-tests/compose/draft',
    payload,
  );
}

export async function updateComposedDraft(
  testId: number,
  payload: {
    title?: string;
    volId?: string;
    difficulty?: string;
    description?: string;
    durationMinutes?: number;
    expectedVersion: number;
    targetStructure?: Record<string, number>;
    items: ComposeEntryInput[];
  },
): Promise<ComposedTestDetailDto> {
  return writeAuthRequest<ComposedTestDetailDto>(
    'PUT',
    `/api/admin/mock-tests/compose/${testId}`,
    payload,
  );
}

export async function validateComposedTest(testId: number): Promise<ValidationReportDto> {
  return writeAuthRequest<ValidationReportDto>(
    'POST',
    `/api/admin/mock-tests/compose/${testId}/validate`,
  );
}

export async function publishComposedTest(
  testId: number,
  expectedVersion: number,
  confirmCustomStructure: boolean,
): Promise<ComposedTestDetailDto> {
  return writeAuthRequest<ComposedTestDetailDto>(
    'POST',
    `/api/admin/mock-tests/compose/${testId}/publish`,
    { expectedVersion, confirmCustomStructure },
  );
}

export async function unpublishComposedTest(
  testId: number,
  expectedVersion?: number,
): Promise<ComposedTestDetailDto> {
  const qs = typeof expectedVersion === 'number' ? `?expectedVersion=${expectedVersion}` : '';
  return writeAuthRequest<ComposedTestDetailDto>(
    'POST',
    `/api/admin/mock-tests/compose/${testId}/unpublish${qs}`,
  );
}

export async function cloneComposedTestToDraft(testId: number): Promise<ComposedTestDetailDto> {
  return writeAuthRequest<ComposedTestDetailDto>(
    'POST',
    `/api/admin/mock-tests/compose/${testId}/clone`,
  );
}

export async function upgradeComposedQuestionVersion(
  testId: number,
  questionId: string,
  expectedVersion: number,
): Promise<ComposedTestDetailDto> {
  return writeAuthRequest<ComposedTestDetailDto>(
    'POST',
    `/api/admin/mock-tests/compose/${testId}/questions/${encodeURIComponent(questionId)}/upgrade-version?expectedVersion=${expectedVersion}`,
  );
}

export async function autoSuggestComposedQuestions(payload: {
  targetStructure: Record<string, number>;
  existingQuestionIds: number[];
  difficulty?: string;
  preferUnused?: boolean;
  seed?: number;
}): Promise<AutoSuggestResponseDto> {
  return writeAuthRequest<AutoSuggestResponseDto>(
    'POST',
    '/api/admin/mock-tests/compose/auto-suggest',
    payload,
  );
}
