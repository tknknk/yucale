import { render } from '@testing-library/react';
import SentenceBreaks from './SentenceBreaks';

const htmlOf = (text: string) => render(<SentenceBreaks text={text} />).container.innerHTML;

describe('SentenceBreaks', () => {
  it.each([
    ['文の区切りで改行する', '失敗しました。ご確認ください。', '失敗しました。<br>ご確認ください。'],
    ['疑問符でも改行する', '削除しますか？取り消せません。', '削除しますか？<br>取り消せません。'],
    ['読点では改行しない', '無効か、期限切れです', '無効か、期限切れです'],
    ['閉じ括弧の前では改行しない', '「はい。」を選ぶ', '「はい。」を選ぶ'],
    ['空文字でも壊れない', '', ''],
  ])('%s', (_name, text, expected) => {
    expect(htmlOf(text)).toBe(expected);
  });
});
