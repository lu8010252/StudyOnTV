/** 题库页的筛选条件：集中在一处，分页请求由它生成，不再对全量题目在浏览器里过滤 */
export type QuestionStatusFilter = 'enabled' | 'paused' | 'all';

export type Filter = {
  search: string;
  bank: string;
  type: string;
  star: string;
  subject: string;
  level: string;
  answerStatus: string;
  sort: string;
  status: QuestionStatusFilter;
};

export const PAGE_SIZE = 50;

export const defaultFilter: Filter = {
  search: '',
  bank: 'all',
  type: 'all',
  star: 'all',
  subject: 'all',
  level: 'all',
  answerStatus: 'all',
  sort: 'default',
  status: 'enabled',
};

/** 兼容旧版 localStorage 里的 showAll 布尔字段，平滑迁移到三态 status。 */
export function normalizeFilter(raw: any): Filter {
  const src = raw && typeof raw === 'object' ? raw : {};
  const status: QuestionStatusFilter =
    src.status === 'enabled' || src.status === 'paused' || src.status === 'all'
      ? src.status
      : src.showAll === true
        ? 'all'
        : 'enabled';
  return {
    search: typeof src.search === 'string' ? src.search : '',
    bank: typeof src.bank === 'string' && src.bank ? src.bank : 'all',
    type: typeof src.type === 'string' && src.type ? src.type : 'all',
    star: typeof src.star === 'string' && src.star ? src.star : 'all',
    subject: typeof src.subject === 'string' && src.subject ? src.subject : 'all',
    level: typeof src.level === 'string' && src.level ? src.level : 'all',
    answerStatus: typeof src.answerStatus === 'string' && src.answerStatus ? src.answerStatus : 'all',
    sort: typeof src.sort === 'string' && src.sort ? src.sort : 'default',
    status,
  };
}

export type FilterAction =
  | { type: 'set'; key: keyof Filter; value: string }
  | { type: 'patch'; patch: Partial<Filter> }
  | { type: 'reset' };

export function filterReducer(state: Filter, action: FilterAction): Filter {
  if (action.type === 'reset') return { ...defaultFilter };
  if (action.type === 'patch') return { ...state, ...action.patch };
  return { ...state, [action.key]: action.value };
}

/** 拼 /api/questions 的查询串：筛选、搜索、排序、分页全部交给设备端 SQL */
export function buildQuery(filter: Filter, page: number, search: string) {
  const params = new URLSearchParams({
    limit: String(PAGE_SIZE),
    offset: String(page * PAGE_SIZE),
    enabledOnly: filter.status === 'enabled' ? 'true' : 'false',
    sort: filter.sort === 'default' ? 'newest' : filter.sort,
  });
  if (filter.status === 'paused') params.set('pausedOnly', '1');
  const keyword = search.trim();
  if (keyword) params.set('search', keyword);
  if (filter.bank !== 'all') params.set('bank', filter.bank);
  if (filter.type !== 'all') params.set('type', filter.type);
  if (filter.star !== 'all') params.set('difficulty', filter.star);
  if (filter.subject !== 'all') params.set('subject', filter.subject);
  if (filter.level !== 'all') params.set('level', filter.level);
  if (filter.answerStatus === 'wrong') params.set('wrong', '1');
  if (filter.answerStatus === 'mastered') params.set('answerStatus', 'mastered');
  return params.toString();
}

export function activeFilterCount(filter: Filter) {
  return (
    [filter.search, filter.bank, filter.type, filter.star, filter.subject, filter.level, filter.answerStatus]
      .filter(value => value !== '' && value !== 'all').length +
    (filter.status !== 'enabled' ? 1 : 0) +
    (filter.sort !== 'default' ? 1 : 0)
  );
}

/** 桌面端仍收纳在侧边筛选抽屉里的条件数（用于「筛选」按钮徽标，避免与行内快捷筛选重复计数）。 */
export function extraFilterCount(filter: Filter) {
  return (
    [filter.star, filter.level].filter(value => value !== '' && value !== 'all').length +
    (filter.sort !== 'default' ? 1 : 0)
  );
}

export function hasFilters(filter: Filter) {
  return (
    !!filter.search ||
    filter.bank !== 'all' ||
    filter.type !== 'all' ||
    filter.star !== 'all' ||
    filter.subject !== 'all' ||
    filter.level !== 'all' ||
    filter.answerStatus !== 'all' ||
    filter.status !== 'enabled' ||
    filter.sort !== 'default'
  );
}
