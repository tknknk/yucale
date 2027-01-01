package io.github.tknknk.yucale.config;

import tools.jackson.databind.ObjectMapper;

import io.github.tknknk.yucale.dto.ApiResponse;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.config.annotation.authentication.configuration.AuthenticationConfiguration;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.authentication.LockedException;
import org.springframework.security.web.authentication.AuthenticationFailureHandler;
import org.springframework.security.web.authentication.AuthenticationSuccessHandler;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.security.web.authentication.logout.LogoutSuccessHandler;
import org.springframework.security.web.csrf.CookieCsrfTokenRepository;
import org.springframework.security.web.csrf.CsrfTokenRequestAttributeHandler;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

import lombok.extern.slf4j.Slf4j;

import java.util.Arrays;
import java.util.List;
import java.util.stream.Collectors;

@Configuration
@EnableWebSecurity
@EnableMethodSecurity
@Slf4j
public class SecurityConfig {

    private final ObjectMapper objectMapper;
    private final RateLimitFilter rateLimitFilter;

    /**
     * Comma-separated list of allowed CORS origins.
     * Defaults to the local dev frontend; override in production with the
     * public origin (e.g. the CloudFront domain) via APP_CORS_ALLOWED_ORIGINS.
     */
    @Value("${app.cors.allowed-origins:http://localhost:3000}")
    private String allowedOrigins;

    /**
     * Whether cookies (session + CSRF token) should carry the Secure attribute,
     * so browsers only send them over HTTPS. Defaults to false for local HTTP
     * development; MUST be true in production (set APP_COOKIE_SECURE=true), where
     * the viewer connects to CloudFront over HTTPS. Kept in sync with the
     * server.servlet.session.cookie.secure property in application.yml.
     */
    @Value("${app.cookie.secure:false}")
    private boolean cookieSecure;

    public SecurityConfig(ObjectMapper objectMapper, RateLimitFilter rateLimitFilter) {
        this.objectMapper = objectMapper;
        this.rateLimitFilter = rateLimitFilter;
    }

    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
        CsrfTokenRequestAttributeHandler requestHandler = new CsrfTokenRequestAttributeHandler();
        requestHandler.setCsrfRequestAttributeName("_csrf");

        // CSRF token cookie is readable by JS (httpOnly=false) for the SPA double-submit
        // pattern. Mark it Secure in production so it is never sent over plain HTTP.
        CookieCsrfTokenRepository csrfTokenRepository = CookieCsrfTokenRepository.withHttpOnlyFalse();
        csrfTokenRepository.setCookieCustomizer(cookie -> cookie.secure(cookieSecure));

