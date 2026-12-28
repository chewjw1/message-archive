// SMS Backup+ Private 3.9. Apache-2.0.
package sms.backup.plus.service;

import android.content.*;
import android.content.pm.PackageManager;
import android.database.sqlite.SQLiteException;
import android.os.SystemClock;
import com.sun.mail.imap.protocol.IMAPProtocol;
import java.util.*;
import static sms.backup.plus.service.InventoryWire.Folder;

/** Only an explicit, current size estimate can authorize an inventory. No
 * automatic workers, uploads, preview approvals or writer checkpoints here. */
final class InventoryRun {
    static final class Estimate {
        final String email,login;
        final long at=SystemClock.elapsedRealtime();
        final Folder[] folders;
        final boolean phone;
        Estimate(Context c,String email,String login,Folder[] folders){
            this.email=email;this.login=login;this.folders=folders;
            phone=allowed(c);
        }
        boolean same(SharedPreferences p){
            return !email.isEmpty()&&email.equals(p.getString("account",""))&&p.contains("sealed")&&login.equals(Backfill.login(p));
        }
    }
    private static final class Attempt {
        final Estimate size;
        final boolean compare;
        final String token=UUID.randomUUID().toString();
        final JobSockets sockets=new JobSockets();
        volatile boolean paused;
        boolean claimed;
        Attempt(Estimate size,boolean compare){this.size=size;this.compare=compare;}
    }
    private static volatile Estimate offer;
    private static volatile Attempt job;
    private static SharedPreferences reports(Context c){return c.getSharedPreferences("coverage_progress_39",Context.MODE_PRIVATE);}
    static void clearStatus(Context c,String email){reports(c).edit().remove(Match.sha(email)).apply();}
    static String status(Context c){
        SharedPreferences p=Vault.prefs(c);
        Attempt a=job;
        if(a!=null&&a.size.same(p))return Engine.status;
        return reports(c).getString(Match.sha(p.getString("account","")),"");
    }
    static boolean busy(){return job!=null;}
    static boolean blocked(Context c){return Engine.running.get()||busy()||Backfill.exists(Vault.prefs(c));}
    static boolean allowed(Context c){
        return c.checkSelfPermission(android.Manifest.permission.READ_SMS)==PackageManager.PERMISSION_GRANTED;
    }
    private static Match.Stop locked(){return new Match.Stop("Finish the current task first. Your place is saved.");}
    static void validate(Folder[] fs)throws Match.Stop{
        if(fs==null||fs.length!=3)throw GmailFolders.visibility();
        Set<String> names=new HashSet<>();
        for(Folder f:fs){
            if(f==null||f.name==null||f.name.isEmpty()||!names.add(f.name)||f.epoch<=0||f.epoch>0xffffffffL||
                    f.next<=f.count||f.next>0xffffffffL)throw GmailFolders.visibility();
            GmailFolders.checkLimit(f.count,fs[0].count);
        }
    }
    static String estimate(Context c)throws Exception{
        if(!Engine.running.compareAndSet(false,true))throw locked();
        Engine.status="Checking scan size…";Engine.stop=false;offer=null;
        try(JobSockets sockets=new JobSockets()){
            SharedPreferences p=Vault.prefs(c);
            String email=p.getString("account",""),login=Backfill.login(p);
            if(Backfill.exists(p)||email.isEmpty()||!p.contains("sealed"))throw locked();
            IMAPProtocol im=InventoryWire.connect(email,Vault.open(c,email),sockets);
            try(Catalog cat=new Catalog(c,email)){
                Folder[] fs=new InventoryWire(im).folders();validate(fs);
                Estimate estimate=new Estimate(c,email,login,fs);
                if(Engine.stop||Thread.currentThread().isInterrupted()||!estimate.same(p)||Backfill.exists(p))throw locked();
                long old=cat.number("active"),draft=cat.number("draft");
                InventoryScan scan=new InventoryScan(cat,()->{},s->{});
                long total=0,saved=0,full=0;
                boolean resume=draft!=0;
                for(int i=0;i<fs.length;i++){
                    total+=fs[i].count;
                    if(old==0||!scan.position(old,i).same(fs[i]))full+=fs[i].count;
                    InventoryScan.Position part=scan.position(draft,i);
                    resume&=part.fits(fs[i]);saved+=part.pos;
                }
                offer=estimate;
                String mode=total==0?"No mail found. Check the account before continuing.":full==0?"We’ll reuse saved results and check what changed.":String.format(Locale.US,
                    "Up to %,d email headers to read. This may take a while.",full);
                if(resume)mode=String.format(Locale.US,"%,d checked. Any phone comparison starts over.",saved);
                return String.format(Locale.US,"%,d emails to check\nAll Mail  %,d   ·   Spam  %,d   ·   Trash  %,d\n%s",total,
                    fs[0].count,fs[1].count,fs[2].count,mode);
            }finally{im.disconnect();}
        }finally{Engine.status="";Engine.running.set(false);}
    }
    static synchronized void start(Context c,boolean compare)throws Exception{
        Estimate e=offer;
        SharedPreferences p=Vault.prefs(c);
        if(e==null||SystemClock.elapsedRealtime()-e.at>5*60000L||!e.same(p)||compare&&(!e.phone||!allowed(c))||
            job!=null||Backfill.exists(p)||!Engine.running.compareAndSet(false,true))throw locked();
        offer=null;
        Attempt a=new Attempt(e,compare);job=a;Engine.stop=false;Engine.status="Checking Gmail…";
        try{
            if(!e.same(p)||Backfill.exists(p))throw locked();
            if(c.startForegroundService(new Intent(c,InventoryService.class).putExtra("token",a.token))==null)
                throw new Match.Stop("Android couldn’t start the scan.");
        }catch(Exception denied){finish(a.token);throw denied;}
    }
    static synchronized boolean claim(String token){
        if(job==null||job.claimed||!job.token.equals(token))return false;
        job.claimed=true;return true;
    }
    static void stop(){
        Attempt a=job;
        if(a!=null){a.paused=true;a.sockets.cancel();Engine.status="Pausing scan…";}
    }
    static synchronized void finish(String token){
        if(job==null||!job.token.equals(token))return;
        job.sockets.cancel();Engine.status="";job=null;Engine.running.set(false);
    }
    static void failed(Context c,String token){
        Attempt a=job;
        if(a!=null&&a.token.equals(token))reports(c).edit().putString(Match.sha(a.size.email),
            "Reopen the app to start the scan.").apply();
    }
    static void execute(Context c,String token,Mailbox.Progress out){
        Attempt a=job;
        if(a==null||!a.claimed||!a.token.equals(token))return;
        String email=a.size.email;
        SharedPreferences p=Vault.prefs(c);
        InventoryJoin.Guard guard=()->{
            if(a!=job||a.paused||Engine.stop||Thread.currentThread().isInterrupted())throw new Match.Stop("Scan paused.");
            if(!a.size.same(p)||Backfill.exists(p))throw locked();
        };
        Mailbox.Progress progress=msg->{guard.check();Engine.status=msg;out.say(msg);};
        String finalStatus;
        try(Catalog cat=new Catalog(c,email)){
            guard.check();
            InventoryScan scan=new InventoryScan(cat,guard,progress);
            IMAPProtocol im=InventoryWire.connect(email,Vault.open(c,email),a.sockets);
            try{
                InventoryWire wire=new InventoryWire(im);
                Folder[] fs=wire.folders();validate(fs);
                for(int i=0;i<3;i++){
                    Folder before=a.size.folders[i];
                    if(fs[i].epoch!=before.epoch||!fs[i].name.equals(before.name)||fs[i].count>before.count+512)
                        throw new Match.Stop("Your mailbox changed. Check the scan size again.");
                }
                scan.headers(wire,fs);
            }finally{im.disconnect();}
            boolean phone=scan.phone(a.compare&&allowed(c));
            scan.publish(phone);
            GroupWorker.schedule(c);
            finalStatus=phone?"Coverage updated.":"Gmail inventory ready. Phone comparison was skipped.";
        }catch(Exception e){
            if(a.paused||Engine.stop)finalStatus="Paused. Your progress is saved.";
            else if(e instanceof Match.Stop)finalStatus=e.getMessage();
            else if(e instanceof SQLiteException)finalStatus="Check phone storage, then resume. Your backup is safe.";
            else finalStatus="Check your connection and Gmail access, then resume.";
        }finally{a.sockets.close();}
        reports(c).edit().putString(Match.sha(email),finalStatus).apply();
        Engine.status=finalStatus;
    }
}
