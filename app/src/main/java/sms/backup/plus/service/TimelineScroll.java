// SMS Backup+ Private 3.14, Apache-2.0.
package sms.backup.plus.service;

import android.content.Context;
import android.view.*;
import android.widget.*;
import java.util.*;

/** Snapshot the position of an actual message before relayout. Loading an image or a
 * multiline text above the reader must not move the line they are looking at. */
final class TimelineScroll extends ScrollView {
    private Collection<LinearLayout> bubbles;
    private View target;
    private boolean latest,adjusting;
    TimelineScroll(Context c){super(c);}
    void reset(){bubbles=null;target=null;latest=false;}
    void bind(Collection<LinearLayout> views,View selected,boolean end){
        bubbles=views;target=selected;latest=selected==null&&end;
    }
    void manual(){latest=false;target=null;}
    boolean adjusting(){return adjusting;}
    private int top(View v){
        int n=0;
        while(v!=this){
            if(v==null||v.getVisibility()!=View.VISIBLE||!(v.getParent() instanceof View))return Integer.MIN_VALUE;
            n+=v.getTop();v=(View)v.getParent();
        }
        return n;
    }
    private View firstVisible(){
        int best=Integer.MAX_VALUE;View found=null;
        for(LinearLayout bubble:bubbles){
            if(!(bubble.getParent() instanceof View))continue;
            View row=(View)bubble.getParent();
            if(row.getHeight()<=0)continue;
            int y=top(row);
            if(y==Integer.MIN_VALUE||y+row.getHeight()<=getScrollY()||y>=getScrollY()+getHeight())continue;
            if(y<best){found=row;best=y;}
        }
        return found;
    }
    @Override protected void onLayout(boolean changed,int l,int t,int r,int b){
        if(bubbles==null){super.onLayout(changed,l,t,r,b);return;}
        View row=target!=null?target:latest?null:firstVisible();
        int old=row==null?Integer.MIN_VALUE:top(row);
        int offset=old==Integer.MIN_VALUE?0:old-getScrollY();
        adjusting=true;
        try{
            super.onLayout(changed,l,t,r,b);
            if(latest)scrollTo(0,getChildAt(0).getHeight());
            else if(row!=null){
                int y=top(row);
                if(y!=Integer.MIN_VALUE)scrollTo(0,Math.max(0,y-(target!=null?getHeight()/4:offset)));
            }
        }finally{adjusting=false;}
    }
}
