import { t } from '@/i18n';
import { useMemo, useState } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { AlertCircle, LoaderCircle } from 'lucide-react';
import { toast } from 'sonner';
import { Alert, AlertDescription } from '@/components/ui/alert';
import { Button } from '@/components/ui/button';
import { FieldError } from '@/components/ui/field';
import { Input } from '@/components/ui/input';
import { api, getHost } from './api';
import BatchSyncSection from './components/devices/BatchSyncSection';
import CurrentHostCard from './components/devices/CurrentHostCard';
import PeerDeviceCard from './components/devices/PeerDeviceCard';
import {
  extractProbedPeer,
  isValidPeerHostInput,
  loadSavedPeers,
  mergePeers,
  normalizePeerHost,
  peerAdminUrl,
  removeSavedPeer,
  saveSavedPeers,
  upsertSavedPeer,
  type MergedPeer,
  type PeerInfo,
  type PeerSelf,
  type SavedPeer,
  type SyncMode,
  type SyncResponse,
  type SyncScope,
  type SyncTargetResult,
} from './peers';
import { GroupTitle } from '@/components/ui/list';

interface DevicesPageProps {
  sessionId: number;
  device?: any;
  questionCount?: number;
  onSwitchHost: (host: string, name?: string) => void;
}

export default function DevicesPage({ sessionId, device, questionCount, onSwitchHost }: DevicesPageProps) {
  const queryClient = useQueryClient();
  const [savedPeers, setSavedPeers] = useState<SavedPeer[]>(() => loadSavedPeers());
  const [probedMap, setProbedMap] = useState<Record<string, PeerInfo>>({});
  const [selectedHosts, setSelectedHosts] = useState<string[]>([]);
  const [scopes, setScopes] = useState<SyncScope[]>(['config', 'questions', 'speech', 'grading']);
  const [mode, setMode] = useState<SyncMode>('merge');
  const [defaultPassword, setDefaultPassword] = useState('');
  const [perHostPasswords, setPerHostPasswords] = useState<Record<string, string>>({});
  const [showPerHostPassword, setShowPerHostPassword] = useState<Record<string, boolean>>({});
  const [expandedPasswordHosts, setExpandedPasswordHosts] = useState<Record<string, boolean>>({});
  const [syncResults, setSyncResults] = useState<SyncTargetResult[] | null>(null);

  const [addOpen, setAddOpen] = useState(false);
  const [addHostInput, setAddHostInput] = useState('');
  const [addError, setAddError] = useState('');
  const [probingHost, setProbingHost] = useState<string | null>(null);

  const peersQuery = useQuery<{ self?: PeerSelf; peers?: PeerInfo[] }>({
    queryKey: ['peers', sessionId],
    queryFn: () => api('/api/peers?scan=1'),
    staleTime: 10000,
  });

  const selfInfo = useMemo(() => {
    const apiSelf = peersQuery.data?.self;
    const host =
      apiSelf?.host ||
      (apiSelf?.ip && apiSelf?.port ? `${apiSelf.ip}:${apiSelf.port}` : '') ||
      (device?.ip && device?.port ? `${device.ip}:${device.port}` : '') ||
      getHost();
    return {
      name: apiSelf?.name || device?.name || t('devices.t029'),
      host,
      version: apiSelf?.version || device?.version || '',
      isTv: typeof apiSelf?.isTv === 'boolean' ? apiSelf.isTv : device?.flavor === 'tv',
      questions: typeof apiSelf?.questions === 'number' ? apiSelf.questions : questionCount,
    };
  }, [peersQuery.data?.self, device, questionCount]);

  const peers: MergedPeer[] = useMemo(() => {
    const selfHosts = [
      selfInfo.host,
      getHost(),
      peersQuery.data?.self?.ip && peersQuery.data?.self?.port
        ? `${peersQuery.data.self.ip}:${peersQuery.data.self.port}`
        : '',
    ].filter(Boolean);
    return mergePeers(peersQuery.data?.peers || [], savedPeers, selfHosts, probedMap);
  }, [peersQuery.data?.peers, peersQuery.data?.self, savedPeers, selfInfo.host, probedMap]);

  const persistSaved = (next: SavedPeer[]) => {
    setSavedPeers(next);
    saveSavedPeers(next);
  };

  const toggleSavePeer = (peer: MergedPeer) => {
    if (peer.saved) {
      persistSaved(removeSavedPeer(savedPeers, peer.host));
      toast.success(t('devices.t048', { p1: peer.name }));
    } else {
      persistSaved(
        upsertSavedPeer(savedPeers, {
          host: peer.host,
          name: peer.name,
          version: peer.version,
          isTv: peer.isTv,
          questions: peer.questions,
        }),
      );
      toast.success(t('devices.t049', { p1: peer.name }));
    }
  };

  const handleRemoveSaved = (peer: MergedPeer) => {
    persistSaved(removeSavedPeer(savedPeers, peer.host));
    setSelectedHosts(prev => prev.filter(h => h !== peer.host));
    toast.success(t('devices.t050', { p1: peer.name }));
  };

  const rescanMutation = useMutation({
    mutationFn: () => api('/api/peers?scan=1'),
    onSuccess: data => {
      queryClient.setQueryData(['peers', sessionId], data);
      const count = Array.isArray(data?.peers) ? data.peers.length : 0;
      toast.success(count > 0 ? t('devices.t051', { p1: count }) : t('devices.t052'));
    },
    onError: (err: any) => {
      toast.error(err?.message || t('devices.t053'));
    },
  });

  const probeAddMutation = useMutation({
    mutationFn: async (rawHost: string) => {
      const normalized = normalizePeerHost(rawHost);
      if (!isValidPeerHostInput(normalized)) {
        throw new Error(t('devices.t054'));
      }
      if (normalized.toLowerCase() === normalizePeerHost(selfInfo.host).toLowerCase()) {
        throw new Error(t('devices.t055'));
      }
      const res = await api('/api/peers/probe', 'POST', { host: normalized });
      if (res?.ok === false || res?.online === false || res?.peer?.online === false) {
        throw new Error(res?.message || t('devices.t056'));
      }
      return { res, normalized };
    },
    onSuccess: ({ res, normalized }) => {
      const probed = extractProbedPeer(res, normalized);
      setProbedMap(prev => ({ ...prev, [probed.host.toLowerCase()]: probed }));
      persistSaved(
        upsertSavedPeer(savedPeers, {
          host: probed.host,
          name: probed.name,
          version: probed.version,
          isTv: probed.isTv,
          questions: probed.questions,
        }),
      );
      setAddOpen(false);
      setAddHostInput('');
      setAddError('');
      toast.success(t('devices.t057', { p1: probed.name }));
    },
    onError: (err: any) => {
      setAddError(err?.message || t('devices.t058'));
    },
  });

  const handleReprobePeer = async (peer: MergedPeer) => {
    if (probingHost) return;
    setProbingHost(peer.host);
    try {
      const res = await api('/api/peers/probe', 'POST', { host: peer.host });
      if (res?.ok === false || res?.online === false || res?.peer?.online === false) {
        throw new Error(res?.message || t('devices.t059', { p1: peer.host }));
      }
      const probed = extractProbedPeer(res, peer.host);
      setProbedMap(prev => ({ ...prev, [probed.host.toLowerCase()]: probed }));
      if (peer.saved) {
        persistSaved(
          upsertSavedPeer(savedPeers, {
            host: probed.host,
            name: probed.name,
            version: probed.version,
            isTv: probed.isTv,
            questions: probed.questions,
          }),
        );
      }
      toast.success(t('devices.t060', { p1: probed.name }));
    } catch (err: any) {
      toast.error(err?.message || t('devices.t059', { p1: peer.host }));
    } finally {
      setProbingHost(null);
    }
  };

  const validSelectedHosts = useMemo(
    () => selectedHosts.filter(h => peers.some(p => p.host === h)),
    [selectedHosts, peers],
  );
  const allSelected = peers.length > 0 && validSelectedHosts.length === peers.length;

  const toggleSelectHost = (host: string) => {
    setSelectedHosts(prev => (prev.includes(host) ? prev.filter(item => item !== host) : [...prev, host]));
  };
  const toggleSelectAll = () => {
    setSelectedHosts(allSelected ? [] : peers.map(p => p.host));
  };
  const toggleScope = (scope: SyncScope) => {
    setScopes(prev => (prev.includes(scope) ? prev.filter(s => s !== scope) : [...prev, scope]));
  };

  const syncMutation = useMutation({
    mutationFn: async () => {
      if (!validSelectedHosts.length) throw new Error(t('devices.t061'));
      if (!scopes.length) throw new Error(t('devices.t062'));
      const fallbackPwd = defaultPassword.trim();
      const missingPwdHosts = validSelectedHosts.filter(
        host => !(perHostPasswords[host] || '').trim() && !fallbackPwd,
      );
      if (missingPwdHosts.length > 0) {
        throw new Error(t('devices.t063'));
      }
      const targets = validSelectedHosts.map(host => ({
        host,
        password: (perHostPasswords[host] || '').trim() || fallbackPwd,
      }));
      const payload: Record<string, any> = { targets, scopes, mode };
      if (fallbackPwd) payload.defaultPassword = fallbackPwd;
      return (await api('/api/peers/sync', 'POST', payload)) as SyncResponse;
    },
    onSuccess: data => {
      const results = Array.isArray(data?.results) ? data.results : [];
      setSyncResults(results);
      const okCount = results.filter(r => r.ok).length;
      const failCount = results.length - okCount;
      if (results.length === 0) toast.success(data?.message || t('devices.t064'));
      else if (failCount === 0) toast.success(t('devices.t065', { p1: okCount }));
      else if (okCount === 0) toast.error(t('devices.t066', { p1: failCount }));
      else toast.warning(t('devices.t067', { p1: okCount, p2: failCount }));
    },
    onError: (err: any) => toast.error(err?.message || t('devices.t068')),
  });

  const handleOpenInNewTab = (peer: MergedPeer) => {
    window.open(peerAdminUrl(peer.host), '_blank', 'noopener,noreferrer');
  };

  return (
    <div className="space-y-6 pb-8">
      <CurrentHostCard
        selfInfo={selfInfo}
        scanning={rescanMutation.isPending || peersQuery.isFetching}
        onRescan={() => rescanMutation.mutate()}
        onOpenAdd={() => {
          if (addOpen && probeAddMutation.isPending) return;
          setAddError('');
          if (addOpen) setAddHostInput('');
          setAddOpen(open => !open);
        }}
      />

      {addOpen && (
        <form
          onSubmit={e => {
            e.preventDefault();
            if (probeAddMutation.isPending) return;
            setAddError('');
            probeAddMutation.mutate(addHostInput);
          }}
          className="space-y-2 rounded-xl bg-muted/40 p-3.5"
        >
          <div className="flex flex-wrap items-center gap-2">
            <Input
              id="manual-peer-host"
              className="min-w-[180px] flex-1"
              aria-label={t('devices.t003')}
              autoFocus
              autoComplete="off"
              autoCapitalize="none"
              spellCheck={false}
              disabled={probeAddMutation.isPending}
              placeholder={t('devices.t004')}
              value={addHostInput}
              onChange={e => {
                setAddHostInput(e.target.value);
                if (addError) setAddError('');
              }}
            />
            <Button type="submit" size="sm" disabled={probeAddMutation.isPending || !addHostInput.trim()}>
              {probeAddMutation.isPending ? (
                <>
                  <LoaderCircle className="size-4 animate-spin" />{t('devices.t006')}
                </>
              ) : (
                t('devices.t007')
              )}
            </Button>
            <Button
              type="button"
              size="sm"
              variant="ghost"
              disabled={probeAddMutation.isPending}
              onClick={() => {
                setAddOpen(false);
                setAddHostInput('');
                setAddError('');
              }}
            >
              {t('common.t001')}
            </Button>
          </div>
          {addError && <FieldError>{addError}</FieldError>}
        </form>
      )}

      <section className="space-y-2">
        <div className="flex items-center justify-between gap-2 px-1">
          <GroupTitle>{t('devices.t069')}</GroupTitle>
          {peers.length > 0 && (
            <Button variant="ghost" size="sm" className="px-2.5" onClick={toggleSelectAll}>
              {allSelected ? t('devices.t070') : t('devices.t071', { p1: peers.length })}
            </Button>
          )}
        </div>

        {peersQuery.isError && (
          <Alert variant="destructive">
            <AlertCircle className="size-4" />
            <AlertDescription>{t('devices.t072')}{(peersQuery.error as any)?.message || t('devices.t073')}
            </AlertDescription>
          </Alert>
        )}

        {peersQuery.isLoading && peers.length === 0 ? (
          <div className="flex items-center justify-center gap-2 rounded-xl bg-muted/40 py-10 text-sm text-muted-foreground">
            <LoaderCircle className="size-4 animate-spin" />{t('devices.t074')}</div>
        ) : peers.length === 0 ? (
          <div className="flex flex-col items-center gap-2 rounded-xl bg-muted/40 py-9 text-center">
            <p className="text-sm font-medium text-muted-foreground">{t('devices.t075')}</p>
          </div>
        ) : (
          <div className="grid gap-3 md:grid-cols-2">
            {peers.map(peer => (
              <PeerDeviceCard
                key={peer.host}
                peer={peer}
                checked={validSelectedHosts.includes(peer.host)}
                customPwdExpanded={!!expandedPasswordHosts[peer.host] || !!perHostPasswords[peer.host]}
                password={perHostPasswords[peer.host] || ''}
                pwdVisible={!!showPerHostPassword[peer.host]}
                probing={probingHost === peer.host}
                onToggleSelect={toggleSelectHost}
                onPasswordChange={(host, value) => setPerHostPasswords(prev => ({ ...prev, [host]: value }))}
                onTogglePwdVisible={host => setShowPerHostPassword(prev => ({ ...prev, [host]: !prev[host] }))}
                onExpandCustomPwd={host => setExpandedPasswordHosts(prev => ({ ...prev, [host]: true }))}
                onSwitchHost={onSwitchHost}
                onOpenInNewTab={handleOpenInNewTab}
                onReprobe={handleReprobePeer}
                onToggleSave={toggleSavePeer}
                onRemoveSaved={handleRemoveSaved}
              />
            ))}
          </div>
        )}
      </section>

      <BatchSyncSection
        scopes={scopes}
        mode={mode}
        defaultPassword={defaultPassword}
        selectedCount={validSelectedHosts.length}
        pending={syncMutation.isPending}
        results={syncResults}
        onToggleScope={toggleScope}
        onModeChange={setMode}
        onDefaultPasswordChange={setDefaultPassword}
        onSync={() => syncMutation.mutate()}
        onFillHostPassword={host => {
          if (!selectedHosts.includes(host)) setSelectedHosts(prev => [...prev, host]);
          setExpandedPasswordHosts(prev => ({ ...prev, [host]: true }));
        }}
      />
    </div>
  );
}
