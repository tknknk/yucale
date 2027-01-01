'use client';

import { useState, useEffect, useMemo } from 'react';
import { useForm } from 'react-hook-form';
import Link from 'next/link';
import { usePathname } from 'next/navigation';
import { Survey, SurveyDetail, SubmitSurveyResponseRequest, SurveyResponse } from '@/types/survey';
import { submitSurveyResponses } from '@/lib/surveys';
import { validateMandatoryFields } from '@/lib/surveyValidation';
import { linkifyText } from '@/lib/linkify';
import { formatEventPeriod, formatEventStart } from '@/lib/eventDateTime';
import { parseISO, isPast } from 'date-fns';
import LoadingSpinner from './LoadingSpinner';
import SentenceBreaks from '@/components/SentenceBreaks';

// ログインすれば解決するエラー（ユーザー名が登録済み／そのユーザー名で回答済み）は、
// 赤いエラーではなくログインボタン付きの案内として出す
const needsLogin = (message: string): boolean => message.includes('ログイン');

// existingResponses の既定値。毎レンダリングで [] を作ると、これを依存に持つ
// useMemo → reset の useEffect が再帰的に走り続けるので定数を共有する。
const NO_EXISTING_RESPONSES: SurveyResponse[] = [];

interface SurveyResponseFormProps {
  survey: Survey;
  existingResponses?: SurveyResponse[];
  defaultUserName?: string;
  isAuthenticated?: boolean;
  onSuccess?: () => void;
}

interface FormData {
  userName: string;
  belonging: string;
  responses: {
    [detailId: string]: {
      responseOption: string;
      freeText: string;
      checkboxChecked: boolean;
    };
  };
}

// スケジュールの場所・曲・詳細を表示する。ScheduleCardと同じアイコンを使う。
function ScheduleDetailInfo({ detail }: { detail: SurveyDetail }) {
  if (!detail.scheduleLocation && !detail.scheduleSong && !detail.scheduleDescription) {
    return null;
  }
  return (
    <div className="space-y-1 text-sm text-gray-800">
      {/* Location */}
      {detail.scheduleLocation && (
        <p className="flex items-center gap-1">
          <svg className="w-3.5 h-3.5 flex-shrink-0" fill="none" stroke="currentColor" viewBox="0 0 24 24">
            <path strokeLinecap="round" strokeLinejoin="round" strokeWidth={2} d="M17.657 16.657L13.414 20.9a1.998 1.998 0 01-2.827 0l-4.244-4.243a8 8 0 1111.314 0z" />
            <path strokeLinecap="round" strokeLinejoin="round" strokeWidth={2} d="M15 11a3 3 0 11-6 0 3 3 0 016 0z" />
          </svg>
          <span className="break-words min-w-0">{linkifyText(detail.scheduleLocation)}</span>
        </p>
      )}
      {/* Song */}
      {detail.scheduleSong && (
        <div className="flex items-start gap-1">
          <svg className="w-3.5 h-3.5 flex-shrink-0 mt-0.5" fill="none" stroke="currentColor" viewBox="0 0 24 24">
            <path strokeLinecap="round" strokeLinejoin="round" strokeWidth={2} d="M9 19V6l12-3v13M9 19c0 1.105-1.343 2-3 2s-3-.895-3-2 1.343-2 3-2 3 .895 3 2zm12-3c0 1.105-1.343 2-3 2s-3-.895-3-2 1.343-2 3-2 3 .895 3 2zM9 10l12-3" />
          </svg>
          <span className="whitespace-pre-wrap break-words min-w-0">{linkifyText(detail.scheduleSong)}</span>
        </div>
      )}
      {/* Description */}
      {detail.scheduleDescription && (
        <p className="flex items-start gap-1">
          <svg className="w-3.5 h-3.5 flex-shrink-0 mt-0.5" fill="none" stroke="currentColor" viewBox="0 0 24 24">
            <path strokeLinecap="round" strokeLinejoin="round" strokeWidth={2} d="M9 12h6m-6 4h6m2 5H7a2 2 0 01-2-2V5a2 2 0 012-2h5.586a1 1 0 01.707.293l5.414 5.414a1 1 0 01.293.707V19a2 2 0 01-2 2z" />
          </svg>
          <span className="whitespace-pre-wrap break-words min-w-0">{linkifyText(detail.scheduleDescription)}</span>
        </p>
      )}
    </div>
  );
}

