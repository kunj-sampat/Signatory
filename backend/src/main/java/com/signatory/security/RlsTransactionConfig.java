package com.signatory.security;

import jakarta.persistence.EntityManagerFactory;
import org.hibernate.Session;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.orm.jpa.EntityManagerHolder;
import org.springframework.orm.jpa.JpaTransactionManager;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.UUID;

/**
 * Custom JpaTransactionManager that drops privileges inside every PostgreSQL transaction to the
 * non-superuser, NOBYPASSRLS role 'signatory_app' and injects SET LOCAL app.current_company_id.
 * PostgreSQL SET LOCAL resets automatically on COMMIT/ROLLBACK before Hikari connection reuse.
 */
@Configuration
public class RlsTransactionConfig {

    @Bean
    @Primary
    public JpaTransactionManager transactionManager(EntityManagerFactory emf) {
        return new SignatoryRlsJpaTransactionManager(emf);
    }

    public static class SignatoryRlsJpaTransactionManager extends JpaTransactionManager {

        public SignatoryRlsJpaTransactionManager(EntityManagerFactory emf) {
            super(emf);
        }

        @Override
        protected void doBegin(Object transaction, TransactionDefinition definition) {
            super.doBegin(transaction, definition);
            EntityManagerHolder emHolder = (EntityManagerHolder) TransactionSynchronizationManager.getResource(getEntityManagerFactory());
            if (emHolder == null) {
                return;
            }
            Session session = emHolder.getEntityManager().unwrap(Session.class);
            session.doWork(this::applyRlsSessionVars);
        }

        private void applyRlsSessionVars(Connection con) {
            UUID companyId = resolveCompanyId();
            boolean systemBypass = TenantRlsContext.isSystemBypassActive();
            try {
                try (Statement st = con.createStatement()) {
                    st.execute("SET LOCAL ROLE signatory_app");
                }
                if (systemBypass) {
                    try (Statement st = con.createStatement()) {
                        st.execute("SELECT set_config('app.rls_bypass', 'on', true)");
                    }
                } else {
                    try (Statement st = con.createStatement()) {
                        st.execute("SELECT set_config('app.rls_bypass', '', true)");
                    }
                }
                try (PreparedStatement ps = con.prepareStatement("SELECT set_config('app.current_company_id', ?, true)")) {
                    ps.setString(1, companyId != null ? companyId.toString() : "");
                    ps.execute();
                }
            } catch (SQLException ex) {
                throw new IllegalStateException("Failed to initialize PostgreSQL Row-Level Security context", ex);
            }
        }

        private UUID resolveCompanyId() {
            UUID bound = TenantRlsContext.getBoundCompanyId();
            if (bound != null) {
                return bound;
            }
            Authentication auth = SecurityContextHolder.getContext().getAuthentication();
            if (auth != null && auth.getPrincipal() instanceof UserPrincipal principal) {
                return principal.companyId();
            }
            return null;
        }
    }
}
