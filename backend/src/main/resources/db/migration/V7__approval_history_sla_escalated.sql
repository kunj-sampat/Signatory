-- Signatory V7 Migration: Allow SLA_ESCALATED action in approval_history audit trail
ALTER TABLE approval_history DROP CONSTRAINT IF EXISTS approval_history_action_check;
ALTER TABLE approval_history
    ADD CONSTRAINT approval_history_action_check
    CHECK (action IN ('ASSIGNED', 'APPROVED', 'REJECTED', 'COMMENTED', 'CANCELLED', 'DELEGATED', 'SLA_ESCALATED'));
