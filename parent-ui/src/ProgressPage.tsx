import { lazy, Suspense, useCallback, useRef, useState } from 'react';
import { useQuery } from '@tanstack/react-query';
import { Loader2 } from 'lucide-react';
import { api } from './api';
import type { ProgressTab } from './app-route';
import { t } from './i18n';
import type { StudyBankMeta } from './components/study/bank-scope';
import type { WrongScope } from './lib/wrong-export';
import type { WrongJumpPreset } from './WrongBookPage';
import { Tabs, TabsList, TabsTrigger } from '@/components/ui/tabs';

const RecordsPage = lazy(() => import('./RecordsPage'));
const WrongBookPage = lazy(() => import('./WrongBookPage'));
const GradingPage = lazy(() => import('./GradingPage'));
const TAB_FIT = 'grow px-2! text-sm! md:grow-0 md:px-4! md:text-[15px]!';

/** 学情：孩子学得怎么样的唯一去处。诊断、使用记录、错题与批改平级，不再层层嵌套页签。 */
export default function ProgressPage({
  sessionId,
  state,
  tab,
  pendingReviews,
  onTabChange,
}: {
  sessionId: number;
  state: any;
  tab: ProgressTab;
  pendingReviews: number;
  onTabChange: (tab: ProgressTab) => void;
}) {
  const activeChild: string | undefined = state?.activeChild;
  const [wrongJump, setWrongJump] = useState<WrongJumpPreset | null>(null);
  const jumpSeq = useRef(0);
  const clearWrongJump = useCallback(() => setWrongJump(null), []);
  const openWrongBook = useCallback(
    (opts?: { subject?: string; scope?: WrongScope }) => {
      setWrongJump({ subject: opts?.subject, scope: opts?.scope, seq: ++jumpSeq.current });
      onTabChange('wrong');
    },
    [onTabChange],
  );

  // 与题库页共用同一份缓存，两边的错题数保持一致
  const meta = useQuery<StudyBankMeta>({
    queryKey: ['bank-meta', sessionId, activeChild, state?.config?.version],
    queryFn: () => api('/api/questions/meta'),
    staleTime: 15000,
  });
  const wrongCount = Number(meta.data?.wrong ?? state?.study?.wrongCount ?? 0) || 0;
  const childName = (state?.children || []).find((c: any) => c.id === activeChild || c.active)?.name;

  return (
    <div className="space-y-4">
      <Tabs value={tab} onValueChange={value => onTabChange(value as ProgressTab)}>
        {/* 手机上按文字长短分配宽度；俄语等放不下时横向滑动，不把页签名截成省略号 */}
        <TabsList aria-label={t('nav.t012')} variant="page" className="gap-0 md:gap-7">
          <TabsTrigger value="diagnosis" className={TAB_FIT}>{t('v4.progressTabDiagnosis')}</TabsTrigger>
          <TabsTrigger value="usage" className={TAB_FIT}>{t('v4.progressTabUsage')}</TabsTrigger>
          <TabsTrigger value="wrong" className={TAB_FIT}>
            {t('v4.studyTabWrong')}
            {wrongCount > 0 && <span className="text-xs tabular-nums text-muted-foreground">{wrongCount}</span>}
          </TabsTrigger>
          <TabsTrigger value="grading" className={TAB_FIT}>
            {t('v4.studyTabGrading')}
            {pendingReviews > 0 && (
              <span className="inline-flex h-4 min-w-4 items-center justify-center rounded-full bg-destructive px-1 text-[10px] font-semibold leading-none tabular-nums text-white">
                {pendingReviews > 99 ? '99+' : pendingReviews}
              </span>
            )}
          </TabsTrigger>
        </TabsList>
      </Tabs>

      <Suspense
        fallback={
          <div className="flex items-center justify-center py-14 text-muted-foreground">
            <Loader2 className="size-4 animate-spin" />
          </div>
        }
      >
        {tab === 'wrong' ? (
          <WrongBookPage sessionId={sessionId} state={state} initialPreset={wrongJump} onPresetApplied={clearWrongJump} />
        ) : tab === 'grading' ? (
          <GradingPage sessionId={sessionId} />
        ) : (
          <RecordsPage
            sessionId={sessionId}
            activeChild={activeChild}
            childName={childName}
            view={tab}
            onOpenWrongBook={openWrongBook}
          />
        )}
      </Suspense>
    </div>
  );
}
