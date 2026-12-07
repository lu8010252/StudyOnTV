import { t } from '@/i18n';
import { LoaderCircle } from 'lucide-react';
import { Button } from '@/components/ui/button';
import {
  Dialog,
  DialogContent,
  DialogDescription,
  DialogFooter,
  DialogHeader,
  DialogTitle,
} from '@/components/ui/dialog';
import { Field, FieldDescription, FieldError, FieldGroup, FieldLabel } from '@/components/ui/field';
import { Input } from '@/components/ui/input';

type Props = {
  open: boolean;
  hostInput: string;
  error: string;
  pending: boolean;
  onOpenChange: (open: boolean) => void;
  onHostChange: (value: string) => void;
  onSubmit: () => void;
};

export default function AddPeerDialog({
  open,
  hostInput,
  error,
  pending,
  onOpenChange,
  onHostChange,
  onSubmit,
}: Props) {
  return (
    <Dialog open={open} onOpenChange={onOpenChange}>
      <DialogContent className="sm:max-w-md">
        <DialogHeader>
          <DialogTitle>{t('devices.t001')}</DialogTitle>
          <DialogDescription>{t('devices.t002')}</DialogDescription>
        </DialogHeader>
        <form
          onSubmit={e => {
            e.preventDefault();
            onSubmit();
          }}
          className="space-y-4"
        >
          <FieldGroup>
            <Field>
              <FieldLabel htmlFor="manual-peer-host">{t('devices.t003')}</FieldLabel>
              <Input
                id="manual-peer-host"
                autoFocus
                autoComplete="off"
                autoCapitalize="none"
                spellCheck={false}
                placeholder={t('devices.t004')}
                value={hostInput}
                onChange={e => onHostChange(e.target.value)}
              />
              <FieldDescription>{t('devices.t005')}</FieldDescription>
              <FieldError>{error}</FieldError>
            </Field>
          </FieldGroup>
          <DialogFooter>
            <Button type="button" variant="outline" onClick={() => onOpenChange(false)}>{t('common.t001')}</Button>
            <Button type="submit" disabled={pending || !hostInput.trim()}>
              {pending ? (
                <>
                  <LoaderCircle className="size-4 animate-spin" />{t('devices.t006')}</>
              ) : (
                t('devices.t007')
              )}
            </Button>
          </DialogFooter>
        </form>
      </DialogContent>
    </Dialog>
  );
}
