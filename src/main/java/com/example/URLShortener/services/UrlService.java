package com.example.URLShortener.services;

import com.example.URLShortener.dto.URLRequest;
import com.example.URLShortener.dto.URLResponse;
import com.example.URLShortener.models.URL;
import com.example.URLShortener.repository.UrlRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Optional;

@Service
@RequiredArgsConstructor
public class UrlService {

    private static final Duration CACHE_TTL = Duration.ofMinutes(5);
    private final UrlRepository urlRepository;
    private final StringRedisTemplate redisTemplate;
    @Value("${app.base-url:http://localhost:8080/api/urls}")
    private String baseUrl;

    private String shortKey(String shortCode) {
        return "short:" + shortCode;
    }

    private String longKey(String longUrl) {
        return "long:" + longUrl;
    }

    @Transactional
    public URLResponse createShortUrl(URLRequest request) {
        if (request.getCustomAlias() != null && !request.getCustomAlias().isBlank()) {
            String alias = request.getCustomAlias();

            if (urlRepository.existsByShortUrl(alias)) {
                throw new AliasAlreadyExistsException("Custom alias already exists: " + alias);
            }

            URL url = URL.builder()
                    .longUrl(request.getLongUrl())
                    .shortUrl(request.getCustomAlias())
                    .expiresAt(request.getExpirationTime())
                    .active(true)
                    .build();

            URL saved = urlRepository.save(url);
            cacheMapping(saved);
            return toResponse(saved);
        }

        URL existing = findExistingUrl(request.getLongUrl());
        if (existing != null) {
            return toResponse(existing);
        }

        URL url = URL.builder()
                .longUrl(request.getLongUrl())
                .expiresAt(request.getExpirationTime())
                .active(true)
                .build();

        URL saved = urlRepository.save(url);
        saved.setShortUrl(Base62Encoder.encode(saved.getId()));
        URL finalEntity = urlRepository.save(saved);
        cacheMapping(finalEntity);
        return toResponse(finalEntity);
    }

    private URL findExistingUrl(String longUrl) {

        // 1. Check Redis first
        String cachedShortCode = redisTemplate.opsForValue().get(longKey(longUrl));
        if (cachedShortCode != null) {

            URL cached = urlRepository.findByShortUrlAndActiveTrue(cachedShortCode)
                    .orElseThrow(() -> new UrlNotFoundException("Short URL not found for cached code"));

            if (isExpired(cached)) {
                deactivate(cached);
            } else {
                return cached;
            }
        }

        // 2. Check database
        Optional<URL> existing = urlRepository.findByLongUrlAndActiveTrue(longUrl);

        if (existing.isPresent()) {
            URL url = existing.get();

            if (isExpired(url)) {
                deactivate(url);
            } else {
                cacheMapping(url);
                return url;
            }
        }

        return null;
    }

    @Transactional(readOnly = true)
    public String resolveLongUrl(String shortCode) {
        // check cache first
        String cachedLong = redisTemplate.opsForValue().get(shortKey(shortCode));
        if (cachedLong != null) {
            return cachedLong;
        }

        Optional<URL> optionalUrl = urlRepository.findByShortUrlAndActiveTrue(shortCode);
        URL url = optionalUrl.orElseThrow(() -> new UrlNotFoundException("Short URL not found: " + shortCode));

        if (isExpired(url)) {
            // mark inactive and throw dedicated exception
            deactivate(url);
            throw new UrlExpiredException("Short URL has expired: " + shortCode);
        }

        cacheMapping(url);
        return url.getLongUrl();
    }

    private void cacheMapping(URL url) {
        if (!url.isActive()) {
            return;
        }
        String code = url.getShortUrl();
        String longUrl = url.getLongUrl();
        redisTemplate.opsForValue().set(shortKey(code), longUrl, CACHE_TTL);
        redisTemplate.opsForValue().set(longKey(longUrl), code, CACHE_TTL);
    }

    private boolean isExpired(URL url) {
        LocalDateTime expiresAt = url.getExpiresAt();
        return expiresAt != null && LocalDateTime.now().isAfter(expiresAt);
    }

    private void deactivate(URL url) {
        if (url.isActive()) {
            url.setActive(false);
            urlRepository.save(url);
        }
    }

    private URLResponse toResponse(URL url) {
        String shortCode = url.getShortUrl();
        String fullShortUrl = baseUrl.endsWith("/") ? baseUrl + shortCode : baseUrl + "/" + shortCode;

        return URLResponse.builder()
                .shortUrl(fullShortUrl)
                .shortCode(shortCode)
                .longUrl(url.getLongUrl())
                .expirationTime(url.getExpiresAt())
                .build();
    }

    public static class AliasAlreadyExistsException extends RuntimeException {
        public AliasAlreadyExistsException(String message) {
            super(message);
        }
    }

    public static class UrlNotFoundException extends RuntimeException {
        public UrlNotFoundException(String message) {
            super(message);
        }
    }

    public static class UrlExpiredException extends RuntimeException {
        public UrlExpiredException(String message) {
            super(message);
        }
    }
}
