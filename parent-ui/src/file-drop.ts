import type { DragEvent } from 'react';
import { toast } from 'sonner';
import { t } from '@/i18n';

export function browserFileDropAvailable() {
  return typeof window !== 'undefined' && 'ondrop' in window && !('StudyOnTVParent' in window);
}

export function singleFileDrop(onFile: (file: File) => void, disabled: boolean) {
  return {
    onDragOver(event: DragEvent<HTMLElement>) {
      if (Array.prototype.indexOf.call(event.dataTransfer.types, 'Files') < 0) return;
      event.preventDefault();
      event.dataTransfer.dropEffect = disabled ? 'none' : 'copy';
      if (disabled) event.currentTarget.removeAttribute('data-file-drag');
      else event.currentTarget.setAttribute('data-file-drag', '');
    },
    onDragLeave(event: DragEvent<HTMLElement>) {
      if (event.relatedTarget instanceof Node && event.currentTarget.contains(event.relatedTarget)) return;
      event.currentTarget.removeAttribute('data-file-drag');
    },
    onDrop(event: DragEvent<HTMLElement>) {
      event.currentTarget.removeAttribute('data-file-drag');
      const { files } = event.dataTransfer;
      if (!files.length) return;
      event.preventDefault();
      if (disabled) return;
      if (files.length > 1) {
        toast.error(t('common.singleFileOnly'));
        return;
      }
      onFile(files[0]);
    },
  };
}