        http
            .cors(cors -> cors.configurationSource(corsConfigurationSource()))
            .csrf(csrf -> csrf
                .csrfTokenRepository(csrfTokenRepository)
                .csrfTokenRequestHandler(requestHandler)
                // Disable CSRF for:
                // 1. Public POST endpoints (users cannot obtain CSRF token before authentication)
                // 2. Auth endpoints after login/register (CSRF token may not be immediately available)
                // Note: These endpoints are still protected by session cookie with SameSite=Lax
                .ignoringRequestMatchers("/calendar.ics")
                .ignoringRequestMatchers("/api/auth/**")
                .ignoringRequestMatchers("/api/surveys/*/responses")
            )
            .authorizeHttpRequests(auth -> auth
                .requestMatchers(HttpMethod.GET, "/api/health").permitAll()
                .requestMatchers(HttpMethod.GET, "/api/health/**").permitAll()
                .requestMatchers(HttpMethod.POST, "/api/auth/register").permitAll()
                .requestMatchers(HttpMethod.POST, "/api/auth/login").permitAll()
                .requestMatchers(HttpMethod.POST, "/api/auth/password-reset/request").permitAll()
                .requestMatchers(HttpMethod.POST, "/api/auth/password-reset/confirm").permitAll()
                .requestMatchers(HttpMethod.GET, "/calendar.ics").permitAll()
                // Allow HEAD too: calendar clients and CloudFront issue HEAD
                // requests against the feed (a GET-only matcher would 401 them).
                .requestMatchers(HttpMethod.HEAD, "/calendar.ics").permitAll()
                .requestMatchers(HttpMethod.GET, "/api/auth/csrf").permitAll()
                .requestMatchers(HttpMethod.GET, "/api/schedules").permitAll()
                .requestMatchers(HttpMethod.GET, "/api/schedules/public").permitAll()
                .requestMatchers(HttpMethod.GET, "/api/schedules/upcoming").permitAll()
                .requestMatchers(HttpMethod.GET, "/api/schedules/range").permitAll()
                .requestMatchers(HttpMethod.GET, "/api/schedules/split").permitAll()
                .requestMatchers(HttpMethod.GET, "/api/schedules/url/{urlId}").permitAll()
                .requestMatchers(HttpMethod.GET, "/api/schedules/{id}").permitAll()
                .requestMatchers(HttpMethod.GET, "/api/surveys/defaults").permitAll()
                .requestMatchers(HttpMethod.GET, "/api/surveys/{urlId}").permitAll()
                .requestMatchers(HttpMethod.POST, "/api/surveys/{urlId}/responses").permitAll()
                .requestMatchers(HttpMethod.GET, "/api/notices/latest").hasAnyRole("VIEWER", "EDITOR", "ADMIN")
                .requestMatchers(HttpMethod.GET, "/api/notices").hasAnyRole("VIEWER", "EDITOR", "ADMIN")
                .requestMatchers(HttpMethod.GET, "/api/notices/{id}").hasAnyRole("VIEWER", "EDITOR", "ADMIN")
                .requestMatchers("/api/admin/**").hasRole("ADMIN")
                .anyRequest().authenticated()
            )
            .formLogin(form -> form
                .loginProcessingUrl("/api/auth/login")
                .usernameParameter("username")
                .passwordParameter("password")
                .successHandler(authenticationSuccessHandler())
                .failureHandler(authenticationFailureHandler())
                .permitAll()
            )
            .logout(logout -> logout
                .logoutUrl("/api/auth/logout")
                .logoutSuccessHandler(logoutSuccessHandler())
                .invalidateHttpSession(true)
                .deleteCookies("SESSION", "JSESSIONID")
                .permitAll()
            )
            .exceptionHandling(exception -> exception
                .authenticationEntryPoint((request, response, authException) -> {
                    response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
                    response.setContentType("application/json;charset=UTF-8");
                    ApiResponse<Void> apiResponse = ApiResponse.error("認証が必要です");
                    response.getWriter().write(objectMapper.writeValueAsString(apiResponse));
                })
                .accessDeniedHandler((request, response, accessDeniedException) -> {
                    // Log access denied with details for security audit
                    var auth = org.springframework.security.core.context.SecurityContextHolder
                            .getContext().getAuthentication();
                    String user = auth != null ? auth.getName() : "anonymous";
                    String roles = auth != null
                            ? auth.getAuthorities().stream()
                                    .map(Object::toString)
                                    .collect(Collectors.joining(","))
                            : "none";
                    log.warn("Access denied | user={} | roles=[{}] | uri={} | reason={}",
                            user, roles, request.getRequestURI(), accessDeniedException.getMessage());

                    response.setStatus(HttpServletResponse.SC_FORBIDDEN);
                    response.setContentType("application/json;charset=UTF-8");
                    ApiResponse<Void> apiResponse = ApiResponse.error("アクセスが拒否されました");
                    response.getWriter().write(objectMapper.writeValueAsString(apiResponse));
                })
            )
            .sessionManagement(session -> session
                .maximumSessions(1)
                .maxSessionsPreventsLogin(false)
            )
            .addFilterBefore(rateLimitFilter, UsernamePasswordAuthenticationFilter.class);

        return http.build();
    }

    @Bean
    public CorsConfigurationSource corsConfigurationSource() {
        CorsConfiguration configuration = new CorsConfiguration();
        configuration.setAllowedOrigins(
                Arrays.stream(allowedOrigins.split(","))
                        .map(String::trim)
                        .filter(origin -> !origin.isEmpty())
                        .collect(Collectors.toList()));
        configuration.setAllowedMethods(Arrays.asList("GET", "POST", "PUT", "DELETE", "PATCH", "OPTIONS"));
        configuration.setAllowedHeaders(Arrays.asList("Authorization", "Content-Type", "X-XSRF-TOKEN"));
        configuration.setExposedHeaders(List.of("X-XSRF-TOKEN"));
        configuration.setAllowCredentials(true);
        configuration.setMaxAge(3600L);

        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/**", configuration);
        return source;
    }

    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    @Bean
    public AuthenticationManager authenticationManager(AuthenticationConfiguration authConfig) throws Exception {
        return authConfig.getAuthenticationManager();
    }

    private AuthenticationSuccessHandler authenticationSuccessHandler() {
        return (request, response, authentication) -> {
            response.setStatus(HttpStatus.OK.value());
            response.setContentType("application/json;charset=UTF-8");
            ApiResponse<String> apiResponse = ApiResponse.success("ログインしました", authentication.getName());
            response.getWriter().write(objectMapper.writeValueAsString(apiResponse));
        };
    }

    private AuthenticationFailureHandler authenticationFailureHandler() {
        return (request, response, exception) -> {
            response.setStatus(HttpStatus.UNAUTHORIZED.value());
            response.setContentType("application/json;charset=UTF-8");

            String errorMessage;
            if (exception instanceof LockedException) {
                errorMessage = "ログイン試行回数が多すぎるため、アカウントがロックされました。しばらくしてから再度お試しください。";
            } else {
                errorMessage = "メールアドレスまたはパスワードが正しくありません";
            }

            ApiResponse<Void> apiResponse = ApiResponse.error(errorMessage);
            response.getWriter().write(objectMapper.writeValueAsString(apiResponse));
        };
    }

    private LogoutSuccessHandler logoutSuccessHandler() {
        return (request, response, authentication) -> {
            response.setStatus(HttpStatus.OK.value());
            response.setContentType("application/json;charset=UTF-8");
            ApiResponse<Void> apiResponse = ApiResponse.success("ログアウトしました", null);
            response.getWriter().write(objectMapper.writeValueAsString(apiResponse));
        };
    }
}
