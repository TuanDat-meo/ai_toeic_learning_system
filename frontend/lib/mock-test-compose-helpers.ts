export type ToeicPartKey =
  | 'PART_1'
  | 'PART_2'
  | 'PART_3'
  | 'PART_4'
  | 'PART_5'
  | 'PART_6'
  | 'PART_7';

export const TOEIC_PART_ORDER: ToeicPartKey[] = [
  'PART_1',
  'PART_2',
  'PART_3',
  'PART_4',
  'PART_5',
  'PART_6',
  'PART_7',
];

export const STANDARD_TOEIC_STRUCTURE: Record<ToeicPartKey, number> = {
  PART_1: 6,
  PART_2: 25,
  PART_3: 39,
  PART_4: 30,
  PART_5: 30,
  PART_6: 16,
  PART_7: 54,
};

export const MINI_LISTENING_STRUCTURE: Record<ToeicPartKey, number> = {
  PART_1: 6,
  PART_2: 25,
  PART_3: 39,
  PART_4: 30,
  PART_5: 0,
  PART_6: 0,
  PART_7: 0,
};

export const MINI_READING_STRUCTURE: Record<ToeicPartKey, number> = {
  PART_1: 0,
  PART_2: 0,
  PART_3: 0,
  PART_4: 0,
  PART_5: 30,
  PART_6: 16,
  PART_7: 54,
};

export function sortComposeItemsByPart<T extends { part: string; stimulusId?: string | null }>(
  items: readonly T[],
): T[] {
  const rank = (part: string): number => {
    const key = part.toUpperCase().replace(' ', '_') as ToeicPartKey;
    const idx = TOEIC_PART_ORDER.indexOf(key);
    return idx === -1 ? TOEIC_PART_ORDER.length : idx;
  };
  const indexed = items.map((item, idx) => ({ item, idx }));
  const stimFirstIdx = new Map<string, number>();
  for (const entry of indexed) {
    if (entry.item.stimulusId && !stimFirstIdx.has(entry.item.stimulusId)) {
      stimFirstIdx.set(entry.item.stimulusId, entry.idx);
    }
  }
  indexed.sort((a, b) => {
    const rDiff = rank(a.item.part) - rank(b.item.part);
    if (rDiff !== 0) return rDiff;
    const sA = a.item.stimulusId ? (stimFirstIdx.get(a.item.stimulusId) ?? a.idx) : a.idx;
    const sB = b.item.stimulusId ? (stimFirstIdx.get(b.item.stimulusId) ?? b.idx) : b.idx;
    if (sA !== sB) return sA - sB;
    return a.idx - b.idx;
  });
  return indexed.map((entry) => entry.item);
}

export function countSelectedQuestionsByPart(
  items: ReadonlyArray<{ part: string }>,
): Record<ToeicPartKey, number> {
  const counts: Record<ToeicPartKey, number> = {
    PART_1: 0,
    PART_2: 0,
    PART_3: 0,
    PART_4: 0,
    PART_5: 0,
    PART_6: 0,
    PART_7: 0,
  };
  for (const item of items) {
    const key = item.part.toUpperCase().replace(' ', '_') as ToeicPartKey;
    if (key in counts) {
      counts[key] += 1;
    }
  }
  return counts;
}

export function isCustomStructure(structure: Record<string, number>): boolean {
  return TOEIC_PART_ORDER.some(
    (part) => (structure[part] ?? 0) !== STANDARD_TOEIC_STRUCTURE[part],
  );
}

export function canPublishComposedTest(
  validation: { canPublish: boolean; customStructure: boolean; blockingErrors: unknown[] } | null,
  confirmCustomStructure: boolean,
): boolean {
  if (!validation || !validation.canPublish || validation.blockingErrors.length > 0) {
    return false;
  }
  if (validation.customStructure && !confirmCustomStructure) {
    return false;
  }
  return true;
}

export function moveItemInList<T>(list: readonly T[], fromIndex: number, toIndex: number): T[] {
  if (
    fromIndex < 0 ||
    toIndex < 0 ||
    fromIndex >= list.length ||
    toIndex >= list.length ||
    fromIndex === toIndex
  ) {
    return [...list];
  }
  const next = [...list];
  const [moved] = next.splice(fromIndex, 1);
  next.splice(toIndex, 0, moved);
  return next;
}
