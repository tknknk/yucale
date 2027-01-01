package io.github.tknknk.yucale.config;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.io.IOException;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

/**
 * RateLimitFilterのユニットテスト
 * レート制限機能をテストする
 */
class RateLimitFilterTest {

    private RateLimitFilter rateLimitFilter;
    private MockHttpServletRequest request;
    private MockHttpServletResponse response;
    private FilterChain filterChain;

    @BeforeEach
    void setUp() {
        // trustedProxyCount=1 so the right-most X-Forwarded-For entry is treated
        // as a trusted proxy and the entry before it as the client (matches the
        // X-Forwarded-For tests below); with no header it falls back to remoteAddr.
        rateLimitFilter = new RateLimitFilter(new ClientIpResolver(1));
        request = new MockHttpServletRequest();
        response = new MockHttpServletResponse();
        filterChain = mock(FilterChain.class);
    }

    @Nested
    @DisplayName("OPTIONSリクエスト（CORSプリフライト）")
    class OptionsRequestTests {

        @Test
        @DisplayName("OPTIONSリクエストはレート制限をスキップする")
        void optionsRequest_skipsRateLimiting() throws ServletException, IOException {
            // Arrange
            request.setMethod("OPTIONS");
            request.setRequestURI("/api/auth/login");
            request.setRemoteAddr("192.168.1.1");

            // Act - 100回リクエストしてもレート制限されない
            for (int i = 0; i < 100; i++) {
                rateLimitFilter.doFilterInternal(request, response, filterChain);
            }

            // Assert
            verify(filterChain, times(100)).doFilter(request, response);
            assertThat(response.getStatus()).isEqualTo(HttpStatus.OK.value());
        }
    }

    @Nested
    @DisplayName("ログインエンドポイントのレート制限")
    class LoginRateLimitTests {

        @Test
        @DisplayName("5回までのリクエストは許可される")
        void loginEndpoint_allowsFirst5Requests() throws ServletException, IOException {
            // Arrange
            request.setMethod("POST");
            request.setRequestURI("/api/auth/login");
            request.setRemoteAddr("192.168.1.1");

            // Act & Assert - 5回は成功
            for (int i = 0; i < 5; i++) {
                MockHttpServletResponse freshResponse = new MockHttpServletResponse();
                rateLimitFilter.doFilterInternal(request, freshResponse, filterChain);
                assertThat(freshResponse.getStatus()).isEqualTo(HttpStatus.OK.value());
            }

            verify(filterChain, times(5)).doFilter(eq(request), any());
        }

        @Test
        @DisplayName("6回目のリクエストは429エラーを返す")
        void loginEndpoint_blocks6thRequest() throws ServletException, IOException {
            // Arrange
            request.setMethod("POST");
            request.setRequestURI("/api/auth/login");
            request.setRemoteAddr("192.168.1.2");

            // Act - 最初の5回
            for (int i = 0; i < 5; i++) {
                MockHttpServletResponse freshResponse = new MockHttpServletResponse();
                rateLimitFilter.doFilterInternal(request, freshResponse, filterChain);
            }

            // 6回目
            MockHttpServletResponse sixthResponse = new MockHttpServletResponse();
            rateLimitFilter.doFilterInternal(request, sixthResponse, filterChain);

            // Assert
            assertThat(sixthResponse.getStatus()).isEqualTo(HttpStatus.TOO_MANY_REQUESTS.value());
            assertThat(sixthResponse.getContentType()).isEqualTo("application/json;charset=UTF-8");
            assertThat(sixthResponse.getContentAsString()).contains("リクエストが多すぎます");
        }

        @Test
        @DisplayName("異なるIPアドレスは別々にカウントされる")
        void loginEndpoint_differentIpsHaveSeparateLimits() throws ServletException, IOException {
            // Arrange
            request.setMethod("POST");
            request.setRequestURI("/api/auth/login");

            // Act - IP1から5回
            request.setRemoteAddr("192.168.1.10");
            for (int i = 0; i < 5; i++) {
                MockHttpServletResponse freshResponse = new MockHttpServletResponse();
                rateLimitFilter.doFilterInternal(request, freshResponse, filterChain);
            }

            // IP2からの1回目は成功するべき
            request.setRemoteAddr("192.168.1.11");
            MockHttpServletResponse differentIpResponse = new MockHttpServletResponse();
            rateLimitFilter.doFilterInternal(request, differentIpResponse, filterChain);

            // Assert
            assertThat(differentIpResponse.getStatus()).isEqualTo(HttpStatus.OK.value());
        }
    }

