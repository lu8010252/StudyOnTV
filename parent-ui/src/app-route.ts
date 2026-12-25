/**
 * 家长面板的地址规则：四个主页面都围绕孩子（今天 / 学情 / 题库 / 规则），设备相关内容统一在「设置」下。
 * 书签、原生家长端与设备端通知里仍有旧地址，改动结构时必须在这里继续兼容，并补 app-route.test.ts。
 */
export type PageId = 'remote' | 'records' | 'bank' | 'rules' | 'settings';
export type SectionId = 'children' | 'device' | 'ai' | 'security' | 'about';
export type ProgressTab = 'diagnosis' | 'usage' | 'wrong' | 'grading';
export type RuleTopicId = 'when' | 'apps' | 'quiz' | 'review' | 'look';

export type AppRoute = {
  page: PageId;
  section: SectionId | null;
  progressTab: ProgressTab;
  topic: RuleTopicId | null;
  anchor?: string;
};

const SECTIONS: SectionId[] = ['children', 'device', 'ai', 'security', 'about'];
const TOPICS: RuleTopicId[] = ['when', 'apps', 'quiz', 'review', 'look'];

/** 已改名或已并入其他分区的设置地址。 */
const LEGACY_SETTINGS: Record<string, { section: SectionId; anchor: string }> = {
  speech: { section: 'ai', anchor: 'setting-speech' },
  keepalive: { section: 'device', anchor: 'setting-keepalive' },
  update: { section: 'about', anchor: 'setting-update' },
  integration: { section: 'security', anchor: 'setting-integration' },
  logs: { section: 'security', anchor: 'setting-logs' },
};

const SETTINGS_ANCHORS: Record<string, SectionId> = {
  'setting-children': 'children',
  'setting-device': 'device', 'setting-device-name': 'device', 'setting-keepalive': 'device', 'setting-remote-relay': 'device',
  'setting-ai': 'ai', 'setting-ai-custom': 'ai', 'setting-speech': 'ai',
  'setting-security': 'security', 'setting-sync': 'security', 'setting-backup': 'security', 'setting-daily-report': 'security', 'setting-integration': 'security', 'setting-logs': 'security',
  'setting-update': 'about', 'setting-about': 'about', 'setting-language': 'about',
};

/** 规则锚点所在主题；null 表示就在规则首页。 */
const RULE_ANCHORS: Record<string, RuleTopicId | null> = {
  'setting-rules-mode': null, 'setting-weekend-daily': null, 'setting-daily-free-questions': null, 'setting-extra-time': null,
  'setting-rest': 'when', 'setting-adv-time': 'when',
  'setting-adv-guard': 'apps',
  'setting-type-mix': 'quiz', 'setting-auto-next': 'quiz', 'setting-sound-effects': 'quiz', 'setting-auto-read': 'quiz',
  'setting-adv-quiz': 'quiz', 'setting-adv-rare': 'quiz',
  'setting-adv-memory': 'review',
  'setting-child-display': 'look', 'setting-countdown': 'look', 'setting-font-scale': 'look', 'setting-theme': 'look', 'setting-learning-color': 'look', 'setting-learning-style': 'look', 'setting-phrases': 'look',
};

/** 决定练哪些题的设置都在题库页；按年级选学科原先在进阶规则里。 */
const BANK_ANCHORS = ['setting-auto-bank', 'setting-bank-sources', 'setting-adv-scope'];

const route = (page: PageId, rest: Partial<AppRoute> = {}): AppRoute => ({
  page,
  section: null,
  progressTab: 'diagnosis',
  topic: null,
  ...rest,
});

function routeForMovedAnchor(anchor?: string): AppRoute | null {
  if (!anchor) return null;
  if (BANK_ANCHORS.includes(anchor)) return route('bank', { anchor });
  if (anchor in RULE_ANCHORS) return route('rules', { topic: RULE_ANCHORS[anchor], anchor });
  if (anchor in SETTINGS_ANCHORS) return route('settings', { section: SETTINGS_ANCHORS[anchor], anchor });
  return null;
}

export function parseAppRoute(hash: string): AppRoute {
  const [path, explicitAnchor] = hash.replace(/^#\/?/, '').split('#');
  const [page = '', sub = ''] = path.split('/');
  const anchor = explicitAnchor || undefined;

  if (page === 'wrong' || page === 'grading') return route('records', { progressTab: page, anchor });
  if (page === 'bank' && (sub === 'wrong' || sub === 'grading')) return route('records', { progressTab: sub, anchor });
  if (page === 'records') return route('records', { progressTab: sub === 'usage' ? 'usage' : 'diagnosis', anchor });
  if (page === 'devices') return route('settings', { section: 'security', anchor: anchor ?? 'setting-sync' });

  if (page === 'bank' || page === 'rules' || page === 'settings') {
    // 锚点比路径更可信：设置项搬家后，旧路径加旧锚点也要落到新位置
    const moved = routeForMovedAnchor(anchor);
    if (moved) return moved;
  }
  if (page === 'rules') return route('rules', { topic: TOPICS.find(id => id === sub) ?? null, anchor });
  if (page === 'bank') return route('bank', { anchor });
  if (page === 'settings') {
    if (sub === 'advanced') return route('rules', { anchor });
    if (sub === 'display' || sub === 'audio-display') return route('rules', { topic: 'look', anchor });
    const section = SECTIONS.find(id => id === sub);
    if (section) return route('settings', { section, anchor });
    const legacy = LEGACY_SETTINGS[sub];
    return legacy
      ? route('settings', { section: legacy.section, anchor: anchor ?? legacy.anchor })
      : route('settings', { anchor });
  }
  return route('remote', { anchor });
}

export function progressPath(tab: ProgressTab): string {
  if (tab === 'wrong' || tab === 'grading') return `/${tab}`;
  return tab === 'usage' ? '/records/usage' : '/records';
}
