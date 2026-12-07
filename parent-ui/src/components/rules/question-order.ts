export type QuestionOrderMode = 'coverage' | 'wrong_first' | 'new_first' | 'random';

export type QuestionOrderFlags = {
  wrongFirst: boolean;
  newFirst: boolean;
  coverageFirst: boolean;
};

export const QUESTION_ORDER_OPTIONS: {
  value: QuestionOrderMode;
  label: string;
  preview: string;
}[] = [
  {
    value: 'coverage',
    label: 'rules.t014',
    preview: 'rules.t015',
  },
  {
    value: 'wrong_first',
    label: 'rules.t016',
    preview: 'rules.t017',
  },
  {
    value: 'new_first',
    label: 'rules.t018',
    preview: 'rules.t019',
  },
  {
    value: 'random',
    label: 'rules.t020',
    preview: 'rules.t021',
  },
];

/** 将底层 3 个兼容布尔位映射为家长一眼能懂的单一出题顺序模式。 */
export function resolveQuestionOrderMode(flags: Partial<QuestionOrderFlags>): QuestionOrderMode {
  if (flags.wrongFirst) return 'wrong_first';
  if (flags.newFirst) return 'new_first';
  if (flags.coverageFirst !== false) return 'coverage';
  return 'random';
}

export function questionOrderPatch(mode: QuestionOrderMode): QuestionOrderFlags {
  switch (mode) {
    case 'wrong_first':
      return { wrongFirst: true, newFirst: false, coverageFirst: true };
    case 'new_first':
      return { wrongFirst: false, newFirst: true, coverageFirst: true };
    case 'random':
      return { wrongFirst: false, newFirst: false, coverageFirst: false };
    case 'coverage':
    default:
      return { wrongFirst: false, newFirst: false, coverageFirst: true };
  }
}
