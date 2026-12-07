package pku.axtonji.exterm.workstation;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Binder;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.app.NotificationCompat;

import com.termux.terminal.TerminalEmulator;
import com.termux.terminal.TerminalSession;
import com.termux.terminal.TerminalSessionClient;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public class TerminalService extends Service {

    private static final String TAG = "ExTermService";
    private static final String CHANNEL_ID = "exterm_sessions";
    private static final int NOTIFICATION_ID = 1042;
    private static final int TRANSCRIPT_ROWS = 4000;

    public static class SessionEntry {
        public final String id;
        public final ShellProfile profile;
        public final TerminalSession session;
        public String windowId;
        public String customTitle;
        public boolean finished;

        public SessionEntry(String id, String windowId, ShellProfile profile, TerminalSession session) {
            this.id = id;
            this.windowId = windowId;
            this.profile = profile;
            this.session = session;
            this.customTitle = profile.displayName;
        }

        public String getDisplayTitle() {
            String oscTitle = session.getTitle();
            if (oscTitle != null && !oscTitle.trim().isEmpty()) {
                return oscTitle.trim();
            }
            return customTitle != null ? customTitle : profile.displayName;
        }
    }

    public interface WindowListener {
        void onSessionsChanged(String windowId);
        void onTextChanged(SessionEntry entry);
        void onTitleChanged(SessionEntry entry);
        void onSessionFinished(SessionEntry entry);
        void onCopyTextToClipboard(SessionEntry entry, String text);
        void onPasteTextFromClipboard(SessionEntry entry);
        void onBell(SessionEntry entry);
        void onColorsChanged(SessionEntry entry);
        void onCursorStateChanged(SessionEntry entry, boolean state);
    }

    public class LocalBinder extends Binder {
        public TerminalService getService() {
            return TerminalService.this;
        }
    }

    private final IBinder binder = new LocalBinder();
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    private final Map<String, List<SessionEntry>> windowSessions = new LinkedHashMap<>();
    private final Map<String, String> activeSessionByWindow = new HashMap<>();
    private final Map<TerminalSession, SessionEntry> entryByTerminalSession = new HashMap<>();
    private final Map<String, WindowListener> listeners = new HashMap<>();
    private final java.util.Set<String> handledDropSessionIds = new java.util.HashSet<>();
    private boolean foregroundStarted = false;

    @Override
    public void onCreate() {
        super.onCreate();
        createNotificationChannel();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        ensureForeground();
        return START_NOT_STICKY;
    }

    @Nullable
    @Override
    public IBinder onBind(Intent intent) {
        return binder;
    }

    @Override
    public void onDestroy() {
        for (List<SessionEntry> list : windowSessions.values()) {
            for (SessionEntry entry : list) {
                entry.session.finishIfRunning();
            }
        }
        windowSessions.clear();
        activeSessionByWindow.clear();
        entryByTerminalSession.clear();
        listeners.clear();
        super.onDestroy();
    }

    public void registerWindowListener(String windowId, WindowListener listener) {
        listeners.put(windowId, listener);
    }

    public void unregisterWindowListener(String windowId, WindowListener listener) {
        WindowListener current = listeners.get(windowId);
        if (current == listener) {
            listeners.remove(windowId);
        }
    }

    public List<SessionEntry> getSessions(String windowId) {
        List<SessionEntry> list = windowSessions.get(windowId);
        if (list == null) {
            return Collections.emptyList();
        }
        return new ArrayList<>(list);
    }

    public int getTotalSessionCount() {
        int count = 0;
        for (List<SessionEntry> list : windowSessions.values()) {
            count += list.size();
        }
        return count;
    }

    @Nullable
    public SessionEntry getActiveSession(String windowId) {
        List<SessionEntry> list = windowSessions.get(windowId);
        if (list == null || list.isEmpty()) {
            return null;
        }
        String activeId = activeSessionByWindow.get(windowId);
        if (activeId != null) {
            for (SessionEntry entry : list) {
                if (entry.id.equals(activeId)) {
                    return entry;
                }
            }
        }
        SessionEntry fallback = list.get(0);
        activeSessionByWindow.put(windowId, fallback.id);
        return fallback;
    }

    public void setActiveSession(String windowId, String sessionId) {
        List<SessionEntry> list = windowSessions.get(windowId);
        if (list == null) return;
        for (SessionEntry entry : list) {
            if (entry.id.equals(sessionId)) {
                activeSessionByWindow.put(windowId, sessionId);
                notifySessionsChanged(windowId);
                return;
            }
        }
    }

    public SessionEntry createSession(String windowId, ShellProfile profile) {
        return createSessionAt(windowId, profile, null);
    }

    public SessionEntry createSessionAt(String windowId, ShellProfile profile, @Nullable String startDir) {
        String fallbackCwd = getFilesDir().getAbsolutePath();
        ShellProfile.LaunchSpec spec = profile.buildLaunchSpec(fallbackCwd, startDir);
        String title = profile.displayName;
        if (startDir != null && !startDir.trim().isEmpty()) {
            String clean = FolderPickerDialog.normalizePath(startDir);
            int slash = clean.lastIndexOf('/');
            String base = (slash >= 0 && slash < clean.length() - 1) ? clean.substring(slash + 1) : clean;
            if (!base.isEmpty()) {
                title = profile.displayName + " - " + base;
            }
        }
        return createSessionFromSpec(windowId, title, profile, spec);
    }

    public void markTabDropHandled(String sessionId) {
        if (sessionId != null) {
            handledDropSessionIds.add(sessionId);
        }
    }

    public boolean consumeTabDropHandled(String sessionId) {
        if (sessionId == null) return false;
        return handledDropSessionIds.remove(sessionId);
    }

    public SessionEntry createCustomSession(
            String windowId,
            String customTitle,
            ShellProfile iconProfile,
            String script,
            boolean useRoot
    ) {
        String fallbackCwd = getFilesDir().getAbsolutePath();
        ShellProfile.LaunchSpec spec = ShellProfile.buildCustomCommandSpec(fallbackCwd, script, useRoot);
        return createSessionFromSpec(windowId, customTitle, iconProfile, spec);
    }

    private SessionEntry createSessionFromSpec(
            String windowId,
            String title,
            ShellProfile profile,
            ShellProfile.LaunchSpec spec
    ) {
        ensureForeground();

        TerminalSessionClient proxyClient = new TerminalSessionClient() {
            @Override
            public void onTextChanged(@NonNull TerminalSession changedSession) {
                SessionEntry entry = entryByTerminalSession.get(changedSession);
                if (entry == null) return;
                WindowListener l = listeners.get(entry.windowId);
                if (l != null) {
                    l.onTextChanged(entry);
                }
            }

            @Override
            public void onTitleChanged(@NonNull TerminalSession changedSession) {
                SessionEntry entry = entryByTerminalSession.get(changedSession);
                if (entry == null) return;
                WindowListener l = listeners.get(entry.windowId);
                if (l != null) {
                    l.onTitleChanged(entry);
                }
            }

            @Override
            public void onSessionFinished(@NonNull TerminalSession finishedSession) {
                SessionEntry entry = entryByTerminalSession.get(finishedSession);
                if (entry == null) return;
                entry.finished = true;
                WindowListener l = listeners.get(entry.windowId);
                if (l != null) {
                    l.onSessionFinished(entry);
                }
            }

            @Override
            public void onCopyTextToClipboard(@NonNull TerminalSession session, String text) {
                SessionEntry entry = entryByTerminalSession.get(session);
                if (entry == null) return;
                WindowListener l = listeners.get(entry.windowId);
                if (l != null) {
                    l.onCopyTextToClipboard(entry, text);
                }
            }

            @Override
            public void onPasteTextFromClipboard(@Nullable TerminalSession session) {
                if (session == null) return;
                SessionEntry entry = entryByTerminalSession.get(session);
                if (entry == null) return;
                WindowListener l = listeners.get(entry.windowId);
                if (l != null) {
                    l.onPasteTextFromClipboard(entry);
                }
            }

            @Override
            public void onBell(@NonNull TerminalSession session) {
                SessionEntry entry = entryByTerminalSession.get(session);
                if (entry == null) return;
                WindowListener l = listeners.get(entry.windowId);
                if (l != null) {
                    l.onBell(entry);
                }
            }

            @Override
            public void onColorsChanged(@NonNull TerminalSession session) {
                SessionEntry entry = entryByTerminalSession.get(session);
                if (entry == null) return;
                WindowListener l = listeners.get(entry.windowId);
                if (l != null) {
                    l.onColorsChanged(entry);
                }
            }

            @Override
            public void onTerminalCursorStateChange(boolean state) {
                for (WindowListener l : listeners.values()) {
                    l.onCursorStateChanged(null, state);
                }
            }

            @Override
            public Integer getTerminalCursorStyle() {
                return TerminalEmulator.TERMINAL_CURSOR_STYLE_BAR;
            }

            @Override
            public void logError(String tag, String message) {
                Log.e(tag != null ? tag : TAG, message != null ? message : "");
            }

            @Override
            public void logWarn(String tag, String message) {
                Log.w(tag != null ? tag : TAG, message != null ? message : "");
            }

            @Override
            public void logInfo(String tag, String message) {
                Log.i(tag != null ? tag : TAG, message != null ? message : "");
            }

            @Override
            public void logDebug(String tag, String message) {
                Log.d(tag != null ? tag : TAG, message != null ? message : "");
            }

            @Override
            public void logVerbose(String tag, String message) {
                Log.v(tag != null ? tag : TAG, message != null ? message : "");
            }

            @Override
            public void logStackTraceWithMessage(String tag, String message, Exception e) {
                Log.e(tag != null ? tag : TAG, message != null ? message : "", e);
            }

            @Override
            public void logStackTrace(String tag, Exception e) {
                Log.e(tag != null ? tag : TAG, "Exception", e);
            }
        };

        TerminalSession session = new TerminalSession(
                spec.executablePath,
                spec.cwd,
                spec.args,
                spec.env,
                TRANSCRIPT_ROWS,
                proxyClient
        );

        String sessionId = UUID.randomUUID().toString();
        SessionEntry entry = new SessionEntry(sessionId, windowId, profile, session);
        if (title != null && !title.isEmpty()) {
            entry.customTitle = title;
        }
        entryByTerminalSession.put(session, entry);

        List<SessionEntry> list = windowSessions.computeIfAbsent(windowId, k -> new ArrayList<>());
        list.add(entry);
        activeSessionByWindow.put(windowId, sessionId);

        updateNotification();
        notifySessionsChanged(windowId);
        return entry;
    }

    public boolean closeSession(String windowId, String sessionId) {
        List<SessionEntry> list = windowSessions.get(windowId);
        if (list == null) return false;
        int removeIndex = -1;
        SessionEntry target = null;
        for (int i = 0; i < list.size(); i++) {
            if (list.get(i).id.equals(sessionId)) {
                removeIndex = i;
                target = list.get(i);
                break;
            }
        }
        if (target == null) return false;

        list.remove(removeIndex);
        entryByTerminalSession.remove(target.session);
        target.session.finishIfRunning();

        if (list.isEmpty()) {
            windowSessions.remove(windowId);
            activeSessionByWindow.remove(windowId);
        } else {
            String currentActive = activeSessionByWindow.get(windowId);
            if (sessionId.equals(currentActive)) {
                int nextIdx = Math.min(removeIndex, list.size() - 1);
                activeSessionByWindow.put(windowId, list.get(nextIdx).id);
            }
        }

        updateNotification();
        notifySessionsChanged(windowId);
        return list.isEmpty();
    }

    public boolean hasSession(String windowId, String sessionId) {
        List<SessionEntry> list = windowSessions.get(windowId);
        if (list == null) return false;
        for (SessionEntry entry : list) {
            if (entry.id.equals(sessionId)) return true;
        }
        return false;
    }

    public boolean reorderSession(String windowId, String sessionId, int targetIndex) {
        List<SessionEntry> list = windowSessions.get(windowId);
        if (list == null || list.size() <= 1) return false;
        int fromIdx = -1;
        SessionEntry target = null;
        for (int i = 0; i < list.size(); i++) {
            if (list.get(i).id.equals(sessionId)) {
                fromIdx = i;
                target = list.get(i);
                break;
            }
        }
        if (target == null) return false;
        int clamped = Math.max(0, Math.min(targetIndex, list.size() - 1));
        if (fromIdx == clamped) return false;
        list.remove(fromIdx);
        list.add(clamped, target);
        activeSessionByWindow.put(windowId, sessionId);
        notifySessionsChanged(windowId);
        return true;
    }

    public boolean moveSessionToWindow(String fromWindowId, String sessionId, String toWindowId) {
        return moveSessionToWindowAtIndex(fromWindowId, sessionId, toWindowId, Integer.MAX_VALUE);
    }

    public boolean moveSessionToWindowAtIndex(String fromWindowId, String sessionId, String toWindowId, int insertIndex) {
        if (fromWindowId == null || toWindowId == null || sessionId == null) return false;
        if (fromWindowId.equals(toWindowId)) {
            return reorderSession(fromWindowId, sessionId, insertIndex);
        }
        List<SessionEntry> fromList = windowSessions.get(fromWindowId);
        if (fromList == null) return false;
        int idx = -1;
        SessionEntry target = null;
        for (int i = 0; i < fromList.size(); i++) {
            if (fromList.get(i).id.equals(sessionId)) {
                idx = i;
                target = fromList.get(i);
                break;
            }
        }
        if (target == null) return false;

        fromList.remove(idx);
        if (fromList.isEmpty()) {
            windowSessions.remove(fromWindowId);
            activeSessionByWindow.remove(fromWindowId);
        } else if (sessionId.equals(activeSessionByWindow.get(fromWindowId))) {
            activeSessionByWindow.put(fromWindowId, fromList.get(Math.min(idx, fromList.size() - 1)).id);
        }

        target.windowId = toWindowId;
        List<SessionEntry> toList = windowSessions.computeIfAbsent(toWindowId, k -> new ArrayList<>());
        int clamped = Math.max(0, Math.min(insertIndex, toList.size()));
        toList.add(clamped, target);
        activeSessionByWindow.put(toWindowId, target.id);

        notifySessionsChanged(fromWindowId);
        notifySessionsChanged(toWindowId);
        return true;
    }

    private void notifySessionsChanged(String windowId) {
        mainHandler.post(() -> {
            WindowListener l = listeners.get(windowId);
            if (l != null) {
                l.onSessionsChanged(windowId);
            }
        });
    }

    private void createNotificationChannel() {
        NotificationChannel channel = new NotificationChannel(
                CHANNEL_ID,
                getString(R.string.notif_channel_name),
                NotificationManager.IMPORTANCE_LOW
        );
        channel.setShowBadge(false);
        channel.setSound(null, null);
        NotificationManager nm = getSystemService(NotificationManager.class);
        if (nm != null) {
            nm.createNotificationChannel(channel);
        }
    }

    private void ensureForeground() {
        if (foregroundStarted) {
            updateNotification();
            return;
        }
        Notification notif = buildNotification();
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                startForeground(NOTIFICATION_ID, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
            } else {
                startForeground(NOTIFICATION_ID, notif);
            }
            foregroundStarted = true;
        } catch (Exception e) {
            Log.w(TAG, "Unable to start foreground service", e);
        }
    }

    private void updateNotification() {
        int total = getTotalSessionCount();
        if (total == 0) {
            if (foregroundStarted) {
                stopForeground(STOP_FOREGROUND_REMOVE);
                foregroundStarted = false;
            }
            stopSelf();
            return;
        }
        NotificationManager nm = getSystemService(NotificationManager.class);
        if (nm != null && foregroundStarted) {
            nm.notify(NOTIFICATION_ID, buildNotification());
        }
    }

    private Notification buildNotification() {
        Intent launchIntent = new Intent(this, TerminalActivity.class);
        launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        PendingIntent pi = PendingIntent.getActivity(
                this,
                0,
                launchIntent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
        );
        int count = Math.max(1, getTotalSessionCount());
        return new NotificationCompat.Builder(this, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_profile_shell)
                .setContentTitle(getString(R.string.notif_title))
                .setContentText(getString(R.string.notif_text, count))
                .setOngoing(true)
                .setSilent(true)
                .setContentIntent(pi)
                .build();
    }
}
