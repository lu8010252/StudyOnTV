import { t } from '@/i18n';
import { useState } from 'react';
import { CircleAlert, CircleCheck, CircleHelp } from 'lucide-react';
import { toast } from 'sonner';
import { api } from '@/api';
import { getParentShell } from '@/parent-shell';
import { copyText } from '@/lib/clipboard';
import { Button } from '@/components/ui/button';
import { ListRow } from '@/components/ui/list';
import { cn } from '@/lib/utils';
import type { CheckLevel, KeepAliveCheck } from '@/keepalive';
import { buildCheckGuide } from './keepalive-guides';

function levelStyle(level: CheckLevel) {
  if (level === 'ok') return { Icon: CircleCheck, label: t('device.t137'), className: 'text-status-success' };
  if (level === 'warn') return { Icon: CircleAlert, label: t('keepalive.t006'), className: 'text-status-warning' };
  return { Icon: CircleHelp, label: t('keepalive.t007'), className: 'text-muted-foreground' };
}

export async function openSystemSettings(target?: string) {
  try {
    const result = await api('/api/system-settings', 'POST', target ? { target } : {});
    if (result?.ok === false) toast.error(t('keepalive.t015'));
    else toast.success(t('keepalive.t016'));
  } catch (e: any) {
    toast.error(e.message || t('keepalive.t017'));
  }
}

export async function copyCommand(text: string) {
  const result = await copyText(text);
  if (result === 'ok') toast.success(t('bank.t030'));
  else toast.error(t('common.t013'));
}

/** 一项自检：点开在原位看原因与处理办法，不弹窗。 */
export default function DeviceCheckRow({ check, device }: { check: KeepAliveCheck; device: any }) {
  const [open, setOpen] = useState(false);
  const { Icon, label, className } = levelStyle(check.level);
  const guide = check.level !== 'ok' ? buildCheckGuide(check.id, device) : {};
  const shell = getParentShell();
  const hasAdbBridge = !!shell?.openAdbFix;

  return (
    <div>
      <ListRow title={check.title} open={open} onClick={() => setOpen(value => !value)}>
        <span className={cn('inline-flex shrink-0 items-center gap-1 whitespace-nowrap text-sm', className)}>
          <Icon className="size-4" />
          {label}
        </span>
      </ListRow>
      {open && (
        <div className="space-y-3 pb-4">
          <p className="text-xs leading-5 text-muted-foreground">{check.detail}</p>
          {guide.settingPath && (
            <div className="space-y-1">
              <div className="text-xs font-medium text-foreground">{t('keepalive.guideManualTitle')}</div>
              <p className="text-xs leading-5 text-muted-foreground">{guide.settingPath}</p>
            </div>
          )}
          {guide.adbCommand && (
            <div className="space-y-1.5">
              <div className="text-xs font-medium text-foreground">{t('keepalive.guideAdbTitle')}</div>
              <pre className="overflow-x-auto rounded-lg bg-muted/60 p-3 font-mono text-xs leading-5 whitespace-pre-wrap break-all">{guide.adbCommand}</pre>
            </div>
          )}
          {check.level !== 'ok' && (
            <div className="flex flex-wrap justify-end gap-2">
              {guide.adbCommand && (
                <Button size="sm" variant="outline" onClick={() => copyCommand(guide.adbCommand!)}>
                  {t('device.guardCopyCmd')}
                </Button>
              )}
              {hasAdbBridge ? (
                <Button size="sm" onClick={() => shell?.openAdbFix?.()}>
                  {t('nav.t029')}
                </Button>
              ) : (
                check.id !== 'guard' && (
                  <Button size="sm" variant={guide.adbCommand ? 'default' : 'outline'} onClick={() => void openSystemSettings(check.id === 'battery' ? 'battery' : undefined)}>
                    {t('keepalive.t049')}
                  </Button>
                )
              )}
            </div>
          )}
        </div>
      )}
    </div>
  );
}
