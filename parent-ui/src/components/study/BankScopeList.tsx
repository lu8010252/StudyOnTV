import { useMemo, useState } from 'react';
import { useMutation, useQueryClient } from '@tanstack/react-query';
import { AlertTriangle, ChevronDown, Loader2 } from 'lucide-react';
import { LoadingState } from '@/components/ui/loading-state';
import { toast } from 'sonner';
import { api } from '@/api';
import { t } from '@/i18n';
import { Alert, AlertDescription } from '@/components/ui/alert';
import BankAutomationPanel from '@/BankAutomationPanel';
import { Button } from '@/components/ui/button';
import { ChoiceChip } from '@/components/ui/choice-chip';
import {
  DropdownMenu,
  DropdownMenuContent,
  DropdownMenuItem,
  DropdownMenuTrigger,
} from '@/components/ui/dropdown-menu';
import { ListGroup, ListRow } from '@/components/ui/list';
import PageColumns from '@/components/PageColumns';
import { Switch } from '@/components/ui/switch';
import { consumeOpenBankMarket } from '@/components/remote/TodayTodoList';
import { blank } from '@/components/bank/shared';
import BankEntryDialogs from './BankEntryDialogs';
import GradeSubjectsEditor from './GradeSubjectsEditor';
import {
  effectiveSelectedBanks,
  nextQuizBanksAfterToggle,
  resolveActiveChildName,
  toggleQuickFilterChip,
  type StudyBankMeta,
} from './bank-scope';

type Props = {
  sessionId: number;
  state: any;
  activeChild?: string;
  meta: StudyBankMeta;
  metaLoading: boolean;
  onSelectBank: (bank: string) => void;
  onViewAllQuestions: () => void;
  focusAnchor?: string;
};

