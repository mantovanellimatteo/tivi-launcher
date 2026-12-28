package dev.luma.tv;

import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInstaller;
import android.os.Build;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;

/** Puts a downloaded Luma on the TV with Android's PackageInstaller. Android 12 and newer may install an app's update of
 *  itself without asking; older TVs show their own "Install" dialog. Needs "Install unknown apps" allowed for Luma once. */
final class Installer {
    private Installer() {}
    /** Android's own installer. userAsked: the owner pressed Update, so the TV may show its confirmation; otherwise
     *  (an automatic update) a TV that would ask is left alone and the update waits for the owner. */
    static void session(Context c, File apk, boolean userAsked) throws IOException {
        PackageInstaller pi = c.getPackageManager().getPackageInstaller();
        PackageInstaller.SessionParams params = new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
        params.setAppPackageName(c.getPackageName());
        params.setSize(apk.length());
        if (Build.VERSION.SDK_INT >= 31) params.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED);
        int id = pi.createSession(params);
        try (PackageInstaller.Session session = pi.openSession(id)) {
            try (InputStream in = new FileInputStream(apk); OutputStream out = session.openWrite("luma-tv.apk", 0, apk.length())) {
                byte[] buf = new byte[65536];
                for (int n; (n = in.read(buf)) > 0; ) out.write(buf, 0, n);
                session.fsync(out);
            }
            Intent result = new Intent(c, Result.class).putExtra("user", userAsked);
            int flags = PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= 31 ? PendingIntent.FLAG_MUTABLE : 0);
            session.commit(PendingIntent.getBroadcast(c, id, result, flags).getIntentSender());
        } catch (IOException | RuntimeException e) {
            try { pi.abandonSession(id); } catch (RuntimeException ignored) {}
            throw e;
        }
    }

    /** Whether the owner has allowed Luma to install apps (Install unknown apps). */
    static boolean allowed(Context c) { return c.getPackageManager().canRequestPackageInstalls(); }

    /** PackageInstaller's answer. Success usually never arrives: installing Luma ends this process first. */
    public static final class Result extends BroadcastReceiver {
        @Override public void onReceive(Context c, Intent intent) {
            Diag.init(c);
            int status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE);
            Updater updater = Updater.get(c);
            if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
                Intent confirm = intent.getParcelableExtra(Intent.EXTRA_INTENT);
                if (intent.getBooleanExtra("user", false) && confirm != null) {
                    confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    try { c.startActivity(confirm); updater.confirming(); return; } catch (RuntimeException ignored) {}
                }
                // An automatic update on a TV that wants to ask: no dialog over what the owner is watching.
                int id = intent.getIntExtra(PackageInstaller.EXTRA_SESSION_ID, -1);
                if (id >= 0) try { c.getPackageManager().getPackageInstaller().abandonSession(id); } catch (RuntimeException ignored) {}
                updater.needsConfirmation();
            } else if (status == PackageInstaller.STATUS_SUCCESS) {
                updater.installed();
            } else {
                updater.installFailed(status == PackageInstaller.STATUS_FAILURE_ABORTED, intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE));
            }
        }
    }
}
