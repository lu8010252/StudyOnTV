import { Globe } from 'lucide-react';
import {
  Select,
  SelectContent,
  SelectItem,
  SelectTrigger,
  SelectValue,
} from '@/components/ui/select';
import {
  LANGUAGE_OPTIONS,
  SYSTEM_LANGUAGE,
  type LanguageSetting,
  useI18n,
} from '@/i18n';

export function LanguageSelect({
  value,
  onChange,
  disabled,
  compact = false,
}: {
  value?: LanguageSetting;
  onChange?: (next: LanguageSetting) => void;
  disabled?: boolean;
  compact?: boolean;
}) {
  const { setting, setLanguage, t } = useI18n();
  const current = value ?? setting;

  function handleChange(next: string) {
    const clean = next as LanguageSetting;
    if (onChange) onChange(clean);
    else setLanguage(clean);
  }

  return (
    <Select value={current} onValueChange={handleChange} disabled={disabled}>
      <SelectTrigger
        size="sm"
        aria-label={t('settings.language.label')}
        className={compact ? 'h-8 w-auto gap-1.5 rounded-full px-2.5 text-xs' : 'w-44'}
      >
        {/* 登录页没有文字说明，看不懂当前语言的人靠地球图标找到它；设置里已有标题，不再重复 */}
        {compact && <Globe className="size-3.5 shrink-0 text-muted-foreground" />}
        <SelectValue />
      </SelectTrigger>
      <SelectContent align="end">
        <SelectItem value={SYSTEM_LANGUAGE}>{t('settings.language.system')}</SelectItem>
        {LANGUAGE_OPTIONS.map((opt) => (
          <SelectItem key={opt.code} value={opt.code}>
            {opt.nativeLabel}
          </SelectItem>
        ))}
      </SelectContent>
    </Select>
  );
}
