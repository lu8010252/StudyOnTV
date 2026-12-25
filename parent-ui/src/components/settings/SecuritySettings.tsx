import { t } from '@/i18n';
import { useQuery } from '@tanstack/react-query';
import { api } from '@/api';
import DevicesPage from '@/DevicesPage';
import LogsPage from '@/LogsPage';
import DeviceBackupSection from '@/components/device/DeviceBackupSection';
import DeviceDailyReportSection from '@/components/device/DeviceDailyReportSection';
import DeviceIntegrationSection from '@/components/device/DeviceIntegrationSection';
import PasswordChangeForm from '@/components/device/PasswordChangeForm';
import { ListGroup, ListFold } from '@/components/ui/list';

/** 数据与安全：密码、多设备同步、备份、日报与外部接入，诊断日志放页尾。 */
export default function SecuritySettings({
  sessionId,
  device,
  localOnly,
  questionCount,
  onPasswordChanged,
  onSwitchHost,
}: {
  sessionId: number;
  device?: any;
  localOnly: boolean;
  questionCount?: number;
  onPasswordChanged: () => void;
  onSwitchHost: (host: string, name?: string) => void;
}) {
  const deviceQuery = useQuery({ queryKey: ['device', sessionId], queryFn: () => api('/api/device'), enabled: !device });
  const deviceData = device ?? deviceQuery.data;
  const effectiveLocalOnly = localOnly || !!deviceData?.localOnly;

  return (
    <div className="space-y-5">
      <ListGroup>
        <ListFold id="setting-security" title={t('app.t032')}>
          <PasswordChangeForm onPasswordChanged={onPasswordChanged} />
        </ListFold>
        <ListFold id="setting-sync" title={t('v4.advancedSync')}>
          <DevicesPage sessionId={sessionId} device={deviceData} questionCount={questionCount} onSwitchHost={onSwitchHost} />
        </ListFold>
        <ListFold id="setting-daily-report" title={t('device.t037')} padded={false}>
          <DeviceDailyReportSection sessionId={sessionId} localOnly={effectiveLocalOnly} />
        </ListFold>
        <ListFold id="setting-integration" title={t('device.t079')} padded={false}>
          <DeviceIntegrationSection sessionId={sessionId} deviceData={deviceData} />
        </ListFold>
      </ListGroup>
      <DeviceBackupSection />
      <ListGroup>
        <ListFold id="setting-logs" title={t('v4.advancedLogs')}>
          <LogsPage sessionId={sessionId} />
        </ListFold>
      </ListGroup>
    </div>
  );
}