import { useState } from 'react';
import { useQuery } from '@tanstack/react-query';
import { api } from '@/api';
import DeviceControlRows from '@/components/device/DeviceControlRows';
import DeviceHealthFold from '@/components/device/DeviceHealthFold';
import DeviceNameRow from '@/components/device/DeviceNameRow';
import DeviceRemoteRelaySection from '@/components/device/DeviceRemoteRelaySection';
import type { SaveState } from '@/components/ui/save-status';
import { ListGroup } from '@/components/ui/list';

/** 设备与保活：名称、运行状态、核心开关与远程控制。 */
export default function DeviceSettings({
  sessionId,
  device,
  localOnly = false,
}: {
  sessionId: number;
  device?: any;
  localOnly?: boolean;
}) {
  const [, setControlState] = useState<SaveState>('idle');
  const deviceQuery = useQuery({ queryKey: ['device', sessionId], queryFn: () => api('/api/device'), refetchInterval: 15000 });
  const deviceData = deviceQuery.data ?? device;
  const effectiveLocalOnly = localOnly || !!deviceData?.localOnly;

  return (
    <div className="space-y-5">
      <ListGroup id="setting-device">
        <DeviceNameRow sessionId={sessionId} deviceData={deviceData} />
        <DeviceHealthFold device={deviceData} refreshing={deviceQuery.isFetching} onRefresh={() => deviceQuery.refetch()} />
        {deviceData && <DeviceControlRows sessionId={sessionId} deviceData={deviceData} onSaveState={setControlState} />}
      </ListGroup>
      {!effectiveLocalOnly && <DeviceRemoteRelaySection sessionId={sessionId} device={deviceData} localOnly={effectiveLocalOnly} />}
    </div>
  );
}
