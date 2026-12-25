import { t } from '@/i18n';
import { useEffect, useRef, useState } from 'react';
import { useMutation, useQueryClient } from '@tanstack/react-query';
import { toast } from 'sonner';
import { api } from '@/api';
import { Input } from '@/components/ui/input';
import { SaveStatus, type SaveState } from '@/components/ui/save-status';
import { ListRow } from '@/components/ui/list';

/** 设备名称：失焦或停止输入 0.7 秒后自动保存，宽度随屏幕伸缩。 */
export default function DeviceNameRow({ sessionId, deviceData }: { sessionId: number; deviceData: any }) {
  const client = useQueryClient();
  const [name, setName] = useState('');
  const [justSaved, setJustSaved] = useState(false);
  const nameSession = useRef<number | null>(null);
  const submittedName = useRef('');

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
      client.setQueryData(['device', sessionId], (old: any) => (old ? { ...old, name: savedName } : old));
      client.invalidateQueries({ queryKey: ['device', sessionId] });
      setJustSaved(true);
    },
    onError: (error: any) => {
      submittedName.current = '';
      setJustSaved(false);
      toast.error(error.message);
    },
  });

  const unchanged = (nextName: string) => !nextName || !deviceData || nextName === (deviceData.name || '').trim();

  const saveName = () => {
    const nextName = name.trim();
    if (unchanged(nextName) || rename.isPending) return;
    submittedName.current = name;
    rename.mutate(nextName);
  };

  useEffect(() => {
    const nextName = name.trim();
    if (unchanged(nextName) || rename.isPending || submittedName.current === name) return;
    const timer = window.setTimeout(() => {
      if (submittedName.current === name) return;
      submittedName.current = name;
      rename.mutate(nextName);
    }, 700);
    return () => window.clearTimeout(timer);
  }, [name, deviceData?.name, rename.isPending, sessionId]);

  const empty = !name.trim();
  const state: SaveState = rename.isPending ? 'saving' : empty ? 'error' : justSaved ? 'saved' : 'idle';

  return (
    <ListRow id="setting-device-name" title={t('device.t105')} stacked>
      <div className="flex w-full min-w-0 items-center gap-2 sm:w-64">
        {empty ? <span className="shrink-0 text-xs text-destructive">{t('device.t107')}</span> : <SaveStatus state={state} />}
        <Input
          aria-label={t('device.t105')}
          aria-invalid={empty}
          className="min-w-0 flex-1"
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
    </ListRow>
  );
}
