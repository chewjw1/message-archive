// SMS Backup+ Private 3.8. Draw only aggregate counts saved by a completed preview.
package sms.backup.plus.service;

import android.content.*;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.view.*;
import android.widget.*;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.function.IntConsumer;
import static sms.backup.plus.service.ArchiveUi.num;

final class PreviewLedger {
    final NavigableMap<Integer,long[]> years=new TreeMap<>();
    final long[] sums=new long[4];
    boolean complete,local,stale;
    long when;
    void add(int y,long matched,long selected,long filtered,long held){
        long[] values={matched,selected,filtered,held};
        for(int i=0;i<4;i++)sums[i]+=values[i];
        years.put(y,values);
    }
    static PreviewLedger read(Context c){
        PreviewLedger l=new PreviewLedger();
        if(!c.getDatabasePath("conversation-review.db").isFile())return l;
        SharedPreferences p=Vault.prefs(c);
        try(GapBook book=new GapBook(c)){
            SQLiteDatabase db=book.getReadableDatabase();
            try(Cursor r=db.rawQuery("SELECT local,done,revision,account FROM run",null)){
                if(!r.moveToFirst()||r.getInt(1)!=1)return l;
                l.local=r.getInt(0)!=0;
                if(!l.local&&(!p.contains("ready")||!Match.sha(p.getString("account","")).equals(r.getString(3))))return l;
                l.stale=!r.getString(2).equals(MessageFilter.revision(c));
                l.when=l.local?0:p.getLong("until",0);
            }
            try(Cursor y=db.rawQuery("SELECT y,matched,gaps,skips,held FROM history ORDER BY y",null)){
                while(y.moveToNext())l.add(y.getInt(0),y.getLong(1),y.getLong(2),y.getLong(3),y.getLong(4));
            }
            l.complete=true;
        }catch(RuntimeException unavailable){return new PreviewLedger();}
        return l;
    }
    private static long sum(long[] values){long n=0;for(long v:values)n+=v;return n;}
    private static String label(int year){return year==0?"Other":Integer.toString(year);}
    private static String percent(long value,long total){
        if(value==0||total==0)return "0%";
        double pct=100.0*value/total;
        if(pct<.1)return "<0.1%";
        if(pct>99.9&&pct<100)return ">99.9%";
        return String.format(Locale.US,"%.1f%%",pct);
    }
    void render(ArchiveUi u,LinearLayout parent,IntConsumer open){
        parent.removeAllViews();
        if(!complete){
            u.space(parent,12);u.text(parent,"No check yet",23,u.ink,570);
            u.space(parent,6);
            u.text(parent,"Tap Check for new items on Backup.",16,u.soft,400);
            u.space(parent,12);return;
        }
        long total=sum(sums);
        String date=when>0?DateTimeFormatter.ofPattern("MMM d, yyyy 'at' h:mm a",Locale.US).withZone(ZoneId.systemDefault()).format(Instant.ofEpochMilli(when)):"";
        u.text(parent,local?"Phone only":date.isEmpty()?"Last check":"Checked "+date,14,u.soft,430);
        if(stale)u.text(parent,"Settings changed since this check.",14,u.blue,500);
        u.space(parent,15);
        boolean stack=u.largeText();
        LinearLayout heading=u.box(parent,!stack);heading.setGravity(Gravity.BOTTOM|Gravity.START);
        TextView n=u.text(heading,num(total),34,u.ink,620);n.setLayoutParams(new LinearLayout.LayoutParams(-2,-2));n.setMaxLines(1);
        n.setAutoSizeTextTypeUniformWithConfiguration(14,34,1,android.util.TypedValue.COMPLEX_UNIT_SP);
        TextView scope=u.text(heading,"items",16,u.soft,440);u.pad(scope,stack?0:8,0,0,4);
        if(!stack)u.weight(scope);
        u.space(parent,12);
        ArchiveArt.Bar graphic=new ArchiveArt.Bar(u,sums);parent.addView(graphic,new LinearLayout.LayoutParams(-1,u.dp(20)));
        u.space(parent,12);
        long historical=local?0:Math.min(sums[0],Math.max(0,Vault.prefs(u.a).getLong("previewHistorical",0)));
        String[] labels={"Matched",local?"Kept":"To save","Filtered","Skipped"};
        boolean narrow=u.a.getResources().getConfiguration().screenWidthDp/u.a.getResources().getConfiguration().fontScale<315;
        for(int i=local?1:0;i<4;i++){
            LinearLayout row=u.box(parent,true);u.pad(row,0,5,0,5);
            View dot=new View(u.a);dot.setBackground(ArchiveUi.fill(graphic.colors[i],u.dp(3)));
            row.addView(dot,new LinearLayout.LayoutParams(u.dp(10),u.dp(10)));
            int color=i==3&&sums[i]>0?u.day(0xff985100,u.amber):u.ink;
            TextView name=u.text(row,labels[i],15,color,440);u.weight(name);u.pad(name,10,0,0,0);
            TextView count=u.text(row,num(sums[i]),15,color,550);count.setLayoutParams(new LinearLayout.LayoutParams(-2,-2));
            if(narrow){count.setContentDescription(num(sums[i])+", "+percent(sums[i],total));continue;}
            TextView ratio=u.text(row,percent(sums[i],total),14,u.soft,420);ratio.setGravity(Gravity.END);
            ratio.setLayoutParams(new LinearLayout.LayoutParams(Math.round(78*u.a.getResources().getDisplayMetrics().scaledDensity),-2));
        }
        if(historical>0){
            u.space(parent,7);u.text(parent,num(historical)+" matched by time only.",14,u.day(0xff985100,u.amber),500);
        }else if(!local&&sums[0]>0){
            u.space(parent,6);u.text(parent,"Matches use your last Gmail check.",13,u.soft,410);
        }
        u.space(parent,13);u.line(parent);
        LinearLayout yr=u.box(parent,true);u.pad(yr,0,16,0,6);
        TextView title=u.text(yr,"On this phone",19,u.ink,590);title.setAccessibilityHeading(true);u.weight(title);
        TextView tail=u.text(yr,local?"Kept":"To save",14,u.soft,500);tail.setLayoutParams(new LinearLayout.LayoutParams(-2,-2));
        for(Map.Entry<Integer,long[]> item:years.descendingMap().entrySet()){
            int year=item.getKey();long[] v=item.getValue();
            LinearLayout row=u.box(parent,true);row.setBackground(u.touch(0,9));
            row.setMinimumHeight(u.dp(48));row.setOnClickListener(x->open.accept(year));
            String description=label(year)+", "+num(sum(v))+" total";
            for(int i=local?1:0;i<4;i++)description+=", "+num(v[i])+" "+labels[i];
            row.setContentDescription(description);
            row.setFocusable(true);row.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
            row.setScreenReaderFocusable(true);
            TextView key=u.text(row,label(year),15,u.ink,510);
            key.setLayoutParams(new LinearLayout.LayoutParams(-2,-2));key.setMinWidth(u.dp(55));
            ArchiveArt.Bar bar=new ArchiveArt.Bar(u,v);
            row.addView(bar,new LinearLayout.LayoutParams(0,u.dp(10),1));
            TextView gaps=u.text(row,num(v[1]),15,u.blue,575);gaps.setGravity(Gravity.END);
            gaps.setCompoundDrawablesRelativeWithIntrinsicBounds(null,null,u.icon("next",u.soft,15),null);
            key.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);gaps.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            gaps.setCompoundDrawablePadding(u.dp(4));gaps.setMinWidth(u.dp(81));gaps.setLayoutParams(new LinearLayout.LayoutParams(-2,-2));
        }
        u.space(parent,4);
        u.text(parent,local?"Gmail wasn’t checked.":
            "Counts before backup.",13,u.soft,410);
        u.space(parent,15);u.line(parent);
    }
}
