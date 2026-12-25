import { useState } from 'react';
import { toast } from 'sonner';
import { t } from '@/i18n';
import { copyText } from '@/lib/clipboard';
import { getParentShell } from '@/parent-shell';
import { ListGroup, ListRow } from '@/components/ui/list';

type Action = { key: string; title: string; destructive?: boolean; onClick: () => void };

/** 设备首页末尾的操作：家长端 App 专属能力、退出登录；浏览器里只剩退出登录。 */
export default function DeviceActionRows({ logout }: { logout: () => void }) {
  const shell = getParentShell();
  const [pinned, setPinned] = useState(() => {
    try {
      return !!shell?.isPinned?.();
    } catch {
      return false;
    }
  });

  const copyUrl = async () => {
    const url = location.href.split('#')[0];
    const ok = await copyText(url);
    toast[ok ? 'success' : 'error'](ok ? t('nav.t025', { p1: url }) : t('nav.t026'));
  };
  const togglePin = () => {
    try {
      const next = !!shell?.togglePin?.();
      setPinned(next);
      toast.success(next ? t('nav.t027') : t('nav.t028'));
    } catch {
      // 旧版家长端没有置顶能力时保持原状
    }
  };

  const shellActions: Action[] = [];
  if (shell?.openAdbFix) shellActions.push({ key: 'fix', title: t('nav.t029'), onClick: () => shell.openAdbFix?.() });
  if (shell?.openAdbInstall) shellActions.push({ key: 'install', title: t('nav.t030'), onClick: () => shell.openAdbInstall?.() });
  if (shell?.togglePin) shellActions.push({ key: 'pin', title: pinned ? t('nav.t031') : t('nav.t032'), onClick: togglePin });
  if (shell) {
    shellActions.push({ key: 'reload', title: t('nav.t033'), onClick: () => location.reload() });
    shellActions.push({ key: 'copy', title: t('nav.t034'), onClick: () => void copyUrl() });
  }
  const exitActions: Action[] = [{ key: 'logout', title: t('nav.t036'), destructive: true, onClick: logout }];
  if (shell?.removeDevice) exitActions.push({ key: 'remove', title: t('nav.t037'), destructive: true, onClick: () => shell.removeDevice?.() });

  const renderRow = ({ key, title, destructive, onClick }: Action) => (
    <ListRow key={key} tone={destructive ? 'destructive' : 'default'} title={title} chevron={false} onClick={onClick} />
  );

  return (
    <>
      {shellActions.length > 0 && <ListGroup>{shellActions.map(renderRow)}</ListGroup>}
      <ListGroup>{exitActions.map(renderRow)}</ListGroup>
    </>
  );
}
