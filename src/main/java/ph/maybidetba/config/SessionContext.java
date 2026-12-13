package ph.maybidetba.config;

import ph.maybidetba.model.User;

public class SessionContext {
    private User currentUser;
    private Long selectedRestroomId;
    private boolean darkTheme;
    private String cloudAuthUserId;
    private String cloudEmail;
    private String cloudAccessToken;
    private String cloudRefreshToken;

    public User getCurrentUser() {
        return currentUser;
    }

    public void setCurrentUser(User currentUser) {
        this.currentUser = currentUser;
    }

    public void setCloudSession(String userId, String email, String accessToken, String refreshToken) {
        this.cloudAuthUserId = userId;
        this.cloudEmail = email;
        this.cloudAccessToken = accessToken;
        this.cloudRefreshToken = refreshToken;
    }

    public void clearCloudSession() {
        this.cloudAuthUserId = null;
        this.cloudEmail = null;
        this.cloudAccessToken = null;
        this.cloudRefreshToken = null;
    }

    public boolean isCloudAuthenticated() {
        return cloudAccessToken != null && !cloudAccessToken.isBlank();
    }

    public String getCloudAuthUserId() { return cloudAuthUserId; }
    public String getCloudEmail() { return cloudEmail; }
    public String getCloudAccessToken() { return cloudAccessToken; }
    public String getCloudRefreshToken() { return cloudRefreshToken; }

    public Long getSelectedRestroomId() {
        return selectedRestroomId;
    }

    public void setSelectedRestroomId(Long selectedRestroomId) {
        this.selectedRestroomId = selectedRestroomId;
    }

    public boolean canContribute() {
        return currentUser != null && currentUser.role() != null && currentUser.role().canContribute();
    }

    public boolean canModerate() {
        return currentUser != null && currentUser.role() != null && currentUser.role().canModerate();
    }

    public boolean isAdmin() {
        return currentUser != null && currentUser.role() == ph.maybidetba.model.UserRole.ADMIN;
    }

    public boolean isGuest() {
        return currentUser == null || currentUser.role() == ph.maybidetba.model.UserRole.VIEWER;
    }

    public boolean isDarkTheme() {
        return darkTheme;
    }

    public void setDarkTheme(boolean darkTheme) {
        this.darkTheme = darkTheme;
    }
}
