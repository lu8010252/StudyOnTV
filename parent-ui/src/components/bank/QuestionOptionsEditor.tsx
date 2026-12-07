import { t } from '@/i18n';
import { useRef } from 'react';
import { Check, ImagePlus, Plus, X } from 'lucide-react';
import { resolveMediaUrl } from '@/api';
import { Button } from '@/components/ui/button';
import { Field as UiField, FieldDescription, FieldGroup } from '@/components/ui/field';
import { Input } from '@/components/ui/input';
import { browserFileDropAvailable, singleFileDrop } from '@/file-drop';
import { Field } from './shared';

type Props = {
  type: string;
  opts: string[];
  optionImages: string[];
  correct: number[];
  uploading: boolean;
  onChangeField: (key: string, value: any) => void;
  onSetOptionImage: (index: number, file: File) => void;
  onClearOptionImage: (index: number) => void;
};

export default function QuestionOptionsEditor({
  type,
  opts,
  optionImages,
  correct,
  uploading,
  onChangeField,
  onSetOptionImage,
  onClearOptionImage,
}: Props) {
  const optFileRef = useRef<HTMLInputElement>(null);
  const optTargetRef = useRef<number>(0);
  const canDrop = type !== 'boolean' && browserFileDropAvailable();

  return (
    <Field label={t('bank.t320')}>
      <FieldDescription>
        {type === 'multiple'
          ? t('bank.t321')
          : t('bank.t322')}
        {canDrop && <span className="hidden can-hover:inline">{t('bank.t323')}</span>}
      </FieldDescription>
      <input
        ref={optFileRef}
        type="file"
        accept="image/*"
        tabIndex={-1}
        className="sr-only"
        onChange={e => {
          const file = e.target.files?.[0];
          if (file) onSetOptionImage(optTargetRef.current, file);
          if (optFileRef.current) optFileRef.current.value = '';
        }}
      />
      <FieldGroup className="gap-2">
        {(type === 'boolean' ? [t('bank.t156'), t('bank.t157')] : opts).map((o: string, i: number) => {
          const on = correct.includes(i);
          const optImg = type === 'boolean' ? '' : (optionImages[i] || '');
          return (
            <div
              key={i}
              className="space-y-1.5 rounded-md data-[file-drag]:bg-accent"
              {...(canDrop ? singleFileDrop(file => onSetOptionImage(i, file), uploading) : {})}
            >
              <UiField orientation="horizontal" className="gap-2">
                <Button
                  type="button"
                  size="icon"
                  variant={on ? 'default' : 'outline'}
                  className="shrink-0 rounded-full text-xs font-semibold"
                  aria-label={t('bank.t324', { p1: String.fromCharCode(65 + i) })}
                  aria-pressed={on}
                  onClick={() =>
                    onChangeField(
                      'correct',
                      type === 'multiple'
                        ? on
                          ? correct.filter(x => x !== i)
                          : [...correct, i]
                        : [i],
                    )
                  }
                >
                  {on ? <Check /> : String.fromCharCode(65 + i)}
                </Button>
                {type === 'boolean' ? (
                  <FieldDescription className="text-foreground">{o}</FieldDescription>
                ) : (
                  <>
                    <Input
                      aria-label={t('bank.t325', { p1: String.fromCharCode(65 + i) })}
                      value={o}
                      placeholder={t('bank.t326', { p1: String.fromCharCode(65 + i) })}
                      onChange={e =>
                        onChangeField(
                          'opts',
                          opts.map((x, j) => (j === i ? e.target.value : x)),
                        )
                      }
                      onPaste={e => {
                        for (const item of Array.from(e.clipboardData?.items || [])) {
                          if (item.kind === 'file' && item.type.startsWith('image/')) {
                            const file = item.getAsFile();
                            if (file) {
                              e.preventDefault();
                              onSetOptionImage(i, file);
                              return;
                            }
                          }
                        }
                      }}
                    />
                    <Button
                      type="button"
                      size="icon"
                      variant="ghost"
                      title={t('bank.t327', { p1: String.fromCharCode(65 + i) })}
                      aria-label={t('bank.t327', { p1: String.fromCharCode(65 + i) })}
                      disabled={uploading}
                      onClick={() => {
                        optTargetRef.current = i;
                        optFileRef.current?.click();
                      }}
                    >
                      <ImagePlus className="size-4" />
                    </Button>
                    {opts.length > 2 && (
                      <Button
                        type="button"
                        size="icon"
                        variant="ghost"
                        aria-label={t('bank.t328')}
                        onClick={() => {
                          onChangeField('opts', opts.filter((_, j) => j !== i));
                          onChangeField('optionImages', optionImages.filter((_, j) => j !== i));
                          onChangeField(
                            'correct',
                            correct.filter(x => x !== i).map(x => (x > i ? x - 1 : x)),
                          );
                        }}
                      >
                        <X />
                      </Button>
                    )}
                  </>
                )}
              </UiField>
              {optImg && (
                <div className="ms-11 flex items-center gap-2">
                  <img
                    src={resolveMediaUrl(optImg)}
                    alt={t('bank.t158', { p1: String.fromCharCode(65 + i) })}
                    className="h-16 rounded border bg-muted/20 object-contain p-0.5"
                  />
                  <Button
                    type="button"
                    size="sm"
                    variant="ghost"
                    className="h-7 px-2 text-xs text-muted-foreground hover:text-destructive"
                    onClick={() => onClearOptionImage(i)}
                  >
                    <X className="size-3.5" />{t('bank.t329')}</Button>
                </div>
              )}
            </div>
          );
        })}
      </FieldGroup>
      {type !== 'boolean' && opts.length < 8 && (
        <Button
          type="button"
          variant="outline"
          size="sm"
          onClick={() => {
            onChangeField('opts', [...opts, '']);
            onChangeField('optionImages', [...optionImages, '']);
          }}
        >
          <Plus />{t('bank.t330')}</Button>
      )}
    </Field>
  );
}