    @Nested
    @DisplayName("登録エンドポイントのレート制限")
    class RegisterRateLimitTests {

        @Test
        @DisplayName("3回までのリクエストは許可される")
        void registerEndpoint_allowsFirst3Requests() throws ServletException, IOException {
            // Arrange
            request.setMethod("POST");
            request.setRequestURI("/api/auth/register");
            request.setRemoteAddr("192.168.1.20");

            // Act & Assert - 3回は成功
            for (int i = 0; i < 3; i++) {
                MockHttpServletResponse freshResponse = new MockHttpServletResponse();
                rateLimitFilter.doFilterInternal(request, freshResponse, filterChain);
                assertThat(freshResponse.getStatus()).isEqualTo(HttpStatus.OK.value());
            }

            verify(filterChain, times(3)).doFilter(eq(request), any());
        }

        @Test
        @DisplayName("4回目のリクエストは429エラーを返す")
        void registerEndpoint_blocks4thRequest() throws ServletException, IOException {
            // Arrange
            request.setMethod("POST");
            request.setRequestURI("/api/auth/register");
            request.setRemoteAddr("192.168.1.21");

            // Act - 最初の3回
            for (int i = 0; i < 3; i++) {
                MockHttpServletResponse freshResponse = new MockHttpServletResponse();
                rateLimitFilter.doFilterInternal(request, freshResponse, filterChain);
            }

            // 4回目
            MockHttpServletResponse fourthResponse = new MockHttpServletResponse();
            rateLimitFilter.doFilterInternal(request, fourthResponse, filterChain);

            // Assert
            assertThat(fourthResponse.getStatus()).isEqualTo(HttpStatus.TOO_MANY_REQUESTS.value());
            assertThat(fourthResponse.getContentAsString()).contains("リクエストが多すぎます");
        }
    }

    @Nested
    @DisplayName("パスワードリセットのレート制限")
    class PasswordResetRateLimitTests {

        private int statusAfter(String path, int requests) throws ServletException, IOException {
            request.setMethod("POST");
            request.setRequestURI(path);
            request.setRemoteAddr("192.168.1.60");
            MockHttpServletResponse last = null;
            for (int i = 0; i < requests; i++) {
                last = new MockHttpServletResponse();
                rateLimitFilter.doFilterInternal(request, last, filterChain);
            }
            return last.getStatus();
        }

        @Test
        @DisplayName("メール送信の申請は5回まで。上限後も再設定は別枠で使える")
        void request_limitedTo5_separatelyFromConfirm() throws ServletException, IOException {
            assertThat(statusAfter("/api/auth/password-reset/request", 5)).isEqualTo(HttpStatus.OK.value());
            assertThat(statusAfter("/api/auth/password-reset/request", 1)).isEqualTo(HttpStatus.TOO_MANY_REQUESTS.value());
            assertThat(statusAfter("/api/auth/password-reset/confirm", 1)).isEqualTo(HttpStatus.OK.value());
        }

        @Test
        @DisplayName("再設定は10回まで")
        void confirm_limitedTo10() throws ServletException, IOException {
            assertThat(statusAfter("/api/auth/password-reset/confirm", 10)).isEqualTo(HttpStatus.OK.value());
            assertThat(statusAfter("/api/auth/password-reset/confirm", 1)).isEqualTo(HttpStatus.TOO_MANY_REQUESTS.value());
        }
    }

    @Nested
    @DisplayName("一般APIエンドポイントのレート制限")
    class GeneralApiRateLimitTests {

