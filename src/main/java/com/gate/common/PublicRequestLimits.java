package com.gate.common;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.context.annotation.Configuration;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import java.io.IOException;
import java.util.List;

@Configuration
public class PublicRequestLimits implements WebMvcConfigurer, HandlerInterceptor {
    private static final String SIGNUP = "/signup";
    private static final String PAYMENT = "/payment";
    private static final String AUTO_RESERVATION = "/reservations/auto";
    private static final String WINDOW_SECONDS = "60";
    private static final DefaultRedisScript<Long> INCREMENT = new DefaultRedisScript<>(
            "local count=redis.call('INCR',KEYS[1]); "
                    + "if count==1 then redis.call('EXPIRE',KEYS[1],ARGV[1]) end; return count", Long.class);

    private final StringRedisTemplate redis;

    public PublicRequestLimits(StringRedisTemplate redis) {
        this.redis = redis;
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(this).addPathPatterns(SIGNUP, PAYMENT, AUTO_RESERVATION);
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler)
            throws IOException {
        if (!"POST".equals(request.getMethod())) return true;

        String path = request.getServletPath();
        if (path.isEmpty()) path = request.getRequestURI().substring(request.getContextPath().length());
        boolean signup = SIGNUP.equals(path);
        var session = request.getSession(false);
        Object userId = session == null ? null : session.getAttribute("userId");
        if (!signup && userId == null) return true;

        String key = signup ? "gate:limit:signup:" + request.getRemoteAddr() : "gate:limit:checkout:" + userId;
        Long count;
        try {
            count = redis.execute(INCREMENT, List.of(key), WINDOW_SECONDS);
        } catch (DataAccessException unavailable) {
            response.sendError(503);
            return false;
        }
        if (count == null) {
            response.sendError(503);
            return false;
        }
        if (count <= (signup ? 8 : 12)) return true;

        response.setHeader("Retry-After", WINDOW_SECONDS);
        response.sendError(429);
        return false;
    }
}
