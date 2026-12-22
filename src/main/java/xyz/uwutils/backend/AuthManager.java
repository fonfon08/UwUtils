package xyz.uwutils.backend;

/**
 * Offline session shim. UwUtils runs fully local: there is no login, no token,
 * and no backend. Every call site that used to gate on a session now sees an
 * always-signed-in account so the rest of the codebase compiles and runs
 * unchanged.
 */
public final class AuthManager {

    public static final class LoginResult {
        public final boolean ok;
        public final String message;

        LoginResult(boolean ok, String message) {
            this.ok = ok;
            this.message = message;
        }
    }

    private static final LoginResult OK = new LoginResult(true, "ok");

    private AuthManager() {
    }

    public static String consumeNotice() {
        return null;
    }

    public static void sessionRejected(String rejectedToken, String error) {
        // No backend session can be rejected.
    }

    public static boolean isLoggedIn() {
        return true;
    }

    public static boolean restorePending() {
        return false;
    }

    public static void restoreAsync() {
        // Nothing to restore.
    }

    public static String token() {
        return "local";
    }

    public static String username() {
        return "uwutils";
    }

    public static boolean tutorialSeen() {
        return true;
    }

    public static synchronized LoginResult register(String rawUsername, String password) {
        return OK;
    }

    public static synchronized LoginResult login(String rawUsername, String password) {
        return OK;
    }

    public static synchronized void logout() {
        // Nothing to log out of.
    }

    public static void markTutorialSeen() {
        // Tutorial is skipped offline.
    }
}
