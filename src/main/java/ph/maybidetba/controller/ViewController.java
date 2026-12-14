package ph.maybidetba.controller;

import ph.maybidetba.AppContext;

public interface ViewController {
    void init(AppContext context, MainShellController shell);
    default void onShow() {}
    default void focusSearch() {}
    default boolean handleEscape() { return false; }
    default void onThemeChanged(boolean isDark) {}
}
