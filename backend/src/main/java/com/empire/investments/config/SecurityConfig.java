package com.empire.investments.config;

import com.empire.investments.security.JwtAuthenticationFilter;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.config.annotation.authentication.configuration.AuthenticationConfiguration;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

import java.util.List;

@Configuration
@EnableWebSecurity
@EnableMethodSecurity
@RequiredArgsConstructor
public class SecurityConfig {

    private final JwtAuthenticationFilter jwtAuthenticationFilter;

    @Bean
    public SecurityFilterChain filterChain(HttpSecurity http) throws Exception {
        return http
                .cors(cors -> cors.configurationSource(corsConfigurationSource()))
                .csrf(AbstractHttpConfigurer::disable)
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                // a sign-in token that has run out (24 hours) or is no longer valid: 401 with a reason, so the app
                // signs the person out and asks them to sign in again (before, it was an empty 403 and the action
                // just failed). With no token at all it stays a 403, as before.
                .exceptionHandling(e -> e.authenticationEntryPoint((req, res, ex) -> {
                    String h = req.getHeader("Authorization");
                    boolean hadToken = h != null && h.startsWith("Bearer ") && h.length() > 7;
                    res.setStatus(hadToken ? 401 : 403);
                    res.setContentType("application/json");
                    res.setCharacterEncoding("UTF-8");
                    res.getWriter().write(hadToken ? "{\"message\":\"Your sign-in has run out. Sign in again.\"}"
                            : "{\"message\":\"Sign in first.\"}");
                }))
                .authorizeHttpRequests(auth -> auth
                        // Public API endpoints
                        .requestMatchers(HttpMethod.POST, "/api/auth/login").permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/auth/link-login").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/content/**").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/portfolio/**").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/invoices/public/**").permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/visit").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/public/reviews").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/public/doc/**").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/public/marketing/file/**").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/public/generator-vs-solar").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/public/package-prices").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/public/sales-docs/**").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/public/automobile-contact").permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/public/chat-lead").permitAll()
                        // Admin endpoints
                        .requestMatchers("/api/admin/**").hasAnyRole("ADMIN", "SUPER_ADMIN")
                        // Super Admin only
                        .requestMatchers("/api/super-admin/**").hasRole("SUPER_ADMIN")
                        // Actuator
                        .requestMatchers("/actuator/health").permitAll()
                        .requestMatchers("/actuator/**").hasRole("SUPER_ADMIN")
                        // All other API calls need auth
                        .requestMatchers("/api/**").authenticated()
                        // Static resources (Next.js)
                        .anyRequest().permitAll()
                )
                .addFilterBefore(jwtAuthenticationFilter, UsernamePasswordAuthenticationFilter.class)
                .build();
    }

    @Bean
    public CorsConfigurationSource corsConfigurationSource() {
        CorsConfiguration config = new CorsConfiguration();
        config.setAllowedOriginPatterns(List.of("*"));
        config.setAllowedMethods(List.of("GET", "POST", "PUT", "DELETE", "OPTIONS", "PATCH"));
        config.setAllowedHeaders(List.of("*"));
        config.setAllowCredentials(true);
        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/api/**", config);
        return source;
    }

    @Bean
    public AuthenticationManager authenticationManager(AuthenticationConfiguration config) throws Exception {
        return config.getAuthenticationManager();
    }

    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }
}
