import { t } from '@/i18n';
import type { ReactNode } from 'react';
import { toast } from 'sonner';
import { Badge } from '@/components/ui/badge';
import { Button } from '@/components/ui/button';
import { Checkbox } from '@/components/ui/checkbox';
import { Field, FieldContent, FieldDescription, FieldGroup, FieldLabel, FieldSet, FieldTitle } from '@/components/ui/field';
import { Switch } from '@/components/ui/switch';
import type { Rules } from '@/schema';
import { Choice, FIELD_GROUP_CLASS, Panel } from './RulePrimitives';
import {
  QUESTION_ORDER_OPTIONS,
  questionOrderPatch,
  resolveQuestionOrderMode,
  type QuestionOrderMode,
} from './question-order';

type Props = {
  c: Rules;
  scopeSubjects: string[];
  scopeLevels: string[];
  scopeBanks: string[];
  gradeSubjectMode: boolean;
  setGradeSubjectMode: (value: boolean) => void;
  change: (key: any, value: any) => void;
  toggle: (key: any) => ReactNode;
};

export default function ScopeRulesTab({
  c,
  scopeSubjects,
  scopeLevels,
  scopeBanks,
  gradeSubjectMode,
  setGradeSubjectMode,
  change,
  toggle,
}: Props) {
  const inScope = (key: 'quizBanks' | 'quizSubjects' | 'quizLevels', value: string) => {
    const list: string[] = Array.isArray((c as any)[key]) ? (c as any)[key] : [];
    return list.length === 0 || list.includes(value);
  };
  const toggleScope = (
    key: 'quizBanks' | 'quizSubjects' | 'quizLevels',
    value: string,
    allItems: string[],
  ) => {
    const list: string[] = Array.isArray((c as any)[key]) ? (c as any)[key] : [];
    const current = list.length === 0 ? [...allItems] : list;
    let next: string[];
    if (current.includes(value)) {
      next = current.filter(v => v !== value);
      if (next.length === 0) {
        toast.message(t('rules.t066'));
        return;
      }
    } else {
      next = [...current, value];
    }
    const isAll = allItems.length > 0 && allItems.every(item => next.includes(item));
    change(key, isAll ? [] : next);
  };

  const gradeSubjects = (c.gradeSubjects || {}) as Record<string, string[]>;
  const gradeSubjectEntries = Object.entries(gradeSubjects);
  const allScopeLevels = Array.from(new Set([...scopeLevels, ...Object.keys(gradeSubjects)]));
  const gradeSubjectSummary = gradeSubjectEntries.length
    ? t('rules.gradeSubjectCount', {
        p1: gradeSubjectEntries.length,
        p2: gradeSubjectEntries
          .map(([g, subs]) => `${g} (${subs.length ? subs.join(', ') : t('common.t014')})`)
          .join(', '),
      })
    : t('rules.t067');

  const orderMode = resolveQuestionOrderMode(c);

  const applyOrderMode = (mode: QuestionOrderMode) => {
    const patch = questionOrderPatch(mode);
    change('wrongFirst', patch.wrongFirst);
    change('newFirst', patch.newFirst);
    change('coverageFirst', patch.coverageFirst);
  };

  const toggleGradeInMap = (level: string) => {
    const next = { ...gradeSubjects };
    if (level in next) delete next[level];
    else next[level] = [];
    change('gradeSubjects', next);
  };

  const toggleSubjectInGrade = (level: string, subject: string, allSubs: string[]) => {
    const raw = Array.isArray(gradeSubjects[level]) ? gradeSubjects[level] : [];
    const current = raw.length === 0 ? [...allSubs] : raw;
    let nextSubs: string[];
    if (current.includes(subject)) {
      nextSubs = current.filter(s => s !== subject);
      if (nextSubs.length === 0) {
        toast.message(t('rules.t068'));
        return;
      }
    } else {
      nextSubs = [...current, subject];
    }
    const isAll = allSubs.length > 0 && allSubs.every(item => nextSubs.includes(item));
    change('gradeSubjects', { ...gradeSubjects, [level]: isAll ? [] : nextSubs });
  };

  const importFromFlatScope = () => {
    const targetLevels = (c.quizLevels?.length ? c.quizLevels : scopeLevels).filter(Boolean);
    if (!targetLevels.length) {
      toast.error(t('rules.t069'));
      return;
    }
    const targetSubjects = (c.quizSubjects || []).filter(Boolean);
    const next: Record<string, string[]> = {};
    targetLevels.forEach(lvl => {
      next[lvl] = [...targetSubjects];
    });
    change('gradeSubjects', next);
    toast.success(t('rules.t070', { p1: targetLevels.length }));
  };

  return (
    <Panel title={t('rules.t071')}>
      <FieldSet className="gap-0">
        <FieldGroup className={FIELD_GROUP_CLASS}>
          <Field orientation="horizontal" className="items-center justify-between py-3.5">
            <FieldContent>
              <FieldTitle>{t('rules.t072')}</FieldTitle>
            </FieldContent>
            <Choice
              label={t('rules.t072')}
              value={orderMode}
              onChange={v => applyOrderMode(v as QuestionOrderMode)}
              options={QUESTION_ORDER_OPTIONS.map(item => [item.value, t(item.label)])}
            />
          </Field>
          <Field orientation="horizontal" className="items-center justify-between py-3.5">
            <FieldContent>
              <FieldTitle>{t('rules.t051')}</FieldTitle>
            </FieldContent>
            {toggle('childSelectLevel')}
          </Field>
          <Field orientation="responsive" className="py-3.5">
            <FieldContent>
              <FieldTitle>{t('bank.t211')}</FieldTitle>
            </FieldContent>
            <div className="flex min-w-0 flex-wrap gap-2">
              {scopeBanks.length ? (
                scopeBanks.map(v => (
                  <FieldLabel
                    key={v}
                    className="cursor-pointer rounded-lg border border-border/70 px-3 py-2 font-normal transition-colors hover:bg-muted/40 has-data-[state=checked]:border-primary/40 has-data-[state=checked]:bg-primary/5"
                  >
                    <Checkbox
                      checked={inScope('quizBanks', v)}
                      onCheckedChange={() => toggleScope('quizBanks', v, scopeBanks)}
                    />
                    <span>{v}</span>
                  </FieldLabel>
                ))
              ) : (
                <FieldDescription className="text-xs">{t('rules.t073')}</FieldDescription>
              )}
            </div>
          </Field>
          <Field orientation="horizontal" className="items-center justify-between py-3.5">
            <FieldContent>
              <FieldTitle>{t('rules.t074')}</FieldTitle>
            </FieldContent>
            <Switch
              aria-label={t('rules.t074')}
              className="w-8! shrink-0"
              checked={gradeSubjectMode}
              onCheckedChange={checked => {
                setGradeSubjectMode(checked);
                if (!checked && Object.keys(gradeSubjects).length > 0) {
                  change('gradeSubjects', {});
                }
              }}
            />
          </Field>
          {gradeSubjectMode ? (
            <Field className="py-3.5">
              <div className="space-y-3">
                <div className="flex flex-wrap items-center justify-between gap-2 rounded-lg border border-border/70 bg-muted/35 px-3 py-2">
                  <p className="min-w-0 flex-1 text-xs leading-5 text-muted-foreground">{gradeSubjectSummary}</p>
                  {(scopeLevels.length > 0 || (c.quizLevels?.length || 0) > 0) && (
                    <Button
                      type="button"
                      size="sm"
                      variant="outline"
                      className="h-7 px-2 text-xs"
                      onClick={importFromFlatScope}
                    >{t('rules.t075')}</Button>
                  )}
                </div>
                {allScopeLevels.length ? (
                  <div className="space-y-2">
                    {allScopeLevels.map(lvl => {
                      const enabled = lvl in gradeSubjects;
                      const chosenSubs = Array.isArray(gradeSubjects[lvl]) ? gradeSubjects[lvl] : [];
                      const levelSubjects = Array.from(new Set([...scopeSubjects, ...chosenSubs]));
                      return (
                        <div
                          key={lvl}
                          className={`rounded-lg border p-3 transition-colors ${
                            enabled ? 'border-primary/40 bg-primary/[0.03]' : 'border-border/70 bg-background'
                          }`}
                        >
                          <div className="flex flex-wrap items-center justify-between gap-2">
                            <FieldLabel className="cursor-pointer font-medium">
                              <Checkbox checked={enabled} onCheckedChange={() => toggleGradeInMap(lvl)} />
                              <span>{lvl}</span>
                            </FieldLabel>
                            {enabled && (
                              <Badge variant="secondary" className="text-[11px] font-normal">
                                {chosenSubs.length ? t('rules.t076', { p1: chosenSubs.length }) : t('common.t014')}
                              </Badge>
                            )}
                          </div>
                          {enabled && (
                            <div className="mt-2.5 border-t border-border/50 pt-2.5">
                              {levelSubjects.length ? (
                                <div className="flex flex-wrap gap-2">
                                  {levelSubjects.map(sub => (
                                    <FieldLabel
                                      key={sub}
                                      className="cursor-pointer rounded-md border border-border/70 bg-background px-2.5 py-1.5 text-xs font-normal transition-colors hover:bg-muted/40 has-data-[state=checked]:border-primary/40 has-data-[state=checked]:bg-primary/10"
                                    >
                                      <Checkbox
                                        checked={chosenSubs.length === 0 || chosenSubs.includes(sub)}
                                        onCheckedChange={() => toggleSubjectInGrade(lvl, sub, levelSubjects)}
                                      />
                                      <span>{sub}</span>
                                    </FieldLabel>
                                  ))}
                                </div>
                              ) : (
                                <p className="text-xs text-muted-foreground">{t('rules.t077')}</p>
                              )}
                            </div>
                          )}
                        </div>
                      );
                    })}
                  </div>
                ) : (
                  <FieldDescription className="text-xs">{t('rules.t078')}</FieldDescription>
                )}
              </div>
            </Field>
          ) : (
            <>
              <Field orientation="responsive" className="py-3.5">
                <FieldContent>
                  <FieldTitle>{t('bank.t046')}</FieldTitle>
                </FieldContent>
                <div className="flex min-w-0 flex-wrap gap-2">
                  {scopeSubjects.length ? (
                    scopeSubjects.map(v => (
                      <FieldLabel
                        key={v}
                        className="cursor-pointer rounded-lg border border-border/70 px-3 py-2 font-normal transition-colors hover:bg-muted/40 has-data-[state=checked]:border-primary/40 has-data-[state=checked]:bg-primary/5"
                      >
                        <Checkbox
                          checked={inScope('quizSubjects', v)}
                          onCheckedChange={() => toggleScope('quizSubjects', v, scopeSubjects)}
                        />
                        <span>{v}</span>
                      </FieldLabel>
                    ))
                  ) : (
                    <FieldDescription className="text-xs">{t('rules.t077')}</FieldDescription>
                  )}
                </div>
              </Field>
              <Field orientation="responsive" className="py-3.5">
                <FieldContent>
                  <FieldTitle>{t('bank.t048')}</FieldTitle>
                </FieldContent>
                <div className="flex min-w-0 flex-wrap gap-2">
                  {scopeLevels.length ? (
                    scopeLevels.map(v => (
                      <FieldLabel
                        key={v}
                        className="cursor-pointer rounded-lg border border-border/70 px-3 py-2 font-normal transition-colors hover:bg-muted/40 has-data-[state=checked]:border-primary/40 has-data-[state=checked]:bg-primary/5"
                      >
                        <Checkbox
                          checked={inScope('quizLevels', v)}
                          onCheckedChange={() => toggleScope('quizLevels', v, scopeLevels)}
                        />
                        <span>{v}</span>
                      </FieldLabel>
                    ))
                  ) : (
                    <FieldDescription className="text-xs">{t('rules.t078')}</FieldDescription>
                  )}
                </div>
              </Field>
            </>
          )}
        </FieldGroup>
      </FieldSet>
    </Panel>
  );
}
