// SMS Backup+ Private 2. Apache 2.0.
package sms.backup.plus.service;

import android.app.AppOpsManager;
import android.content.*;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.net.Uri;
import android.os.*;
import java.io.*;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;
import sms.backup.plus.Consts;
import sms.backup.plus.mail.DataType;

/** Local visibility audit. Never connects to IMAP, writes messages, or changes an app-op.
 * The restriction bit and the table are independent of the message transport.
 * Only explicit RCS labels are reported as such. */
final class RcsInspector {
    static final String OP="android:read_restricted_messages";
    static final int SAMPLE=12;
    static final String[] FLAGS={"is_rcs","is_rcs_message","rcs_message_id","rcs_msg_id","transport","transport_type","message_protocol","protocol"};
    static final String[] RESTRICTIONS={"restricted","is_restricted"};
    static final DateTimeFormatter DAY=DateTimeFormatter.ofPattern("MMM d, uuuu",Locale.US);
    static final DateTimeFormatter WHEN=DateTimeFormatter.ofPattern("MMM d, uuuu · h:mm a",Locale.US);
    static final DateTimeFormatter CLOCK=DateTimeFormatter.ofPattern("h:mm:ss a",Locale.US);
    static String format(long ms,DateTimeFormatter style){
        return style.format(Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()));
    }
    enum Access {
        ALLOWED("Allowed"), FOREGROUND("Foreground only"), DEFAULT("Default"),
        DENIED("Not allowed"), UNSUPPORTED("Unsupported"), UNKNOWN("Could not verify");
        final String label;
        Access(String label){this.label=label;}
    }
    static Access mode(int mode){
        switch(mode){
            case AppOpsManager.MODE_ALLOWED:return Access.ALLOWED;
            case AppOpsManager.MODE_DEFAULT:return Access.DEFAULT;
            case AppOpsManager.MODE_IGNORED:
            case AppOpsManager.MODE_ERRORED:return Access.DENIED;
            case AppOpsManager.MODE_FOREGROUND:return Access.FOREGROUND;
            default:return Access.UNKNOWN;
        }
    }
    static Access permission(Context c){
        try{
            return mode(c.getSystemService(AppOpsManager.class).checkOpNoThrow(OP,android.os.Process.myUid(),c.getPackageName()));
        }catch(IllegalArgumentException e){return Access.UNSUPPORTED;}
        catch(RuntimeException e){return Access.UNKNOWN;}
    }
    static boolean hasSms(Context c){
        return c.checkSelfPermission(android.Manifest.permission.READ_SMS)==PackageManager.PERMISSION_GRANTED;
    }
    interface Progress {void show(String message);}
    final Device device;
    final CancellationSignal signal;
    final Progress progress;
    RcsInspector(Context ctx,CancellationSignal signal,Progress progress){
        this.device=new Device(ctx,"");
        this.signal=signal;this.progress=progress;
    }
    static class Counts {
        int received,sent,tagged,restricted,flagRows,before,skipped;
        long first=Long.MAX_VALUE,last;
        String failure="";
        int total(){return received+sent;}
        boolean ok(){return failure.isEmpty();}
        String summary(){
            if(!ok())return failure;
            if(total()==0)return "No eligible messages visible";
            String a=format(first,DAY),b=format(last,DAY);
            return String.format(Locale.US,"%,d received   ·   %,d sent\n%s",received,sent,a.equals(b)?a:a+"  –  "+b)+
                (skipped>0?"\n"+skipped+" unsupported entries skipped":"");
        }
    }
    static class Media {
        int sampled,failed,files,readable,unreadable,images,videos,audio;
        String summary(){
            if(sampled==0)return "No MMS messages to sample.";
            return String.format(Locale.US,"Recent MMS checked  ·  %,d\nFiles opened  ·  %,d of %,d\nImages  %,d    Videos  %,d    Audio  %,d",
                sampled,readable,files,images,videos,audio)+
                (unreadable>0?"\nEmpty or inaccessible files  ·  "+unreadable:"")+
                (failed>0?"\nMissing part lists  ·  "+failed:"");
        }
    }
    static class Report {
        final long at,cutoff;
        final Access access;
        final Counts sms=new Counts(),mms=new Counts();
        final Media media=new Media();
        Report(long at,long cutoff,Access access){this.at=at;this.cutoff=cutoff;this.access=access;}
        boolean complete(){return sms.ok()&&mms.ok()&&sms.skipped==0&&mms.skipped==0;}
        String labels(){
            if(!mms.ok()&&!sms.ok())return "No provider data. Check SMS permission and retry.";
            int tagged=(sms.ok()?sms.tagged:0)+(mms.ok()?mms.tagged:0);
            int flags=(sms.ok()?sms.flagRows:0)+(mms.ok()?mms.flagRows:0);
            String a=tagged==0?"No explicit RCS labels found.":"Messages marked RCS  ·  "+number(tagged);
            String b=flags==0?"Android hid or omitted restriction status.":String.format(Locale.US,"Restricted  ·  %,d of %,d with known status",(sms.ok()?sms.restricted:0)+(mms.ok()?mms.restricted:0),flags);
            String d=mms.ok()?"MMS without an RCS label  ·  "+number(mms.total()-mms.tagged):"MMS access unavailable.";
            return a+"\n"+d+"\n"+b;
        }
        String text(){
            return "Scan  ·  "+format(at,WHEN)+"\nRestricted access  ·  "+access.label+
                "\n\nSMS  ·  "+(sms.ok()?number(sms.total()):"Unavailable")+"\n"+sms.summary()+
                "\n\nMMS  ·  "+(mms.ok()?number(mms.total()):"Unavailable")+"\n"+mms.summary()+
                "\n\n"+labels()+"\n\n"+media.summary();
        }
    }
    static String number(int n){return String.format(Locale.US,"%,d",n);}
    static class Baseline {
        final long time;
        final int sms,mms;
        final String grant;
        Baseline(long time,int sms,int mms,String grant){
            this.time=time;this.sms=sms;this.mms=mms;this.grant=grant;
        }
        static Baseline load(SharedPreferences p){
            return !p.contains("baseline")?null:new Baseline(p.getLong("baseline",0),p.getInt("texts",0),p.getInt("multimedia",0),p.getString("grant","Unknown"));
        }
        static Baseline save(SharedPreferences p,Report r){
            if(!r.complete())throw new IllegalArgumentException("Incomplete audit");
            p.edit().putLong("baseline",r.at).putInt("texts",r.sms.total()).putInt("multimedia",r.mms.total()).putString("grant",r.access.label).apply();
            return load(p);
        }
        String summary(){
            return format(time,WHEN)+"\n"+number(sms)+" SMS   ·   "+number(mms)+" MMS\nRestricted access  ·  "+grant;
        }
        String delta(Report r){
            if(!r.complete()||r.cutoff!=time||r.at<time)return "Comparison unavailable. Use a complete scan with the saved date.";
            return String.format(Locale.US,"%+,d SMS   ·   %+,d MMS",r.sms.before-sms,r.mms.before-mms);
        }
    }
    static class Test {
        int matches,seen,missing;
        long latest;
        String which="";
        String smsError="",mmsError="";
        void match(DataType t,int box,long ms){
            matches++;
            if(ms>=latest){
                latest=ms;which=t.name()+"  ·  "+(box==1?"received":"sent")+"  ·  "+format(ms,CLOCK);
            }
        }
        String summary(){
            boolean partial=missing!=0||!smsError.isEmpty()||!mmsError.isEmpty();
            String a=matches>0?number(matches)+" visible match"+(matches==1?"":"es")+"\nLatest  ·  "+which:
                partial?"Inconclusive · incomplete access":"No match in visible text on this date";
            return a+"\nMessages checked  ·  "+number(seen)+(missing==0?"":"\nMissing or unreadable text  ·  "+missing)+
                (smsError.isEmpty()?"":"\nSMS  ·  "+smsError)+(mmsError.isEmpty()?"":"\nMMS  ·  "+mmsError);
        }
    }
    static boolean positive(String value){
        return "1".equals(value)||"true".equalsIgnoreCase(value)||"yes".equalsIgnoreCase(value);
    }
    static boolean marker(String column,String value){
        if(value==null||value.trim().isEmpty())return false;
        String v=value.trim();
        if(column.equals("is_rcs")||column.equals("is_rcs_message"))return positive(v);
        if(column.equals("rcs_message_id")||column.equals("rcs_msg_id"))
            return !v.equals("0")&&!v.equals("-1")&&!v.equalsIgnoreCase("null");
        return v.equalsIgnoreCase("rcs")||v.equalsIgnoreCase("rcs_chat")||v.equalsIgnoreCase("rcs_file_transfer");
    }
    // Resolve optional fields once per cursor, even when there are hundreds of thousands of messages.
    static final class Fields {
        final int[] markers=new int[FLAGS.length],limits=new int[RESTRICTIONS.length];
        Fields(Cursor c){
            for(int n=0;n<markers.length;n++)markers[n]=c.getColumnIndex(FLAGS[n]);
            for(int n=0;n<limits.length;n++)limits[n]=c.getColumnIndex(RESTRICTIONS[n]);
        }
        boolean tagged(Cursor c){
            for(int n=0;n<markers.length;n++){
                int i=markers[n];if(i<0)continue;
                int type=c.getType(i);
                if((type==Cursor.FIELD_TYPE_STRING||type==Cursor.FIELD_TYPE_INTEGER&&FLAGS[n].contains("rcs"))
                        &&marker(FLAGS[n],c.getString(i)))return true;
            }
            return false;
        }
        void restriction(Cursor c,Counts counts){
            for(int i:limits){
                if(i<0||c.isNull(i)||c.getType(i)==Cursor.FIELD_TYPE_BLOB)continue;
                String v=c.getString(i);
                if(positive(v)){counts.flagRows++;counts.restricted++;return;}
                if("0".equals(v)||"false".equalsIgnoreCase(v)){counts.flagRows++;return;}
            }
        }
    }
    static String problem(Exception e){
        if(e instanceof OperationCanceledException)throw (OperationCanceledException)e;
        if(e instanceof SecurityException)return "Android denied access. Check SMS permission.";
        if(e instanceof Match.Stop)return "Provider unavailable. Reopen Messages and try again.";
        if(e instanceof IllegalArgumentException)return "Provider rejected this query.";
        return "Read failed ("+e.getClass().getSimpleName()+"). Try again.";
    }
    // Ask for column names using an empty result. Never guess which optional columns exist.
    // A narrow projection also keeps text out of the full-history scan on standard providers.
    Cursor rows(DataType t,long start,long end,boolean find)throws Match.Stop{
        boolean sms=t==DataType.SMS;
        String[] core={"_id","date",sms?"type":"msg_box"};
        List<String> columns=new ArrayList<>(Arrays.asList(core));
        if(find&&sms)columns.add("body");
        if(!find)try(Cursor schema=device.resolver.query(sms?Consts.SMS_PROVIDER:Consts.MMS_PROVIDER,null,"_id = ?",new String[]{"-1"},null,signal)){
            if(schema!=null){
                for(String col:FLAGS)if(schema.getColumnIndex(col)>=0)columns.add(col);
                for(String col:RESTRICTIONS)if(schema.getColumnIndex(col)>=0)columns.add(col);
            }
        }catch(IllegalArgumentException|android.database.sqlite.SQLiteException|SecurityException ignored){/* Optional schema lookup. */}
        signal.throwIfCanceled();
        try{return device.rows(t,start,end,columns.toArray(new String[0]),signal);}
        catch(IllegalArgumentException|android.database.sqlite.SQLiteException|SecurityException e){
            if(find||columns.size()==core.length)throw e;
            return device.rows(t,start,end,core,signal);
        }
    }
    Report inspect(long now,Baseline baseline,Access current){
        Report report=new Report(now,baseline==null?now:baseline.time,current);
        ArrayDeque<Long> recent=new ArrayDeque<>();
        for(DataType type:new DataType[]{DataType.SMS,DataType.MMS}){
            signal.throwIfCanceled();
            Counts count=type==DataType.SMS?report.sms:report.mms;
            progress.show("Reading "+type+" metadata…");
            try(Cursor c=rows(type,Match.FIRST,now,false)){
                int date=c.getColumnIndexOrThrow("date"),box=c.getColumnIndexOrThrow(type==DataType.SMS?"type":"msg_box");
                int id=c.getColumnIndexOrThrow("_id");
                Fields fields=new Fields(c);
                int n=c.getCount(),processed=0;
                while(c.moveToNext()){
                    signal.throwIfCanceled();
                    if(++processed%10000==0)progress.show(type+"  ·  "+number(processed)+" of "+number(n));
                    int direction=c.getInt(box);
                    long ms=Match.millis(c.getLong(date));
                    if(ms<Match.FIRST||ms>now||(direction!=1&&direction!=2)){count.skipped++;continue;}
                    if(direction==1)count.received++;else count.sent++;
                    if(ms<=report.cutoff)count.before++;
                    count.first=Math.min(count.first,ms);count.last=Math.max(count.last,ms);
                    if(fields.tagged(c))count.tagged++;
                    fields.restriction(c,count);
                    if(type==DataType.MMS){
                        if(recent.size()>=SAMPLE)recent.removeFirst();
                        recent.addLast(c.getLong(id));
                    }
                }
                if(processed!=n)count.failure="Phone records changed mid-scan. Try again.";
            }catch(Exception e){count.failure=problem(e);}
        }
        if(report.mms.ok()&&!recent.isEmpty()){
            progress.show("Checking recent attachments…");
            for(long id:recent){
                signal.throwIfCanceled();
                sample(id,report.media);
            }
        }
        signal.throwIfCanceled();
        return report;
    }
    private Cursor parts(long id,String...columns)throws Match.Stop{
        Uri uri=Uri.withAppendedPath(ContentUris.withAppendedId(Consts.MMS_PROVIDER,id),"part");
        Cursor parts=device.resolver.query(uri,columns,null,null,null,signal);
        if(parts==null)throw new Match.Stop("Part list unavailable");
        return parts;
    }
    private void sample(long id,Media media){
        media.sampled++;
        try(Cursor c=parts(id,"_id","ct")){
            while(c.moveToNext()){
                signal.throwIfCanceled();
                String ct=Device.str(c,"ct").toLowerCase(Locale.ROOT);
                if(ct.startsWith("text/")||ct.equals("application/smil"))continue;
                if(ct.startsWith("image/"))media.images++;
                if(ct.startsWith("video/"))media.videos++;
                if(ct.startsWith("audio/"))media.audio++;
                media.files++;
                Uri u=ContentUris.withAppendedId(Uri.withAppendedPath(Consts.MMS_PROVIDER,"part"),c.getLong(c.getColumnIndexOrThrow("_id")));
                boolean ok;
                try(InputStream in=device.resolver.openInputStream(u)){ok=in!=null&&in.read()>=0;}
                catch(IOException|RuntimeException e){signal.throwIfCanceled();ok=false;}
                if(ok)media.readable++;else media.unreadable++;
            }
        }catch(Exception e){problem(e);media.failed++;}
    }
    // Only the explicit one-day known-message check touches message text. Never persist or log it.
    Test find(LocalDate day,ZoneId zone,String phrase){
        String needle=phrase.trim().toLowerCase(Locale.ROOT);
        if(needle.isEmpty())throw new IllegalArgumentException("Empty phrase");
        long from=day.atStartOfDay(zone).toInstant().toEpochMilli();
        long end=day.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()-1;
        Test result=new Test();
        for(DataType t:new DataType[]{DataType.SMS,DataType.MMS}){
            signal.throwIfCanceled();
            progress.show("Checking visible "+t+" for "+DAY.format(day)+"…");
            try(Cursor c=rows(t,from,end,true)){
                int n=c.getCount(),processed=0;
                while(c.moveToNext()){
                    signal.throwIfCanceled();processed++;
                    long ms=Match.millis(c.getLong(c.getColumnIndexOrThrow("date")));
                    if(ms<from||ms>end)continue;
                    int box=c.getInt(c.getColumnIndexOrThrow(t==DataType.SMS?"type":"msg_box"));
                    if(box!=1&&box!=2)continue;
                    result.seen++;
                    boolean found=false;
                    if(t==DataType.SMS){
                        String body=Device.str(c,"body");
                        if(body.isEmpty())result.missing++;
                        found=body.toLowerCase(Locale.ROOT).contains(needle);
                    }else{
                        boolean unreadable=false;
                        try(Cursor parts=parts(c.getLong(c.getColumnIndexOrThrow("_id")),"ct","text")){
                            while(parts.moveToNext()){
                                signal.throwIfCanceled();
                                if(!Device.str(parts,"ct").toLowerCase(Locale.ROOT).startsWith("text/"))continue;
                                String body=Device.str(parts,"text");
                                if(body.isEmpty())unreadable=true;
                                if(body.toLowerCase(Locale.ROOT).contains(needle)){found=true;break;}
                            }
                        }catch(Exception e){problem(e);unreadable=true;}
                        if(unreadable&&!found)result.missing++;
                    }
                    if(found)result.match(t,box,ms);
                }
                if(n!=processed)throw new Match.Stop("Provider changed");
            }catch(Exception e){if(t==DataType.SMS)result.smsError=problem(e);else result.mmsError=problem(e);}
        }
        signal.throwIfCanceled();
        return result;
    }
}
