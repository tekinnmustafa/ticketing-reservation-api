package com.example.ticketing.audit;

import com.example.ticketing.common.web.ClientInfo;
import com.example.ticketing.common.web.ClientInfoProvider;
import java.time.Clock;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AuditService {

    private final AuditLogRepository auditLogs;
    private final ClientInfoProvider clientInfoProvider;
    private final Clock clock;

    public AuditService(AuditLogRepository auditLogs, ClientInfoProvider clientInfoProvider, Clock clock) {
        this.auditLogs = auditLogs;
        this.clientInfoProvider = clientInfoProvider;
        this.clock = clock;
    }

    /**
     * Records an action in the caller's transaction, so the action and its audit entry are saved together or not at
     * all. MANDATORY makes a call without a transaction fail instead of silently losing that guarantee.
     *
     * @param actorId the authenticated user, or null if there is none
     * @param resourceId the affected resource, or null if it does not exist
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void record(UUID actorId, AuditAction action, AuditResourceType resourceType, UUID resourceId) {
        ClientInfo client = clientInfoProvider.current();
        auditLogs.save(new AuditLog(
                actorId, action, resourceType, resourceId, client.ip(), client.userAgent(), clock.instant()));
    }
}
