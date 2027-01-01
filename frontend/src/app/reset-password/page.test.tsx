import React from 'react';
import { render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import ResetPasswordPage from './page';
import { resetPassword } from '@/lib/auth';
import { useAuthContext } from '@/contexts/AuthContext';

jest.mock('@/lib/auth', () => ({ resetPassword: jest.fn() }));
jest.mock('@/contexts/AuthContext');

const mockReset = resetPassword as jest.MockedFunction<typeof resetPassword>;
const mockRefreshUser = jest.fn();

const submit = async (password: string, confirmPassword: string) => {
  await userEvent.type(screen.getByLabelText('新しいパスワード'), password);
  await userEvent.type(screen.getByLabelText('新しいパスワード（確認）'), confirmPassword);
  await userEvent.click(screen.getByRole('button', { name: 'パスワードを変更' }));
};

describe('ResetPasswordPage', () => {
  beforeEach(() => {
    jest.clearAllMocks();
    (useAuthContext as jest.Mock).mockReturnValue({ refreshUser: mockRefreshUser });
    window.location.hash = '#token=abc-_123';
  });

  afterEach(() => {
    window.location.hash = '';
  });

  it('リンクのトークンでパスワードを変更し、ログイン状態を更新する', async () => {
    mockReset.mockResolvedValue(undefined);
    render(<ResetPasswordPage />);

    await submit('newpass', 'newpass');

    expect(await screen.findByRole('status')).toHaveTextContent('パスワードを変更しました');
    expect(mockReset).toHaveBeenCalledWith('abc-_123', 'newpass');
    expect(mockRefreshUser).toHaveBeenCalledTimes(1);
    expect(screen.getByRole('link', { name: 'ログイン画面へ' })).toHaveAttribute('href', '/login');
  });

  it.each([
    ['newpass', 'different', 'パスワードが一致しません'],
    ['123', '123', 'パスワードは4文字以上で入力してください'],
  ])('不正な入力 (%s / %s) は送信しない', async (password, confirm, message) => {
    render(<ResetPasswordPage />);

    await submit(password, confirm);

    expect(await screen.findByText(message)).toBeInTheDocument();
    expect(mockReset).not.toHaveBeenCalled();
  });

  it('期限切れなら理由と、送り直すためのリンクを表示する', async () => {
    mockReset.mockRejectedValue(new Error('有効期限が切れています'));
    render(<ResetPasswordPage />);

    await submit('newpass', 'newpass');

    expect(await screen.findByRole('alert')).toHaveTextContent('有効期限が切れています');
    expect(screen.getByRole('link', { name: '再設定メールを送り直す' })).toHaveAttribute('href', '/forgot-password');
    expect(mockRefreshUser).not.toHaveBeenCalled();
  });

  it('トークンがなければ入力欄を出さない', () => {
    window.location.hash = '';
    render(<ResetPasswordPage />);

    expect(screen.getByRole('alert')).toHaveTextContent('リンクが正しくありません');
    expect(screen.queryByLabelText('新しいパスワード')).not.toBeInTheDocument();
  });
});
