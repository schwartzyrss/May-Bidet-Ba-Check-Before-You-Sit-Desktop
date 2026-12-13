package ph.maybidetba.service;

import ph.maybidetba.config.AppPreferences;
import ph.maybidetba.dao.AuditLogDao;
import ph.maybidetba.dao.UserDao;
import ph.maybidetba.model.AuditLog;
import ph.maybidetba.model.User;
import ph.maybidetba.model.UserRole;
import ph.maybidetba.util.PasswordUtil;
import ph.maybidetba.util.ValidationUtil;

import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

/**
 * Handles password-verified sign-in, Contributor self-registration, Guest Viewer access,
 * and Admin-only role management.
 */
public class AuthService {

    private final UserDao userDao;
    private final AuditLogDao auditLogDao;
    private AppPreferences appPreferences;
    private SupabaseAuthService supabaseAuthService;
    private SupabaseSyncService supabaseSyncService;
    private volatile SupabaseAuthService.AuthSession activeCloudSession;

    public record AuthOutcome(
            User user,
            SupabaseAuthService.AuthSession cloudSession,
            boolean emailConfirmationRequired,
            String infoMessage
    ) {}

    public AuthService(UserDao userDao, AuditLogDao auditLogDao) {
        this.userDao = userDao;
        this.auditLogDao = auditLogDao;
    }

    public void setAppPreferences(AppPreferences appPreferences) {
        this.appPreferences = appPreferences;
    }

    public void setSupabaseAuthService(SupabaseAuthService supabaseAuthService) {
        this.supabaseAuthService = supabaseAuthService;
    }

    public void setSupabaseSyncService(SupabaseSyncService supabaseSyncService) {
        this.supabaseSyncService = supabaseSyncService;
        if (this.supabaseSyncService != null) {
            this.supabaseSyncService.setTokenRefresher(this::ensureFreshCloudAccessToken);
        }
    }

    private synchronized String ensureFreshCloudAccessToken() {
        SupabaseAuthService.AuthSession cur = this.activeCloudSession;
        if (cur == null || !cur.hasActiveToken()) return null;
        if (!cur.isExpired()) return cur.accessToken();
        if (supabaseAuthService == null || !supabaseAuthService.isConfigured()
                || cur.refreshToken() == null || cur.refreshToken().isBlank()) {
            return cur.accessToken();
        }
        try {
            SupabaseAuthService.AuthSession refreshed = supabaseAuthService.refreshSession(cur.refreshToken());
            applyActiveCloudSession(refreshed);
            return refreshed.accessToken();
        } catch (Exception ignored) {
            return cur.accessToken();
        }
    }

    private void applyActiveCloudSession(SupabaseAuthService.AuthSession session) {
        this.activeCloudSession = session;
        if (supabaseSyncService != null) {
            supabaseSyncService.setAuthAccessToken(session != null ? session.accessToken() : null);
            supabaseSyncService.setAuthUserId(session != null ? session.userId() : null);
        }
        if (appPreferences != null && session != null && session.refreshToken() != null && !session.refreshToken().isBlank()) {
            appPreferences.saveCloudSession(session.email(), session.refreshToken());
        }
    }

    /** Restores a previously saved Supabase Auth session on Desktop startup using its stored refresh token. */
    public Optional<AuthOutcome> restoreCloudSessionIfSaved() {
        if (appPreferences == null || supabaseAuthService == null || !supabaseAuthService.isConfigured()) {
            return Optional.empty();
        }
        String savedRefresh = appPreferences.getCloudRefreshToken();
        if (savedRefresh == null || savedRefresh.isBlank()) {
            return Optional.empty();
        }
        try {
            SupabaseAuthService.AuthSession session = supabaseAuthService.refreshSession(savedRefresh);
            if (!session.hasActiveToken()) {
                return Optional.empty();
            }
            User localUser = userDao.upsertCloudAuthUser(
                    session.userId(), session.email(), session.username(), session.displayName());
            applyActiveCloudSession(session);
            return Optional.of(new AuthOutcome(localUser, session, false, "Restored cloud session."));
        } catch (SecurityException expired) {
            appPreferences.clearCloudSession();
            return Optional.empty();
        } catch (Exception offline) {
            return Optional.empty();
        }
    }

