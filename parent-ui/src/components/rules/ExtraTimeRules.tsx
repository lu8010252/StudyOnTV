import { t } from '@/i18n';
import type { ReactNode } from 'react';
import type { Rules } from '@/schema';
import { ListGroup, ListRow } from '@/components/ui/list';
import { NumberPicker } from '@/components/ui/number-picker';

/** 基本约定之外还能多拿到的时间：按难度给奖励、每天免答与开机免答时长。 */
export default function ExtraTimeRules({
  c,
  change,
  toggle,
  number,
}: {
  c: Rules;
  change: (key: any, value: any) => void;
  toggle: (key: any) => ReactNode;
  number: (key: any, min: number, max: number) => ReactNode;
}) {
  return (
    <ListGroup id="setting-extra-time" title={t('v4.rulesExtraTime')}>
      <ListRow title={t('rules.t052')}>
        {toggle('difficultyRewardEnabled')}
      </ListRow>

      {c.difficultyRewardEnabled &&
        [1, 2, 3, 4, 5].map(star => (
          <ListRow key={star} title={<>{'★'.repeat(star)} {t('rules.t079')}</>}>
            <NumberPicker
              label={star + t('rules.t080')}
              value={Number((c.difficultyRewards as any)?.[star]) || 1}
              min={0.1}
              max={120}
              step={0.1}
              unit={t('common.t024')}
              presets={[0.5, 1, 2, 3, 5, 10]}
              onChange={v => change(`difficultyRewards.${star}`, v)}
            />
          </ListRow>
        ))}

      <ListRow title={t('rules.t102')}>
        {number('dailyFreeMinutes', 0, 120)}
      </ListRow>

      <ListRow title={t('rules.t103')}>
        {number('bootFreeMinutes', 0, 120)}
      </ListRow>

      {c.bootFreeMinutes > 0 && (
        <ListRow title={t('rules.t104')}>
          {number('bootFreeIntervalMinutes', 0, 1440)}
        </ListRow>
      )}
    </ListGroup>
  );
}
