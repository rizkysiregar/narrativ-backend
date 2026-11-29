package com.rizkysiregar.narrativ.service.ratelimit;

import io.github.bucket4j.Bandwidth;
import io.github.bucket4j.BucketConfiguration;
import io.github.bucket4j.distributed.proxy.ProxyManager;
import io.github.bucket4j.distributed.proxy.RemoteBucketBuilder;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Duration;
import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class RateLimiterServiceTest {

    @Mock
    private ProxyManager<String> proxyManager;
    @Mock
    private RemoteBucketBuilder<String> bucketBuilder;

    private RateLimiterService service;

    @BeforeEach
    void setUp() {
        service = new RateLimiterService(proxyManager);
        // each limit gets its own number so a test can tell which one was used
        ReflectionTestUtils.setField(service, "feedLimit", 11);
        ReflectionTestUtils.setField(service, "postCreateLimit", 12);
        ReflectionTestUtils.setField(service, "postUploadLimit", 13);
        ReflectionTestUtils.setField(service, "interactionLimit", 14);
        ReflectionTestUtils.setField(service, "defaultLimit", 15);
        ReflectionTestUtils.setField(service, "authLimit", 16);
        ReflectionTestUtils.setField(service, "authSessionLimit", 17);
        ReflectionTestUtils.setField(service, "sensitiveLimit", 18);
        when(proxyManager.builder()).thenReturn(bucketBuilder);
    }

    @SuppressWarnings("unchecked")
    private Bandwidth limitOf(String key) {
        ArgumentCaptor<Supplier<BucketConfiguration>> config = ArgumentCaptor.forClass(Supplier.class);
        verify(bucketBuilder).build(eq(key), config.capture());
        return config.getValue().get().getBandwidths()[0];
    }

    @Test
    void aUsersBucketIsKeyedByUserAndEndpointType() {
        service.resolveBucket("user-1", "feed");

        assertEquals(11, limitOf("rate-limit:user-1:feed").getCapacity());
    }

    @Test
    void anAnonymousCallersBucketIsKeyedByIpUnderItsOwnPrefix() {
        service.resolveIpBucket("10.0.0.1", "auth");

        // the prefix keeps an IP from ever sharing a bucket with a username
        assertEquals(16, limitOf("rate-limit-ip:10.0.0.1:auth").getCapacity());
    }

    @Test
    void everyEndpointTypeGetsItsOwnCapacity() {
        String[][] expected = {{"feed", "11"}, {"post-create", "12"}, {"post-upload", "13"}, {"interaction", "14"},
                {"auth", "16"}, {RateLimiterService.AUTH_SESSION, "17"}, {RateLimiterService.SENSITIVE, "18"}};
        for (String[] row : expected) {
            service.resolveBucket("u", row[0]);
            assertEquals(Long.parseLong(row[1]), limitOf("rate-limit:u:" + row[0]).getCapacity(), row[0]);
        }
    }

    @Test
    void anUnknownEndpointTypeFallsBackToTheDefaultLimit() {
        service.resolveBucket("u", "something-new");

        assertEquals(15, limitOf("rate-limit:u:something-new").getCapacity());
    }

    @Test
    void theBucketRefillsItsWholeCapacityEveryMinuteExceptTheSensitiveOne() {
        service.resolveBucket("u", "feed");
        service.resolveBucket("u", RateLimiterService.SENSITIVE);

        assertEquals(Duration.ofMinutes(1).toNanos(), limitOf("rate-limit:u:feed").getRefillPeriodNanos());
        // few tries, slowly refilled: a stolen access token cannot be used to guess a password
        assertEquals(Duration.ofMinutes(15).toNanos(), limitOf("rate-limit:u:sensitive").getRefillPeriodNanos());
        assertEquals(18, limitOf("rate-limit:u:sensitive").getRefillTokens());
    }
}
