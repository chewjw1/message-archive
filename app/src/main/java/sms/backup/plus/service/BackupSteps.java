// SMS Archive. Apache-2.0.
package sms.backup.plus.service;

import android.graphics.Color;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

/** First-run guide. Indicators describe progress, never trigger a check or an upload. */
final class BackupSteps {
    private static final String[] LABELS={"Connect","Check Gmail","Back up"};
    private final TextView[] badges=new TextView[3],labels=new TextView[3];
    private final LinearLayout strip;
    private final ArchiveUi ui;
    private int current=-1;
    BackupSteps(ArchiveUi ui,LinearLayout root){
        this.ui=ui;
        boolean vertical=ui.largeText();
        strip=ui.box(root,!vertical);
        strip.setBackground(ArchiveUi.fill(ui.surface,ui.dp(20)));strip.setGravity(Gravity.TOP);
        ui.pad(strip,5,vertical?8:17,5,vertical?8:15);
        for(int i=0;i<3;i++){
            LinearLayout cell=ui.box(strip,vertical);cell.setGravity(Gravity.CENTER);
            if(vertical)ui.pad(cell,10,4,10,4);else ui.weight(cell);
            cell.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
            TextView badge=badges[i]=ui.center(cell,"",15,ui.ink,630);
            int side=ui.dp(vertical?34:38);
            badge.setLayoutParams(new LinearLayout.LayoutParams(side,side));
            badge.setAutoSizeTextTypeUniformWithConfiguration(10,15,1,android.util.TypedValue.COMPLEX_UNIT_SP);
            TextView label=labels[i]=ui.center(cell,LABELS[i],13,ui.ink,560);
            if(vertical){ui.weight(label);label.setGravity(Gravity.START);ui.pad(label,13,0,0,0);}
            else ui.pad(label,1,9,1,0);
        }
        strip.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
        strip.setScreenReaderFocusable(true);
    }
    void show(int step){
        strip.setVisibility(step<0?View.GONE:View.VISIBLE);
        if(step<0||step==current)return;
        current=step;strip.setContentDescription("Step "+(step+1)+" of 3, "+LABELS[step]);
        for(int i=0;i<3;i++){
            boolean done=i<step,active=i==step;
            TextView badge=badges[i];
            badge.setBackground(ArchiveUi.fill(done?ui.day(0xff067661,0xff096c60):active?ui.button:ui.rule,ui.dp(24)));
            badge.setTextColor(active?Color.WHITE:ui.soft);
            badge.setText(done?"":Integer.toString(i+1));
            badge.setCompoundDrawablesRelativeWithIntrinsicBounds(done?ui.icon("check",Color.WHITE,20):null,null,null,null);
            int pad=done?(badge.getLayoutParams().width-ui.dp(20))/2:0;
            badge.setPaddingRelative(pad,0,0,0);
            labels[i].setTextColor(active?ui.blue:done?ui.ink:ui.soft);
            labels[i].setEnabled(i<=step);
        }
    }
}
