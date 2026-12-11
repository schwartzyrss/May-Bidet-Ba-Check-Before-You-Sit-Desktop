package ph.maybidetba;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import ph.maybidetba.config.DatabaseManager;
import ph.maybidetba.model.User;
import ph.maybidetba.model.UserRole;
import ph.maybidetba.service.AuthService;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

class AuthAndRbacTest {

    @TempDir
    Path tempDir;

    @Test
    void signInRegisterGuestAndAdminRoleManagementEnforceRbac() throws Exception {
        DatabaseManager db = new DatabaseManager(tempDir.resolve("auth.db"));
        db.initialize();
        AppContext ctx = new AppContext(db);
        ctx.getUserDao().ensureDefaultUsers();
        AuthService auth = ctx.getAuthService();

        // 1. Valid login succeeds, wrong password fails
        User admin = auth.authenticate("admin", "admin123");
        assertEquals(UserRole.ADMIN, admin.role());
        assertThrows(SecurityException.class, () -> auth.authenticate("admin", "wrongpass"));

        // 2. Guest login returns VIEWER
        User guest = auth.continueAsGuest();
        assertEquals(UserRole.VIEWER, guest.role());
        assertFalse(guest.role().canContribute());
        assertFalse(guest.role().canModerate());

        // 3. Self-registration creates CONTRIBUTOR and rejects weak/duplicate inputs
        assertThrows(IllegalArgumentException.class,
                () -> auth.registerContributor("alex", "Alex", "123", "123"));
        assertThrows(IllegalArgumentException.class,
                () -> auth.registerContributor("alex", "Alex", "secret123", "mismatch"));

        User reg = auth.registerContributor("alex_r", "Alex Rivera", "secret123", "secret123");
        assertEquals(UserRole.CONTRIBUTOR, reg.role());
        assertTrue(reg.role().canContribute());
        assertFalse(reg.role().canModerate());

        // Can sign in with newly registered password
        User signedIn = auth.authenticate("alex_r", "secret123");
        assertEquals(reg.id(), signedIn.id());

        // Duplicate username rejected
        assertThrows(IllegalArgumentException.class,
                () -> auth.registerContributor("alex_r", "Duplicate", "secret123", "secret123"));

        // 4. Only Admin can promote roles; cannot demote last remaining Admin
        assertThrows(SecurityException.class,
                () -> auth.updateUserRole(reg.id(), UserRole.MODERATOR, reg));
        assertThrows(IllegalStateException.class,
                () -> auth.updateUserRole(admin.id(), UserRole.VIEWER, admin));

        auth.updateUserRole(reg.id(), UserRole.MODERATOR, admin);
        User promoted = ctx.getUserDao().findByUsername("alex_r").orElseThrow();
        assertEquals(UserRole.MODERATOR, promoted.role());
        assertTrue(promoted.role().canModerate());
    }
}
