import { t } from '@/i18n';
import { Download, Globe, MoreHorizontal, Plus, Sparkles, Trash2, Upload } from 'lucide-react';
import { Button } from '@/components/ui/button';
import {
  DropdownMenu,
  DropdownMenuContent,
  DropdownMenuItem,
  DropdownMenuLabel,
  DropdownMenuSeparator,
  DropdownMenuTrigger,
} from '@/components/ui/dropdown-menu';

type Props = {
  selectedCount: number;
  totalCount: number;
  loading: boolean;
  exporting: boolean;
  bulkPausePending: boolean;
  bulkDeletePending: boolean;
  clearBankPending: boolean;
  onCreate: () => void;
  onOpenMarket: () => void;
  onOpenImport: () => void;
  onOpenAi: () => void;
  onExport: () => void;
  onPauseSelected: () => void;
  onDeleteSelected: () => void;
  onClearBank: () => void;
};

export default function BankActionsBar(props: Props) {
  return (
    <>
      <Button size="sm" onClick={props.onCreate}>
        <Plus />{t('bank.t095')}</Button>
      <Button variant="secondary" size="sm" onClick={props.onOpenImport}>
        <Upload />{t('bank.t096')}</Button>
      <Button variant="secondary" size="sm" onClick={props.onOpenAi}>
        <Sparkles />{t('bank.t097')}</Button>
      <Button variant="secondary" size="sm" onClick={props.onOpenMarket}>
        <Globe />{t('bank.t098')}</Button>
      <DropdownMenu>
        <DropdownMenuTrigger asChild>
          <Button variant="secondary" size="icon" className="size-8" aria-label={t('bank.t099')}>
            <MoreHorizontal />
          </Button>
        </DropdownMenuTrigger>
        <DropdownMenuContent align="end" className="min-w-44">
          <DropdownMenuLabel>{t('bank.t100')}</DropdownMenuLabel>
          <DropdownMenuItem disabled={props.exporting} onSelect={props.onExport}>
            <Download />
            {props.exporting ? t('bank.t101') : t('bank.t102')}
          </DropdownMenuItem>
          {props.selectedCount > 0 && (
            <>
              <DropdownMenuSeparator />
              <DropdownMenuLabel>{t('bank.t103')} {props.selectedCount} {t('common.t009')}</DropdownMenuLabel>
              <DropdownMenuItem disabled={props.bulkPausePending} onSelect={props.onPauseSelected}>{t('bank.t104')}</DropdownMenuItem>
              <DropdownMenuItem
                variant="destructive"
                disabled={props.bulkDeletePending}
                onSelect={props.onDeleteSelected}
              >
                <Trash2 />{t('bank.t105')}</DropdownMenuItem>
            </>
          )}
          <DropdownMenuSeparator />
          <DropdownMenuItem
            variant="destructive"
            disabled={props.loading || props.clearBankPending || !props.totalCount}
            onSelect={() => {
              if (window.confirm(t('bank.t106'))) {
                props.onClearBank();
              }
            }}
          >
            <Trash2 />{t('bank.t107')}</DropdownMenuItem>
        </DropdownMenuContent>
      </DropdownMenu>
    </>
  );
}
