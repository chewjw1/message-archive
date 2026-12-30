// SMS Archive. Apache-2.0.
package sms.backup.plus.service;

import android.graphics.drawable.GradientDrawable;
import android.view.*;
import android.widget.*;
import java.util.Locale;

/** Local initials only. Pair overlapping circles for a group. */
final class BrowseAvatar {
    private BrowseAvatar(){}
    private static final int[][] TONES={
        {0xffdfe8ff,0xff244d9c,0xff243963,0xffbfd4ff},
        {0xffd2f2ec,0xff126454,0xff183f40,0xff94ebd5},
        {0xffffe4d2,0xff884323,0xff533228,0xffffc5a6},
        {0xffece2ff,0xff673da1,0xff3b2c5a,0xffd7bcff},
        {0xfffce1ed,0xff883757,0xff502d41,0xffffbedb},
        {0xffd9effa,0xff185979,0xff18394d,0xffa1dcfb}
    };
    private static String initials(String name,boolean one){
        String[] words=name.trim().split("\\s+");
        if(words[0].isEmpty()||!Character.isLetter(words[0].codePointAt(0)))return "";
        String end=words[words.length-1];
        StringBuilder out=new StringBuilder().appendCodePoint(words[0].codePointAt(0));
        if(!one&&words.length>1&&Character.isLetter(end.codePointAt(0)))out.appendCodePoint(end.codePointAt(0));
        return out.toString().toUpperCase(Locale.ROOT);
    }
    static void add(ArchiveUi u,LinearLayout line,Threads.ThreadRow r){
        FrameLayout badge=new FrameLayout(u.a);
        badge.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        line.addView(badge,new LinearLayout.LayoutParams(u.dp(48),u.dp(48)));
        int tone=Math.floorMod(r.key.hashCode(),TONES.length);
        String[] labels=r.title.split(", ");
        if(r.group&&r.address.contains(",")&&labels.length==r.address.split(",").length&&
           !initials(labels[0],true).isEmpty()&&!initials(labels[1],true).isEmpty()){
            bubble(u,badge,initials(labels[1],true),tone,32,Gravity.TOP|Gravity.END,false,true);
            bubble(u,badge,initials(labels[0],true),(tone+1)%TONES.length,36,Gravity.BOTTOM|Gravity.START,true,true);
        }else bubble(u,badge,r.group?"":initials(r.title,false),tone,46,Gravity.CENTER,false,r.group);
    }
    private static void bubble(ArchiveUi u,FrameLayout frame,String letters,int tone,int size,int gravity,boolean ring,boolean group){
        int[] palette=TONES[tone];
        int fg=u.day(palette[1],palette[3]);
        TextView text=new TextView(u.a);
        text.setTextSize(size<40?14:16);text.setTextColor(fg);ArchiveUi.type(text,620);
        text.setGravity(Gravity.CENTER);
        GradientDrawable circle=ArchiveUi.fill(u.day(palette[0],palette[2]),u.dp(size));
        if(ring)circle.setStroke(u.dp(2),u.paper);
        text.setBackground(circle);
        if(letters.isEmpty()){
            text.setCompoundDrawablesRelativeWithIntrinsicBounds(u.icon(group?"people":"contact",fg,23),null,null,null);
            text.setPaddingRelative((u.dp(size)-u.dp(23))/2,0,0,0);
        }else text.setText(letters);
        frame.addView(text,new FrameLayout.LayoutParams(u.dp(size),u.dp(size),gravity));
    }
}
