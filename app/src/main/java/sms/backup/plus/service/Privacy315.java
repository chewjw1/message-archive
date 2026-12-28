// Private 3.15. Apache-2.0.
package sms.backup.plus.service;
import android.app.*;
import android.content.*;
import android.os.Build;
import android.view.WindowManager;
import android.widget.*;
import java.nio.charset.StandardCharsets;
import java.io.OutputStream;
import static android.Manifest.permission.*;

/** Only explicit choices can share a report or reset this app. */
final class Privacy315 {
    static final int REPORT=15315;
    private static final String[] OPTIONS={"trusted","blocked","phrases","self","aliases"};
    private static final String MODE="browse.photo.network";
    static String option(Context c,SharedPreferences p,String name){
        String raw=p.getString(name,"");
        if(!p.getBoolean("protected."+name,false))return raw;
        if(!raw.isEmpty()&&!SealedFields.protectedValue(raw))throw new IllegalStateException("Unreadable protected setting.");
        return new SealedFields(c,"local","rules").get(name,raw);
    }
    static SharedPreferences.Editor protect(Context c,SharedPreferences.Editor e,String name,String value){
        String box=new SealedFields(c,"local","rules").put(name,value);
        return e.putString(name,box).putBoolean("protected."+name,true);
    }
    static synchronized void migrateOptions(Context c){
        SharedPreferences p=MessageFilter.settings(c);
        SharedPreferences.Editor changes=p.edit();boolean any=false;
        for(String key:OPTIONS){
            String raw=p.getString(key,"");
            if(!p.getBoolean("protected."+key,false)&&!raw.isEmpty()){
                protect(c,changes,key,raw);any=true;
            }
        }
        if(any&&!changes.commit())throw new IllegalStateException("Unable to protect the saved settings.");
    }
    static boolean canDisconnect(Context c){
        return !Engine.running.get()&&!InventoryRun.busy()&&!Backfill.exists(Vault.prefs(c));
    }
    static boolean canClear(Context c){
        SharedPreferences p=Vault.prefs(c);
        return canDisconnect(c)&&p.getLong("auto",0)==0;
    }
    private static String permission(Context c,String perm){
        return c.checkSelfPermission(perm)==android.content.pm.PackageManager.PERMISSION_GRANTED?"Allowed":"Off";
    }
    static String report(Context c){
        SharedPreferences p=Vault.prefs(c);
        // Construct from a short allowlist. Never serialize settings, logs, errors or account identifiers.
        return "SMS Archive  "+sms.backup.plus.BuildConfig.VERSION_NAME+
            "\nAndroid API  "+Build.VERSION.SDK_INT+
            "\nSMS  "+permission(c,READ_SMS)+"\nContacts  "+permission(c,READ_CONTACTS)+
            "\nCall log  "+permission(c,READ_CALL_LOG)+
            "\nBackup running  "+Engine.running.get()+"\nQueue present  "+Backfill.exists(p)+
            "\nCoverage scan running  "+InventoryRun.busy()+
            "\nAutomatic backup enabled  "+(p.getLong("auto",0)>0)+"\n";
    }
    static void safe(AlertDialog d){ConversationActivity.secure(d);d.show();}
    static void diagnostics(ArchiveActivity a){
        String text=report(a);
        safe(new AlertDialog.Builder(a).setTitle("Review diagnostic report")
            .setMessage(text+"\nOnly the information above goes into the file.")
            .setNegativeButton("Close",null).setPositiveButton("Save report",(d,i)->{
                a.reviewedReport=text;
                try{a.startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT)
                    .addCategory(Intent.CATEGORY_OPENABLE).setType("text/plain")
                    .putExtra(Intent.EXTRA_TITLE,"backup-diagnostics.txt"),REPORT);}
                catch(RuntimeException e){a.reviewedReport=null;notice(a,"No file picker available.");}
            }).create());
    }
    static boolean write(Context c,Intent result,String report){
        if(report==null||result==null||result.getData()==null||!"content".equals(result.getData().getScheme()))return false;
        try(OutputStream stream=c.getContentResolver().openOutputStream(result.getData(),"wt")){
            if(stream==null)return false;
            stream.write(report.getBytes(StandardCharsets.UTF_8));return true;
        }catch(Exception e){return false;}
    }
    static void notice(Context c,String detail){Toast.makeText(c,detail,Toast.LENGTH_LONG).show();}
    static void clear(ArchiveActivity a){
        if(!canClear(a)){notice(a,"Finish backups and scans and switch off automatic backup first. Paused queues are protected.");return;}
        safe(new AlertDialog.Builder(a).setTitle("Delete all local data?")
            .setMessage("This clears every account on this installation, including the Gmail index, duplicate checks, history, filters, credentials and previews. You will need to scan Gmail again.\n\nMessages in Gmail and on your phone stay where they are.")
            .setNegativeButton("Cancel",null).setPositiveButton("Continue",(d,i)->{
                CheckBox check=new CheckBox(a);check.setText(sms.backup.plus.R.string.local_erase_understand);
                AlertDialog next=new AlertDialog.Builder(a).setTitle("Reset this installation?").setView(check)
                    .setNegativeButton("Cancel",null).setPositiveButton("Delete all local data",(x,n)->{
                        if(!check.isChecked()||!canClear(a)){notice(a,"Local data was kept.");return;}
                        try{if(!a.getSystemService(ActivityManager.class).clearApplicationUserData())notice(a,"Android could not reset the app.");}
                        catch(Exception e){notice(a,"Android could not reset the app.");}
                    }).create();
                safe(next);next.getButton(-1).setEnabled(false);
                check.setOnCheckedChangeListener((v,yes)->next.getButton(-1).setEnabled(yes));
            }).create());
    }
    static void mediaChoice(Activity a,Runnable refresh){
        SharedPreferences p=Vault.prefs(a);
        if(p.contains(MODE))return;
        safe(new AlertDialog.Builder(a).setTitle("Load photos as you browse?")
            .setMessage("Photo previews use data and stay in an encrypted cache on this phone, up to 256 MiB. Clear them in Settings. Videos play only when tapped.")
            .setPositiveButton("Automatic",(d,i)->{p.edit().putInt(MODE,0).apply();refresh.run();})
            .setNeutralButton("Unmetered only",(d,i)->{p.edit().putInt(MODE,1).apply();refresh.run();})
            .setNegativeButton("Tap to load",(d,i)->p.edit().putInt(MODE,2).apply()).create());
    }
}
