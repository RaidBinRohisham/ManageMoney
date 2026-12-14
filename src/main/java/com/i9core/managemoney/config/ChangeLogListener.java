package com.i9core.managemoney.config;

import com.i9core.managemoney.model.BankAccount;
import com.i9core.managemoney.model.Claim;
import com.i9core.managemoney.model.Discrepancy;
import com.i9core.managemoney.model.EscalationCase;
import com.i9core.managemoney.model.HeldCredit;
import com.i9core.managemoney.model.NotificationPreference;
import com.i9core.managemoney.model.PayoutRecord;
import com.i9core.managemoney.model.TopUpRequest;
import com.i9core.managemoney.model.User;
import com.i9core.managemoney.model.Wallet;
import com.i9core.managemoney.model.WithdrawalRequest;
import com.i9core.managemoney.service.AuditService;
import jakarta.annotation.PostConstruct;
import jakarta.persistence.EntityManagerFactory;
import jakarta.servlet.http.HttpServletRequest;
import org.hibernate.engine.spi.SessionFactoryImplementor;
import org.hibernate.event.service.spi.EventListenerRegistry;
import org.hibernate.event.spi.EventType;
import org.hibernate.event.spi.PostUpdateEvent;
import org.hibernate.event.spi.PostUpdateEventListener;
import org.hibernate.persister.entity.EntityPersister;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.math.BigDecimal;
import java.time.temporal.Temporal;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * M8 UC021 Relation &amp; Change Logging.
 * Listens to every database UPDATE made through JPA and writes the changed field with its
 * old and new value to the audit log, together with who made it and which customer it relates to.
 * Entries are written only after the transaction commits, so rolled back changes are not logged.
 */
@Component
public class ChangeLogListener implements PostUpdateEventListener {

    private static final Logger log = LoggerFactory.getLogger(ChangeLogListener.class);

    /** Entities whose changes matter for compliance. */
    private static final Set<Class<?>> TRACKED = Set.of(User.class, Claim.class, WithdrawalRequest.class, Wallet.class,
            BankAccount.class, PayoutRecord.class, Discrepancy.class, EscalationCase.class, HeldCredit.class,
            NotificationPreference.class, TopUpRequest.class);

    /** Bookkeeping fields that change all the time and add noise. */
    private static final Set<String> IGNORED = Set.of("failedAttempts", "retryCount", "sessionVersion", "updatedAt");

    private static final BigDecimal LARGE_BALANCE_CHANGE = new BigDecimal("10000");

    private final EntityManagerFactory entityManagerFactory;
    private final AuditService auditService;

    public ChangeLogListener(EntityManagerFactory entityManagerFactory, AuditService auditService) {
        this.entityManagerFactory = entityManagerFactory;
        this.auditService = auditService;
    }

    @PostConstruct
    void register() {
        SessionFactoryImplementor sf = entityManagerFactory.unwrap(SessionFactoryImplementor.class);
        sf.getServiceRegistry().getService(EventListenerRegistry.class)
                .appendListeners(EventType.POST_UPDATE, this);
        log.info("UC021 change logging listener registered");
    }

