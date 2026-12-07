import { t } from '@/i18n';
import { brandTip } from '@/keepalive';

export type CheckGuide = {
  settingPath?: string;
  adbCommand?: string;
};

export function buildCheckGuide(checkId: string, device: any): CheckGuide {
  const tv = device?.flavor === 'tv';
  const pkg = tv ? 'com.studyontv.tv' : 'com.studyontv.mobile';
  const ip = device?.ip || t('device.t177');
  const connect = `adb connect ${ip}:5555`;
  switch (checkId) {
    case 'overlay':
      return {
        settingPath: tv ? t('keepalive.pathOverlayTv') : t('keepalive.pathOverlayMobile'),
        adbCommand: `${connect}\nadb shell appops set ${pkg} SYSTEM_ALERT_WINDOW allow`,
      };
    case 'usage':
      return {
        settingPath: tv ? t('keepalive.pathUsageTv') : t('keepalive.pathUsageMobile'),
        adbCommand: `${connect}\nadb shell appops set ${pkg} GET_USAGE_STATS allow`,
      };
    case 'accessibility':
      return {
        settingPath: tv ? t('keepalive.pathA11yTv') : t('keepalive.pathA11yMobile'),
        adbCommand: `${connect}\nadb shell settings put secure enabled_accessibility_services ${pkg}/com.studyontv.tv.WatchAccessibilityService\nadb shell settings put secure accessibility_enabled 1`,
      };
    case 'guard':
      return {
        settingPath: t('keepalive.pathGuard'),
        adbCommand: `${connect}\nadb shell pm grant ${pkg} android.permission.WRITE_SECURE_SETTINGS`,
      };
    case 'listener':
      return {
        settingPath: tv ? t('keepalive.pathListenerTv') : t('keepalive.pathListenerMobile'),
        adbCommand: `${connect}\nadb shell cmd notification allow_listener ${pkg}/com.studyontv.tv.RevivalListener`,
      };
    case 'battery':
      return {
        settingPath: tv ? t('keepalive.pathBatteryTv') : t('keepalive.pathBatteryMobile'),
        adbCommand: `${connect}\nadb shell dumpsys deviceidle whitelist +${pkg}`,
      };
    case 'notifications':
      return {
        settingPath: t('keepalive.pathNotifications'),
        adbCommand: `${connect}\nadb shell pm grant ${pkg} android.permission.POST_NOTIFICATIONS`,
      };
    case 'service':
      return {
        settingPath: brandTip(device),
        adbCommand: `${connect}\nadb shell am start -n ${pkg}/com.studyontv.tv.MainActivity`,
      };
    case 'autostart':
      return {
        settingPath: brandTip(device),
        adbCommand: `${connect}\nadb shell dumpsys deviceidle whitelist +${pkg}\nadb shell settings put secure enabled_accessibility_services ${pkg}/com.studyontv.tv.WatchAccessibilityService\nadb shell settings put secure accessibility_enabled 1`,
      };
    default:
      return {};
  }
}
