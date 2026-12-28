// SMS Backup+ Private. Apache-2.0.
package sms.backup.plus.service;
import android.app.AlertDialog;
import android.view.*;
import android.widget.*;
import java.util.*;
import java.util.regex.Pattern;

/** Present saved reports from older releases without rewriting state or exposing raw logs at launch. */
final class ReportView {
    private static final Pattern OLD=Pattern.compile("(?i)\\bbackfill\\b");
    static String plain(String text){
        if(text==null||text.isEmpty())return "";
        String clean=OLD.matcher(text.replace("Backfill","Backup")).replaceAll("backup");
        return clean.replace("Preview gaps","Check for new items").replace("preview the gaps","check for new items")
            .replace("Check Gmail coverage","Check backups").replace("Back to Review","Back to Details")
            .replace("Pilot  ·  ","Test backup  ·  ").replace("Preview  ·  ","Last check  ·  ")
            .replace(" candidates"," to back up").replace(" held"," skipped")
            .replace("unconfirmed writes","unverified uploads").replace("Unconfirmed writes","Unverified uploads")
            .replace("previewed gaps","missing items").replace("pending receipts","unverified uploads")
            .replace("Preview again","Check again").replace("fresh preview","new check").replace("the saved preview","the last check")
            .trim();
    }
    static String brief(String raw){
        if(raw==null)return "";
        String line=plain(raw.split("\n",2)[0]);
        if(line.length()<=112)return line;
        int end=line.indexOf(". ");
        return end>0&&end<=108?line.substring(0,end+1):line.substring(0,line.offsetByCodePoints(0,Math.min(102,line.codePointCount(0,line.length())))).trim()+"…";
    }
    private final ArchiveUi u;
    private final List<String> rows=new ArrayList<>();
    private final LinearLayout list;
    private final ScrollView scroller;
    private final TextView page;
    private final Button next,prev;
    private int pos;
    static void show(ArchiveUi ui,String title,String raw){new ReportView(ui,title,raw);}
    private ReportView(ArchiveUi ui,String title,String raw){
        u=ui;
        for(String line:plain(raw).split("\n")){
            String row=line.trim();if(row.isEmpty())continue;
            if(row.matches("(SMS|MMS|RCS|CALLLOG|Calls)  [0-9]{4}-.*")){
                String[] fields=row.split("  ",2);
                try{row=fields[0]+"   ·   "+LocalScreen.WHEN.format(java.time.Instant.parse(fields[1]).atZone(java.time.ZoneId.systemDefault()));}
                catch(RuntimeException ignored){}
            }
            if(row.startsWith("Oldest 60 exceptions"))row="Oldest items first (up to 60)";
            rows.add(row);
        }
        if(rows.isEmpty())rows.add("No activity yet.");
        LinearLayout body=u.box(null,false);u.pad(body,22,8,22,4);
        scroller=new ScrollView(ui.a);list=u.box(null,false);scroller.addView(list);
        body.addView(scroller,new LinearLayout.LayoutParams(-1,-2,1));
        LinearLayout buttons=u.box(body,true);prev=u.iconButton(buttons,"Previous","back",()->{pos--;render();});
        page=u.center(buttons,"",14,u.soft,460);u.weight(page);
        next=u.iconButton(buttons,"Next","next",()->{pos++;render();});
        buttons.setVisibility(rows.size()>4?View.VISIBLE:View.GONE);
        render();
        Privacy315.safe(new AlertDialog.Builder(u.a).setTitle(title).setView(body).setPositiveButton("Done",null).create());
    }
    private void render(){
        list.removeAllViews();
        int start=pos*4;
        for(int i=start;i<Math.min(start+4,rows.size());i++){
            if(i!=start)u.line(list);
            String row=rows.get(i);
            TextView t=u.text(list,row,15,u.ink,460);u.pad(t,0,12,0,12);t.setTextIsSelectable(true);
        }
        scroller.scrollTo(0,0);
        prev.setVisibility(pos==0?View.INVISIBLE:View.VISIBLE);
        next.setVisibility(start+4>=rows.size()?View.INVISIBLE:View.VISIBLE);
        String caption=(pos+1)+" of "+((rows.size()+3)/4);page.setText(caption);
        page.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
    }
}
