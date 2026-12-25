import { t } from '@/i18n';
import { LoaderCircle } from 'lucide-react';
import { Badge } from '@/components/ui/badge';
import { Button } from '@/components/ui/button';
import { GroupTitle } from '@/components/ui/list';

export type SelfDeviceSummary = {
  name: string;
  host: string;
  version: string;
  isTv: boolean;
  questions?: number;
};

type Props = {
  selfInfo: SelfDeviceSummary;
  scanning: boolean;
  onRescan: () => void;
  onOpenAdd: () => void;
};

export default function CurrentHostCard({ selfInfo, scanning, onRescan, onOpenAdd }: Props) {
  return (
    <section className="space-y-2">
      <GroupTitle className="px-1">{t('devices.t029')}</GroupTitle>
      <div className="flex flex-wrap items-center justify-between gap-3 rounded-xl bg-muted/40 p-4">
        <div className="flex min-w-0 items-center gap-3">
          <div className="min-w-0 space-y-1">
            <div className="flex flex-wrap items-center gap-2">
              <span className="truncate text-sm font-semibold">{selfInfo.name}</span>
              <Badge className="bg-status-success/10 text-status-success hover:bg-status-success/10">{t('devices.t030')}</Badge>
              <Badge variant="outline">{selfInfo.isTv ? t('common.t020') : t('common.t021')}</Badge>
            </div>
            <div className="flex flex-wrap items-center gap-x-3 gap-y-1 text-xs text-muted-foreground tabular-nums">
              <span className="font-mono">{selfInfo.host}</span>
              {selfInfo.version && <span>v{selfInfo.version}</span>}
              {typeof selfInfo.questions === 'number' && <span>{selfInfo.questions} {t('common.t009')}</span>}
            </div>
          </div>
        </div>
        <div className="flex flex-wrap items-center gap-2">
          <Button variant="outline" size="sm" onClick={onRescan} disabled={scanning}>
            {scanning ? <LoaderCircle className="size-4 animate-spin" /> : null}{t('devices.t031')}</Button>
          <Button size="sm" onClick={onOpenAdd}>
            {t('devices.t001')}</Button>
        </div>
      </div>
    </section>
  );
}
