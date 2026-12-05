package org.example.platform.config;

import com.github.benmanes.caffeine.cache.Caffeine;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.cache.CacheManager;
import org.springframework.cache.annotation.EnableCaching;
import org.springframework.cache.caffeine.CaffeineCacheManager;
import org.springframework.cache.support.NoOpCacheManager;
import org.springframework.cache.transaction.TransactionAwareCacheManagerProxy;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;

import java.time.Duration;
import java.util.List;

@Configuration
// Check the cache before opening the read-only transaction on cache hits.
@EnableCaching(order = Ordered.HIGHEST_PRECEDENCE)
public class FoodCacheConfiguration {
    public static final String FOOD_LIST_CACHE = "active-foods";
    public static final String FOOD_DETAIL_CACHE = "active-food-details";

    @Bean
    @ConditionalOnProperty(name = "app.cache.enabled", havingValue = "true", matchIfMissing = true)
    CacheManager foodCacheManager() {
        CaffeineCacheManager manager = new CaffeineCacheManager();
        manager.setCacheNames(List.of(FOOD_LIST_CACHE, FOOD_DETAIL_CACHE));
        manager.setCaffeine(Caffeine.newBuilder()
                .maximumSize(1_000)
                .expireAfterWrite(Duration.ofMinutes(5))
                .recordStats());
        // Apply writes/evictions after the surrounding DB transaction commits so
        // a concurrent read cannot repopulate the cache from pre-commit state.
        return new TransactionAwareCacheManagerProxy(manager);
    }

    @Bean
    @ConditionalOnProperty(name = "app.cache.enabled", havingValue = "false")
    CacheManager noOpFoodCacheManager() {
        return new NoOpCacheManager();
    }
}
