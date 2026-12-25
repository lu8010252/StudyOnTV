import assert from 'node:assert/strict';
import {extractDocument,parseQuestionText} from './document-import.ts';
const items=parseQuestionText('1. 2 + 2 = ?\nA. 3\nB. 4\n答案：B\n解析：相加得 4\n2. 选出偶数\nA. 2 B. 3 C. 4\n答案：AC\n3. 地球是圆的\n答案：正确\n4. 苹果的英文\n答案：apple|Apple');
assert.equal(items.length,4);
assert.deepEqual(items[0].a,['3','4']);assert.equal(items[0].k,1);assert.equal(items[0].tip,'相加得 4');
assert.deepEqual(items[1].correctIndices,[0,2]);assert.equal(items[2].type,'boolean');
assert.deepEqual(items[3].answers,['apple','Apple']);
assert.throws(()=>parseQuestionText('1. 没有答案的题目'),/无法识别/);
assert.throws(()=>parseQuestionText('1. question\nA. first\nB. second\n答案：D'),/无法识别/);
assert.throws(()=>parseQuestionText(''),/没有可提取的文字/);

const utf8Json=new File(['\uFEFF{"items":[{"q":"1+1","a":["1","2"],"k":1}]}'],'wechat-shared-bank',{type:'application/octet-stream'});
assert.equal(await extractDocument(utf8Json),'{"items":[{"q":"1+1","a":["1","2"],"k":1}]}');

const binaryFile=new File([new Uint8Array([0x89,0x50,0x4e,0x47,0x0d,0x0a,0x1a,0x0a,0x00,0x00,0x00,0x0d])],'photo.png',{type:'image/png'});
await assert.rejects(()=>extractDocument(binaryFile),/暂不支持该文件格式/);

console.log('PASS document parsing: single/multiple/boolean/text, explanations, binary rejection and invalid input');