        @Test
        @DisplayName("1000回までのリクエストは許可される")
        void generalApi_allowsFirst1000Requests() throws ServletException, IOException {
            // Arrange
            request.setMethod("GET");
            request.setRequestURI("/api/schedules");
            request.setRemoteAddr("192.168.1.30");

            // Act - 1000回は成功
            for (int i = 0; i < 1000; i++) {
                MockHttpServletResponse freshResponse = new MockHttpServletResponse();
                rateLimitFilter.doFilterInternal(request, freshResponse, filterChain);
            }

            // Assert
            verify(filterChain, times(1000)).doFilter(eq(request), any());
        }

        @Test
        @DisplayName("1001回目のリクエストは429エラーを返す")
        void generalApi_blocks1001stRequest() throws ServletException, IOException {
            // Arrange
            request.setMethod("GET");
            request.setRequestURI("/api/schedules");
            request.setRemoteAddr("192.168.1.31");

            // Act - 最初の1000回
            for (int i = 0; i < 1000; i++) {
                MockHttpServletResponse freshResponse = new MockHttpServletResponse();
                rateLimitFilter.doFilterInternal(request, freshResponse, filterChain);
            }

            // 1001回目
            MockHttpServletResponse overLimitResponse = new MockHttpServletResponse();
            rateLimitFilter.doFilterInternal(request, overLimitResponse, filterChain);

            // Assert
            assertThat(overLimitResponse.getStatus()).isEqualTo(HttpStatus.TOO_MANY_REQUESTS.value());
        }
    }

    @Nested
    @DisplayName("X-Forwarded-Forヘッダーの処理")
    class XForwardedForTests {

        @Test
        @DisplayName("信頼するプロキシ位置のクライアントIPでレート制限される")
        void xForwardedFor_usesTrustedClientIp() throws ServletException, IOException {
            // Arrange: with trustedProxyCount=1 the direct peer is the only trusted
            // hop, so the resolved client is the last X-Forwarded-For entry.
            request.setMethod("POST");
            request.setRequestURI("/api/auth/login");
            request.setRemoteAddr("10.0.0.1"); // direct peer (e.g. nginx)
            request.addHeader("X-Forwarded-For", "203.0.113.1, 70.41.3.18");

            // Act - 5回
            for (int i = 0; i < 5; i++) {
                MockHttpServletResponse freshResponse = new MockHttpServletResponse();
                rateLimitFilter.doFilterInternal(request, freshResponse, filterChain);
            }

            // 6回目は制限される
            MockHttpServletResponse sixthResponse = new MockHttpServletResponse();
            rateLimitFilter.doFilterInternal(request, sixthResponse, filterChain);

            // Assert
            assertThat(sixthResponse.getStatus()).isEqualTo(HttpStatus.TOO_MANY_REQUESTS.value());
        }

        @Test
        @DisplayName("左側のX-Forwarded-For値を詐称してもレート制限は回避できない")
        void xForwardedFor_spoofedPrefixCannotBypassLimit() throws ServletException, IOException {
            // Arrange: trustedProxyCount=1, so the resolved client is the last XFF
            // entry (203.0.113.1). The attacker varies the spoofable prefix each
            // request, which must NOT create a separate rate-limit bucket.

            // Act - 5 requests, each with a different spoofed prefix
            for (int i = 0; i < 5; i++) {
                MockHttpServletRequest req = new MockHttpServletRequest();
                req.setMethod("POST");
                req.setRequestURI("/api/auth/login");
                req.setRemoteAddr("10.0.0.1");
                req.addHeader("X-Forwarded-For", "9.9.9." + i + ", 203.0.113.1");
                MockHttpServletResponse freshResponse = new MockHttpServletResponse();
                rateLimitFilter.doFilterInternal(req, freshResponse, filterChain);
            }

            // 6th request, yet another spoofed prefix → still the same bucket
            MockHttpServletRequest sixthReq = new MockHttpServletRequest();
            sixthReq.setMethod("POST");
            sixthReq.setRequestURI("/api/auth/login");
            sixthReq.setRemoteAddr("10.0.0.1");
            sixthReq.addHeader("X-Forwarded-For", "8.8.8.8, 203.0.113.1");
            MockHttpServletResponse sixthResponse = new MockHttpServletResponse();
            rateLimitFilter.doFilterInternal(sixthReq, sixthResponse, filterChain);

            // Assert - spoofing the prefix did not create a new bucket
            assertThat(sixthResponse.getStatus()).isEqualTo(HttpStatus.TOO_MANY_REQUESTS.value());
        }