    /**
     * Unified sign-in: authenticates email addresses via Supabase Auth (roaming across Desktop & Mobile PWA),
     * while preserving local username sign-in (including offline mode and quick demo accounts).
     */
    public AuthOutcome authenticateUnified(String identifier, String plainPassword) throws Exception {
        if (ValidationUtil.isBlank(identifier) || ValidationUtil.isBlank(plainPassword)) {
            throw new IllegalArgumentException("Email or username and password are required.");
        }
        String trimmed = identifier.trim();
        if (SupabaseAuthService.isEmailIdentifier(trimmed)
                && supabaseAuthService != null
                && supabaseAuthService.isConfigured()) {
            SupabaseAuthService.AuthSession session = supabaseAuthService.signInWithEmail(trimmed, plainPassword);
            User localUser = userDao.upsertCloudAuthUser(
                    session.userId(), session.email(), session.username(), session.displayName());
            applyActiveCloudSession(session);
            logAudit(localUser, "CLOUD_LOGIN", "users", localUser.id(),
                    "Signed in via Supabase Auth as " + session.email());
            return new AuthOutcome(localUser, session, false, "Signed in with Supabase cloud account.");
        }
        User local = authenticate(trimmed, plainPassword);
        this.activeCloudSession = null;
        if (supabaseSyncService != null) {
            supabaseSyncService.setAuthAccessToken(null);
            supabaseSyncService.setAuthUserId(null);
        }
        return new AuthOutcome(local, null, false, null);
    }

    /**
     * Unified registration: creates a cloud Supabase Auth account when given an email address,
     * or a local Contributor account when given a plain username.
     */
    public AuthOutcome registerUnified(String identifier, String displayName, String plainPassword, String confirmPassword)
            throws Exception {
        if (ValidationUtil.isBlank(displayName)) {
            throw new IllegalArgumentException("Display name is required.");
        }
        if (ValidationUtil.isBlank(identifier)) {
            throw new IllegalArgumentException("Email or username is required.");
        }
        if (plainPassword == null || plainPassword.length() < 6) {
            throw new IllegalArgumentException("Password must be at least 6 characters.");
        }
        if (!plainPassword.equals(confirmPassword)) {
            throw new IllegalArgumentException("Passwords do not match.");
        }

        String trimmed = identifier.trim();
        if (SupabaseAuthService.isEmailIdentifier(trimmed)
                && supabaseAuthService != null
                && supabaseAuthService.isConfigured()) {
            SupabaseAuthService.AuthSession session = supabaseAuthService.signUpWithEmail(trimmed, displayName.trim(), plainPassword);
            if (session.emailConfirmationRequired()) {
                return new AuthOutcome(
                        null,
                        session,
                        true,
                        "Account created! Check " + trimmed.toLowerCase() + " to confirm your email, then sign in."
                );
            }
            User localUser = userDao.upsertCloudAuthUser(
                    session.userId(), session.email(), session.username(), session.displayName());
            applyActiveCloudSession(session);
            logAudit(localUser, "CLOUD_REGISTER", "users", localUser.id(),
                    "Created unified Supabase Auth account for " + session.email());
            return new AuthOutcome(localUser, session, false, "Welcome! Cloud account synced across Desktop & Mobile.");
        }

        User created = registerContributor(trimmed, displayName, plainPassword, confirmPassword);
        this.activeCloudSession = null;
        if (supabaseSyncService != null) {
            supabaseSyncService.setAuthAccessToken(null);
            supabaseSyncService.setAuthUserId(null);
        }
        return new AuthOutcome(created, null, false, null);
    }

    public void signOutCloudSession(String accessToken) {
        this.activeCloudSession = null;
        if (appPreferences != null) {
            appPreferences.clearCloudSession();
        }
        if (supabaseSyncService != null) {
            supabaseSyncService.setAuthAccessToken(null);
            supabaseSyncService.setAuthUserId(null);
        }
        if (supabaseAuthService != null && accessToken != null && !accessToken.isBlank()) {
            supabaseAuthService.signOut(accessToken);
        }
    }

