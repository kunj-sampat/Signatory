package com.signatory.config;

import com.github.benmanes.caffeine.cache.Caffeine;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.cache.CacheManager;
import org.springframework.cache.annotation.EnableCaching;
import org.springframework.cache.caffeine.CaffeineCacheManager;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.filter.ShallowEtagHeaderFilter;

import java.util.List;
import java.util.concurrent.TimeUnit;

@Configuration
@EnableCaching
public class CacheConfig {

    public static final String DASHBOARD_CACHE = "dashboardSummary";
    public static final String CONTRACT_DETAIL_CACHE = "contractDetails";
    public static final String ANALYTICS_CACHE = "analyticsReports";
    public static final String RISK_CACHE = "riskDashboard";
    public static final String DIRECTORY_CACHE = "workspaceDirectory";

    @Bean
    public CacheManager cacheManager() {
        CaffeineCacheManager manager = new CaffeineCacheManager();
        manager.setCacheNames(List.of(
                DASHBOARD_CACHE,
                CONTRACT_DETAIL_CACHE,
                ANALYTICS_CACHE,
                RISK_CACHE,
                DIRECTORY_CACHE
        ));
        manager.setCaffeine(Caffeine.newBuilder()
                .maximumSize(5_000)
                .expireAfterWrite(5, TimeUnit.MINUTES)
                .recordStats());
        return manager;
    }

    /**
     * Generates weak/strong HTTP ETag headers on GET responses under /api/v1/* and returns
     * 304 Not Modified automatically when the client's If-None-Match header matches.
     */
    @Bean
    public FilterRegistrationBean<ShallowEtagHeaderFilter> shallowEtagHeaderFilter() {
        FilterRegistrationBean<ShallowEtagHeaderFilter> bean = new FilterRegistrationBean<>(new ShallowEtagHeaderFilter());
        bean.addUrlPatterns("/api/v1/*");
        bean.setOrder(100);
        return bean;
    }
}
