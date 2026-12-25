import type { SaveState } from '@/components/ui/save-status';

type MutationFlags = { isPending: boolean; isError: boolean; isSuccess: boolean };

/** 把多个即时保存的请求合成一个保存状态，统一交给分组标题右侧的 SaveStatus 展示。 */
export function mutationSaveState(...mutations: MutationFlags[]): SaveState {
  if (mutations.some(m => m.isPending)) return 'saving';
  if (mutations.some(m => m.isError)) return 'error';
  if (mutations.some(m => m.isSuccess)) return 'saved';
  return 'idle';
}
