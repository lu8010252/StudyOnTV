import { lazy, Suspense, useEffect, useState } from 'react';
import { useQuery } from '@tanstack/react-query';
import { Loader2 } from 'lucide-react';
import { api } from './api';
import BankScopeList from './components/study/BankScopeList';
import type { StudyBankMeta } from './components/study/bank-scope';

const QuestionBank = lazy(() => import('./QuestionBank'));

const EMPTY_META: StudyBankMeta = {
  banks: [],
  subjects: [],
  levels: [],
  paused: 0,
  wrong: 0,
  total: 0,
};

/** 题库：只管孩子练哪些题、题从哪里来；错题与批改属于结果，在学情页。 */
export default function StudyPage({
  sessionId,
  state,
  activeChild,
  answerRevision,
  navSeq,
  focusAnchor,
  onAnchorFocused,
}: {
  sessionId: number;
  state: any;
  activeChild?: string;
  answerRevision?: string;
  /** 每次导航递增：停在某个题库里时再点一次「题库」会回到总览。 */
  navSeq: number;
  focusAnchor?: string;
  onAnchorFocused?: () => void;
}) {
  // undefined = 题库总览；string = 限定单个题库下钻；null = 查看全部题目下钻
  const [drillBank, setDrillBank] = useState<string | null | undefined>(undefined);

  useEffect(() => {
    setDrillBank(undefined);
  }, [sessionId, navSeq]);

  const metaQuery = useQuery<StudyBankMeta>({
    queryKey: ['bank-meta', sessionId, activeChild, state?.config?.version],
    queryFn: () => api('/api/questions/meta'),
    staleTime: 15000,
  });

  // 题库列表加载完再滚动，否则列表撑开后目标会被顶走
  useEffect(() => {
    if (!focusAnchor || metaQuery.isLoading) return;
    const timer = window.setTimeout(() => {
      document.getElementById(focusAnchor)?.scrollIntoView({ behavior: 'smooth', block: 'center' });
      onAnchorFocused?.();
    }, 160);
    return () => window.clearTimeout(timer);
  }, [focusAnchor, navSeq, metaQuery.isLoading, onAnchorFocused]);

  if (drillBank === undefined) {
    return (
      <BankScopeList
        key={activeChild ?? ''}
        sessionId={sessionId}
        state={state}
        activeChild={activeChild}
        meta={metaQuery.data || EMPTY_META}
        metaLoading={metaQuery.isLoading}
        focusAnchor={focusAnchor}
        onSelectBank={setDrillBank}
        onViewAllQuestions={() => setDrillBank(null)}
      />
    );
  }
  return (
    <Suspense
      fallback={
        <div className="flex items-center justify-center py-14 text-muted-foreground">
          <Loader2 className="size-4 animate-spin" />
        </div>
      }
    >
      <QuestionBank
        sessionId={sessionId}
        activeChild={activeChild}
        answerRevision={answerRevision}
        lockedBank={drillBank}
        onBackToBanks={() => setDrillBank(undefined)}
        multiChild={Array.isArray(state?.children) && state.children.length >= 2}
      />
    </Suspense>
  );
}
