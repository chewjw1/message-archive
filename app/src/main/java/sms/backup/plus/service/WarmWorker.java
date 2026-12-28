// SMS Backup+ Private 3.19. Apache-2.0.
package sms.backup.plus.service;

import android.content.*;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.graphics.Bitmap;
import android.net.*;
import android.os.BatteryManager;
import android.os.SystemClock;
import androidx.annotation.NonNull;
import androidx.work.*;
import java.util.*;
import java.util.concurrent.TimeUnit;

/** Optional preview maintenance. Only reads the published catalog. No mailbox
 * refresh, message bodies outside photo parts, user text or upload checkpoints. */
public final class WarmWorker extends Worker {
    static final String ON="warm.previews.319",POSITION=ON+".next";
    static final int PAGE=96;
    private volatile LetterReader network;
    public WarmWorker(@NonNull Context c,@NonNull WorkerParameters p){super(c,p);}
    static boolean enabled(SharedPreferences p,String scope){
        int m=p.getInt("browse.photo.network",2);
        return scope!=null&&!scope.isEmpty()&&scope.equals(GroupWorker.session(p))&&
                p.getBoolean(ON,false)&&(m==0||m==1);
    }
    static PeriodicWorkRequest request(String scope){
        Constraints constraints=new Constraints.Builder().setRequiredNetworkType(NetworkType.UNMETERED)
            .setRequiresCharging(true).setRequiresStorageNotLow(true).build();
        return new PeriodicWorkRequest.Builder(WarmWorker.class,6,TimeUnit.HOURS)
            .setConstraints(constraints).setInputData(new Data.Builder().putString("scope",scope).build())
            .addTag(ON).build();
    }
    static void schedule(Context c){
        SharedPreferences p=Vault.prefs(c);String scope=GroupWorker.session(p);
        if(!enabled(p,scope))return;
        try{WorkManager.getInstance(c).enqueueUniquePeriodicWork(ON+"."+scope,ExistingPeriodicWorkPolicy.KEEP,request(scope));}
        catch(IllegalStateException ignored){/* Retry on next open. */}
    }
    static void cancel(Context c){
        try{WorkManager.getInstance(c).cancelAllWorkByTag(ON);}catch(IllegalStateException ignored){}
    }
    @Override public void onStopped(){
        LetterReader r=network;if(r!=null)r.close();super.onStopped();
    }
    static boolean allowed(NetworkCapabilities nc,boolean charging){
        return charging&&nc!=null&&nc.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)&&
            nc.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)&&
            nc.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED);
    }
    private static boolean online(Context c,Network n){
        return n!=null&&allowed(c.getSystemService(ConnectivityManager.class).getNetworkCapabilities(n),
            c.getSystemService(BatteryManager.class).isCharging());
    }
    static final class Page {
        final List<Threads.Item> rows=new ArrayList<>();
        String next="";
        final Map<String,String> positions=new HashMap<>();
    }
    static Page candidates(Catalog c,String bookmark){
        long g=c.number("active"),published=c.number("date");
        Page out=new Page();if(g<=0)return out;
        String prefix=g+"/"+published+"/";
        long ms=Long.MAX_VALUE,r=Long.MAX_VALUE;
        if(bookmark.startsWith(prefix)){
            String[] pair=bookmark.substring(prefix.length()).split("/");
            if(pair.length==2)try{long m=Long.parseLong(pair[0]);r=Long.parseLong(pair[1]);ms=m;}
            catch(NumberFormatException invalid){r=Long.MAX_VALUE;}
        }
        int count=0;
        try(Cursor q=c.db().rawQuery("SELECT r,id,t,addr,detail,k,ms FROM source INDEXED BY by_time "+
            "WHERE g=? AND ms<=? AND (ms<? OR r<?) AND src=0 AND t='MMS' ORDER BY ms DESC,r DESC LIMIT "+PAGE,
            Catalog.args(g,ms,ms,r))){
            while(q.moveToNext()){
                count++;r=q.getLong(0);ms=q.getLong(6);
                Threads.Item item=new Threads.Item();item.id=q.getString(1);item.kind=q.getString(2);
                item.address=c.fields.get("addr",q.getString(3));item.detail=q.getString(4);
                item.key=q.getString(5);item.ms=ms;out.rows.add(item);
                out.positions.put(item.id,prefix+ms+"/"+r);
            }
        }
        if(count==PAGE)out.next=prefix+ms+"/"+r;
        // Reuse media classifications when available. Never build or migrate
        // a conversation database for a speculative download.
        if(!out.rows.isEmpty()&&History.file(c).isFile()){
            try(SQLiteDatabase db=SQLiteDatabase.openDatabase(History.file(c).getPath(),null,
                    SQLiteDatabase.OPEN_READONLY,bad->{throw new IllegalStateException();})){
                for(Iterator<Threads.Item> it=out.rows.iterator();it.hasNext();){
                    Threads.Item item=it.next();
                    try(Cursor q=db.rawQuery("SELECT bits FROM parts WHERE id=?",new String[]{item.id})){
                        if(q.moveToFirst()&&(q.getInt(0)&History.PHOTO)==0)it.remove();
                    }
                }
            }catch(RuntimeException ignored){/* A missing classification can be resolved on demand. */}
        }
        return out;
    }
    interface Source {Bitmap photo(Threads.Item row,LocalScreen.PhotoBatch budget)throws Exception;}
    static String populate(List<Threads.Item> rows,PreviewCache cache,Mailbox.Guard guard,LetterReader reader,Source source)throws Exception{
        LocalScreen.PhotoBatch budget=new LocalScreen.PhotoBatch();
        List<Threads.Item> missing=new ArrayList<>();
        for(Threads.Item row:rows){
            guard.check();
            if(cache.get(row.id,History.PHOTO)==null)missing.add(row);
        }
        int failures=0;
        for(int i=0;i<missing.size();i++){
            guard.check();
            if(!budget.available())return missing.get(i-1).id;
            Threads.Item row=missing.get(i);
            reader.hint(missing.subList(i+1,Math.min(missing.size(),i+8)));
            Bitmap frame;
            try{frame=source.photo(row,budget);}
            catch(Match.Stop stopped){throw stopped;}
            catch(MailPart.Absent textOnly){continue;}
            catch(Exception unavailable){if(++failures>=3)throw unavailable;continue;}
            guard.check();
            if(frame!=null)cache.put(row.id,History.PHOTO,frame);
        }
        return null;
    }
    @NonNull @Override public Result doWork(){
        Context c=getApplicationContext();SharedPreferences p=Vault.prefs(c);
        String scope=getInputData().getString("scope");
        if(!enabled(p,scope))return Result.success();
        String email=p.getString("account","");
        if(!c.getDatabasePath("coverage39-"+Match.sha(email)+".db").isFile())return Result.success();
        long start=SystemClock.elapsedRealtime();
        Network n=getNetwork();if(n==null)n=c.getSystemService(ConnectivityManager.class).getActiveNetwork();
        final Network wifi=n;
        try(Catalog catalog=new Catalog(c,email);LetterReader reader=new LetterReader(c,email)){
            network=reader;
            if(!online(c,wifi))return Result.success();
            PreviewCache cache=new PreviewCache(c,email);
            long gen=catalog.number("active"),date=catalog.number("date");
            Mailbox.Guard guard=()->{
                if(isStopped()||Thread.currentThread().isInterrupted()||!cache.current()||!enabled(p,scope)||
                    GroupWorker.busy(p)||GroupWorker.REPAIRING.get()||!online(c,wifi)||
                    SystemClock.elapsedRealtime()-start>4*60_000L||
                    gen!=catalog.number("active")||date!=catalog.number("date"))throw new Match.Stop("Previews paused.");
            };
            guard.check();reader.bind(wifi,guard);
            Page page=candidates(catalog,p.getString(POSITION,""));
            String through=populate(page.rows,cache,guard,reader,(item,b)->b.read(reader,item));
            synchronized(PreviewCache.class){
                guard.check();p.edit().putString(POSITION,through==null?page.next:page.positions.get(through)).apply();
            }
        }catch(Exception ignored){/* Retain position for the next eligible window. */}
        finally{network=null;}
        return Result.success();
    }
}
