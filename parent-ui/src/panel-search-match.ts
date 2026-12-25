/** 家长面板轻量模糊匹配：支持口语同义词、问句去噪、乱序/跳字子序列、中文双字重合与英文拼写容错。 */

const CJK_RE = /[\u3400-\u9fff]/g;
const SPACE_PUNCT_RE = /[\s·・•\-_/,:;，。？！、：；（）()「」【】[\]'"“”‘’]+/g;
const FILLER_RE = /(?:请问|能不能|可以|想要|我想|帮我|怎么|如何|怎样|在哪儿?|哪里|去哪|设置一下|修改一下|调整一下|一下|的话|吗|呢|的|了)/g;

/** 家长常用口语表达映射到面板内实际术语，覆盖不一定按字面搜到的场景。 */
const SYNONYM_GROUPS: readonly (readonly string[])[] = [
  ['字号', '字体', '大字', '小字', '放大', '缩小', '看不清', '字太小', '字太大', 'font', 'size'],
  ['朗读', '读题', '念题', '语音', '发音', '声音', '音色', '语速', '播报', '喇叭', '没声音', '听写', '听力', 'speech', 'tts', 'voice'],
  ['提示音', '音效', '叮咚', '静音', '答题声音', 'sound', 'sfx'],
  ['锁屏', '解锁', '放行', '加时', '延时', '加时间', '给时间', '扣时间', '调时间', '不管了', '不限时', '无限', '临时', '暂停', 'unlock', 'lock'],
  ['护眼', '眼睛', '休息', '歇一会', '累了', '看太久', '用太久', '强制休息', '定时休息', 'rest', 'break', 'eye'],
  ['白名单', '黑名单', '免计时', '不计时', '禁用', '禁玩', '屏蔽', '禁止', '游戏', '抖音', '短视频', '放行应用', '应用限制', 'whitelist', 'blacklist'],
  ['孩子', '大宝', '二宝', '兄弟', '姐妹', '双胞胎', '两个孩子', '多孩', '切人', '切换孩子', '孩子密码', '切换密码', 'pin', 'child', 'kid'],
  ['错题', '错题本', '重做', '重练', '复习', '艾宾浩斯', '遗忘曲线', '加练', '加练池', '巩固', 'wrong', 'review', 'spaced'],
  ['导入', '导题', '上传', 'word', 'pdf', 'excel', 'json', '题库市场', '下载题库', '清空', '删题', '加题', '新建题', 'import', 'bank'],
  ['ai', '人工智能', '大模型', 'deepseek', 'gpt', 'openai', '通义', '千问', '豆包', '密钥', 'key', 'api', '补题', '自动补题', '自动出题', '批改', '拍照', '手写', 'grading'],
  ['保活', '后台', '被杀', '杀后台', '断联', '断开', '连不上', '自启动', '权限', '无障碍', '悬浮窗', 'adb', '卸载', '防卸载', '桌面', '电池', 'keepalive'],
  ['更新', '升级', '新版本', '蒲公英', '安装失败', '备份', '恢复', '导出', '迁移', '换电视', '多台', '同步', 'update', 'backup', 'sync'],
  ['答题换时长', '答题换电视', '达标自由用', '达标自由看', '看多久', '用多久', '做几题', '几道题', '答对', '奖励', '答完奖励', '过关', '分钟', '上限', '不锁屏', '正确率', '及格', 'quota'],
  ['时段', '时间段', '周末', '节假日', '寒暑假', '假期', '网课', '几点', '晚上', '白天', '睡前', '放学', 'schedule', 'holiday'],
  ['倒计时', '角标', '剩余时间', '右上角', '左上角', '右下角', '左下角', '悬浮时间', 'countdown', 'corner'],
  ['日报', '推送', '微信', '钉钉', '飞书', '汇报', '通知', 'webhook', 'mcp', '外部', '机器人', 'report'],
  ['密码', '口令', '改密码', '换密码', '忘记密码', '系统设置', '防误操作', '防绕过', 'password', 'security'],
  ['主题', '深色', '浅色', '暗黑', '夜间', '皮肤', '鼓励语', '表扬', '反馈', '语言', '英文', '中文', 'theme', 'dark', 'light', 'language'],
  ['学情', '成绩', '统计', '报告', '趋势', '历史', '记录', '看了多久', '做了多少题', 'records', 'analytics'],
  ['闪卡', '先背再测', '背诵', '视频', '公益视频', '交替学习', 'flashcard', 'memorize', 'video'],
  ['日志', '报错', '崩溃', '反馈问题', '诊断', 'logs', 'crash'],
];

function compact(text: string): string {
  return text.toLowerCase().replace(SPACE_PUNCT_RE, '');
}

function stripQueryFillers(query: string): string {
  const cleaned = query.toLowerCase().replace(FILLER_RE, ' ').trim();
  return compact(cleaned).length >= 2 ? cleaned : query.toLowerCase();
}

function extractCjk(text: string): string {
  return (text.match(CJK_RE) || []).join('');
}

function cjkBigrams(cjk: string): string[] {
  const out: string[] = [];
  for (let i = 0; i < cjk.length - 1; i++) out.push(cjk.slice(i, i + 2));
  return out;
}

/** 顺序子序列匹配：返回紧密度分数（0 表示未命中）。要求至少 2 个字符，避免单字噪声。 */
function subsequenceScore(needle: string, haystack: string): number {
  if (needle.length < 2 || needle.length > haystack.length) return 0;
  let ni = 0;
  let first = -1;
  let last = -1;
  for (let hi = 0; hi < haystack.length && ni < needle.length; hi++) {
    if (haystack[hi] === needle[ni]) {
      if (first < 0) first = hi;
      last = hi;
      ni++;
    }
  }
  if (ni !== needle.length) return 0;
  const span = last - first + 1;
  // 跨度过大（字符散落在整段无关词里）视为误命中，直接忽略
  if (span > Math.max(needle.length * 4, needle.length + 10)) return 0;
  const ratio = needle.length / span;
  return Math.round(24 + ratio * 18);
}

/** 有界编辑距离：仅用于拉丁字母/数字词的拼写容错，提前剪枝。 */
function editDistanceWithin(a: string, b: string, limit: number): number {
  if (Math.abs(a.length - b.length) > limit) return limit + 1;
  let prev = Array.from({ length: b.length + 1 }, (_, i) => i);
  for (let i = 1; i <= a.length; i++) {
    const curr = [i];
    let rowMin = i;
    for (let j = 1; j <= b.length; j++) {
      const cost = a[i - 1] === b[j - 1] ? 0 : 1;
      const val = Math.min(prev[j] + 1, curr[j - 1] + 1, prev[j - 1] + cost);
      curr.push(val);
      if (val < rowMin) rowMin = val;
    }
    if (rowMin > limit) return limit + 1;
    prev = curr;
  }
  return prev[b.length];
}

function expandSynonyms(query: string): string[] {
  const cQuery = compact(query);
  if (!cQuery) return [];
  const expanded = new Set<string>();
  for (const group of SYNONYM_GROUPS) {
    const matched = group.some((term) => {
      const ct = compact(term);
      if (ct.length < 2) return false;
      return cQuery.includes(ct) || (cQuery.length >= 2 && ct.includes(cQuery));
    });
    if (matched) {
      for (const term of group) expanded.add(compact(term));
    }
  }
  return Array.from(expanded);
}

function latinTypoScore(queryWords: string[], haystack: string): number {
  const hayWords = haystack.toLowerCase().split(/[^a-z0-9]+/).filter((w) => w.length >= 3);
  if (!hayWords.length) return 0;
  let best = 0;
  for (const qw of queryWords) {
    if (!/^[a-z0-9]{4,}$/.test(qw)) continue;
    const limit = qw.length >= 7 ? 2 : 1;
    for (const hw of hayWords) {
      const d = editDistanceWithin(qw, hw, limit);
      if (d <= limit) {
        best = Math.max(best, d === 0 ? 40 : d === 1 ? 26 : 18);
      }
    }
  }
  return best;
}

/** 通用文本模糊匹配分数（可用于应用筛选等短文本列表，> 0 表示命中）。 */
export function fuzzyTextMatch(rawQuery: string, rawTarget: string): number {
  const q = rawQuery.trim().toLowerCase();
  const target = rawTarget.toLowerCase();
  if (!q) return 1;
  if (target.includes(q)) return target.startsWith(q) ? 100 : 80;
  const cq = compact(q);
  const ct = compact(target);
  if (!cq) return 1;
  if (ct.includes(cq)) return 75;
  const tokens = q.split(/\s+/).filter(Boolean);
  if (tokens.length > 1 && tokens.every((w) => target.includes(w))) return 65;
  const sub = subsequenceScore(cq, ct);
  if (sub > 0) return sub;
  return latinTypoScore(tokens, target);
}

/** 面板全局搜索综合评分（0 表示不命中，越高越靠前）。 */
export function scorePanelEntry(
  rawQuery: string,
  rawTitle: string,
  rawKeywords: string,
  rawWhere: string,
): number {
  const qOrig = rawQuery.trim().toLowerCase();
  if (!qOrig) return 0;

  const qClean = stripQueryFillers(qOrig);
  const cqOrig = compact(qOrig);
  const cq = compact(qClean);
  const title = rawTitle.toLowerCase();
  const cTitle = compact(title);
  const text = `${rawTitle} ${rawKeywords} ${rawWhere}`.toLowerCase();
  const cText = compact(text);

  let score = 0;

  // 1. 精确与多词子串命中（最高优先级）
  if (title.includes(qOrig) || (cqOrig && cTitle.includes(cqOrig))) score += 130;
  else if (cq && cTitle.includes(cq)) score += 115;

  if (text.includes(qOrig) || (cqOrig && cText.includes(cqOrig))) score += 75;
  else if (cq && cText.includes(cq)) score += 65;

  const tokens = qClean.split(/\s+/).filter(Boolean);
  if (tokens.length > 1 && tokens.every((w) => text.includes(w) || cText.includes(compact(w)))) {
    score += 55 + tokens.filter((w) => title.includes(w)).length * 15;
  }

  // 2. 家长口语同义词扩展命中
  const synTerms = expandSynonyms(qClean);
  if (synTerms.length > 0) {
    let synTitleHits = 0;
    let synTextHits = 0;
    for (const term of synTerms) {
      if (cTitle.includes(term)) synTitleHits++;
      else if (cText.includes(term)) synTextHits++;
    }
    if (synTitleHits > 0) score += 45 + Math.min(synTitleHits, 3) * 10;
    else if (synTextHits > 0) score += 32 + Math.min(synTextHits, 3) * 6;
  }

  // 3. 顺序跳字子序列命中（如「倒时位」命中「倒计时角标位置」、「自动读题」命中「自动朗读题目」）
  if (cq.length >= 2) {
    const subTitle = subsequenceScore(cq, cTitle);
    const subText = subTitle > 0 ? 0 : subsequenceScore(cq, cText);
    if (subTitle > 0) score += subTitle + 15;
    else if (subText > 0) score += subText;
  }

  // 4. 中文双字重合与字符召回（解决「护眼模式」「字体大小」「自动跳下一题」等词形差异）
  const qCjk = extractCjk(qClean);
  if (qCjk.length >= 2) {
    const uniqueChars = Array.from(new Set(qCjk.split('')));
    const titleMatchedChars = uniqueChars.filter((ch) => cTitle.includes(ch)).length;
    const textMatchedChars = uniqueChars.filter((ch) => cText.includes(ch)).length;
    const bigrams = cjkBigrams(qCjk);
    const titleBigrams = bigrams.filter((bg) => cTitle.includes(bg)).length;
    const textBigrams = bigrams.filter((bg) => cText.includes(bg)).length;

    if (titleBigrams > 0) score += titleBigrams * 26;
    else if (textBigrams > 0) score += textBigrams * 16;

    const minRecall = uniqueChars.length <= 2 ? 1 : uniqueChars.length <= 4 ? 0.5 : 0.55;
    const recall = textMatchedChars / uniqueChars.length;
    if (recall >= minRecall && (textBigrams > 0 || textMatchedChars >= 2)) {
      score += Math.round(recall * 24) + titleMatchedChars * 5;
    }
  }

  // 5. 英文拼写容错（如 coundown -> countdown, whitleist -> whitelist）
  const typoTitle = latinTypoScore(tokens, title);
  const typoText = typoTitle > 0 ? 0 : latinTypoScore(tokens, text);
  if (typoTitle > 0) score += typoTitle + 12;
  else if (typoText > 0) score += typoText;

  return score;
}
