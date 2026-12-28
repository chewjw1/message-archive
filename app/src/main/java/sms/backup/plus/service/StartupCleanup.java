// Private edition of SMS Backup+, Apache 2.0.
package sms.backup.plus.service;
import java.io.File;

/** Run once before the single-process app can start new transfers. */
public final class StartupCleanup {
    private StartupCleanup() {}
    /** Only this isolated 3.19 preference file held the retired listings. */
    public static void removeRetiredListings(android.content.Context context) {
        try { context.deleteSharedPreferences("talk319"); }
        catch (RuntimeException unavailable) { /* Retry next process start. */ }
    }
    public static void removeStagedMessages(File dir) {
        new File(dir,"append.tmp").delete();
        UploadPool.clean(dir);
    }
}
