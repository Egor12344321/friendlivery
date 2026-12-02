package com.globallogix.service;


import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.stereotype.Service;

@Service
@Slf4j
@RequiredArgsConstructor
public class EmailCacheService implements EmailLookup {
    private final UserEmailDirectory userDirectory;

    @Cacheable(cacheNames = "email", key = "#id")
    @Override
    public String getEmail(Long id){
        log.info("Cache miss for user: {}", id);
        String senderEmail = userDirectory.getUserEmail(id);
        log.info("Sender email was added to cache: {}", senderEmail);
        return senderEmail;
    }
}
