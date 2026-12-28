// SMS Backup+ Private • archive conversations. Apache-2.0.
package sms.backup.plus.service;

import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import java.time.ZoneId;
import java.util.*;
import static sms.backup.plus.service.Catalog.args;

/** Local, read-only view of one published coverage snapshot. Use on a serial
 * worker and close when done. The caller owns the account-specific catalog.
 * Neither draft generations nor phone-only rows enter the conversation list. */
final class Threads implements AutoCloseable {
    static final int PAGE=12;
    static class Page {
        final List<ThreadRow> rows=new ArrayList<>();
        final List<Integer> years=new ArrayList<>();
        String zone;
        int page;
        boolean more;
    }
    static final class ThreadRow {
        String key,title,address;
        boolean group,uncertain;
        long first,last;
        int count;
    }
    static final class View {
        final List<Item> items=new ArrayList<>();
        final List<Integer> years=new ArrayList<>();
        ThreadRow row;
        int page,total;
        boolean more;
        String zone;
    }
    static final class Item {
        String id,kind,address,title,detail,key,state;
        long ms;
        int year,copies=1,bits; boolean older;
        boolean phoneCompared,phoneCollision;
    }
    private final Catalog c;
    private final SQLiteDatabase db;
    private long generation=-1,publication=-1;
    private String zone;
    private boolean compared;
    private final Map<String,Bucket> buckets=new HashMap<>();
    private static final String[] STATES={"only","exact","time","ambiguous","extra"};

    Threads(Catalog c){this.c=c;db=c.db();}
    @Override public void close(){generation=publication=-1;buckets.clear();}

