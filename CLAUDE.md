# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

## Project Overview

共有カレンダーWebアプリケーション。Next.js 16フロントエンドとSpring Boot 4.2バックエンドで構成。ICS形式でのカレンダー配信をサポート。

## Development Commands

### Docker起動（推奨）
```bash
docker-compose up --build          # 全サービス起動
docker-compose up -d --build       # バックグラウンド起動
docker-compose down -v             # 停止+データ削除
```

### バックエンド (Java 21 / Spring Boot 4.2)
```bash
cd backend
./mvnw spring-boot:run             # 開発サーバー起動
./mvnw test                        # 全テスト実行
./mvnw test -Dtest=AuthServiceTest # 単一テストクラス
./mvnw test -Dtest=AuthServiceTest#testRegister  # 単一メソッド
./mvnw clean package -DskipTests   # ビルド
```

### フロントエンド (Next.js 16 / TypeScript)
```bash
cd frontend
npm run dev                        # 開発サーバー (localhost:3000)
npm run lint                       # ESLint
npm test                           # Jest全テスト
npm test -- --watch                # ウォッチモード
npm test -- Header.test.tsx        # 単一ファイル
npm run build                      # プロダクションビルド
```

### コンテナ内テスト
```bash
docker-compose -f docker-compose.test.yml run --rm backend-test
docker-compose -f docker-compose.test.yml run --rm frontend-test
```

## Architecture

### 認証フロー
- Spring Securityのform loginを使用（`/api/auth/login`）
- セッションはSpring Session JDBCでPostgreSQLに永続化
- ログインリクエストは`application/x-www-form-urlencoded`形式
- `CustomUserDetailsService`はメールアドレスでログイン（`findByEmail`のみ。ユーザー名ではログイン不可）
- CSRF保護: 一部エンドポイント除外（`/api/auth/**`, `/calendar.ics`, `/api/surveys/*/responses`）
- パスワードリセット: `/api/auth/password-reset/request`（メール送信）と`/confirm`（変更）。トークンは30分・1回限りで、DBにはSHA-256ハッシュのみ保存。登録の有無を推測されないよう、`request`はユーザー検索ごと非同期で常に同じ応答を返す。開発環境のメールはMailpit（http://localhost:8025）に届く
- レート制限: ログイン試行5回失敗で15分間ロック（`RateLimitFilter`）

### ロールベースアクセス制御
```
NO_ROLE → VIEWER → EDITOR → ADMIN
```
- `SecurityConfig.java`: エンドポイント別アクセス制御
- `@EnableMethodSecurity`: メソッドレベルの認可
- `ADMIN_EMAIL`環境変数: 登録時に自動ADMIN付与

### バックエンド構造
```
backend/src/main/java/io/github/tknknk/yucale/
├── config/         # SecurityConfig, WebConfig, RateLimitFilter, GlobalExceptionHandler
├── controller/     # REST API (Auth, PasswordReset, Schedule, Admin, Ics, Health, Notice, Survey)
├── service/        # ビジネスロジック
├── repository/     # Spring Data JPA
├── entity/         # User, Schedule, AuthRequest, PasswordResetToken, Notice, Survey (Serializable必須)
├── dto/            # リクエスト/レスポンス
├── enums/          # Role, RequestStatus
├── exception/      # ConflictException, ResourceNotFoundException
├── security/       # CustomUserDetails, CustomUserDetailsService
└── validation/     # カスタムバリデーション (@NoSymbols, @ValidDateTimeRange)
```

### フロントエンド構造
```
frontend/src/
├── app/            # Next.js App Router (page.tsx)
├── components/     # Reactコンポーネント + テスト (*.test.tsx)
├── contexts/       # AuthContext (認証状態管理)
├── hooks/          # useAuth, useSchedules
├── lib/            # API通信 (api.ts, auth.ts, schedules.ts, admin.ts)
└── types/          # TypeScript型定義
```

### API通信
- `frontend/src/lib/api.ts`: Axiosインスタンス（withCredentials: true）
- `frontend/src/lib/auth.ts`: ログインはURLSearchParamsで送信
- レスポンス形式: `ApiResponse<T>` (success, message, data)

## Environment Variables