    public User authenticate(String username, String plainPassword) throws SQLException {
        if (ValidationUtil.isBlank(username) || ValidationUtil.isBlank(plainPassword)) {
            throw new IllegalArgumentException("Username and password are required.");
        }
        String normUser = username.trim().toLowerCase();
        Optional<User> found = userDao.findByUsername(normUser);
        if (found.isEmpty() || !PasswordUtil.verify(plainPassword, found.get().passwordHash())) {
            throw new SecurityException("Invalid username or password.");
        }
        User user = found.get();
        logAudit(user, "LOGIN", "users", user.id(), "Signed in as " + user.username() + " (" + user.role().getLabel() + ")");
        return user;
    }

    public User registerContributor(String username, String displayName, String plainPassword, String confirmPassword)
            throws SQLException {
        if (ValidationUtil.isBlank(displayName)) {
            throw new IllegalArgumentException("Display name is required.");
        }
        if (ValidationUtil.isBlank(username)) {
            throw new IllegalArgumentException("Username is required.");
        }
        String normUser = username.trim().toLowerCase();
        if (!normUser.matches("^[a-z0-9_.-]{3,30}$")) {
            throw new IllegalArgumentException("Username must be 3–30 characters (letters, numbers, _, ., -).");
        }
        if (plainPassword == null || plainPassword.length() < 6) {
            throw new IllegalArgumentException("Password must be at least 6 characters.");
        }
        if (!plainPassword.equals(confirmPassword)) {
            throw new IllegalArgumentException("Passwords do not match.");
        }
        if (userDao.findByUsername(normUser).isPresent()) {
            throw new IllegalArgumentException("Username '" + normUser + "' is already taken.");
        }

        // Self-registration always grants CONTRIBUTOR (never elevated roles)
        User created = userDao.insert(new User(
                0,
                normUser,
                PasswordUtil.hash(plainPassword),
                displayName.trim(),
                UserRole.CONTRIBUTOR,
                LocalDateTime.now()
        ));
        logAudit(created, "REGISTER_USER", "users", created.id(),
                "Registered new Contributor account '" + created.username() + "'.");
        return created;
    }

    public User continueAsGuest() throws SQLException {
        userDao.ensureDefaultUsers();
        return userDao.findByUsername("viewer")
                .orElseThrow(() -> new IllegalStateException("Default Guest Viewer account missing."));
    }

    public void updateUserRole(long targetUserId, UserRole newRole, User actor) throws SQLException {
        if (actor == null || actor.role() != UserRole.ADMIN) {
            throw new SecurityException("Only Admin accounts can change user roles.");
        }
        if (newRole == null) {
            throw new IllegalArgumentException("Target role is required.");
        }
        List<User> all = userDao.findAll();
        User target = all.stream().filter(u -> u.id() == targetUserId).findFirst()
                .orElseThrow(() -> new IllegalArgumentException("User #" + targetUserId + " not found."));

        if (target.role() == UserRole.ADMIN && newRole != UserRole.ADMIN) {
            long adminCount = all.stream().filter(u -> u.role() == UserRole.ADMIN).count();
            if (adminCount <= 1) {
                throw new IllegalStateException("Cannot demote the last remaining Admin account.");
            }
        }

        userDao.updateRole(targetUserId, newRole);
        logAudit(actor, "CHANGE_USER_ROLE", "users", targetUserId,
                "Changed role of '" + target.username() + "' from " + target.role().name() + " to " + newRole.name());
    }

    private void logAudit(User actor, String action, String targetTable, long targetId, String summary) throws SQLException {
        auditLogDao.insert(new AuditLog(
                0,
                actor != null ? actor.id() : null,
                actor != null ? actor.displayName() : "SYSTEM",
                action,
                targetTable,
                targetId,
                summary,
                LocalDateTime.now()
        ));
    }
}