    // 3.9 already normalized each participant with NameBook. Never join by
    // display name. A sender isn't a roster, and the header capped rosters at
    // eight. Isolate incomplete groups instead of mixing them with a direct chat.
    static String identity(String address,String detail,String kind,String id){
        if(address.isEmpty())return (detail.contains(" · Group")?"g?/":"x/")+id;
        if(address.contains(",")||detail.contains(" · Group")||detail.contains(" · Multiple recipients")){
            String[] peers=address.split(", *",-1);
            if(peers.length<2||peers.length>=8)return "g?/"+id;
            Arrays.sort(peers);
            for(int i=0;i<peers.length;i++)
                if(peers[i].isEmpty()||i>0&&peers[i].equals(peers[i-1]))return "g?/"+id;
            return "g/"+String.join(",",peers);
        }
        if("SMS".equals(kind)||detail.contains(" · One-to-one"))return "d/"+address;
        // Legacy single-address MMS can be a sender in an unrecorded group.
        return "u/"+address;
    }
    private static int state(String state){
        for(int i=0;i<STATES.length;i++)if(STATES[i].equals(state))return i;
        return 3;
    }
    private static final class Bucket {
        final String key,address;
        String title="",needle="";
        Set<String> aliases;
        long latestName=-1;
        int size;
        // Chronological (original time, packed reference) pairs. A reference
        // contains the local SQLite rowid, year offset and coverage state.
        // It is NOT a Gmail ID. Those are fetched as text for visible rows.
        long[] pairs=new long[2];
        Bucket(String key,String address){this.key=key;this.address=address;}
        void add(long r,long ms,int y,String status,String name){
            if(r<=0||r>Long.MAX_VALUE>>>11||(y!=-1&&(y<1980||y>2200)))throw new IllegalStateException("Invalid archive reference");
            // Keep a few older labels searchable across phone replacements.
            // A label never decides which messages belong together.
            if(!name.isEmpty()){
                if(!title.isEmpty()&&!title.equalsIgnoreCase(name)){
                    if(aliases==null)aliases=new LinkedHashSet<>();
                    if(aliases.size()<8)aliases.add((ms>=latestName?title:name).toLowerCase(Locale.ROOT));
                }
                if(ms>=latestName){title=name;latestName=ms;}
            }
            long ref=(r<<11)|((y<0?0:y-1979)<<3)|state(status);
            if(2*size>=pairs.length)pairs=Arrays.copyOf(pairs,Math.max(pairs.length+4,2*(size+size/2)));
            // InventoryJoin emits a second at a time. Ties are deterministic
            // even when the join emits the keyed match before an older row.
            int p=size*2;
            while(p>0&&(pairs[p-2]>ms||(pairs[p-2]==ms&&pairs[p-1]>ref))){
                pairs[p]=pairs[p-2];pairs[p+1]=pairs[p-1];p-=2;
            }
            pairs[p]=ms;pairs[p+1]=ref;size++;
        }
        int year(int index){
            int n=(int)(pairs[2*index+1]>>>3)&255;
            return n==0?-1:n+1979;
        }
        int lower(int year){
            int lo=0,hi=size;
            while(lo<hi){int mid=(lo+hi)>>>1;if(year(mid)<year)lo=mid+1;else hi=mid;}
            return lo;
        }
        void years(Set<Integer> values){
            for(int i=0;i<size;){int y=year(i);values.add(y);i=lower(y+1);}
        }
        boolean matches(String query){
            if(query.isEmpty())return true;
            if(aliases!=null)for(String alias:aliases)if(alias.contains(query))return true;
            if(address.isEmpty())return title.toLowerCase(Locale.ROOT).contains(query);
            if(needle.isEmpty()){
                StringBuilder b=new StringBuilder(title.toLowerCase(Locale.ROOT)).append(" ").append(address.toLowerCase(Locale.ROOT));
                for(String peer:address.split(","))b.append(" ").append(Catalog.PUNCT.matcher(peer).replaceAll(""));
                needle=b.toString();
            }
            return needle.contains(query);
        }
        ThreadRow summary(int lo,int hi){
            ThreadRow t=new ThreadRow();
            t.key=key;t.address=address;t.title=title;t.group=key.startsWith("g");
            t.uncertain=!key.startsWith("d/")&&!key.startsWith("g/");
            t.first=pairs[lo*2];t.last=pairs[(hi-1)*2];t.count=hi-lo;
            return t;
        }
    }
    private boolean current(){return generation==c.number("active")&&publication==c.number("date");}
    private void refresh(){
        if(current())return;
        close();
        long g=c.number("active"),stamp=c.number("date"),last=0;
        zone=c.value("zone");if(zone.isEmpty())zone=ZoneId.systemDefault().getId();
        compared=c.number("phone")==1;
        if(g>0)for(;;){
            if(Thread.currentThread().isInterrupted())throw new IllegalStateException("Conversation lookup stopped");
            // mail=1 uses the remote row directly or as peer of a paired
            // phone row. Only the Gmail side determines conversation identity.
            int n=0;
            try(Cursor r=db.rawQuery("SELECT a.rowid,s.r,s.ms,a.y,a.state,s.addr,s.title,s.detail,s.t,s.id "+
                "FROM listing a NOT INDEXED CROSS JOIN source s ON s.r=CASE WHEN a.peer>0 THEN a.peer ELSE a.r END "+
                "WHERE a.rowid>? AND a.g=? AND a.mail=1 AND s.g=a.g AND s.src=0 ORDER BY a.rowid LIMIT 2048",args(last,g))){
                while(r.moveToNext()){
                    last=r.getLong(0);n++;
                    String addr=c.fields.get("addr",r.getString(5)),key=identity(addr,r.getString(7),r.getString(8),r.getString(9));
                    Bucket b=buckets.get(key);
                    if(b==null){b=new Bucket(key,addr);buckets.put(key,b);}
                    b.add(r.getLong(1),r.getLong(2),r.getInt(3),r.getString(4),c.fields.get("title",r.getString(6)));
                }
            }
            if(n<2048)break;
        }
        generation=g;publication=stamp;
    }
    Page list(String query,int year,int page){
        for(int i=0;i<3;i++){
            refresh();
            Page p=new Page();p.page=Math.max(page,0);p.zone=zone;
            String q=Catalog.queryText(query);
            Set<Integer> years=new TreeSet<>(Collections.reverseOrder());
            // Only retain results up to this page. Mail without usable sender
            // metadata may produce many single-entry conversations.
            int limit=(int)Math.min(buckets.size(),((long)p.page+1)*PAGE);
            Comparator<ThreadRow> order=(a,b)->a.last!=b.last?Long.compare(b.last,a.last):a.key.compareTo(b.key);
            PriorityQueue<ThreadRow> kept=new PriorityQueue<>(order.reversed());
            int count=0;
            for(Bucket b:buckets.values())if(b.matches(q)){
                b.years(years);
                int lo=year==0?0:b.lower(year),hi=year==0?b.size:b.lower(year+1);
                if(hi<=lo)continue;
                count++;
                if(kept.size()==limit){
                    ThreadRow oldest=kept.element();
                    long last=b.pairs[(hi-1)*2];
                    if(last<oldest.last||last==oldest.last&&b.key.compareTo(oldest.key)>=0)continue;
                    kept.remove();
                }
                kept.add(b.summary(lo,hi));
            }
            p.years.addAll(years);
            p.more=count>limit;
            long start=(long)p.page*PAGE;
            while(kept.size()>start)p.rows.add(kept.remove());
            Collections.reverse(p.rows);
            if(current())return p;
        }
        throw new IllegalStateException("Archive changed");
    }
    View read(String key,int year,int page,String anchor){
        for(int i=0;i<3;i++){
            refresh();
            View v=load(key,year,page,anchor);
            if(current())return v;
        }
        throw new IllegalStateException("Archive changed");
    }
    private View load(String key,int year,int page,String anchor){
        View v=new View();v.zone=zone;
        long target=0;
        if(anchor!=null&&!anchor.isEmpty()){
            try(Cursor r=db.rawQuery("SELECT r,addr,detail,t FROM source WHERE g=? AND id=? AND src=0",args(generation,anchor))){
                if(!r.moveToFirst())return v;
                String found=identity(c.fields.get("addr",r.getString(1)),r.getString(2),r.getString(3),anchor);
                if(key!=null&&!key.isEmpty()&&!found.equals(key))return v;
                key=found;target=r.getLong(0);
            }
        }
        Bucket b=buckets.get(key);
        if(b==null)return v;
        Set<Integer> years=new TreeSet<>(Collections.reverseOrder());b.years(years);v.years.addAll(years);
        int lo=year==0?0:b.lower(year),hi=year==0?b.size:b.lower(year+1);
        if(hi<=lo)return v;
        if(target>0){
            int i=hi-1;
            while(i>=lo&&b.pairs[2*i+1]>>>11!=target)i--;
            if(i<lo)return v;
            page=(hi-1-i)/PAGE;
        }
        v.row=b.summary(lo,hi);v.total=hi-lo;
        int oldest=(v.total-1)/PAGE;
        v.page=page<0?oldest:Math.min(page,oldest);v.more=v.page<oldest;
        int end=hi-v.page*PAGE;
        for(int i=end-1;i>=Math.max(lo,end-PAGE);i--){
            long ref=b.pairs[i*2+1];
            Item x=new Item();x.year=b.year(i);x.state=STATES[(int)ref&7];x.phoneCompared=compared;
            try(Cursor r=db.rawQuery("SELECT id,t,addr,title,detail,k,ms FROM source WHERE r=? AND g=? AND src=0",args(ref>>>11,generation))){
                if(!r.moveToFirst()){
                    if(!current())return v; // Discarded by read(), retry on the new snapshot.
                    throw new IllegalStateException("Archive changed");
                }
                x.id=r.getString(0);x.kind=r.getString(1);x.address=c.fields.get("addr",r.getString(2));x.title=c.fields.get("title",r.getString(3));
                x.detail=r.getString(4);x.key=r.getString(5);x.ms=r.getLong(6);
            }
            inspect(x);
            v.items.add(x);
        }
        return v;
    }
    void inspect(Item x){inspect(x,generation);}
    void inspect(Item x,long generation){
        if(x.ms<=0)return;
        long start=x.ms/1000*1000;
        try(Cursor r=db.rawQuery("SELECT src,ms,t,k,addr,id FROM source INDEXED BY by_time WHERE g=? AND ms>=? AND ms<?",args(generation,start,start+1000))){
            while(r.moveToNext()){
                if(r.getInt(0)==4){x.phoneCollision=true;continue;}
                if(r.getInt(0)!=0||r.getLong(1)!=x.ms||!x.kind.equals(r.getString(2))||x.id.equals(r.getString(5)))continue;
                String other=r.getString(3);
                if(x.key.isEmpty()||other.isEmpty()?x.address.equals(c.fields.get("addr",r.getString(4))):x.key.equals(other))x.copies++;
            }
        }
    }
}
