package com.ratelimiter.config.security;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.List;

import com.ratelimiter.config.error.ErrorCodes;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.authentication.AuthenticationProvider;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.context.SecurityContextHolderFilter;
import org.springframework.security.web.csrf.CookieCsrfTokenRepository;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@Configuration
public class SecurityConfig {

    private static final Logger log = LoggerFactory.getLogger(SecurityConfig.class);

    private static final String LOGIN_DETAIL = "Invalid username or password.";
    private static final String AUTHENTICATION_DETAIL = "Authentication is required.";
    private static final String FORBIDDEN_DETAIL = "The request was rejected.";

    @Bean
    AdminProperties adminProperties(Environment environment) {
        return new AdminProperties(
                environment.getProperty("admin.username"),
                environment.getProperty("admin.password-bcrypt"));
    }

    @Bean
    PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    @Bean
    AuthenticationProvider adminAuthenticationProvider(AdminProperties admin, PasswordEncoder encoder) {
        return new AdminAuthenticationProvider(admin, encoder);
    }

    @Bean
    SecurityFilterChain securityFilterChain(
            HttpSecurity http,
            Environment environment,
            AuthenticationProvider adminAuthenticationProvider) throws Exception {
        String internalToken = environment.getProperty("internal.token");
        if (internalToken == null || internalToken.isBlank()) {
            throw new IllegalStateException("INTERNAL_TOKEN is required");
        }
        InternalTokenFilter internalTokenFilter = new InternalTokenFilter(internalToken);
        SpaCsrfTokenRequestHandler csrfHandler = new SpaCsrfTokenRequestHandler();
        http
                .csrf(csrf -> csrf
                        .csrfTokenRepository(CookieCsrfTokenRepository.withHttpOnlyFalse())
                        .csrfTokenRequestHandler(csrfHandler))
                .authenticationProvider(adminAuthenticationProvider)
                .exceptionHandling(handling -> handling
                        .authenticationEntryPoint((request, response, exception) -> SecurityProblems.write(
                                request, response, HttpStatus.UNAUTHORIZED, ErrorCodes.UNAUTHORIZED, AUTHENTICATION_DETAIL))
                        .accessDeniedHandler((request, response, exception) -> SecurityProblems.write(
                                request, response, HttpStatus.FORBIDDEN, ErrorCodes.FORBIDDEN, FORBIDDEN_DETAIL)))
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers(HttpMethod.GET, "/login").permitAll()
                        .requestMatchers(HttpMethod.POST, "/login").permitAll()
                        .requestMatchers("/internal/**").permitAll()
                        .requestMatchers("/api/v1/admin/**").authenticated()
                        .anyRequest().denyAll())
                .formLogin(form -> form
                        .loginPage("/login")
                        .loginProcessingUrl("/login")
                        .successHandler((request, response, authentication) ->
                                response.setStatus(HttpServletResponse.SC_NO_CONTENT))
                        .failureHandler((request, response, exception) -> {
                            log.warn("Admin login failed requestId={}", com.ratelimiter.config.web.RequestIds.current());
                            SecurityProblems.write(
                                    request, response, HttpStatus.UNAUTHORIZED, ErrorCodes.UNAUTHORIZED, LOGIN_DETAIL);
                        })
                        .permitAll())
                .logout(logout -> logout
                        .logoutUrl("/logout")
                        .logoutSuccessHandler((request, response, authentication) -> {
                            if (authentication == null
                                    || authentication instanceof org.springframework.security.authentication.AnonymousAuthenticationToken) {
                                SecurityProblems.write(
                                        request,
                                        response,
                                        HttpStatus.UNAUTHORIZED,
                                        ErrorCodes.UNAUTHORIZED,
                                        AUTHENTICATION_DETAIL);
                                return;
                            }
                            response.setStatus(HttpServletResponse.SC_NO_CONTENT);
                        }))
                .requestCache(cache -> cache.disable())
                .httpBasic(AbstractHttpConfigurer::disable)
                .addFilterAfter(internalTokenFilter, SecurityContextHolderFilter.class);
        return http.build();
    }

    private static final class AdminAuthenticationProvider implements AuthenticationProvider {

        private static final String DUMMY_BCRYPT =
                "$2y$10$G65r2B1oyJBM4dnFH8Xxa.fFSBRX4cVWtefcr9EC2ZPB.JRAzu9Z6";

        private final AdminProperties admin;
        private final PasswordEncoder encoder;

        private AdminAuthenticationProvider(AdminProperties admin, PasswordEncoder encoder) {
            this.admin = admin;
            this.encoder = encoder;
        }

        @Override
        public Authentication authenticate(Authentication authentication) {
            String username = authentication.getName() == null ? "" : authentication.getName();
            Object credentials = authentication.getCredentials();
            String password = credentials == null ? "" : credentials.toString();
            boolean known = MessageDigest.isEqual(
                    admin.username().getBytes(StandardCharsets.UTF_8),
                    username.getBytes(StandardCharsets.UTF_8));
            boolean passwordMatches = encoder.matches(password, known ? admin.passwordBcrypt() : DUMMY_BCRYPT);
            if (!known || !passwordMatches) {
                throw new BadCredentialsException(LOGIN_DETAIL);
            }
            return UsernamePasswordAuthenticationToken.authenticated(
                    admin.username(),
                    null,
                    List.of(new SimpleGrantedAuthority("ROLE_ADMIN")));
        }

        @Override
        public boolean supports(Class<?> authentication) {
            return UsernamePasswordAuthenticationToken.class.isAssignableFrom(authentication);
        }
    }
}

@RestController
class LoginController {

    @GetMapping("/login")
    ResponseEntity<Void> login() {
        return ResponseEntity.noContent().build();
    }
}
