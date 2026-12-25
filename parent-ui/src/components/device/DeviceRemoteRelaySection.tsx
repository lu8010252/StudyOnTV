import { t, useI18n } from '@/i18n';
import { useEffect, useRef } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { toast } from 'sonner';
import { api } from '@/api';
import { Switch } from '@/components/ui/switch';
import { ListGroup, ListRow } from '@/components/ui/list';

export type RelayState = {
  localOnly?: boolean;
  enabled?: boolean;
  relayUrl?: string;
  defaultRelayUrl?: string;
  pairCode?: string;
  status?: string;
  lastError?: string;
};

type ParentBridge = {
  runtimeCall?: (action: string, payloadJson: string) => string;
};

const PARENT_APP_ZH_URL = 'https://www.pgyer.com/tilegetijiazhangduan';
const PARENT_APP_GLOBAL_URL = 'https://github.com/chadyi/StudyOnTV/releases';

function parentBridge(): ParentBridge | null {
  if (typeof window === 'undefined') return null;
  const b = (window as unknown as { StudyOnTVParent?: ParentBridge }).StudyOnTVParent;
  return b && typeof b.runtimeCall === 'function' ? b : null;
}

/** 将设备的远程加密配对凭据静默同步到已安装的家长端 App，家长无需手动复制配对码。 */
export function syncRemoteRelayToParentApp(relay: RelayState | undefined, device?: any) {
  const b = parentBridge();
  if (!b?.runtimeCall || !relay || relay.localOnly) return;
  try {
    if (relay.enabled && relay.pairCode) {
      b.runtimeCall(
        'saveRemotePair',
        JSON.stringify({
          pairCode: relay.pairCode,
          name: device?.name || '',
          version: device?.version || '',
          isTv: device?.flavor ? device.flavor === 'tv' : true,
        }),
      );
    } else if (relay.enabled === false) {
      b.runtimeCall('removeRemotePair', '{}');
    }
  } catch {
    /* 旧版家长端宿主忽略未知桥接调用 */
  }
}

/** 家长端 App 局域网打开任意后台页时，静默同步远程加密配对凭据（无需访问设置页或复制配对码）。 */
export function useParentRemoteRelaySync(sessionId: number, device?: any) {
  const syncedRef = useRef('');
  useEffect(() => {
    if (!device || device.localOnly || !parentBridge()?.runtimeCall) return;
    const key = `${sessionId}:${device.name || ''}:${device.version || ''}`;
    if (syncedRef.current === key) return;
    syncedRef.current = key;
    api('/api/remote-relay')
      .then((res: RelayState) => syncRemoteRelayToParentApp(res, device))
      .catch(() => {});
  }, [sessionId, device?.localOnly, device?.name, device?.version]);
}

export default function DeviceRemoteRelaySection({
  sessionId,
  device,
  localOnly,
}: {
  sessionId: number;
  device?: any;
  localOnly: boolean;
}) {
  const queryClient = useQueryClient();
  const { locale } = useI18n();
  const inParentApp = !!parentBridge();
  const downloadUrl = locale.startsWith('zh') ? PARENT_APP_ZH_URL : PARENT_APP_GLOBAL_URL;
  const reqSeqRef = useRef(0);
  const inFlightRef = useRef(0);

  const query = useQuery<RelayState>({
    queryKey: ['remote-relay', sessionId],
    queryFn: async () => {
      const res: RelayState = await api('/api/remote-relay');
      if (inFlightRef.current === 0) {
        syncRemoteRelayToParentApp(res, device);
      }
      return res;
    },
    enabled: !localOnly,
    refetchInterval: q => {
      if (inFlightRef.current > 0) return false;
      const state = q.state.data;
      if (!state?.enabled) return false;
      return state.status === 'connected' ? 5000 : 1500;
    },
    retry: false,
  });

  const data = query.data;

  const update = useMutation({
    mutationFn: async ({ enabled }: { enabled: boolean; seq: number }) =>
      api('/api/remote-relay', 'PUT', { enabled }),
    onMutate: async ({ enabled, seq }) => {
      inFlightRef.current += 1;
      await queryClient.cancelQueries({ queryKey: ['remote-relay', sessionId] });
      const prev = queryClient.getQueryData<RelayState>(['remote-relay', sessionId]);
      if (seq === reqSeqRef.current) {
        queryClient.setQueryData<RelayState>(['remote-relay', sessionId], old => ({
          ...(old || {}),
          enabled,
          status: enabled ? 'connecting' : 'disabled',
          lastError: '',
        }));
      }
      return { prev, seq };
    },
    onSuccess: (next: RelayState, vars) => {
      if (vars.seq !== reqSeqRef.current) return;
      queryClient.setQueryData(['remote-relay', sessionId], next);
      syncRemoteRelayToParentApp(next, device);
    },
    onError: (err: any, vars, ctx) => {
      if (vars.seq !== reqSeqRef.current) return;
      if (ctx?.prev !== undefined) {
        queryClient.setQueryData(['remote-relay', sessionId], ctx.prev);
      }
      toast.error(err?.message || t('device.t223'));
    },
    onSettled: () => {
      inFlightRef.current = Math.max(0, inFlightRef.current - 1);
    },
  });

  if (
    localOnly ||
    data?.localOnly ||
    query.isError ||
    (data && data.defaultRelayUrl === '' && !data.relayUrl && !data.enabled)
  ) {
    return null;
  }

  const enabled = !!data?.enabled;
  const status = data?.status || (enabled ? 'connecting' : 'disabled');
  const statusDotClass =
    status === 'connected'
      ? 'bg-status-success'
      : status === 'error'
        ? 'bg-destructive'
        : enabled
          ? 'bg-status-warning'
          : 'bg-muted-foreground/40';
  const statusText =
    status === 'connected'
      ? t('device.t219')
      : status === 'reconnecting'
        ? t('device.t221')
        : status === 'error'
          ? data?.lastError || t('device.t222')
          : enabled
            ? t('device.t220')
            : t('device.t218');

  return (
    <ListGroup id="setting-remote-relay">
      <ListRow
        title={
          <span className="inline-flex items-center gap-1.5">
            <span>{t('device.t217')}</span>
            <span className="rounded-md bg-muted px-1.5 py-0.5 text-2xs font-medium leading-none text-muted-foreground">
              Beta
            </span>
          </span>
        }
        hint={
          <div className="space-y-1">
            {(inParentApp || enabled) && (
              <span className="inline-flex items-center gap-1.5">
                <span className={`inline-block size-2 rounded-full ${statusDotClass}`} />
                <span>{statusText}</span>
              </span>
            )}
            {!inParentApp && (
              <p>
                {t('device.t224')}{' '}
                <a
                  href={downloadUrl}
                  target="_blank"
                  rel="noopener noreferrer"
                  className="text-primary underline underline-offset-2"
                >
                  {t('device.t225')}
                </a>
              </p>
            )}
          </div>
        }
      >
        <Switch
          checked={enabled}
          disabled={!inParentApp || query.isLoading}
          onCheckedChange={checked => {
            if (!inParentApp) return;
            const seq = ++reqSeqRef.current;
            update.mutate({ enabled: checked, seq });
          }}
        />
      </ListRow>
    </ListGroup>
  );
}
