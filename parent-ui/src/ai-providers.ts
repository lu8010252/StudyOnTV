import { t } from '@/i18n';
export type Provider={id:string,name:string,baseUrl:string,model:string,visionModel:string,note:string,keyUrl:string};

// Must stay in sync with GradingService.providers() in the Android app; custom 放最后。
export const builtinProviders:Provider[]=[
 {id:'deepseek',name:'DeepSeek',baseUrl:'https://api.deepseek.com/v1',model:'deepseek-flash',visionModel:'deepseek-flash',get note() { return t('ai.t001'); },keyUrl:'https://platform.deepseek.com/api_keys'},
 {id:'dashscope',get name() { return t('ai.t002'); },baseUrl:'https://dashscope.aliyuncs.com/compatible-mode/v1',model:'qwen3.8-flash',visionModel:'qwen3.8-flash',note:'',keyUrl:'https://bailian.console.aliyun.com/?apiKey=1'},
 {id:'zhipu',get name() { return t('ai.t003'); },baseUrl:'https://open.bigmodel.cn/api/paas/v4',model:'glm-4.7-flash',visionModel:'glm-4.6v-flash',get note() { return t('ai.t004'); },keyUrl:'https://open.bigmodel.cn/usercenter/apikeys'},
 {id:'moonshot',get name() { return t('ai.t005'); },baseUrl:'https://api.moonshot.cn/v1',model:'kimi-k3.1-pro',visionModel:'kimi-k3.1-pro',note:'',keyUrl:'https://platform.moonshot.cn/console/api-keys'},
 {id:'siliconflow',get name() { return t('ai.t006'); },baseUrl:'https://api.siliconflow.cn/v1',model:'Qwen/Qwen3-8B',visionModel:'Qwen/Qwen3-VL-8B-Instruct',note:'',keyUrl:'https://cloud.siliconflow.cn/account/ak'},
 {id:'volcengine',get name() { return t('ai.t007'); },baseUrl:'https://ark.cn-beijing.volces.com/api/v3',model:'doubao-seed-2-1-lite-260915',visionModel:'doubao-seed-2-1-lite-260915',get note() { return t('ai.t008'); },keyUrl:'https://console.volcengine.com/ark'},
 {id:'openrouter',name:'OpenRouter',baseUrl:'https://openrouter.ai/api/v1',model:'openai/gpt-6-luna',visionModel:'openai/gpt-6-luna',note:'',keyUrl:'https://openrouter.ai/keys'},
 {id:'openai',name:'OpenAI',baseUrl:'https://api.openai.com/v1',model:'gpt-6-luna',visionModel:'gpt-6-luna',note:'',keyUrl:'https://platform.openai.com/api-keys'},
 {id:'ollama',get name() { return t('ai.t009'); },baseUrl:'http://192.168.1.10:11434/v1',model:'qwen3:8b',visionModel:'qwen3-vl:8b',get note() { return t('ai.t010'); },keyUrl:''},
 {id:'custom',get name() { return t('ai.t011'); },baseUrl:'',model:'',visionModel:'',note:'',keyUrl:''},
];
