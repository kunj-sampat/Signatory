package com.signatory.security;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Marks a trusted non-tenant / cross-tenant system entry point (e.g. startup seeding,
 * daily cron sweep across companies, pre-auth token verification, or public e-sign lookup)
 * so PostgreSQL RLS sets app.rls_bypass='on' inside its transaction boundary.
 */
@Target({ElementType.METHOD, ElementType.TYPE})
@Retention(RetentionPolicy.RUNTIME)
public @interface SystemRlsScope {
}
