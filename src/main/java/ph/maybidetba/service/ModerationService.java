package ph.maybidetba.service;

import ph.maybidetba.dao.AuditLogDao;
import ph.maybidetba.dao.RestroomDao;
import ph.maybidetba.dao.StatusReportDao;
import ph.maybidetba.model.AuditLog;
import ph.maybidetba.model.BidetStatus;
import ph.maybidetba.model.FlagIssueType;
import ph.maybidetba.model.FlagStatus;
import ph.maybidetba.model.Restroom;
import ph.maybidetba.model.StatusReport;
import ph.maybidetba.model.User;
import ph.maybidetba.model.VerificationStatus;
import ph.maybidetba.util.ValidationUtil;

import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

public class ModerationService {

    public static final int ESCALATION_FLAG_THRESHOLD = 2;
    public static final int ESCALATION_WINDOW_DAYS = 14;

    private final RestroomDao restroomDao;
    private final StatusReportDao statusReportDao;
    private final AuditLogDao auditLogDao;
    private SupabaseSyncService supabaseSyncService;

    public ModerationService(RestroomDao restroomDao, StatusReportDao statusReportDao, AuditLogDao auditLogDao) {
        this.restroomDao = restroomDao;
        this.statusReportDao = statusReportDao;
        this.auditLogDao = auditLogDao;
    }

    public void setSupabaseSyncService(SupabaseSyncService supabaseSyncService) {
        this.supabaseSyncService = supabaseSyncService;
    }

    public List<Restroom> getPendingSubmissions() throws SQLException {
        return restroomDao.findByVerificationStatus(VerificationStatus.PENDING);
    }

    public List<Restroom> getRecheckRestrooms() throws SQLException {
        return restroomDao.findByVerificationStatus(VerificationStatus.NEEDS_RECHECK);
    }

    public List<StatusReport> getOpenFlags() throws SQLException {
        return statusReportDao.findOpenReports();
    }

    public List<StatusReport> getReportsForRestroom(long restroomId) throws SQLException {
        return statusReportDao.findByRestroomId(restroomId);
    }

    public int getTotalActionableQueueCount() throws SQLException {
        return getPendingSubmissions().size() + getRecheckRestrooms().size() + getOpenFlags().size();
    }

    public StatusReport flagIssue(long restroomId, User actor, FlagIssueType issueType, String details) throws SQLException {
        return flagIssue(restroomId, actor, issueType, details, LocalDateTime.now());
    }

    public StatusReport flagIssue(long restroomId, User actor, FlagIssueType issueType,
                                  String details, LocalDateTime now) throws SQLException {
        if (issueType == null) {
            throw new IllegalArgumentException("Issue type is required.");
        }
        StatusReport report = new StatusReport(
                0, restroomId, actor != null ? actor.id() : null,
                actor != null ? actor.displayName() : "Anonymous",
                issueType, ValidationUtil.safeTrim(details), FlagStatus.OPEN,
                null, now, null, null
        );
        StatusReport saved = statusReportDao.insert(report);
        logAudit(actor, "FLAG_ISSUE", "status_reports", saved.id(),
                "Flagged restroom #" + restroomId + " as " + issueType.name());

        if (issueType.isCriticalOutage()) {
            LocalDateTime windowStart = now.minusDays(ESCALATION_WINDOW_DAYS);
            int openCriticalCount = statusReportDao.countOpenCriticalFlagsSince(restroomId, windowStart);
            if (openCriticalCount >= ESCALATION_FLAG_THRESHOLD) {
                Optional<Restroom> current = restroomDao.findById(restroomId);
                if (current.isPresent() && current.get().verificationStatus() != VerificationStatus.NEEDS_RECHECK) {
                    restroomDao.updateVerificationStatus(restroomId, VerificationStatus.NEEDS_RECHECK,
                            current.get().lastVerifiedAt());
                    logAudit(null, "AUTO_ESCALATE", "restrooms", restroomId,
                            "Auto-escalated to NEEDS_RECHECK due to " + openCriticalCount
                                    + " open BIDET_BROKEN/NO_WATER flags within " + ESCALATION_WINDOW_DAYS + " days.");
                }
            }
        }
        if (supabaseSyncService != null) {
            supabaseSyncService.autoSaveStatusReportAsync(restroomId, saved);
            supabaseSyncService.autoSaveRestroomAsync(restroomId);
        }
        return saved;
    }

    public void approveRestroom(long restroomId, User actor) throws SQLException {
        requireModerator(actor);
        restroomDao.updateVerificationStatus(restroomId, VerificationStatus.VERIFIED, LocalDateTime.now());
        logAudit(actor, "APPROVE_RESTROOM", "restrooms", restroomId, "Verified restroom submission.");
        if (supabaseSyncService != null) {
            supabaseSyncService.autoSaveRestroomAsync(restroomId);
        }
    }

    public void archiveRestroom(long restroomId, User actor, String reason) throws SQLException {
        requireModerator(actor);
        restroomDao.updateVerificationStatus(restroomId, VerificationStatus.ARCHIVED, null);
        logAudit(actor, "ARCHIVE_RESTROOM", "restrooms", restroomId,
                "Archived restroom submission. Reason: " + (reason != null ? reason : "N/A"));
        if (supabaseSyncService != null) {
            supabaseSyncService.autoSaveRestroomAsync(restroomId);
        }
    }

    public void resolveFlag(long reportId, long restroomId, FlagStatus resolutionStatus,
                            BidetStatus updatedBidetStatus, String note, User actor) throws SQLException {
        requireModerator(actor);
        statusReportDao.updateStatus(reportId, resolutionStatus, actor.id());
        if (updatedBidetStatus != null) {
            restroomDao.updateBidetStatus(restroomId, updatedBidetStatus);
        }

        Restroom r = restroomDao.findById(restroomId).orElse(null);
        if (r != null && r.verificationStatus() == VerificationStatus.NEEDS_RECHECK) {
            int remainingCritical = statusReportDao.countOpenCriticalFlagsSince(
                    restroomId, LocalDateTime.now().minusDays(ESCALATION_WINDOW_DAYS));
            if (remainingCritical == 0) {
                restroomDao.updateVerificationStatus(restroomId, VerificationStatus.VERIFIED, LocalDateTime.now());
            }
        }

        logAudit(actor, "RESOLVE_FLAG", "status_reports", reportId,
                "Restroom #" + restroomId + " flag marked " + resolutionStatus.name()
                        + (note != null && !note.isBlank() ? " (" + note + ")" : ""));
        if (supabaseSyncService != null) {
            supabaseSyncService.autoSaveRestroomAsync(restroomId);
        }
    }

    private void requireModerator(User actor) {
        if (actor == null || actor.role() == null || !actor.role().canModerate()) {
            throw new SecurityException("Moderator or Admin role required to perform this action.");
        }
    }

    private void logAudit(User actor, String action, String targetTable, long targetId, String summary) throws SQLException {
        AuditLog entry = new AuditLog(
                0,
                actor != null ? actor.id() : null,
                actor != null ? actor.displayName() : "SYSTEM",
                action, targetTable, targetId, summary, LocalDateTime.now()
        );
        auditLogDao.insert(entry);
        if (supabaseSyncService != null) {
            supabaseSyncService.autoSaveAuditLogAsync(entry);
        }
    }
}
