package ph.maybidetba;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import ph.maybidetba.config.DatabaseManager;
import ph.maybidetba.model.User;
import ph.maybidetba.model.UserRole;
import ph.maybidetba.service.AuthService;
import ph.maybidetba.service.SupabaseAuthService;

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

    @Test
    void supabaseAuthSessionParsingAndLocalCloudUserLinkingWork() throws Exception {
        assertTrue(SupabaseAuthService.isEmailIdentifier("juan@example.com"));
        assertFalse(SupabaseAuthService.isEmailIdentifier("contributor"));
        assertFalse(SupabaseAuthService.isEmailIdentifier("not an@email.com"));

        // 1. Active JWT session response
        String activeJson = """
                {
                  "access_token": "eyJhbGciOiJIUzI1NiJ9.payload.sig",
                  "refresh_token": "refresh-tok-123",
                  "expires_in": 3600,
                  "user": {
                    "id": "aaaaaaaa-bbbb-cccc-dddd-eeeeeeeeeeee",
                    "email": "maria@example.com",
                    "user_metadata": {
                      "display_name": "Maria Cruz",
                      "username": "maria_cruz"
                    }
                  }
                }
                """;
        SupabaseAuthService.AuthSession active = SupabaseAuthService.parseAuthSession(activeJson, null, null);
        assertEquals("aaaaaaaa-bbbb-cccc-dddd-eeeeeeeeeeee", active.userId());
        assertEquals("maria@example.com", active.email());
        assertEquals("maria_cruz", active.username());
        assertEquals("Maria Cruz", active.displayName());
        assertTrue(active.hasActiveToken());
        assertFalse(active.emailConfirmationRequired());

        // 2. Email confirmation required response (no access_token returned)
        String confirmJson = """
                {
                  "id": "ffffffff-1111-2222-3333-444444444444",
                  "email": "newuser@example.com",
                  "user_metadata": { "display_name": "New User" }
                }
                """;
        SupabaseAuthService.AuthSession pending = SupabaseAuthService.parseAuthSession(confirmJson, "newuser@example.com", "New User");
        assertFalse(pending.hasActiveToken());
        assertTrue(pending.emailConfirmationRequired());
        assertEquals("New User", pending.displayName());

        // 3. Error extraction
        assertEquals("Invalid login credentials",
                SupabaseAuthService.extractErrorMessage("{\"error_description\":\"Invalid login credentials\"}", "fallback"));

        // 4. Local SQLite cloud user upsert idempotency
        DatabaseManager db = new DatabaseManager(tempDir.resolve("cloud_user.db"));
        db.initialize();
        AppContext ctx = new AppContext(db);
        User first = ctx.getUserDao().upsertCloudAuthUser(active.userId(), active.email(), active.username(), active.displayName());
        User second = ctx.getUserDao().upsertCloudAuthUser(active.userId(), active.email(), active.username(), "Maria C.");
        assertEquals(first.id(), second.id());
        assertEquals("Maria C.", second.displayName());
        assertTrue(ctx.getUserDao().findByCloudAuthId(active.userId()).isPresent());
        assertTrue(ctx.getUserDao().findByEmail("MARIA@EXAMPLE.COM").isPresent());

        // 5. Auth user ID & token refresher hooks on SupabaseSyncService
        ctx.getSupabaseSyncService().setAuthUserId(active.userId());
        ctx.getSupabaseSyncService().setAuthAccessToken(active.accessToken());
        assertEquals(active.userId(), ctx.getSupabaseSyncService().getAuthUserId());
        assertEquals(active.accessToken(), ctx.getSupabaseSyncService().getAuthAccessToken());
        ctx.getAuthService().signOutCloudSession(null);
        assertNull(ctx.getSupabaseSyncService().getAuthUserId());
        assertNull(ctx.getSupabaseSyncService().getAuthAccessToken());
    }
}
