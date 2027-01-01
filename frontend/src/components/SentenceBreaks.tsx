import { Fragment } from 'react';

/**
 * 文の終わり（。？）ごとに改行して表示する。
 * エラーや確認ダイアログのように、中身が変数で渡される文章に使う。
 * 画面に直接書く文章は <br /> を入れればよい。
 */
export default function SentenceBreaks({ text }: { text: string }) {
  const sentences = text.replace(/([。？])(?=[^\s」』）)])/g, '$1\n').split('\n');
  return sentences.map((sentence, index) => (
    <Fragment key={index}>
      {index > 0 && <br />}
      {sentence}
    </Fragment>
  ));
}