        @Test
        @DisplayName("X-Forwarded-Forがない場合はremoteAddrを使用する")
        void noXForwardedFor_usesRemoteAddr() throws ServletException, IOException {
            // Arrange
            request.setMethod("POST");
            request.setRequestURI("/api/auth/login");
            request.setRemoteAddr("192.168.1.40");
            // X-Forwarded-Forヘッダーなし

            // Act - 5回リクエスト
            for (int i = 0; i < 5; i++) {
                MockHttpServletResponse freshResponse = new MockHttpServletResponse();
                rateLimitFilter.doFilterInternal(request, freshResponse, filterChain);
            }

            // 6回目は制限される
            MockHttpServletResponse sixthResponse = new MockHttpServletResponse();
            rateLimitFilter.doFilterInternal(request, sixthResponse, filterChain);

            // Assert
            assertThat(sixthResponse.getStatus()).isEqualTo(HttpStatus.TOO_MANY_REQUESTS.value());
        }
    }

    @Nested
    @DisplayName("エンドポイント別のバケットカテゴリ")
    class BucketCategoryTests {

        @Test
        @DisplayName("ログインと登録は別々のバケットを使用する")
        void loginAndRegister_useSeparateBuckets() throws ServletException, IOException {
            // Arrange
            request.setRemoteAddr("192.168.1.50");
            request.setMethod("POST");

            // Act - ログインで5回
            request.setRequestURI("/api/auth/login");
            for (int i = 0; i < 5; i++) {
                MockHttpServletResponse freshResponse = new MockHttpServletResponse();
                rateLimitFilter.doFilterInternal(request, freshResponse, filterChain);
            }

            // 登録はまだ3回使える
            request.setRequestURI("/api/auth/register");
            for (int i = 0; i < 3; i++) {
                MockHttpServletResponse freshResponse = new MockHttpServletResponse();
                rateLimitFilter.doFilterInternal(request, freshResponse, filterChain);
                assertThat(freshResponse.getStatus()).isEqualTo(HttpStatus.OK.value());
            }
        }

        @Test
        @DisplayName("一般APIは異なるパスでも同じバケットを共有する")
        void generalApi_sharesSameBucket() throws ServletException, IOException {
            // Arrange
            request.setRemoteAddr("192.168.1.51");
            request.setMethod("GET");

            // Act - 異なるAPIパスで合計1000回
            for (int i = 0; i < 500; i++) {
                request.setRequestURI("/api/schedules");
                MockHttpServletResponse freshResponse = new MockHttpServletResponse();
                rateLimitFilter.doFilterInternal(request, freshResponse, filterChain);
            }
            for (int i = 0; i < 500; i++) {
                request.setRequestURI("/api/notices");
                MockHttpServletResponse freshResponse = new MockHttpServletResponse();
                rateLimitFilter.doFilterInternal(request, freshResponse, filterChain);
            }

            // 1001回目は制限される
            request.setRequestURI("/api/schedules");
            MockHttpServletResponse overLimitResponse = new MockHttpServletResponse();
            rateLimitFilter.doFilterInternal(request, overLimitResponse, filterChain);

            // Assert
            assertThat(overLimitResponse.getStatus()).isEqualTo(HttpStatus.TOO_MANY_REQUESTS.value());
        }
    }

    @Nested
    @DisplayName("バケット保持数の上限と失効")
    class BucketRetentionTests {

        /**
         * A filter whose expiry runs off a clock the test advances by hand, so
         * the 1 hour retention can be exercised without sleeping.
         */
        private RateLimitFilter filterWithClock(AtomicLong nanos) {
            return new RateLimitFilter(new ClientIpResolver(1), nanos::get);
        }

        private void loginOnce(RateLimitFilter filter, String ip) throws ServletException, IOException {
            MockHttpServletRequest req = new MockHttpServletRequest();
            req.setMethod("POST");
            req.setRequestURI("/api/auth/login");
            req.setRemoteAddr(ip);
            filter.doFilterInternal(req, new MockHttpServletResponse(), filterChain);
        }

