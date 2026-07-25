package com.example.URLShortener.controllers;

import com.example.URLShortener.dto.URLRequest;
import com.example.URLShortener.dto.URLResponse;
import com.example.URLShortener.services.UrlService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.net.URI;

@RestController
@RequestMapping("/api/urls")
@RequiredArgsConstructor
public class urlController {

    private final UrlService urlService;

    @GetMapping("/{shortUrl}")
    public ResponseEntity<Void> getLongURLByShortURL(@PathVariable String shortUrl) {
        String longUrl = urlService.resolveLongUrl(shortUrl);

        return ResponseEntity.status(HttpStatus.FOUND)
                .location(URI.create(longUrl))
                .build();
    }

    @PostMapping
    public ResponseEntity<URLResponse> createShortURL(@Valid @RequestBody URLRequest urlRequest) {
        URLResponse response = urlService.createShortUrl(urlRequest);
        return ResponseEntity.status(HttpStatus.CREATED).body(response);
    }
}
