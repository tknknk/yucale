'use client';

import { useState, useSyncExternalStore } from 'react';
import { useForm } from 'react-hook-form';
import Link from 'next/link';
import LoadingSpinner from '@/components/LoadingSpinner';
import { useAuthContext } from '@/contexts/AuthContext';
import { resetPassword } from '@/lib/auth';
import SentenceBreaks from '@/components/SentenceBreaks';

interface ResetPasswordFormData {
  password: string;
  confirmPassword: string;
}

// トークンは /reset-password#token=... で渡される。フラグメントはサーバーへ送られず
// アクセスログに残らない代わりに、ブラウザでしか読めない（プリレンダー時は null）。
const subscribeHash = (onChange: () => void) => {
  window.addEventListener('hashchange', onChange);
  return () => window.removeEventListener('hashchange', onChange);
};
const getHash = (): string | null => window.location.hash;
const getServerHash = (): string | null => null;

const linkButtonClassName = 'mt-6 block w-full btn btn-primary text-center';

export default function ResetPasswordPage() {
  const { refreshUser } = useAuthContext();
  const hash = useSyncExternalStore(subscribeHash, getHash, getServerHash);
  const token = hash === null ? null : new URLSearchParams(hash.slice(1)).get('token') ?? '';

  const [error, setError] = useState<string | null>(null);
  const [isDone, setIsDone] = useState(false);
  const [showPassword, setShowPassword] = useState(false);
  const {
    register,
    handleSubmit,
    formState: { errors, isSubmitting },
  } = useForm<ResetPasswordFormData>();

  const onSubmit = async ({ password }: ResetPasswordFormData) => {
    try {
      setError(null);
      await resetPassword(token ?? '', password);
      setIsDone(true);
      // サーバー側で全セッションが破棄されるので、ログイン中だった場合の表示も合わせる
      await refreshUser();
    } catch (err: unknown) {
      setError(err instanceof Error ? err.message : 'パスワードの変更に失敗しました');
    }
  };

  const renderContent = () => {
    if (isDone) {
      return (
        <div role="status" className="text-sm text-gray-800">
          <p>
            パスワードを変更しました。<br />
            新しいパスワードでログインしてください。
          </p>
          <Link href="/login" className={linkButtonClassName}>
            ログイン画面へ
          </Link>
        </div>
      );
    }
    if (token === null) {
      return (
        <div className="flex justify-center">
          <LoadingSpinner size="sm" />
        </div>
      );
    }
    if (token === '') {
      return (
        <div role="alert" className="text-sm text-gray-800">
          <p>
            リンクが正しくありません。<br />
            メールのリンクをもう一度開いてください。
          </p>
          <Link href="/forgot-password" className={linkButtonClassName}>
            再設定メールを送り直す
          </Link>
        </div>
      );
    }
    return (
      <>
        {error && (
          <div
            role="alert"
            className="bg-gradient-to-r from-red-50 to-rose-50 border border-red-200/50 rounded-xl p-4 mb-6 text-red-700 text-sm shadow-sm"
          >
            <p><SentenceBreaks text={error} /></p>
            <Link href="/forgot-password" className="underline font-medium">
              再設定メールを送り直す
            </Link>
          </div>
        )}

        <form onSubmit={handleSubmit(onSubmit)} className="space-y-4" noValidate>
          <div>
            <label htmlFor="password" className="block text-sm font-medium text-gray-800 mb-1">
              新しいパスワード
            </label>
            <input
              type={showPassword ? 'text' : 'password'}
              id="password"
              autoComplete="new-password"
              {...register('password', {
                required: 'パスワードは必須です',
                minLength: { value: 4, message: 'パスワードは4文字以上で入力してください' },
                maxLength: { value: 100, message: 'パスワードは100文字以内で入力してください' },
              })}
              className={errors.password ? 'border-red-500' : ''}
              disabled={isSubmitting}
            />
            {errors.password && <p className="mt-1 text-sm text-red-600">{errors.password.message}</p>}
          </div>

          <div>
            <label htmlFor="confirmPassword" className="block text-sm font-medium text-gray-800 mb-1">
              新しいパスワード（確認）
            </label>
            <input
              type={showPassword ? 'text' : 'password'}
              id="confirmPassword"
              autoComplete="new-password"
              {...register('confirmPassword', {
                required: 'パスワードを再入力してください',
                validate: (value, values) => value === values.password || 'パスワードが一致しません',
              })}
              className={errors.confirmPassword ? 'border-red-500' : ''}
              disabled={isSubmitting}
            />
            {errors.confirmPassword && (
              <p className="mt-1 text-sm text-red-600">{errors.confirmPassword.message}</p>
            )}
          </div>

          <label className="flex items-center gap-2 text-sm text-gray-800">
            <input
              type="checkbox"
              checked={showPassword}
              onChange={(event) => setShowPassword(event.target.checked)}
            />
            入力内容を表示する
          </label>

          <button
            type="submit"
            disabled={isSubmitting}
            className="w-full btn btn-primary flex items-center justify-center gap-2 disabled:opacity-50 disabled:cursor-not-allowed"
          >
            {isSubmitting && <LoadingSpinner size="sm" />}
            {isSubmitting ? '変更中...' : 'パスワードを変更'}
          </button>
        </form>
      </>
    );
  };

  return (
    <div className="max-w-md mx-auto animate-fade-in">
      <div className="bg-white/90 backdrop-blur-sm rounded-2xl shadow-soft-lg p-8 border border-gray-100/50">
        <h1 className="text-2xl font-bold text-gray-800 mb-6 text-center">
          新しい<span className="inline-block">パスワードの設定</span>
        </h1>
        {renderContent()}
      </div>
    </div>
  );
}
