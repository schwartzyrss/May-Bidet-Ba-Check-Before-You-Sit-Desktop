package ph.maybidetba.config;

import ph.maybidetba.model.User;

public class SessionContext {
    private User currentUser;
    private Long selectedRestroomId;
    private boolean darkTheme;

    public User getCurrentUser() {
        return currentUser;
    }

    public void setCurrentUser(User currentUser) {
        this.currentUser = currentUser;
    }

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
