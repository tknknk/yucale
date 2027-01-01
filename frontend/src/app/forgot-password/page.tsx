'use client';

import { useState } from 'react';
import { useForm } from 'react-hook-form';
import Link from 'next/link';
import LoadingSpinner from '@/components/LoadingSpinner';
import { requestPasswordReset } from '@/lib/auth';
import SentenceBreaks from '@/components/SentenceBreaks';

interface ForgotPasswordFormData {
  email: string;
}

export default function ForgotPasswordPage() {
  const [error, setError] = useState<string | null>(null);
  const [sentTo, setSentTo] = useState<string | null>(null);
  const {
    register,
    handleSubmit,
    formState: { errors, isSubmitting },
  } = useForm<ForgotPasswordFormData>();

  const onSubmit = async ({ email }: ForgotPasswordFormData) => {
    try {
      setError(null);
      await requestPasswordReset(email);
      setSentTo(email);
    } catch (err: unknown) {
      setError(err instanceof Error ? err.message : 'メールの送信を受け付けられませんでした');
    }
  };

  return (
    <div className="max-w-md mx-auto animate-fade-in">
      <div className="bg-white/90 backdrop-blur-sm rounded-2xl shadow-soft-lg p-8 border border-gray-100/50">
        <h1 className="text-2xl font-bold text-gray-800 mb-6 text-center">パスワードの再設定</h1>

        {sentTo ? (
          <div role="status" className="space-y-3 text-sm text-gray-800">
            {/* 登録の有無を推測されないよう、未登録のアドレスでも同じ表示にする */}
            <p className="break-words">
              <span className="font-medium">{sentTo}</span> にメールを送信しました。
            </p>
            <p>
              メール内のリンクの有効期限は30分です。<br />
              迷惑メールフォルダに入っている場合もありますので、ご確認ください。
            </p>
            <p>メールが届かない場合、登録済みのメールアドレスが正しいかを管理者にお問い合わせください。</p>
          </div>
        ) : (
          <>
            <p className="text-sm text-gray-800 mb-4">
              登録したメールアドレスを入力してください。<br />
              再設定用のリンクをお送りします。
            </p>

            {error && (
              <div
                role="alert"
                className="bg-gradient-to-r from-red-50 to-rose-50 border border-red-200/50 rounded-xl p-4 mb-6 text-red-700 text-sm shadow-sm"
              >
                <SentenceBreaks text={error} />
              </div>
            )}

            <form onSubmit={handleSubmit(onSubmit)} className="space-y-4" noValidate>
              <div>
                <label htmlFor="email" className="block text-sm font-medium text-gray-800 mb-1">
                  メールアドレス
                </label>
                <input
                  type="email"
                  id="email"
                  autoComplete="username"
                  {...register('email', {
                    required: 'メールアドレスは必須です',
                    pattern: {
                      value: /^[A-Z0-9._%+-]+@[A-Z0-9.-]+\.[A-Z]{2,}$/i,
                      message: 'メールアドレスの形式が正しくありません',
                    },
                  })}
                  className={errors.email ? 'border-red-500' : ''}
                  placeholder="メールアドレスを入力"
                  disabled={isSubmitting}
                />
                {errors.email && <p className="mt-1 text-sm text-red-600">{errors.email.message}</p>}
              </div>

              <button
                type="submit"
                disabled={isSubmitting}
                className="w-full btn btn-primary flex items-center justify-center gap-2 disabled:opacity-50 disabled:cursor-not-allowed"
              >
                {isSubmitting && <LoadingSpinner size="sm" />}
                {isSubmitting ? '送信中...' : 'メールを送信'}
              </button>
            </form>
          </>
        )}

        <Link href="/login" className={`${sentTo ? 'mt-6' : 'mt-3'} block w-full btn btn-secondary text-center`}>
          ログイン画面に戻る
        </Link>
      </div>
    </div>
  );
}