export default function SurveyResponseForm({
  survey,
  existingResponses = NO_EXISTING_RESPONSES,
  defaultUserName = '',
  isAuthenticated = false,
  onSuccess,
}: SurveyResponseFormProps) {
  const [isSubmitting, setIsSubmitting] = useState(false);
  const [submitError, setSubmitError] = useState<string | null>(null);
  const [submitSuccess, setSubmitSuccess] = useState(false);
  const [submittedData, setSubmittedData] = useState<FormData | null>(null);

  const isDeadlinePassed = survey.deadlineAt ? isPast(parseISO(survey.deadlineAt)) : false;
  const canRespondAfterDeadline = survey.softDue === true;
  const isResponseDisabled = isDeadlinePassed && !canRespondAfterDeadline;

  // ログイン後にこの出欠調査へ戻れるようにする
  const pathname = usePathname();
  const loginHref = pathname ? `/login?redirect=${encodeURIComponent(pathname)}` : '/login';

  // アカウントを持つ人が非ログインのまま回答すると、あとから回答を編集できなくなる。
  // 回答できる状態のときだけ、先にログインするよう案内する。
  // 送信エラー側でログインを促している場合は重複するので出さない。
  const showLoginGuide =
    !isAuthenticated && !isResponseDisabled && !(submitError !== null && needsLogin(submitError));

  // Build form values from existing responses
  const formValues = useMemo(() => {
    const responses: FormData['responses'] = {};
    if (survey.details) {
      for (const detail of survey.details) {
        const existing = existingResponses.find((r) => r.surveyDetailId === detail.id);
        responses[detail.id.toString()] = {
          responseOption: existing?.responseOption || '',
          freeText: existing?.freeText || '',
          checkboxChecked: existing?.checkboxChecked ?? false,
        };
      }
    }
    const userName = existingResponses.length > 0 ? existingResponses[0].userName : '';
    const belonging = existingResponses.length > 0 ? existingResponses[0].belonging || '' : '';

    return {
      userName: userName || defaultUserName,
      belonging,
      responses,
    };
  }, [survey.details, existingResponses, defaultUserName]);

  const {
    register,
    handleSubmit,
    reset,
    formState: { errors },
  } = useForm<FormData>({
    defaultValues: formValues,
  });

  // Reset form when existingResponses changes (e.g., after data is fetched)
  useEffect(() => {
    reset(formValues);
  }, [formValues, reset]);

  const onSubmit = async (data: FormData) => {
    if (isResponseDisabled) {
      setSubmitError('回答締切を過ぎています');
      return;
    }

    // Validate mandatory fields
    const validationResult = validateMandatoryFields(survey.details, data.responses);
    if (!validationResult.isValid) {
      setSubmitError(validationResult.errorMessage);
      return;
    }

    setIsSubmitting(true);
    setSubmitError(null);
    setSubmitSuccess(false);

    try {
      const request: SubmitSurveyResponseRequest = {
        userName: data.userName,
        belonging: data.belonging || undefined,
        responses: Object.entries(data.responses).map(([detailId, response]) => ({
          surveyDetailId: parseInt(detailId, 10),
          responseOption: response.responseOption || undefined,
          freeText: response.freeText || undefined,
          checkboxChecked: survey.enableCheckbox ? !!response.checkboxChecked : undefined,
        })),
      };

      await submitSurveyResponses(survey.urlId, request);
      setSubmitSuccess(true);
      setSubmittedData(data);
      // 画面を一番上にスクロール
      window.scrollTo({ top: 0, behavior: 'smooth' });
      // ログイン状態の場合のみonSuccessを呼び出す（データ再取得のため）
      // 非ログイン状態では回答内容を表示するため、リロードしない
      if (onSuccess && isAuthenticated) {
        onSuccess();
      }
    } catch (err: unknown) {
      console.error('Failed to submit responses:', err);
      // APIからのエラーメッセージを取得
      let errorMessage = '回答の送信に失敗しました';
      if (err && typeof err === 'object' && 'response' in err) {
        const axiosError = err as { response?: { data?: { message?: string } } };
        if (axiosError.response?.data?.message) {
          errorMessage = axiosError.response.data.message;
        }
      }
      setSubmitError(errorMessage);
    } finally {
      setIsSubmitting(false);
    }
  };

  if (!survey.details || survey.details.length === 0) {
    return <div className="text-gray-800">対象スケジュールがありません</div>;
  }

  // 日付順（近い順）にソート
  const sortedDetails = [...survey.details].sort(
    (a, b) => new Date(a.scheduleDtstart).getTime() - new Date(b.scheduleDtstart).getTime()
  );

  // 送信成功した場合、回答内容を表示
  if (submitSuccess && submittedData) {
    return (
      <div className="space-y-6">
        <div className="bg-green-50 border border-green-200 rounded-md p-4">
          <p className="text-green-700 font-medium">回答を受け付けました</p>
          {!isAuthenticated && (
            <div className="mt-3">
              <p className="text-green-600 text-sm mb-2">
                回答を編集するには、同じユーザー名（{submittedData.userName}）でアカウント作成してください。
              </p>
              <Link
                href={`/register?username=${encodeURIComponent(submittedData.userName)}`}
                className="inline-flex items-center px-3 py-1.5 text-sm font-medium text-white bg-primary-600 border border-transparent rounded-md shadow-sm hover:bg-primary-700 focus:outline-none focus:ring-2 focus:ring-offset-2 focus:ring-primary-500"
              >
                アカウント作成
              </Link>
            </div>
          )}
        </div>

        <div className="bg-gray-50 rounded-md p-4">
          <h3 className="text-lg font-medium text-gray-900 mb-4">送信した回答内容</h3>

          <div className="space-y-2 mb-4">
            <p className="text-sm">
              <span className="font-medium text-gray-800">ユーザー名:</span>{' '}
              <span className="text-gray-900">{submittedData.userName}</span>
            </p>
            {submittedData.belonging && (
              <p className="text-sm">
                <span className="font-medium text-gray-800">所属:</span>{' '}
                <span className="text-gray-900">{submittedData.belonging}</span>
              </p>
            )}
          </div>

          <div className="space-y-3">
            {sortedDetails.map((detail) => {
              const response = submittedData.responses[detail.id.toString()];
              return (
                <div key={detail.id} className="border border-gray-200 rounded-md p-3 bg-white">
                  <div className="font-medium text-gray-900 text-sm">{detail.scheduleSummary}</div>
                  <div className="text-xs text-gray-800 mb-2">
                    {formatEventStart(detail.scheduleDtstart, detail.scheduleAllDay)}
                  </div>
                  <div className="mb-2 text-xs">
                    <ScheduleDetailInfo detail={detail} />
                  </div>
                  <div className="flex items-center gap-2">
                    {response?.responseOption && (
                      <span
                        className={`inline-block px-2 py-0.5 rounded text-xs font-medium ${
                          (() => {
                            const opt = survey.responseOptions?.find(o => o.option === response.responseOption);
                            if (opt?.isAttending) return 'bg-green-100 text-green-800';
                            return 'bg-red-100 text-red-800';
                          })()
                        }`}
                      >
                        {response.responseOption}
                      </span>
                    )}
                    {response?.freeText && (
                      <span className="text-xs text-gray-800">{response.freeText}</span>
                    )}
                    {!response?.responseOption && !response?.freeText && (
                      <span className="text-xs text-gray-400">未回答</span>
                    )}
                  </div>
                </div>
              );
            })}
          </div>
        </div>

        {/* ログイン済みの場合は回答編集ボタン、非ログインの場合は会員登録/ログインへの誘導 */}
        {isAuthenticated ? (
          <div className="flex justify-end pt-4 border-t">
            <button
              type="button"
              onClick={() => {
                setSubmitSuccess(false);
                setSubmittedData(null);
              }}
              className="px-4 py-2 text-sm font-medium text-primary-600 bg-white border border-primary-300 rounded-md shadow-sm hover:bg-primary-50 focus:outline-none focus:ring-2 focus:ring-offset-2 focus:ring-primary-500"
            >
              回答を編集する
            </button>
          </div>
        ) : null}
      </div>
    );
  }

  return (
    <form onSubmit={handleSubmit(onSubmit)} className="space-y-6">
      {isDeadlinePassed && (
        <div className={`border rounded-md p-4 ${isResponseDisabled ? 'bg-red-50 border-red-200 text-red-700' : 'bg-amber-50 border-amber-200 text-amber-700'}`}>
          {isResponseDisabled
            ? 'この出欠調査は締め切りました'
            : '回答締切を過ぎていますが、回答/編集が可能です'}
        </div>
      )}

      {showLoginGuide && (
        <div className="bg-blue-50 border border-blue-200 rounded-md p-4">
          <p className="text-blue-700 text-sm">
            アカウントを登録済みの場合はログインしてから回答してください。
          </p>
          <p className="mt-1 text-blue-700 text-xs">
            ログインすると、送信した回答をあとから編集できます。
          </p>
          <Link
            href={loginHref}
            className="mt-3 inline-flex items-center px-3 py-1.5 text-sm font-medium text-white bg-primary-600 border border-transparent rounded-md shadow-sm hover:bg-primary-700 focus:outline-none focus:ring-2 focus:ring-offset-2 focus:ring-primary-500"
          >
            ログインする
          </Link>
        </div>
      )}

      {submitSuccess && (
        <div className="bg-green-50 border border-green-200 rounded-md p-4 text-green-700">
          回答を送信しました
        </div>
      )}

      {submitError && (
        needsLogin(submitError) ? (
          <div className="bg-amber-50 border border-amber-200 rounded-md p-4">
            <p className="text-amber-700 mb-2"><SentenceBreaks text={submitError} /></p>
            <Link
              href="/login"
              className="inline-flex items-center px-3 py-1.5 text-sm font-medium text-white bg-amber-600 border border-transparent rounded-md shadow-sm hover:bg-amber-700 focus:outline-none focus:ring-2 focus:ring-offset-2 focus:ring-amber-500"
            >
              ログイン
            </Link>
          </div>
        ) : (
          <div className="bg-red-50 border border-red-200 rounded-md p-4 text-red-700">
            <SentenceBreaks text={submitError} />
          </div>
        )
      )}

      {/* User Name */}
      <div>
        <label htmlFor="userName" className="block text-sm font-medium text-gray-800">
          ユーザー名（表示名） <span className="text-red-500">*</span>
        </label>
        <div className="relative mt-1">
          <input
            type="text"
            id="userName"
            {...register('userName', {
              required: 'ユーザー名は必須です',
              maxLength: { value: 100, message: 'ユーザー名は100文字以内で入力してください' },
            })}
            className={`block w-full rounded-md shadow-sm sm:text-sm px-3 py-2 ${
              errors.userName ? 'border-red-500 border' : 'border border-gray-300'
            } ${isAuthenticated ? 'bg-gray-100 text-gray-600 pr-10 cursor-not-allowed' : 'focus:border-primary-500 focus:ring-primary-500'}`}
            placeholder="ユーザー名を入力"
            disabled={isSubmitting || isResponseDisabled || isAuthenticated}
            readOnly={isAuthenticated}
          />
          {isAuthenticated && (
            <div className="absolute inset-y-0 right-0 flex items-center pr-3 pointer-events-none">
              <svg
                className="h-5 w-5 text-gray-400"
                xmlns="http://www.w3.org/2000/svg"
                viewBox="0 0 20 20"
                fill="currentColor"
                aria-hidden="true"
              >
                <path
                  fillRule="evenodd"
                  d="M10 1a4.5 4.5 0 00-4.5 4.5V9H5a2 2 0 00-2 2v6a2 2 0 002 2h10a2 2 0 002-2v-6a2 2 0 00-2-2h-.5V5.5A4.5 4.5 0 0010 1zm3 8V5.5a3 3 0 10-6 0V9h6z"
                  clipRule="evenodd"
                />
              </svg>
            </div>
          )}
        </div>
        {isAuthenticated && (
          <p className="mt-1 text-xs text-gray-500">
            ユーザー名は
            <Link href="/user" className="text-primary-600 hover:text-primary-800 underline">
              ユーザー設定
            </Link>
            から変更できます
          </p>
        )}
        {errors.userName && (
          <p className="mt-1 text-sm text-red-600">{errors.userName.message}</p>
        )}
      </div>

      {/* Belonging */}
      {survey.belongingList && survey.belongingList.length > 0 && (
        <div>
          <label className="block text-sm font-medium text-gray-800">
            所属 <span className="text-red-500">*</span>
          </label>
          <div className="mt-2 flex flex-wrap gap-4">
            {survey.belongingList.map((belonging) => (
              <label key={belonging} className="flex items-center">
                <input
                  type="radio"
                  {...register('belonging', {
                    required: '所属は必須です',
                  })}
                  value={belonging}
                  className="h-4 w-4 border-gray-300 text-primary-600 focus:ring-primary-500"
                  disabled={isSubmitting || isResponseDisabled}
                />
                <span className="ml-2 text-sm text-gray-800">{belonging}</span>
              </label>
            ))}
          </div>
          {errors.belonging && (
            <p className="mt-1 text-sm text-red-600">{errors.belonging.message}</p>
          )}
        </div>
      )}

      {/* Response for each schedule */}
      <div className="space-y-4">
        <h3 className="text-sm font-medium text-gray-800">出欠回答</h3>
        {sortedDetails.map((detail) => (
          <div
            key={detail.id}
            className="border border-gray-200 rounded-md p-4 space-y-3"
          >
            <div className="flex items-center gap-1">
              <span className="font-medium text-gray-900">{detail.scheduleSummary}</span>
              {detail.mandatory && (
                <span className="text-red-500">*</span>
              )}
            </div>
            <div className="text-sm text-gray-800">
              {formatEventPeriod(detail.scheduleDtstart, detail.scheduleDtend, detail.scheduleAllDay)}
            </div>

            <ScheduleDetailInfo detail={detail} />

            {/* Response Option */}
            {survey.responseOptions && survey.responseOptions.length > 0 && (
              <div className="flex flex-wrap gap-2">
                {survey.responseOptions.map((opt) => (
                  <label key={opt.option} className="flex items-center">
                    <input
                      type="radio"
                      {...register(`responses.${detail.id}.responseOption`)}
                      value={opt.option}
                      className="h-4 w-4 border-gray-300 text-primary-600 focus:ring-primary-500"
                      disabled={isSubmitting || isResponseDisabled}
                    />
                    <span className="ml-2 text-sm text-gray-800">{opt.option}</span>
                  </label>
                ))}
              </div>
            )}

            {/* Free Text */}
            {survey.enableFreetext && (
              <div>
                <input
                  type="text"
                  {...register(`responses.${detail.id}.freeText`)}
                  placeholder="備考（任意）"
                  className="block w-full rounded-md border border-gray-300 shadow-sm focus:border-primary-500 focus:ring-primary-500 sm:text-sm px-3 py-2"
                  disabled={isSubmitting || isResponseDisabled}
                />
              </div>
            )}

            {/* Checkbox */}
            {survey.enableCheckbox && survey.checkboxLabel && (
              <label className="flex items-center gap-2">
                <input
                  type="checkbox"
                  {...register(`responses.${detail.id}.checkboxChecked`)}
                  className="h-4 w-4 rounded border-gray-300 text-primary-600 focus:ring-primary-500"
                  disabled={isSubmitting || isResponseDisabled}
                />
                <span className="text-sm text-gray-800">{survey.checkboxLabel}</span>
              </label>
            )}
          </div>
        ))}
      </div>

      {/* Submit Button */}
      <div className="flex justify-end">
        <button
          type="submit"
          disabled={isSubmitting || isResponseDisabled}
          className="inline-flex items-center px-4 py-2 text-sm font-medium text-white bg-primary-600 border border-transparent rounded-md shadow-sm hover:bg-primary-700 focus:outline-none focus:ring-2 focus:ring-offset-2 focus:ring-primary-500 disabled:opacity-50 disabled:cursor-not-allowed"
        >
          {isSubmitting && <LoadingSpinner size="sm" className="mr-2" />}
          {existingResponses.length > 0 ? '回答を更新' : '回答を送信'}
        </button>
      </div>
    </form>
  );
}
