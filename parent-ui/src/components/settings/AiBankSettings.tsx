import AiSettings from '@/AiSettings';
import SpeechSettings from '@/SpeechSettings';
import { t } from '@/i18n';
import { ListGroup, ListFold } from '@/components/ui/list';

/** AI 服务：模型接入与朗读服务；题库来源与自动补题在「题库」。 */
export default function AiBankSettings({ sessionId }: { sessionId: number }) {
  return (
    <div className="space-y-5">
      <AiSettings sessionId={sessionId} />
      <ListGroup>
        <ListFold id="setting-speech" title={t('speech.t063')} padded={false}>
          <SpeechSettings sessionId={sessionId} />
        </ListFold>
      </ListGroup>
    </div>
  );
}