export default function BankScopeList({
  sessionId,
  state,
  activeChild,
  meta,
  metaLoading,
  onSelectBank,
  onViewAllQuestions,
  focusAnchor,
}: Props) {
  const client = useQueryClient();
  const [form, setForm] = useState<any>(null);
  const [importing, setImporting] = useState(false);
  const [marketOpen, setMarketOpen] = useState(() => consumeOpenBankMarket());
  const [aiOpen, setAiOpen] = useState(false);

  const config = state?.config || {};
  const childrenList = Array.isArray(state?.children) ? state.children : [];
  const multiChild = childrenList.length >= 2;
  const childName = resolveActiveChildName(state, activeChild);

  const allBanks = meta.banks || [];
  const quizBanks: string[] = Array.isArray(config.quizBanks) ? config.quizBanks : [];
  const quizLevels: string[] = Array.isArray(config.quizLevels) ? config.quizLevels : [];
  const quizSubjects: string[] = Array.isArray(config.quizSubjects) ? config.quizSubjects : [];
  const gradeSubjects: Record<string, string[]> =
    config.gradeSubjects && typeof config.gradeSubjects === 'object' && !Array.isArray(config.gradeSubjects)
      ? config.gradeSubjects
      : {};
  const gradeSubjectEntries = Object.entries(gradeSubjects);
  const hasGradeSubjects = gradeSubjectEntries.length > 0;
  // 刚打开开关、还没勾选年级时，设备端仍是空配置，用本地状态撑开编辑区
  const [gradeModeOpen, setGradeModeOpen] = useState(focusAnchor === 'setting-adv-scope');
  const gradeMode = hasGradeSubjects || gradeModeOpen;

  const activeBanks = useMemo(
    () => effectiveSelectedBanks(quizBanks, allBanks),
    [quizBanks, allBanks],
  );
  const enabledBankCount = activeBanks.length === 0 ? allBanks.length : activeBanks.length;
  const isBankEnabled = (bank: string) => activeBanks.length === 0 || activeBanks.includes(bank);

  const levelOptions = useMemo(
    () => Array.from(new Set([...(meta.levels || []), ...quizLevels])).filter(Boolean),
    [meta.levels, quizLevels],
  );
  const subjectOptions = useMemo(
    () => Array.from(new Set([...(meta.subjects || []), ...quizSubjects])).filter(Boolean),
    [meta.subjects, quizSubjects],
  );

  const saveScope = useMutation({
    mutationFn: (patch: Record<string, any>) => api('/api/config', 'PUT', patch),
    onSuccess: (res: any) => {
      client.setQueryData(['state', sessionId], (old: any) =>
        old ? { ...old, config: res.config } : old,
      );
      void client.invalidateQueries({ queryKey: ['state', sessionId] });
      void client.invalidateQueries({ queryKey: ['bank-meta'] });
    },
    onError: (e: any) => toast.error(e?.message || t('common.t008')),
  });

  function handleToggleBank(bank: string, checked: boolean) {
    const nextBanks = nextQuizBanksAfterToggle({
      bank,
      checked,
      quizBanks,
      allBanks,
      multiChild,
    });
    if (!nextBanks) {
      toast.message(t('v4.studyKeepOneBank'));
      return;
    }
    saveScope.mutate({ quizBanks: nextBanks });
  }

  function handleToggleLevel(level: string) {
    const next = toggleQuickFilterChip(quizLevels, level, levelOptions);
    saveScope.mutate({ quizLevels: next });
  }

  function handleToggleSubject(subject: string) {
    const next = toggleQuickFilterChip(quizSubjects, subject, subjectOptions);
    saveScope.mutate({ quizSubjects: next });
  }

  function clearFilters() {
    setGradeModeOpen(false);
    saveScope.mutate({ quizLevels: [], quizSubjects: [], gradeSubjects: {} });
  }

  const hasActiveScopeCount = typeof meta.activeScopeCount === 'number';
  const showZeroAlert = hasActiveScopeCount && meta.activeScopeCount === 0 && meta.total > 0;
  const defaultNewBank = activeBanks[0] || allBanks[0] || blank.bank;

  const summaryText = hasActiveScopeCount
    ? multiChild && childName
      ? t('v4.studyScopeSummary', { p1: childName, p2: meta.activeScopeCount })
      : t('v4.studyScopeSummarySingle', { p1: meta.activeScopeCount })
    : allBanks.length > 0
      ? `${t('common.t003')} ${enabledBankCount}/${allBanks.length}`
      : t('v4.studyAllBanks');

  const hasQuickFilters = !gradeMode && (levelOptions.length > 0 || subjectOptions.length > 0);
  const hasFilterActive = quizLevels.length > 0 || quizSubjects.length > 0;

  return (
    <>
      <PageColumns
        main={
          <ListGroup
            className="order-2"
            title={t('v4.studyTabBanks')}
            hint={
              <DropdownMenu>
                <DropdownMenuTrigger asChild>
                  <Button type="button" size="sm">
                    {t('bank.t095')}
                    <ChevronDown className="size-3.5 opacity-70" />
                  </Button>
                </DropdownMenuTrigger>
                <DropdownMenuContent align="end" className="min-w-44">
                  <DropdownMenuItem onSelect={() => setMarketOpen(true)}>{t('bank.t098')}</DropdownMenuItem>
                  <DropdownMenuItem onSelect={() => setImporting(true)}>{t('bank.t096')}</DropdownMenuItem>
                  <DropdownMenuItem onSelect={() => setAiOpen(true)}>{t('bank.t097')}</DropdownMenuItem>
                  <DropdownMenuItem onSelect={() => setForm({ ...blank, bank: defaultNewBank })}>
                    {t('bank.t303')}
                  </DropdownMenuItem>
                </DropdownMenuContent>
              </DropdownMenu>
            }
          >
            {metaLoading && allBanks.length === 0 ? (
              <LoadingState>{t('bank.t295')}</LoadingState>
            ) : allBanks.length === 0 ? (
              <div className="flex flex-col items-center justify-center gap-2 px-6 py-12 text-center">
                <p className="text-sm font-medium text-foreground">{t('bank.t299')}</p>
                <p className="text-xs text-muted-foreground">{t('bank.t300')}</p>
                <Button type="button" size="sm" className="mt-1" onClick={() => setMarketOpen(true)}>
                  {t('bank.t098')}
                </Button>
              </div>
            ) : (
              <>
                {allBanks.map(bank => {
                  const stat = meta.bankStats?.[bank];
                  return (
                    <div key={bank} className="flex items-center gap-4">
                      <ListRow
                        className="min-w-0 flex-1"
                        title={<span className="block truncate">{bank}</span>}
                        hint={stat && (
                          <span className="flex items-center gap-2 tabular-nums">
                            <span>{t('v4.studyBankCount', { p1: stat.total })}</span>
                            {stat.wrong > 0 && <span className="text-destructive">{t('v4.studyBankWrong', { p1: stat.wrong })}</span>}
                          </span>
                        )}
                        onClick={() => onSelectBank(bank)}
                      />
                      <Switch
                        aria-label={bank}
                        checked={isBankEnabled(bank)}
                        disabled={saveScope.isPending}
                        onCheckedChange={next => handleToggleBank(bank, next)}
                      />
                    </div>
                  );
                })}
                {meta.total > 0 && (
                  <ListRow
                    tone="primary"
                    title={t('v4.studyAllQuestions')}
                    value={t('v4.studyBankCount', { p1: meta.total })}
                    onClick={onViewAllQuestions}
                  />
                )}
              </>
            )}
          </ListGroup>
        }
        aside={
          <>
            <section className="surface order-1 min-w-0 px-5 py-4">
              <div className="flex items-center justify-between gap-2">
                <p className="min-w-0 text-lg font-semibold leading-7 text-foreground tabular-nums">{summaryText}</p>
                {saveScope.isPending && (
                  <Loader2 className="size-3.5 shrink-0 animate-spin text-muted-foreground" aria-hidden="true" />
                )}
              </div>

              {showZeroAlert && (
                <Alert variant="destructive" className="mt-3">
                  <AlertTriangle className="size-4" />
                  <AlertDescription className="flex flex-col gap-2 text-xs leading-5 text-destructive">
                    <span>{t('v4.studyScopeZero')}</span>
                    <Button
                      type="button"
                      size="sm"
                      variant="outline"
                      className="h-7 w-fit border-destructive/30 bg-background px-2.5 text-xs text-destructive hover:bg-destructive/10 hover:text-destructive"
                      disabled={saveScope.isPending}
                      onClick={clearFilters}
                    >
                      {t('v4.studyClearFilters')}
                    </Button>
                  </AlertDescription>
                </Alert>
              )}

              {hasQuickFilters && (
                <div className="mt-3 space-y-3">
                  {hasFilterActive && (
                    <p className="text-[11px] font-medium text-muted-foreground">{t('v4.studyActiveFilters')}</p>
                  )}
                  {levelOptions.length > 0 && (
                    <div className="flex flex-wrap items-center gap-1.5">
                      <ChoiceChip
                        active={quizLevels.length === 0}
                        disabled={saveScope.isPending}
                        onClick={() => handleToggleLevel('')}
                      >
                        {t('v4.studyAllGrades')}
                      </ChoiceChip>
                      {levelOptions.map(lvl => (
                        <ChoiceChip
                          key={lvl}
                          active={quizLevels.includes(lvl)}
                          disabled={saveScope.isPending}
                          onClick={() => handleToggleLevel(lvl)}
                        >
                          {lvl}
                        </ChoiceChip>
                      ))}
                    </div>
                  )}
                  {subjectOptions.length > 0 && (
                    <div className="flex flex-wrap items-center gap-1.5">
                      <ChoiceChip
                        active={quizSubjects.length === 0}
                        disabled={saveScope.isPending}
                        onClick={() => handleToggleSubject('')}
                      >
                        {t('v4.studyAllSubjects')}
                      </ChoiceChip>
                      {subjectOptions.map(sub => (
                        <ChoiceChip
                          key={sub}
                          active={quizSubjects.includes(sub)}
                          disabled={saveScope.isPending}
                          onClick={() => handleToggleSubject(sub)}
                        >
                          {sub}
                        </ChoiceChip>
                      ))}
                    </div>
                  )}
                </div>
              )}

              {(gradeMode || levelOptions.length > 0) && (
                <div id="setting-adv-scope" className="mt-3 scroll-mt-20 space-y-3 border-t border-border/60 pt-3">
                  <div className="flex items-center justify-between gap-3">
                    <span className="text-sm text-foreground">{t('rules.t074')}</span>
                    <Switch
                      aria-label={t('rules.t074')}
                      checked={gradeMode}
                      disabled={saveScope.isPending}
                      onCheckedChange={checked => {
                        setGradeModeOpen(checked);
                        if (!checked && hasGradeSubjects) saveScope.mutate({ gradeSubjects: {} });
                      }}
                    />
                  </div>
                  {gradeMode && (
                    <fieldset disabled={saveScope.isPending}>
                      <GradeSubjectsEditor
                        gradeSubjects={gradeSubjects}
                        quizLevels={quizLevels}
                        quizSubjects={quizSubjects}
                        scopeLevels={meta.levels || []}
                        scopeSubjects={meta.subjects || []}
                        onChange={next => saveScope.mutate({ gradeSubjects: next })}
                      />
                    </fieldset>
                  )}
                </div>
              )}
            </section>
            <div className="order-3 min-w-0 space-y-5"><BankAutomationPanel sessionId={sessionId} /></div>
          </>
        }
      />

      <BankEntryDialogs
        sessionId={sessionId}
        meta={meta}
        defaultBank={defaultNewBank}
        form={form}
        importing={importing}
        marketOpen={marketOpen}
        aiOpen={aiOpen}
        onCloseForm={() => setForm(null)}
        onImportingChange={setImporting}
        onMarketOpenChange={setMarketOpen}
        onAiOpenChange={setAiOpen}
      />
    </>
  );
}
