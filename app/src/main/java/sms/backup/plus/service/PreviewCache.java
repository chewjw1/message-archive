// SMS Backup+ Private 3.14, Apache-2.0.
package sms.backup.plus.service;

import android.app.AlertDialog;
import android.content.*;
import android.graphics.*;
import android.net.ConnectivityManager;
import android.security.keystore.*;
import android.view.View;
import android.widget.CheckBox;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.ScrollView;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.KeyStore;
import java.util.*;
import java.util.concurrent.Executor;
import javax.crypto.*;
import javax.crypto.spec.GCMParameterSpec;

/** First display frames only. The OS can reclaim the encrypted cache at any time. */
final class PreviewCache {
    static final int MAX_FILES=8192,MAX_ENTRY=384*1024;
    static final long MAX_BYTES=256L*1024*1024;
    private final File dir;
    private final String alias,email;
    private final Context app;
    private final long epoch;
    private static volatile long cleared;
    long generation(){return epoch;}
    boolean current(){return epoch==cleared;}
    private SecretKey key;
    private static final String MODE="browse.photo.network";
    PreviewCache(Context c,String account){this(c,account,null);}
    PreviewCache(Context c,String account,SecretKey testKey){
        app=c.getApplicationContext();email=account;
        alias="thumb.314."+Match.sha(email);
        dir=new File(app.getCacheDir(),alias);key=testKey;
        epoch=cleared;
    }
    private boolean valid(){
        return epoch==cleared&&!email.isEmpty()&&email.equals(Vault.prefs(app).getString("account",""))&&Vault.prefs(app).contains("sealed");
    }
    boolean enabled(){
        int mode=Vault.prefs(app).getInt(MODE,2);
        return valid()&&(mode==0||mode==1);
    }
    static boolean automatic(Context c){
        int mode=Vault.prefs(c).getInt(MODE,2);
        if(mode==0)return true;
        if(mode!=1)return false;
        try{return !c.getSystemService(ConnectivityManager.class).isActiveNetworkMetered();}
        catch(Exception e){return false;}
    }
    private static boolean sameLogin(SharedPreferences prefs,String account,String login){
        return account.equals(prefs.getString("account",""))&&login.equals(Backfill.login(prefs));
    }
    static void options(ArchiveActivity activity,Executor reader){
        SharedPreferences prefs=Vault.prefs(activity);
        String account=prefs.getString("account",""),login=Backfill.login(prefs);
        boolean connected=!account.isEmpty()&&prefs.contains("sealed");
        boolean saved=connected&&SavedText.enabled(prefs,account);
        ArchiveUi ui=new ArchiveUi(activity);
        ScrollView scroll=new ScrollView(activity);
        LinearLayout box=ui.box(null,false);
        ui.pad(box,20,8,20,12);
        scroll.addView(box);

        CheckBox texts=new CheckBox(activity);
        texts.setText(sms.backup.plus.R.string.save_viewed_texts);
        texts.setMinHeight(ui.dp(48));
        texts.setEnabled(connected);
        texts.setChecked(saved);
        box.addView(texts,new LinearLayout.LayoutParams(-1,-2));
        ui.text(box,connected?
            "Keep up to 2,000 recently opened short texts encrypted on this phone. Turning this off clears the copies.":
            "Connect Gmail to save texts on this phone.",14,ui.soft,420);
        ui.space(box,16);
        ui.line(box);
        ui.section(box,"Photo previews");

        RadioGroup group=new RadioGroup(activity);
        box.addView(group,new LinearLayout.LayoutParams(-1,-2));
        for(String mode:new String[]{"Automatic","Unmetered only","Tap to load"}){
            RadioButton button=new RadioButton(activity);
            button.setText(mode);
            button.setId(View.generateViewId());
            button.setMinHeight(ui.dp(48));
            group.addView(button,new RadioGroup.LayoutParams(-1,-2));
        }
        int previous=prefs.getInt(MODE,2);
        if(previous!=0&&previous!=1)previous=2;
        group.check(group.getChildAt(previous).getId());
        CheckBox warm=new CheckBox(activity);
        warm.setText(sms.backup.plus.R.string.prepare_photo_previews);
        warm.setMinHeight(ui.dp(48));
        warm.setEnabled(connected&&previous!=2);
        warm.setChecked(warm.isEnabled()&&prefs.getBoolean(WarmWorker.ON,false));
        box.addView(warm,new LinearLayout.LayoutParams(-1,-2));
        group.setOnCheckedChangeListener((choices,id)->{
            warm.setEnabled(connected&&id!=choices.getChildAt(2).getId());
            if(!warm.isEnabled())warm.setChecked(false);
        });
        if(connected)ui.button(box,"Clear photo previews",false,()->{
            if(sameLogin(prefs,account,login))activity.clearPhotos(account);
        });

        new AlertDialog.Builder(activity).setTitle("Offline access & photos").setView(scroll)
            .setNegativeButton("Cancel",null).setPositiveButton("Done",(dialog,which)->{
                int mode=group.indexOfChild(group.findViewById(group.getCheckedRadioButtonId()));
                if(mode<0||!sameLogin(prefs,account,login))return;
                boolean on=connected&&mode!=2&&warm.isChecked();
                prefs.edit().putInt(MODE,mode).putBoolean(WarmWorker.ON,on).apply();
                if(on)WarmWorker.schedule(activity);else WarmWorker.cancel(activity);
                if(!connected||texts.isChecked()==saved)return;
                Runnable change=()->reader.execute(()->updateTexts(activity,account,login,!saved));
                if(!saved)change.run();
                else new AlertDialog.Builder(activity).setTitle("Clear saved texts?")
                    .setMessage("Delete the offline text copies on this phone and stop saving new ones. Gmail and backup records stay in place.")
                    .setNegativeButton("Keep texts",null)
                    .setPositiveButton("Clear and turn off",(d,i)->change.run()).show();
            }).show();
    }

