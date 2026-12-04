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