    @Override
    public void onPostUpdate(PostUpdateEvent event) {
        Object entity = event.getEntity();
        if (entity == null || !TRACKED.contains(entity.getClass())) {
            return;
        }
        Object[] oldState = event.getOldState();
        Object[] newState = event.getState();
        if (oldState == null || newState == null) {
            return;
        }
        String[] names = event.getPersister().getPropertyNames();
        String type = entity.getClass().getSimpleName();
        String id = String.valueOf(event.getId());
        String related = relatedTo(entity);
        String actor = currentActor();

        List<Runnable> writes = new ArrayList<>();
        for (int i = 0; i < names.length; i++) {
            String field = names[i];
            Object before = oldState[i];
            Object after = newState[i];
            if (IGNORED.contains(field) || before instanceof Temporal || after instanceof Temporal
                    || before instanceof Collection || after instanceof Collection || same(before, after)) {
                continue;
            }
            boolean secret = "password".equals(field);
            String oldText = secret ? "********" : describe(before);
            String newText = secret ? "******** (changed)" : describe(after);
            boolean flag = shouldFlag(entity, field, before, after);
            writes.add(() -> auditService.change(actor, type, id, related, field, oldText, newText, flag));
        }
        if (writes.isEmpty()) {
            return;
        }
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    writes.forEach(ChangeLogListener::safeRun);
                }
            });
        } else {
            writes.forEach(ChangeLogListener::safeRun);
        }
    }

    // Kept without @Override so it compiles whether or not Hibernate provides a default.
    public boolean requiresPostCommitHandling(EntityPersister persister) {
        return false;
    }

    private static void safeRun(Runnable r) {
        try {
            r.run();
        } catch (RuntimeException e) {
            log.warn("Could not write change log entry: {}", e.getMessage());
        }
    }

    private static boolean same(Object a, Object b) {
        if (a instanceof BigDecimal x && b instanceof BigDecimal y) {
            return x.compareTo(y) == 0;
        }
        if (a instanceof User x && b instanceof User y) {
            return Objects.equals(x.getId(), y.getId());
        }
        return Objects.equals(a, b);
    }

    /** UC021 "Audit flag required?" rules. */
    private static boolean shouldFlag(Object entity, String field, Object before, Object after) {
        if (entity instanceof User) {
            return Set.of("role", "status", "password").contains(field);
        }
        if (entity instanceof WithdrawalRequest) {
            return "bankAccount".equals(field) || "amount".equals(field)
                    || ("status".equals(field) && "REVERSED".equals(String.valueOf(after)));
        }
        if (entity instanceof Wallet && "balance".equals(field)
                && before instanceof BigDecimal b && after instanceof BigDecimal a) {
            return a.subtract(b).abs().compareTo(LARGE_BALANCE_CHANGE) >= 0;
        }
        if (entity instanceof Claim) {
            return "amount".equals(field);
        }
        if (entity instanceof BankAccount) {
            return "accountNo".equals(field) || "holderName".equals(field);
        }
        if (entity instanceof TopUpRequest) {
            return "status".equals(field) && "PERMANENTLY_FAILED".equals(String.valueOf(after));
        }
        return entity instanceof HeldCredit && "status".equals(field);
    }

    private static String describe(Object value) {
        if (value == null) {
            return "(empty)";
        }
        if (value instanceof User u) {
            return u.getUsername();
        }
        if (value instanceof BankAccount b) {
            return b.getBankName() + " ****" + tail(b.getAccountNo());
        }
        if (value instanceof BigDecimal d) {
            return d.toPlainString();
        }
        if (TRACKED.contains(value.getClass()) || value.getClass().getPackageName().endsWith(".model")) {
            try {
                Object id = value.getClass().getMethod("getId").invoke(value);
                return value.getClass().getSimpleName() + "#" + id;
            } catch (ReflectiveOperationException e) {
                return value.getClass().getSimpleName();
            }
        }
        return String.valueOf(value);
    }

    private static String tail(String s) {
        return s == null || s.length() < 4 ? "" : s.substring(s.length() - 4);
    }

    /** "Identify affected entity and relationship": the customer the record belongs to. */
    private static String relatedTo(Object entity) {
        for (String getter : List.of("getUser", "getCustomer")) {
            try {
                Object owner = entity.getClass().getMethod(getter).invoke(entity);
                if (owner instanceof User u) {
                    return "customer " + u.getUsername();
                }
            } catch (ReflectiveOperationException | RuntimeException ignored) {
                // entity has no owner of this kind
            }
        }
        if (entity instanceof User u) {
            return "user " + u.getUsername();
        }
        if (entity instanceof EscalationCase c && c.getWithdrawal() != null) {
            return "withdrawal " + c.getWithdrawal().getRefNo();
        }
        return null;
    }

    private static String currentActor() {
        if (RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attrs) {
            HttpServletRequest request = attrs.getRequest();
            if (request.getAttribute(SessionKeys.CURRENT_USER) instanceof User u) {
                return u.getUsername();
            }
            return "anonymous";
        }
        return "SYSTEM";
    }
}