    // Recheck before opening the account's database and after the background queue delay.
    private static void updateTexts(ArchiveActivity activity,String account,String login,boolean enable){
        Context app=activity.getApplicationContext();
        SharedPreferences prefs=Vault.prefs(app);
        if(!prefs.contains("sealed")||!sameLogin(prefs,account,login))return;
        boolean changed=false;
        try(Catalog catalog=new Catalog(app,account);History history=new History(catalog)){
            if(!sameLogin(prefs,account,login))return;
            SavedText texts=new SavedText(history);
            if(enable)texts.enable();else texts.erase();
            changed=texts.enabled()==enable;
        }catch(Exception unavailable){/* Report the failure without exposing private details. */}
        String message=changed?(enable?"Offline texts enabled.":"Saved texts cleared."):
            "Couldn’t change offline texts. Try again.";
        activity.runOnUiThread(()->{
            if(!activity.isFinishing()&&!activity.isDestroyed()&&sameLogin(prefs,account,login))
                Privacy315.notice(activity,message);
        });
    }
    private SecretKey key(boolean create)throws Exception{
        if(key==null){
            KeyStore keys=Vault.store();
            key=(SecretKey)keys.getKey(alias,null);
            if(key==null&&create){
                KeyGenerator gen=KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES,"AndroidKeyStore");
                gen.init(new KeyGenParameterSpec.Builder(alias,KeyProperties.PURPOSE_ENCRYPT|KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(256).build());key=gen.generateKey();
            }
        }
        if(key==null)throw new IOException();
        return key;
    }
    private byte[] data(String id,int kind){return (alias+"/"+id+"/"+kind).getBytes(StandardCharsets.UTF_8);}
    File entry(String id,int kind){return new File(dir,Match.sha(id+"/"+kind)+".thumb");}
    Bitmap get(String id,int kind){
        synchronized(PreviewCache.class){
            if(!valid())return null;
            File f=entry(id,kind);
            try{
                if(!f.isFile()||f.length()<28||f.length()>MAX_ENTRY)return null;
                byte[] buffer=Files.readAllBytes(f.toPath());
                Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding");
                cipher.init(Cipher.DECRYPT_MODE,key(false),new GCMParameterSpec(128,buffer,0,12));
                cipher.updateAAD(data(id,kind));
                byte[] jpeg=cipher.doFinal(buffer,12,buffer.length-12);
                Bitmap result=BitmapFactory.decodeByteArray(jpeg,0,jpeg.length);
                if(result!=null)f.setLastModified(System.currentTimeMillis());
                return result;
            }catch(Exception bad){return null;}
        }
    }
    void put(String id,int kind,Bitmap image){
        if(image==null||image.getWidth()>400||image.getHeight()>400)return;
        try{
            ByteArrayOutputStream bytes=new ByteArrayOutputStream();
            if(!image.compress(Bitmap.CompressFormat.JPEG,82,bytes)||bytes.size()+28>MAX_ENTRY)return;
            synchronized(PreviewCache.class){
                if(!valid()||!dir.isDirectory()&&!dir.mkdirs())return;
                Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding");
                cipher.init(Cipher.ENCRYPT_MODE,key(true));cipher.updateAAD(data(id,kind));
                if(cipher.getIV().length!=12)return;
                byte[] sealed=cipher.doFinal(bytes.toByteArray());
                File tmp=new File(dir,"pending");
                try{
                    try(FileOutputStream stream=new FileOutputStream(tmp)){stream.write(cipher.getIV());stream.write(sealed);}
                    if(tmp.renameTo(entry(id,kind)))written(dir,12+sealed.length);
                }finally{if(tmp.exists())tmp.delete();}
            }
        }catch(Exception ignored){ /* Browsing is still available without a writable cache. */ }
    }
    // All writes are serialized by the class lock. Reserve enough room for
    // each new file, counting replacements pessimistically. OS reclamation can
    // only cause an earlier recount. No file names or contents in this tally.
    private static File counted;
    private static int freeSlots;
    private static long freeBytes;
    private static void written(File dir,int size){
        if(dir.equals(counted)&&freeSlots>0&&freeBytes>=size){
            freeSlots--;freeBytes-=size;return;
        }
        trim(dir,MAX_FILES,MAX_BYTES);
    }
    static synchronized void trim(File dir,int count,long bytes){
        counted=null;
        File[] files=dir.listFiles();
        if(files==null)return;
        int n=files.length;long used=0;
        for(File f:files)used+=f.length();
        if(n>count||used>bytes){
            // Make a little room in one pass when expensive directory scans
            // would otherwise happen on every frame at the upper limit.
            int target=n>count?count-count/32:count;
            long limit=used>bytes?bytes-bytes/32:bytes;
            // Read each timestamp once instead of doing I/O in the comparator.
            Map<File,Long> times=new HashMap<>();
            for(File f:files)times.put(f,f.lastModified());
            Arrays.sort(files,Comparator.comparingLong(times::get));
            for(File f:files){
                if(n<=target&&used<=limit)break;
                long size=f.length();if(f.delete()){used-=size;n--;}
            }
        }
        if(count==MAX_FILES&&bytes==MAX_BYTES){
            counted=dir;freeSlots=count-n;freeBytes=bytes-used;
        }
    }
    // A crash before the atomic rename can leave one pending thumbnail.
    // Never touch another account, any database or a file outside this cache.
    static synchronized void maintain(Context c){
        try{
            String account=Vault.prefs(c).getString("account","");
            if(account.isEmpty())return;
            PreviewCache cache=new PreviewCache(c,account);
            if(!cache.valid()||!cache.dir.isDirectory()||Files.isSymbolicLink(cache.dir.toPath()))return;
            Files.deleteIfExists(new File(cache.dir,"pending").toPath());
            File[] broken=cache.dir.listFiles(f->f.isFile()&&f.getName().matches("[0-9a-f]{64}[.]thumb")
                &&(f.length()<28||f.length()>MAX_ENTRY));
            if(broken!=null)for(File f:broken)Files.deleteIfExists(f.toPath());
            trim(cache.dir,MAX_FILES,MAX_BYTES);
        }catch(Exception unavailable){/* Cache maintenance must not block backup. */}
    }
    static synchronized boolean clear(Context c,String account){
        if(account==null||account.isEmpty())return true;
        cleared++;counted=null;PreviewCache cache=new PreviewCache(c,account);
        SharedPreferences p=Vault.prefs(c);
        if(account.equals(p.getString("account","")))p.edit().remove(WarmWorker.POSITION).apply();
        File[] files=cache.dir.listFiles();
        if(files!=null)for(File f:files)f.delete();
        try{Vault.store().deleteEntry(cache.alias);}catch(Exception ignored){}
        return !cache.dir.exists()||cache.dir.delete();
    }
}
