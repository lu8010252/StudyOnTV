import { lazy, Suspense } from 'react';
import { useQueryClient } from '@tanstack/react-query';
import { toast } from 'sonner';
import type { AiGeneratePreset } from '@/components/bank/AiGenerateDialog';
import type { BankMeta } from '@/components/bank/QuestionFilters';
import QuestionFormDialog from '@/components/bank/QuestionFormDialog';
import QuestionImportDialog from '@/components/bank/QuestionImportDialog';
import { handleBanksAddedWithToast } from './bank-scope';

const BankMarketDialog = lazy(() => import('@/components/bank/BankMarketDialog'));
const AiGenerateDialog = lazy(() => import('@/components/bank/AiGenerateDialog'));

/** 题库总览与单题列表共用的 4 个入题弹窗（新建 / 导入 / 官方市场 / AI 出题），统一自动纳入当前孩子范围。 */
export default function BankEntryDialogs({
  sessionId,
  meta,
  defaultBank,
  form,
  importing,
  marketOpen,
  aiOpen,
  aiPreset,
  onCloseForm,
  onImportingChange,
  onMarketOpenChange,
  onAiOpenChange,
}: {
  sessionId: number;
  meta: BankMeta;
  defaultBank?: string;
  form: any;
  importing: boolean;
  marketOpen: boolean;
  aiOpen: boolean;
  aiPreset?: AiGeneratePreset;
  onCloseForm: () => void;
  onImportingChange: (open: boolean) => void;
  onMarketOpenChange: (open: boolean) => void;
  onAiOpenChange: (open: boolean) => void;
}) {
  const client = useQueryClient();
  const prevBanks = meta.banks || [];

  return (
    <>
      {form && (
        <QuestionFormDialog
          initial={form}
          meta={meta}
          onClose={onCloseForm}
          onSaved={message => {
            onCloseForm();
            toast.success(message);
          }}
        />
      )}

      {importing && (
        <QuestionImportDialog
          open={importing}
          onOpenChange={onImportingChange}
          meta={meta}
          defaultBank={defaultBank}
          onImported={(message, importedBanks) => {
            void handleBanksAddedWithToast(client, sessionId, message, importedBanks, prevBanks);
          }}
        />
      )}

      {marketOpen && (
        <Suspense fallback={null}>
          <BankMarketDialog
            open={marketOpen}
            onOpenChange={onMarketOpenChange}
            sessionId={sessionId}
            onBankAdded={(message, addedBanks) => {
              void handleBanksAddedWithToast(client, sessionId, message, addedBanks, prevBanks);
            }}
          />
        </Suspense>
      )}

      {aiOpen && (
        <Suspense fallback={null}>
          <AiGenerateDialog
            open={aiOpen}
            onOpenChange={onAiOpenChange}
            sessionId={sessionId}
            initialPreset={aiPreset}
            onOpenImport={() => onImportingChange(true)}
            onSaved={(message, savedBanks) => {
              void handleBanksAddedWithToast(client, sessionId, message, savedBanks, prevBanks);
            }}
          />
        </Suspense>
      )}
    </>
  );
}
