import { t } from '@/i18n';
import { useState } from 'react';
import { X } from 'lucide-react';
import { Button } from '@/components/ui/button';
import { ListGroup, ListRow, type RowTone } from '@/components/ui/list';

const DISMISSED_UPDATE_KEY = 'sotv.home.dismissedUpdate';
const DISMISSED_LOW_BANK_KEY = 'sotv.home.dismissedLowBank';

let pendingOpenBankMarket = false;

/** 从首页快捷入口进入题库页后，自动打开「官方题库市场」弹窗。 */
export function requestOpenBankMarket() {
  pendingOpenBankMarket = true;
}

export function consumeOpenBankMarket(): boolean {
  if (!pendingOpenBankMarket) return false;
  pendingOpenBankMarket = false;
  return true;
}

function readSessionFlag(key: string): string {
  try {
    return window.sessionStorage.getItem(key) || '';
  } catch {
    return '';
  }
}

function writeSessionFlag(key: string, value: string) {
  try {
    window.sessionStorage.setItem(key, value);
  } catch {
    // 隐私模式或受限 WebView 忽略持久化失败，保持内存态关闭即可
  }
}

type Todo = {
  key: string;
  /** 会让管控失效的事标成警示色，与普通待办分开 */
  tone?: RowTone;
  title: string;
  desc?: string;
  action: string;
  onOpen: () => void;
  onDismiss?: () => void;
};

type Props = {
  supervisionEnabled: boolean;
  pendingReviews: number;
  questionCount?: number;
  device?: any;
  update?: any;
  localOnly?: boolean;
  className?: string;
};

/** 管控会失效的权限问题；首页据此把待办提到最前。 */
export function permissionIssues(device: any, supervisionEnabled: boolean): string[] {
  const monitor = device?.monitor;
  if (!supervisionEnabled || !monitor) return [];
  const issues: string[] = [];
  if (monitor.overlay === false) issues.push(t('home.permOverlay'));
  if (monitor.usage === false) issues.push(t('home.permUsage'));
  if (monitor.accessibilityLost === true) issues.push(t('home.permAccessibilityLost'));
  else if (device?.flavor === 'tv' && monitor.accessibility === false) issues.push(t('home.permAccessibilityOff'));
  return issues;
}

/** 今天要家长处理的事，按影响排序：管控失效、待批作业、题库偏少、新版本。没有待办时整块不出现。 */
export default function TodayTodoList({
  supervisionEnabled,
  pendingReviews,
  questionCount,
  device,
  update,
  localOnly = false,
  className,
}: Props) {
  const [dismissedUpdate, setDismissedUpdate] = useState(() => readSessionFlag(DISMISSED_UPDATE_KEY));
  const [dismissedLowBank, setDismissedLowBank] = useState(
    () => readSessionFlag(DISMISSED_LOW_BANK_KEY) === '1',
  );

  const latestVersion = typeof update?.latest === 'string' ? update.latest.trim() : '';
  const showUpdateReady =
    !localOnly &&
    Boolean(update?.hasUpdate) &&
    Boolean(update?.apkReady) &&
    latestVersion.length > 0 &&
    dismissedUpdate !== latestVersion;

  const issues = permissionIssues(device, supervisionEnabled);

  const showLowBank =
    !localOnly &&
    typeof questionCount === 'number' &&
    questionCount <= 50 &&
    !dismissedLowBank;

  const todos: Todo[] = [];
  if (issues.length > 0) {
    todos.push({
      key: 'permission',
      tone: 'warning',
      title: t('home.permAlertTitle', { p1: issues.slice(0, 2).join('、') }),
      desc: t('home.permAlertDesc'),
      action: t('home.permRepairNow'),
      onOpen: () => { location.hash = '/settings/keepalive'; },
    });
  }
  if (pendingReviews > 0) {
    todos.push({
      key: 'grading',
      title: `${t('remote.t144')} · ${pendingReviews}`,
      action: t('v4.studyTabGrading'),
      onOpen: () => { location.hash = '/grading'; },
    });
  }
  if (showLowBank) {
    todos.push({
      key: 'low-bank',
      title: t('home.lowBankTitle', { p1: questionCount }),
      desc: t('home.lowBankDesc'),
      action: t('home.lowBankAction'),
      onOpen: () => {
        requestOpenBankMarket();
        location.hash = '/bank';
      },
      onDismiss: () => {
        setDismissedLowBank(true);
        writeSessionFlag(DISMISSED_LOW_BANK_KEY, '1');
      },
    });
  }
  if (showUpdateReady) {
    todos.push({
      key: 'update',
      title: t('home.updateReadyTitle', { p1: latestVersion }),
      desc: t('home.updateReadyDesc'),
      action: t('home.updateInstallNow'),
      onOpen: () => { location.hash = '/settings/update'; },
      onDismiss: () => {
        setDismissedUpdate(latestVersion);
        writeSessionFlag(DISMISSED_UPDATE_KEY, latestVersion);
      },
    });
  }
  if (todos.length === 0) return null;

  return (
    <ListGroup className={className} title={t('v4.todayTodoTitle')} hint={<span className="tabular-nums">{todos.length}</span>}>
      {todos.map(({ key, tone, title, desc, action, onOpen, onDismiss }) => (
        <ListRow key={key} tone={tone} title={title} hint={desc}>
          <div className="flex items-center">
            <Button type="button" size="sm" variant="tonal" onClick={onOpen}>{action}</Button>
            {onDismiss && (
              <Button type="button" variant="ghost" size="icon" className="-me-2 text-muted-foreground" aria-label={t('common.t016')} onClick={onDismiss}>
                <X className="size-3.5" />
              </Button>
            )}
          </div>
        </ListRow>
      ))}
    </ListGroup>
  );
}
