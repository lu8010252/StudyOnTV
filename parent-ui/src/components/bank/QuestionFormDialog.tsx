import { t } from '@/i18n';
import { useRef, useState } from 'react';
import { useMutation, useQueryClient } from '@tanstack/react-query';
import { toast } from 'sonner';
import { Button } from '@/components/ui/button';
import { Dialog, DialogContent, DialogFooter, DialogHeader, DialogTitle } from '@/components/ui/dialog';
import { Field as UiField, FieldDescription, FieldGroup } from '@/components/ui/field';
import { Input } from '@/components/ui/input';
import { Select, SelectContent, SelectItem, SelectTrigger, SelectValue } from '@/components/ui/select';
import { Textarea } from '@/components/ui/textarea';
import { api } from '@/api';
import { ChoiceSelect, Field, labels, questionImages } from './shared';
import { compressImageFile } from './question-image';
import QuestionImageField from './QuestionImageField';
import QuestionOptionsEditor from './QuestionOptionsEditor';
import RichStemEditor from './RichStemEditor';
import type { BankMeta } from './QuestionFilters';

const MAX_IMAGES = 4;
/** 题库下拉里「新建题库」的哨兵值，不会被当成真实题库名保存 */
const NEW_BANK = '__new_bank__';

/** 新增 / 编辑题目。支持富文本格式、公式与本地图片上传 / 剪贴板截图粘贴。 */
export default function QuestionFormDialog({ initial, meta, onClose, onSaved }: {
  initial: any;
  meta: BankMeta;
  onClose: () => void;
  onSaved: (message: string) => void;
}) {
  const client = useQueryClient();
  const [form, setForm] = useState<any>(() => ({
    ...initial,
    images: questionImages(initial),
    optionImages: Array.isArray(initial.optionImages)
      ? initial.optionImages
      : (initial.opts || []).map(() => ''),
  }));
  const [uploading, setUploading] = useState(false);
  // 题库名默认从已有题库里选；只有主动点「新建题库…」才切成手输
  const [manualBank, setManualBank] = useState(false);
  const fileRef = useRef<HTMLInputElement>(null);
  const bankOptions = Array.from(new Set([...(meta.banks || []), form.bank].filter(Boolean))) as string[];

  const save = useMutation({
    mutationFn: (body: any) => api('/api/questions', 'POST', body),
    onSuccess: () => {
      client.invalidateQueries({ queryKey: ['bank'] });
      client.invalidateQueries({ queryKey: ['bank-meta'] });
      onSaved(t('bank.t185'));
    },
    onError: (e: any) => toast.error(e.message),
  });

  function field(key: string, value: any) {
    setForm((f: any) => ({ ...f, [key]: value }));
  }

  async function addImageFiles(files: File[]) {
    const current: string[] = form.images || [];
    const room = MAX_IMAGES - current.length;
    if (room <= 0) {
      toast.info(t('bank.t186', { p1: MAX_IMAGES }));
      return;
    }
    if (files.length > room) {
      toast.info(t('bank.t187', { p1: MAX_IMAGES, p2: room }));
    }
    const batch = files.slice(0, room);
    setUploading(true);
    try {
      const added: string[] = [];
      for (const file of batch) {
        added.push(await compressImageFile(file));
      }
      setForm((f: any) => {
        const next = [...(f.images || []), ...added].slice(0, MAX_IMAGES);
        return { ...f, images: next, image: next[0] || '' };
      });
      toast.success(t('bank.t188', { p1: added.length }));
    } catch (e: any) {
      toast.error(e?.message || t('bank.t189'));
    } finally {
      setUploading(false);
      if (fileRef.current) fileRef.current.value = '';
    }
  }

  function addImageUrl(url: string) {
    setForm((f: any) => {
      const next = [...(f.images || []), url];
      return { ...f, images: next, image: next[0] || '' };
    });
  }

  function removeImage(index: number) {
    setForm((f: any) => {
      const next = (f.images || []).filter((_: string, i: number) => i !== index);
      return { ...f, images: next, image: next[0] || '' };
    });
  }

  async function setOptionImage(index: number, file: File) {
    setUploading(true);
    try {
      const dataUrl = await compressImageFile(file);
      setForm((f: any) => {
        const next = (f.opts || []).map((_: any, i: number) => (f.optionImages || [])[i] || '');
        next[index] = dataUrl;
        return { ...f, optionImages: next };
      });
      toast.success(t('bank.t190', { p1: String.fromCharCode(65 + index) }));
    } catch (e: any) {
      toast.error(e?.message || t('bank.t191'));
    } finally {
      setUploading(false);
    }
  }

  function clearOptionImage(index: number) {
    setForm((f: any) => {
      const next = [...(f.optionImages || [])];
      next[index] = '';
      return { ...f, optionImages: next };
    });
  }

  function submit() {
    const f = form;
    const images: string[] = (f.images || []).filter(Boolean);
    const listenText = String(f.listen || '').trim();
    const q: any = {
      q: f.q.trim() || (listenText ? t('bank.listenDefaultStem') : ''),
      type: f.type,
      difficulty: Number(f.difficulty),
      tip: f.tip,
      subject: f.subject.trim(),
      level: f.level.trim(),
      bank: f.bank.trim() || '默认题库',
      image: images[0] || '',
      images,
      audio: f.audio.trim(),
      listen: listenText,
      language: f.language,
    };
    if (f.enabled === false) q.enabled = false;
    if (!q.q) return toast.error(t('bank.t192'));
    if (q.listen && q.audio) return toast.error(t('bank.t193'));
    if (q.listen.length > 1000) return toast.error(t('bank.t194'));
    if (q.listen) {
      q.listenTimes = Math.min(5, Math.max(1, Number(f.listenTimes) || 5));
      q.listenRequired = !!f.listenRequired;
      const listenRate = Number(f.listenRate);
      if (listenRate >= 0.7 && listenRate <= 1.5) q.listenRate = listenRate;
    }
    if (f.id) q.id = f.id;
    if (f.type === 'subjective') {
      q.modelAnswer = f.modelAnswer;
      q.rubric = f.rubric;
    } else if (f.type === 'text') {
      q.answers = f.accepted.split('\n').map((s: string) => s.trim()).filter(Boolean);
      if (!q.answers.length) return toast.error(t('bank.t195'));
    } else {
      q.a = f.type === 'boolean' ? [t('bank.t156'), t('bank.t157')] : f.opts.map((o: string) => o.trim());
      const optImgs: string[] = f.type === 'boolean' ? [] : q.a.map((_: string, i: number) => String((f.optionImages || [])[i] || '').trim());
      if (f.type !== 'boolean' && q.a.some((o: string, i: number) => !o && !optImgs[i])) {
        return toast.error(t('bank.t196'));
      }
      if (q.a.length < 2) return toast.error(t('bank.t197'));
      if (optImgs.some(Boolean)) q.optionImages = optImgs;
      const correct = f.correct.filter((i: number) => i < q.a.length);
      if (!correct.length) return toast.error(t('bank.t198'));
      if (f.type === 'multiple') q.correctIndices = [...correct].sort((a, b) => a - b);
      else q.k = correct[0];
    }
    save.mutate(q);
  }

  const images: string[] = form.images || [];

  return (
    <Dialog open onOpenChange={open => { if (!open) onClose(); }}>
      <DialogContent className="grid max-h-[90dvh] w-[calc(100%-1.5rem)] grid-rows-[auto_minmax(0,1fr)_auto] gap-0 overflow-hidden p-0 sm:max-w-2xl">
        <DialogHeader className="border-b px-5 py-4">
          <DialogTitle>{form.id ? t('bank.t199') : t('bank.t200')}</DialogTitle>

        </DialogHeader>
        <div className="min-h-0 overflow-y-auto px-5 py-4">
          <FieldGroup className="gap-4">
            <Field label={t('bank.t055')}>
              <ChoiceSelect
                label={t('bank.t055')}
                value={form.type}
                onChange={v => {
                  field('type', v);
                  if (v !== 'multiple') field('correct', [form.correct[0] ?? 0]);
                }}
                options={Object.entries(labels)}
              />
            </Field>

            <UiField>
              <div className="flex items-center justify-between">
                <label className="text-sm font-medium">{t('bank.t202')}</label>
                <span className="text-xs text-muted-foreground">{t('bank.t203')}</span>
              </div>
              <RichStemEditor
                value={form.q}
                onChange={v => field('q', v)}
                placeholder={t('bank.t204')}
                rows={4}
                images={images}
                canAddImage={images.length < MAX_IMAGES && !uploading}
                onPickImages={() => fileRef.current?.click()}
                onPasteImages={files => void addImageFiles(files)}
              />
            </UiField>

            <QuestionImageField
              images={images}
              maxImages={MAX_IMAGES}
              uploading={uploading}
              fileRef={fileRef}
              onAddFiles={files => void addImageFiles(files)}
              onAddUrl={addImageUrl}
              onRemove={removeImage}
            />

            {['single', 'multiple', 'boolean'].includes(form.type) && (
              <QuestionOptionsEditor
                type={form.type}
                opts={form.opts}
                optionImages={form.optionImages || []}
                correct={form.correct}
                uploading={uploading}
                onChangeField={field}
                onSetOptionImage={(i, file) => void setOptionImage(i, file)}
                onClearOptionImage={clearOptionImage}
              />
            )}

            {form.type === 'text' && (
              <Field label={t('bank.t205')}>
                <Textarea rows={3} value={form.accepted} onChange={e => field('accepted', e.target.value)} />
              </Field>
            )}
            {form.type === 'subjective' && (
              <>
                <Field label={t('common.t015')}>
                  <Textarea rows={3} value={form.modelAnswer} onChange={e => field('modelAnswer', e.target.value)} />
                </Field>
                <Field label={t('bank.t161')}>
                  <Textarea rows={2} value={form.rubric} onChange={e => field('rubric', e.target.value)} />
                </Field>
              </>
            )}

            <FieldGroup className="grid grid-cols-1 gap-4 sm:grid-cols-2">
              <Field label={t('bank.t046')}>
                <Input list="bank-subjects" value={form.subject} onChange={e => field('subject', e.target.value)} placeholder={t('bank.t206')} />
                <datalist id="bank-subjects">{meta.subjects.map(v => <option key={v} value={v} />)}</datalist>
              </Field>
              <Field label={t('bank.t048')}>
                <Input list="bank-levels" value={form.level} onChange={e => field('level', e.target.value)} placeholder={t('bank.t207')} />
                <datalist id="bank-levels">{meta.levels.map(v => <option key={v} value={v} />)}</datalist>
              </Field>
            </FieldGroup>

            <FieldGroup className="grid grid-cols-1 gap-4 sm:grid-cols-2">
              <Field label={t('bank.t208')}>
                {manualBank ? (
                  <div className="flex items-center gap-2">
                    <Input
                      value={form.bank}
                      onChange={e => field('bank', e.target.value)}
                      placeholder={t('bank.t209')}
                      autoFocus
                    />
                    <Button
                      type="button"
                      size="sm"
                      variant="ghost"
                      className="shrink-0"
                      onClick={() => {
                        setManualBank(false);
                        if (!String(form.bank || '').trim()) field('bank', meta.banks[0] || '默认题库');
                      }}
                    >{t('bank.t210')}</Button>
                  </div>
                ) : (
                  /* 用下拉而不是 datalist：datalist 会按当前值过滤，预填「默认题库」时其它题库会被藏起来 */
                  <Select
                    value={form.bank || undefined}
                    onValueChange={value => {
                      if (value === NEW_BANK) {
                        setManualBank(true);
                        field('bank', '');
                        return;
                      }
                      field('bank', value);
                    }}
                  >
                    <SelectTrigger className="w-full" aria-label={t('bank.t208')}>
                      <SelectValue placeholder={t('bank.t211')} />
                    </SelectTrigger>
                    <SelectContent>
                      {bankOptions.map(bank => (
                        <SelectItem key={bank} value={bank}>
                          {bank}
                        </SelectItem>
                      ))}
                      <SelectItem value={NEW_BANK}>{t('bank.t212')}</SelectItem>
                    </SelectContent>
                  </Select>
                )}
              </Field>
              <Field label={t('bank.t213')}>
                <Input value={form.audio} onChange={e => field('audio', e.target.value)} placeholder="https://" />
              </Field>
            </FieldGroup>

            {/* 听力题：这段文字只交给朗读，屏幕上不显示，所以听力和文字可以脱钩，不需要音频文件 */}
            <FieldGroup className="gap-4 rounded-lg border p-4">
              <Field label={t('bank.t214')}>
                <Textarea
                  rows={2}
                  value={form.listen || ''}
                  onChange={e => field('listen', e.target.value)}
                  placeholder={t('bank.t215')}
                />
              </Field>
              <FieldDescription>{t('bank.t216')}</FieldDescription>
              {form.listen ? (
                <FieldGroup className="grid grid-cols-1 gap-4 sm:grid-cols-3">
                  <Field label={t('bank.t217')}>
                    <ChoiceSelect
                      label={t('bank.t217')}
                      value={String(form.listenTimes || '5')}
                      onChange={v => field('listenTimes', v)}
                      options={[['1', t('bank.t218')], ['2', t('bank.t219')], ['3', t('bank.t220')], ['4', t('bank.t221')], ['5', t('bank.t222')]]}
                    />
                  </Field>
                  <Field label={t('bank.t223')}>
                    <ChoiceSelect
                      label={t('bank.t223')}
                      value={form.listenRequired ? 'yes' : 'no'}
                      onChange={v => field('listenRequired', v === 'yes')}
                      options={[['no', t('bank.t224')], ['yes', t('bank.t225')]]}
                    />
                  </Field>
                  <Field label={t('bank.t226')}>
                    <ChoiceSelect
                      label={t('bank.t226')}
                      value={String(form.listenRate ?? '') || 'default'}
                      onChange={v => field('listenRate', v === 'default' ? '' : v)}
                      options={[['default', t('bank.t227')], ['0.8', t('bank.t228')], ['0.9', '0.9×'], ['1', t('bank.t229')], ['1.1', '1.1×'], ['1.2', t('bank.t230')]]}
                    />
                  </Field>
                </FieldGroup>
              ) : null}
            </FieldGroup>

            <FieldGroup className="grid grid-cols-1 gap-4 sm:grid-cols-2">
              <Field label={t('bank.t231')}>
                <ChoiceSelect
                  label={t('bank.t231')}
                  value={form.language || 'system'}
                  onChange={v => field('language', v === 'system' ? '' : v)}
                  options={[['zh-CN', t('bank.t232')], ['zh-HK', t('bank.t233')], ['en-US', t('bank.t235')], ['en-GB', t('bank.t236')], ['system', t('bank.t237')]]}
                />
              </Field>
              <Field label={t('bank.t238')}>
                <ChoiceSelect
                  label={t('bank.t238')}
                  value={String(form.difficulty)}
                  onChange={v => field('difficulty', Number(v))}
                  options={[1, 2, 3, 4, 5].map(s => [String(s), '★'.repeat(s)])}
                />
              </Field>
            </FieldGroup>

            <UiField>
              <label className="text-sm font-medium">{t('bank.t239')}</label>
              <RichStemEditor
                value={form.tip}
                onChange={v => field('tip', v)}
                placeholder={t('bank.t240')}
                rows={2}
              />
            </UiField>
          </FieldGroup>
        </div>
        <DialogFooter className="border-t px-5 py-3">
          <Button variant="outline" onClick={onClose}>{t('common.t001')}</Button>
          <Button disabled={save.isPending || uploading} onClick={submit}>
            {save.isPending ? t('common.t002') : t('bank.t241')}
          </Button>
        </DialogFooter>
      </DialogContent>
    </Dialog>
  );
}