        @Test
        @DisplayName("クライアント数が上限を超えてもバケット数は上限内に収まる")
        void manyDistinctClients_bucketCountStaysBounded() throws ServletException, IOException {
            // Arrange: previously a ConcurrentHashMap that never evicted, so this
            // loop grew the map by one entry per address, forever.
            AtomicLong nanos = new AtomicLong();
            RateLimitFilter filter = filterWithClock(nanos);
            int clients = RateLimitFilter.MAX_TRACKED_CLIENTS * 2;

            // Act: one request each from twice as many addresses as the cap
            for (int i = 0; i < clients; i++) {
                loginOnce(filter, "2001:db8::" + Integer.toHexString(i));
            }

            // Assert
            assertThat(filter.trackedClientCount())
                    .isLessThanOrEqualTo(RateLimitFilter.MAX_TRACKED_CLIENTS);
        }

        @Test
        @DisplayName("一定時間アクセスのないバケットは破棄される")
        void idleClient_bucketIsEvicted() throws ServletException, IOException {
            // Arrange
            AtomicLong nanos = new AtomicLong();
            RateLimitFilter filter = filterWithClock(nanos);
            loginOnce(filter, "192.168.2.1");
            assertThat(filter.trackedClientCount()).isEqualTo(1);

            // Act: idle for longer than the retention window
            nanos.addAndGet(RateLimitFilter.IDLE_RETENTION.plusMinutes(1).toNanos());

            // Assert
            assertThat(filter.trackedClientCount()).isZero();
        }

        @Test
        @DisplayName("失効までの間はレート制限が維持される")
        void activeClient_limitSurvivesUntilRetentionElapses() throws ServletException, IOException {
            // Arrange: exhaust the login quota
            AtomicLong nanos = new AtomicLong();
            RateLimitFilter filter = filterWithClock(nanos);
            for (int i = 0; i < 5; i++) {
                loginOnce(filter, "192.168.2.2");
            }

            // Act: wait less than the retention window, then retry
            nanos.addAndGet(Duration.ofMinutes(5).toNanos());
            MockHttpServletRequest req = new MockHttpServletRequest();
            req.setMethod("POST");
            req.setRequestURI("/api/auth/login");
            req.setRemoteAddr("192.168.2.2");
            MockHttpServletResponse blocked = new MockHttpServletResponse();
            filter.doFilterInternal(req, blocked, filterChain);

            // Assert: eviction must not hand out a fresh quota early
            assertThat(blocked.getStatus()).isEqualTo(HttpStatus.TOO_MANY_REQUESTS.value());
        }

        @Test
        @DisplayName("保持期間は最長のリフィル間隔以上である")
        void retentionCoversLongestRefillWindow() {
            // The register (3/hour) and general API (1000/hour) buckets refill on
            // a 1 hour interval. Evicting sooner than that would hand back quota
            // early; this pins the invariant that makes eviction a no-op.
            assertThat(RateLimitFilter.IDLE_RETENTION)
                    .isGreaterThanOrEqualTo(Duration.ofHours(1));
        }
    }

    @Nested
    @DisplayName("レスポンス形式")
    class ResponseFormatTests {

        @Test
        @DisplayName("429レスポンスはJSON形式で返される")
        void rateLimitExceeded_returnsJsonResponse() throws ServletException, IOException {
            // Arrange
            request.setMethod("POST");
            request.setRequestURI("/api/auth/login");
            request.setRemoteAddr("192.168.1.60");

            // Act - 6回リクエスト
            for (int i = 0; i < 5; i++) {
                MockHttpServletResponse freshResponse = new MockHttpServletResponse();
                rateLimitFilter.doFilterInternal(request, freshResponse, filterChain);
            }

            MockHttpServletResponse limitedResponse = new MockHttpServletResponse();
            rateLimitFilter.doFilterInternal(request, limitedResponse, filterChain);

            // Assert
            assertThat(limitedResponse.getStatus()).isEqualTo(429);
            assertThat(limitedResponse.getContentType()).isEqualTo("application/json;charset=UTF-8");
            assertThat(limitedResponse.getContentAsString())
                    .contains("\"success\":false")
                    .contains("\"message\":\"リクエストが多すぎます。しばらくしてから再度お試しください。\"");
        }
    }
}