### バックエンド
| 変数 | 説明 |
|------|------|
| `ADMIN_EMAIL` | 登録時にADMINロールを付与するメールアドレス |
| `DISCORD_WEBHOOK_URL` | 権限リクエスト通知用 |
| `DISCORD_NOTIFY_REQUEST` | ロール変更リクエスト時のDiscord通知ON/OFF（デフォルト: true） |
| `DISCORD_NOTIFY_APPROVAL` | リクエスト承認時のDiscord通知ON/OFF（デフォルト: true） |
| `DISCORD_NOTIFY_REJECTION` | リクエスト却下時のDiscord通知ON/OFF（デフォルト: true） |
| `DISCORD_NOTIFY_PASSWORD_RESET` | パスワード再設定の申請時のDiscord通知ON/OFF（デフォルト: true）。未登録アドレスや送信上限超過では通知しない |
| `MAIL_HOST` | SMTPサーバー。空ならメールを送らない。compose の既定は開発が`mailpit`、本番が`smtp.gmail.com`（デフォルト: 空） |
| `MAIL_PORT` | SMTPポート（デフォルト: 587） |
| `MAIL_USERNAME` | SMTPユーザー名（Gmailならアドレス）（デフォルト: 空） |
| `MAIL_PASSWORD` | SMTPパスワード。Gmailでは通常のパスワードではなく「アプリパスワード」（空白なし）（デフォルト: 空） |
| `MAIL_FROM` | 差出人アドレス。空なら`MAIL_USERNAME`（デフォルト: 空） |
| `MAIL_SMTP_AUTH` | SMTP認証を行うか。無効にするのはMailpit利用時のみ（デフォルト: true） |
| `MAIL_SMTP_STARTTLS` | TLSを必須にするか。無効にするのはMailpit利用時のみ（デフォルト: true） |
| `DEFAULT_BELONGING_LIST` | 出欠調査の所属リスト（デフォルト: S,A,T,B） |
| `DEFAULT_RESPONSE_OPTIONS` | 出欠調査の回答選択肢（デフォルト: 出席,欠席,未定） |
| `DEFAULT_ATTENDING_OPTIONS` | 出席扱いとする回答選択肢（デフォルト: 出席） |
| `DEFAULT_CHECKBOX_LABEL` | 出欠調査作成時のチェックボックスのデフォルトラベル（デフォルト: 空） |
| `ATTENDEE_SUFFIXES` | 出席系オプションごとに`schedules.attendees`の名前へ付ける接尾辞（`オプション:接尾辞`のカンマ区切り、デフォルト: `遅刻:遅,早退:早`）。例: 遅刻の回答者は`田中(遅)`と記載される。記載のないオプション（通常は出席）は名前のみ。スケジュールカード左端のラインもこの接尾辞で出し分ける（出席=全高、早退=上半分、遅刻=下半分）。接尾辞を変えた場合は`frontend/src/lib/attendance.ts`の対応表も更新する |
| `LOGIN_MAX_FAILED_ATTEMPTS` | ログイン施錠までの連続失敗回数（デフォルト: 5） |
| `LOGIN_LOCK_DURATION_MINUTES` | ログイン施錠時間・分（デフォルト: 15） |
| `APP_COOKIE_SECURE` | セッション/CSRF CookieにSecure属性を付与（デフォルト: false）。HTTPS配信の本番では`true`必須 |
| `APP_TRUSTED_PROXY_COUNT` | 前段の信頼するリバースプロキシ段数（デフォルト: 0）。レート制限のクライアントIP判定に使用。`X-Forwarded-For`詐称を防ぐため、本番（CloudFront+nginx）では`2`を指定 |
| `APP_CORS_ALLOWED_ORIGINS` | CORS許可オリジン（カンマ区切り、デフォルト: `http://localhost:3000`）。本番ではCloudFront URLを指定。未設定だとAPIのPOSTが403になる |
| `ORIGIN_VERIFY_SECRET` | CloudFrontがオリジンへ付与する共有シークレット（nginxが`X-Origin-Verify`を検証し不一致なら403）。SGはCloudFrontのマネージドプレフィックスリスト＝全AWSアカウントのCloudFrontを許可するため、未設定だと第三者が自前のディストリビューションでオリジンへ直接到達できる。生成: `openssl rand -hex 32`。空/未設定なら検証は無効（CloudFront側もヘッダーを送らない）＝設定漏れで全断しない。Terraform利用時は`terraform.tfvars`の`origin_verify_secret`に設定すれば`user_data.sh`が`.env`へ書き込む。**適用順序に注意**（`aws/README.md`の「Origin verification」参照） |
| `FRONTEND_URL` | サイトの公開URL（デフォルト: `http://localhost:3000`）。ICS内の予定リンク、Discord通知、パスワードリセットメールのリンクに使用。本番ではCloudFront URLを指定。未設定だとこれらのURLがlocalhostになる |

### フロントエンド
| 変数 | 説明 |
|------|------|
| `NEXT_PUBLIC_API_URL` | バックエンドAPIのURL |
| `NEXT_PUBLIC_ICS_FILENAME` | ICSファイル名 |
| `NEXT_PUBLIC_DEFAULT_START_TIME` | デフォルト開始時刻 (HH:mm) |
| `NEXT_PUBLIC_DEFAULT_END_TIME` | デフォルト終了時刻 (HH:mm) |
| `GOOGLE_CALENDAR_EMBED_URL` | Googleカレンダー埋め込みURL（iframeの`src`値）。**実行時**にフロントエンドの`/embed-config` Route Handler経由で読み込まれる（`NEXT_PUBLIC_*`と異なりビルド時に焼き込まれない＝再ビルド不要、`.env`変更＋再起動で反映）。トップページ最下部の「カレンダー」セクション（VIEWER以上向け、カレンダー購読ボタンもここに配置）に埋め込む。未設定または`https://calendar.google.com/calendar/embed`で始まらない場合は、iframeの代わりに「Google Calendarの共有リンクが登録されていません」と表示。公開カレンダー想定 |

## Testing Notes

- バックエンド: JUnit 5 + Mockito, テスト用H2データベース。Boot 4 のため Bean のモックは `@MockitoBean`（`@MockBean` は廃止）、JSON は Jackson 3（`tools.jackson.*`。アノテーションのみ `com.fasterxml.jackson.annotation` のまま）
- フロントエンド: Jest + React Testing Library
- エンティティ（User, CustomUserDetails）はSpring Session JDBC用に`Serializable`実装必須
