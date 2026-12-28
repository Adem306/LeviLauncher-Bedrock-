package org.levimc.launcher.core.discord;

import android.app.Application;

/** Discord Rich Presence is disabled: the app is built without the Discord Social SDK. */
public final class DiscordPresence {
    private DiscordPresence() {}

    public static void initialize(Application application) {}

    public static boolean isConfigured() {
        return false;
    }

    public static void refresh() {}

    public static void shutdown() {}
}
