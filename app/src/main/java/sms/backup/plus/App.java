// Modified for SMS Backup+ Private 1, including selected upstream Android compatibility fixes. See CHANGELOG.md.
// Private build derived from SMS Backup+ 1.6.0-BETA9. Apache 2.0.
package sms.backup.plus;
import android.app.Application;
import android.content.Context;
import com.fsck.k9.mail.K9MailLib;
public class App extends Application implements androidx.work.Configuration.Provider {
    // Manual transfers use their existing 0x535036/7 identifiers. Keep the
    // automatic scheduler in a disjoint range without replacing old work.
    @Override public androidx.work.Configuration getWorkManagerConfiguration(){
        return new androidx.work.Configuration.Builder().setJobSchedulerJobIdRange(0,999999).build();
    }
    public static final boolean LOCAL_LOGV = false;
    public static final String TAG = "SMSBackup+";
    public static int getVersionCode(Context context) { return BuildConfig.VERSION_CODE; }
    @Override public void onCreate() {
        super.onCreate();
        K9MailLib.setDebugStatus(new K9MailLib.DebugStatus() {
            public boolean enabled(){return false;}
            public boolean debugSensitive(){return false;}
        });
        sms.backup.plus.service.StartupCleanup.removeStagedMessages(getCacheDir());
        sms.backup.plus.service.StartupCleanup.removeRetiredListings(this);
    }
}
