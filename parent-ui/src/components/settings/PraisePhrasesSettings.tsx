import { t, useI18n } from '@/i18n';
import { useEffect, useRef, useState } from 'react';
import { useMutation, useQueryClient } from '@tanstack/react-query';
import { toast } from 'sonner';
import { api } from '@/api';
import { useSaveOnLeave } from '@/hooks/use-save-on-leave';
import { Button } from '@/components/ui/button';
import { Field, FieldError, FieldLabel } from '@/components/ui/field';
import { SaveStatus, type SaveState } from '@/components/ui/save-status';
import { Textarea } from '@/components/ui/textarea';
import { ListFold } from '@/components/ui/list';

const LEGACY_ZH_PRAISE = ['太棒了！', '答对啦！', '完全正确！', '真厉害！', '好样的，继续保持！', '漂亮！你越来越熟练了'];
const LEGACY_ZH_ENCOURAGE = ['没关系，记住正确答案就好', '差一点点，下一题加油！', '错误也是学习的一部分', '别灰心，再接再厉！'];

const lines = (v: string) => v.split('\n').map(s => s.trim()).filter(Boolean);
const sameList = (a: string[], b: string[]) => a.length === b.length && a.every((v, i) => v === b[i]);
const phraseError = (items: string[]) => {
  const long = items.findIndex(s => s.length > 40);
  if (long >= 0) return t('feedback.t001', { p1: long + 1 });
  return items.length > 30 ? t('feedback.t002') : '';
};

/** 答对与答错后显示给孩子的鼓励语，停止输入 0.7 秒后自动保存。 */
export default function PraisePhrasesSettings({ state, sessionId }: { state: any; sessionId: number }) {
  const { locale, t } = useI18n();
  const client = useQueryClient();
  const config = state?.config;
  const defaultPraise = () => [t('feedback.praise1'), t('feedback.praise2'), t('feedback.praise3'), t('feedback.praise4'), t('feedback.praise5'), t('feedback.praise6')];
  const defaultEncourage = () => [t('feedback.encourage1'), t('feedback.encourage2'), t('feedback.encourage3'), t('feedback.encourage4')];
  const isDefaultPraise = (list?: string[]) => !list || list.length === 0 || sameList(list, LEGACY_ZH_PRAISE) || sameList(list, defaultPraise());
  const isDefaultEncourage = (list?: string[]) => !list || list.length === 0 || sameList(list, LEGACY_ZH_ENCOURAGE) || sameList(list, defaultEncourage());

  const [praise, setPraise] = useState('');
  const [encourage, setEncourage] = useState('');
  const [dirty, setDirty] = useState(false);
  const [saved, setSaved] = useState(false);
  const [saveError, setSaveError] = useState('');
  const [failedSignature, setFailedSignature] = useState('');
  const praiseItems = lines(praise), encourageItems = lines(encourage);
  const praiseError = phraseError(praiseItems), encourageError = phraseError(encourageItems);
  const valid = !praiseError && !encourageError;
  const payload = {
    praisePhrases: isDefaultPraise(praiseItems) ? [] : praiseItems,
    encouragePhrases: isDefaultEncourage(encourageItems) ? [] : encourageItems,
  };
  const signature = JSON.stringify(payload);
  const latestSignature = useRef(signature);
  latestSignature.current = signature;

  useEffect(() => {
    if (config && !dirty) {
      const rawPraise: string[] = Array.isArray(config.praisePhrases) ? config.praisePhrases : [];
      const rawEncourage: string[] = Array.isArray(config.encouragePhrases) ? config.encouragePhrases : [];
      setPraise((isDefaultPraise(rawPraise) ? defaultPraise() : rawPraise).join('\n'));
      setEncourage((isDefaultEncourage(rawEncourage) ? defaultEncourage() : rawEncourage).join('\n'));
    }
  }, [config, locale, dirty]);

  const save = useMutation({
    mutationFn: (body: typeof payload) => api('/api/config', 'PUT', body),
    onMutate: () => setSaveError(''),
    onSuccess: (r: any, body) => {
      // 先换成设备返回的配置再解除编辑态，否则刷新回来之前输入框会闪回旧文字
      client.setQueryData(['state', sessionId], (old: any) => (old && r?.config ? { ...old, config: r.config } : old));
      if (latestSignature.current === JSON.stringify(body)) {
        setDirty(false);
        setSaved(true);
        setFailedSignature('');
      }
      client.invalidateQueries({ queryKey: ['state', sessionId] });
    },
    onError: (e: any, body) => {
      setSaveError(e.message || t('common.t008'));
      setFailedSignature(JSON.stringify(body));
    },
  });
  useEffect(() => {
    if (!dirty || !valid || save.isPending || failedSignature === signature) return;
    const timer = window.setTimeout(() => save.mutate(payload), 700);
    return () => window.clearTimeout(timer);
  }, [dirty, valid, save.isPending, failedSignature, signature]);

  const saving = save.isPending && JSON.stringify(save.variables) === signature;
  useSaveOnLeave(
    dirty && valid && !saving && failedSignature !== signature
      && (() => void save.mutateAsync(payload).catch(e => toast.error(e.message || t('common.t008')))),
    { sessionId, id: state?.activeChild ?? state?.child?.id ?? '' },
  );

  const change = (setter: (value: string) => void, value: string) => {
    setDirty(true);
    setSaved(false);
    setSaveError('');
    setter(value);
  };
  const restoreDefaults = () => {
    setDirty(true);
    setSaved(false);
    setSaveError('');
    setPraise(defaultPraise().join('\n'));
    setEncourage(defaultEncourage().join('\n'));
  };
  const saveState: SaveState = save.isPending ? 'saving' : saveError ? 'error' : dirty ? (valid ? 'pending' : 'error') : saved ? 'saved' : 'idle';

  return (
    <>
      <ListFold id="setting-phrases" title={`${t('feedback.t013')} / ${t('feedback.t014')}`}>
        <div>
        <div className="grid gap-4 sm:grid-cols-2">
          <Field data-invalid={!!praiseError}>
            <FieldLabel htmlFor="feedback-praise" className="font-normal">{t('feedback.t013')}</FieldLabel>
            <Textarea id="feedback-praise" aria-invalid={!!praiseError} className="min-h-24 resize-y" rows={4} value={praise} onChange={e => change(setPraise, e.target.value)} />
            <FieldError>{praiseError}</FieldError>
          </Field>
          <Field data-invalid={!!encourageError}>
            <FieldLabel htmlFor="feedback-encourage" className="font-normal">{t('feedback.t014')}</FieldLabel>
            <Textarea id="feedback-encourage" aria-invalid={!!encourageError} className="min-h-24 resize-y" rows={4} value={encourage} onChange={e => change(setEncourage, e.target.value)} />
            <FieldError>{encourageError}</FieldError>
          </Field>
        </div>
        <div className="flex items-center justify-between pt-4">
          <SaveStatus state={saveState} />
          <Button type="button" variant="ghost" size="sm" onClick={restoreDefaults}>{t('feedback.t015')}</Button>
        </div>
        </div>
      </ListFold>
    </>
  );
}
