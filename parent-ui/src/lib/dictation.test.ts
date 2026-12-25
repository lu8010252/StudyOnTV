import assert from 'node:assert/strict';
import { parseDictationItems } from './dictation.ts';

assert.deepEqual(parseDictationItems(''), []);
assert.deepEqual(parseDictationItems('   \n  \n'), []);
assert.deepEqual(
  parseDictationItems('apple\nbanana\norange'),
  ['apple', 'banana', 'orange'],
);
assert.deepEqual(
  parseDictationItems('床前明月光，疑是地上霜。\n举头望明月，低头思故乡。'),
  ['床前明月光，疑是地上霜。', '举头望明月，低头思故乡。'],
);
assert.deepEqual(
  parseDictationItems('苹果、香蕉、橘子'),
  ['苹果', '香蕉', '橘子'],
);
assert.deepEqual(
  parseDictationItems('apple, banana, orange'),
  ['apple', 'banana', 'orange'],
);
assert.deepEqual(
  parseDictationItems('Hello, how are you?'),
  ['Hello, how are you?'],
);
assert.deepEqual(
  parseDictationItems('床前明月光，疑是地上霜。'),
  ['床前明月光，疑是地上霜。'],
);
assert.equal(
  parseDictationItems(Array.from({ length: 120 }, (_, i) => `word${i}`).join('\n')).length,
  100,
);
console.log('dictation tests passed');
