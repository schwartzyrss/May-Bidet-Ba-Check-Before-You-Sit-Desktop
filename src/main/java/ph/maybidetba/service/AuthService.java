package ph.maybidetba.service;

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

    public AuthService(UserDao userDao, AuditLogDao auditLogDao) {
        this.userDao = userDao;
        this.auditLogDao = auditLogDao;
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
