import React from 'react';
import { render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import ForgotPasswordPage from './page';
import { requestPasswordReset } from '@/lib/auth';

jest.mock('@/lib/auth', () => ({ requestPasswordReset: jest.fn() }));

const mockRequest = requestPasswordReset as jest.MockedFunction<typeof requestPasswordReset>;

const submit = async (email: string) => {
  if (email) await userEvent.type(screen.getByLabelText('メールアドレス'), email);
  await userEvent.click(screen.getByRole('button', { name: 'メールを送信' }));
};

describe('ForgotPasswordPage', () => {
  beforeEach(() => jest.clearAllMocks());

  it('送信後は、宛先と届かない場合の案内を表示する', async () => {
    mockRequest.mockResolvedValue(undefined);
    render(<ForgotPasswordPage />);

    await submit('user@example.com');

    const status = await screen.findByRole('status');
    expect(status).toHaveTextContent('user@example.com にメールを送信しました');
    expect(status).toHaveTextContent(
      'メールが届かない場合、登録済みのメールアドレスが正しいかを管理者にお問い合わせください'
    );
    expect(mockRequest).toHaveBeenCalledWith('user@example.com');
    expect(screen.queryByRole('button', { name: 'メールを送信' })).not.toBeInTheDocument();
  });

  it.each([
    ['', 'メールアドレスは必須です'],
    ['invalid', 'メールアドレスの形式が正しくありません'],
  ])('不正な入力 "%s" は送信しない', async (email, message) => {
    render(<ForgotPasswordPage />);

    await submit(email);

    expect(await screen.findByText(message)).toBeInTheDocument();
    expect(mockRequest).not.toHaveBeenCalled();
  });

  it('エラー時は理由を表示し、再送できる', async () => {
    mockRequest.mockRejectedValue(new Error('リクエストが多すぎます'));
    render(<ForgotPasswordPage />);

    await submit('user@example.com');

    expect(await screen.findByRole('alert')).toHaveTextContent('リクエストが多すぎます');
    expect(screen.getByRole('button', { name: 'メールを送信' })).toBeEnabled();
  });
});
