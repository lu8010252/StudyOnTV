import { t } from '@/i18n';
import { useEffect, useRef, useState } from 'react';
import { useMutation, useQueryClient } from '@tanstack/react-query';
import { Check, LoaderCircle, MonitorSmartphone } from 'lucide-react';
import { toast } from 'sonner';
import { api } from '@/api';
import { Input } from '@/components/ui/input';
import { SettingItem, SettingsCard } from './DeviceSettingsFrame';
import DeviceStatusItems from './DeviceStatusItems';

type Props = {
  sessionId: number;
  deviceData: any;
  onOpenKeepAlive?: () => void;
};

export default function DeviceOverviewSection({ sessionId, deviceData, onOpenKeepAlive }: Props) {
  const client = useQueryClient();
  const [name, setName] = useState('');
  const [justSaved, setJustSaved] = useState(false);
  const savedTimer = useRef<number | null>(null);
  const nameSession = useRef<number | null>(null);
  const submittedName = useRef('');

  useEffect(
    () => () => {
      if (savedTimer.current !== null) window.clearTimeout(savedTimer.current);
    },
    [],
  );

  useEffect(() => {
    if (deviceData && nameSession.current !== sessionId) {
      setName(deviceData.name || '');
      nameSession.current = sessionId;
      submittedName.current = '';
      setJustSaved(false);
    }
  }, [deviceData?.name, sessionId]);

  const rename = useMutation({
    mutationFn: (nextName: string) => api('/api/device', 'PUT', { name: nextName.trim() }),
    onSuccess: (_result, nextName) => {
      const savedName = nextName.trim();
      setName(current => (current === nextName ? savedName : current));
      client.setQueryData(['device', sessionId], (old: any) =>
        old ? { ...old, name: savedName } : old,
      );
      client.invalidateQueries({ queryKey: ['device', sessionId] });
      setJustSaved(true);
      if (savedTimer.current !== null) window.clearTimeout(savedTimer.current);
      savedTimer.current = window.setTimeout(() => {
        savedTimer.current = null;
        setJustSaved(false);
      }, 2000);
    },
    onError: (error: any) => {
      submittedName.current = '';
      setJustSaved(false);
      toast.error(error.message);
    },
  });

  const saveName = () => {
    const nextName = name.trim();
    if (!nextName || !deviceData || nextName === (deviceData.name || '').trim() || rename.isPending) {
      return;
    }
    submittedName.current = name;
    rename.mutate(nextName);
  };

  useEffect(() => {
    const nextName = name.trim();
    if (
      !nextName ||
      !deviceData ||
      nextName === (deviceData.name || '').trim() ||
      rename.isPending ||
      submittedName.current === name
    ) {
      return;
    }
    const timer = window.setTimeout(() => {
      if (submittedName.current === name) return;
      submittedName.current = name;
      rename.mutate(nextName);
    }, 700);
    return () => window.clearTimeout(timer);
  }, [name, deviceData?.name, rename.isPending, sessionId]);

  return (
    <SettingsCard
      title={t('common.t006')}
      icon={MonitorSmartphone}
      description={
        deviceData
          ? `${deviceData.flavor === 'tv' ? t('common.t020') : t('common.t021')}${deviceData.desktop?.supported ? t('device.t102') : ''} v${deviceData.version} · ${deviceData.ip || t('device.t103')}:${deviceData.port}`
          : undefined
      }
    >
      <DeviceStatusItems sessionId={sessionId} deviceData={deviceData} onOpenKeepAlive={onOpenKeepAlive} />

      <SettingItem title={t('device.t105')}>
        <div className="flex items-center gap-2">
          {(rename.isPending || !name.trim() || justSaved) && (
            <span
              className="flex shrink-0 items-center gap-1 text-xs text-muted-foreground"
              aria-live="polite"
            >
              {rename.isPending ? (
                <LoaderCircle className="size-3.5 animate-spin" />
              ) : !name.trim() ? (
                t('device.t107')
              ) : (
                <>
                  <Check className="size-3.5 text-emerald-600 dark:text-emerald-400" />
                  {t('common.t011')}
                </>
              )}
            </span>
          )}
          <Input
            aria-label={t('device.t105')}
            aria-invalid={!name.trim()}
            className="h-9 w-40 sm:w-56"
            maxLength={32}
            autoComplete="off"
            value={name}
            onChange={event => {
              setJustSaved(false);
              setName(event.target.value);
            }}
            onBlur={saveName}
            onKeyDown={event => {
              if (event.key === 'Enter') event.currentTarget.blur();
            }}
          />
        </div>
      </SettingItem>
    </SettingsCard>
  );
}
