// Next.js 16 で `next lint` と .eslintrc 連携が廃止されたため、ESLint CLI +
// flat config に移行した (旧 .eslintrc.json のルールをそのまま引き継いでいる)。
// `next build` も lint を実行しなくなったので、`npm run lint` を別途回すこと。
import { defineConfig, globalIgnores } from 'eslint/config';
import nextVitals from 'eslint-config-next/core-web-vitals';

export default defineConfig([
  ...nextVitals,
  {
    rules: {
      'react/display-name': 'off',
      'react-hooks/exhaustive-deps': 'warn',
      // eslint-plugin-react-hooks 7 で新設されたルール。移行時点 (2027-01-01) で
      // 認証・予定取得など既存の8箇所が該当する。動作上の不具合ではなく、フレーム
      // ワーク更新と同時に書き換えるのは危険なため warn に留めている。
      // 8箇所を直したらこの行を消し、既定の error に戻すこと。
      'react-hooks/set-state-in-effect': 'warn',
    },
  },
  globalIgnores(['.next/**', 'out/**', 'build/**', 'coverage/**', 'next-env.d.ts']),
]);
