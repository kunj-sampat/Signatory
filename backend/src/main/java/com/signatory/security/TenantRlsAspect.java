package com.signatory.security;

import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

/**
 * Executes strictly OUTSIDE @Transactional proxies (HIGHEST_PRECEDENCE) so SignatoryRlsTransactionManager
 * always sees system-scope status before opening PostgreSQL transactions.
 */
@Aspect
@Order(Ordered.HIGHEST_PRECEDENCE)
@Component
public class TenantRlsAspect {

    @Around("@annotation(com.signatory.security.SystemRlsScope) || @within(com.signatory.security.SystemRlsScope)")
    public Object aroundSystemScope(ProceedingJoinPoint pjp) throws Throwable {
        TenantRlsContext.enterSystemScope();
        try {
            return pjp.proceed();
        } finally {
            TenantRlsContext.exitSystemScope();
        }
    }
}
