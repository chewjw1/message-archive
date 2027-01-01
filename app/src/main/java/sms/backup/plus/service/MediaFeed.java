// SMS Backup+ Private 3.18.1. Apache-2.0.
package sms.backup.plus.service;

import android.graphics.*;
import android.view.*;
import android.widget.*;
import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;
import java.util.*;
import android.os.Handler;
import android.os.Looper;
import static sms.backup.plus.service.History.*;

/** Virtualized gallery. The full selection is a primitive list of source row
 * numbers. Keep recent metadata and a small moving window of previews. */
final class MediaFeed extends RecyclerView.Adapter<MediaFeed.Tile> {
    static final int PAGE=18,KEEP=12;
    final HistoryActivity screen;
    final int token,bit,year;
    final History db;
    final History.Direction side;
    final String person,email;
    final long[] order;
    final boolean gallery;
    private final Map<Integer,List<Threads.Item>> pages=new LinkedHashMap<>(8,.75f,true);
    private final Set<Integer> pending=new HashSet<>();
    private final GalleryPreviews previews;
    private final Handler main=new Handler(Looper.getMainLooper());
    private final Runnable sync=this::syncViewport;
    private volatile boolean closed;
    private boolean scheduled,stale,moving;
    private int direction=1;
    private final RecyclerView.OnScrollListener scroll=new RecyclerView.OnScrollListener(){
        @Override public void onScrolled(@NonNull RecyclerView list,int dx,int dy){
            if(dy!=0&&(dy>0)!=(direction>0)){
                direction=-direction;schedule();
            }
        }
        @Override public void onScrollStateChanged(@NonNull RecyclerView list,int state){
            moving=state!=RecyclerView.SCROLL_STATE_IDLE;schedule();
        }
    };
    private volatile int near;
    MediaFeed(HistoryActivity a,int token,History db,String person,int year,String email,
              int bit,History.Direction side,long[] order,int first,List<Threads.Item> initial,boolean explicit){
        this.screen=a;this.token=token;this.db=db;this.person=person;this.year=year;this.email=email;
        this.bit=bit;this.side=side;this.order=order;gallery=bit==PHOTO||bit==VIDEO;
        pages.put(first,initial);near=first;
        previews=gallery?new GalleryPreviews(this,explicit):null;
        a.gallery.addOnScrollListener(scroll);
        setHasStableIds(true);
    }
    @Override public int getItemCount(){return order.length;}
    @Override public long getItemId(int index){return order[index];}
    int held(){return pages.size();}
    void close(){
        closed=true;main.removeCallbacks(sync);screen.gallery.removeOnScrollListener(scroll);
        if(previews!=null)previews.close();
        pages.clear();pending.clear();
    }
    void allowPreviews(){
        if(previews!=null){previews.allow();schedule();}
    }
    private boolean active(){return !closed&&screen.alive(token);}
    private void request(int page){
        if(page<0||page*PAGE>=order.length||pages.containsKey(page)||stale||!pending.add(page))return;
        screen.loader.execute(()->{
            if(!active())return;
            if(Math.abs(page-near)>2){
                screen.post(token,()->{
                    pending.remove(page);
                    if(active()&&Math.abs(page-near)<=2)request(page);
                });
                return;
            }
            try{
                List<Threads.Item> loaded=db.mediaPage(person,year,bit,order,page*PAGE,PAGE,side);
                screen.post(token,()->{
                    pending.remove(page);
                    if(!active()||Math.abs(page-near)>2)return;
                    pages.put(page,loaded);
                    if(pages.size()>KEEP){
                        int remove=Collections.max(pages.keySet(),Comparator.comparingInt(p->Math.abs(p-near)));
                        pages.remove(remove);
                    }
                    notifyItemRangeChanged(page*PAGE,loaded.size());schedule();
                });
            }catch(Exception unavailable){
                screen.post(token,()->{
                    pending.remove(page);
                    if(active()&&!stale){stale=true;screen.mediaChanged();}
                });
            }
        });
    }
    static final class Tile extends RecyclerView.ViewHolder {
        final LinearLayout tile;
        TextView label,date;
        ImageView image;
        Button chat;
        Threads.Item row;
        int position=RecyclerView.NO_POSITION;
        Tile(LinearLayout view){super(view);tile=view;}
    }
    @NonNull @Override public Tile onCreateViewHolder(@NonNull ViewGroup parent,int type){
        ArchiveUi ui=screen.ui;
        LinearLayout tile=ui.box(null,false);
        tile.setLayoutParams(new RecyclerView.LayoutParams(-1,-2));
        Tile box=new Tile(tile);
        tile.setBackground(ui.touch(Color.TRANSPARENT,10));tile.setFocusable(true);
        if(gallery){
            ui.pad(tile,3,4,3,5);
            FrameLayout square=new FrameLayout(screen){
                @Override protected void onMeasure(int width,int height){
                    int size=MeasureSpec.makeMeasureSpec(MeasureSpec.getSize(width),MeasureSpec.EXACTLY);
                    super.onMeasure(size,size);
                }
            };
            box.image=new ImageView(screen);
            box.image.setBackground(screen.bg(screen.CANVAS,10));box.image.setClipToOutline(true);
            square.addView(box.image,new FrameLayout.LayoutParams(-1,-1));
            tile.addView(square,new LinearLayout.LayoutParams(-1,-2));
            ui.space(tile,4);
            box.date=ui.center(tile,"",12,screen.MUTED,475);
            if(bit==VIDEO){
                box.chat=ui.button(tile,"In chat",false,()->{if(box.row!=null)screen.jump(box.row.id);});
                box.chat.setTextSize(13);ui.pad(box.chat,1,3,1,3);box.chat.setBackground(ui.touch(Color.TRANSPARENT,10));
                box.chat.setLayoutParams(new LinearLayout.LayoutParams(-1,screen.px(48)));
            }
        }else{
            ui.line(tile);
            ui.pad(tile,1,0,1,12);
            ui.space(tile,12);
            box.label=ui.text(tile,"",17,screen.NAVY,575);
            box.label.setSingleLine(true);box.label.setEllipsize(android.text.TextUtils.TruncateAt.END);
            ui.space(tile,5);box.date=ui.text(tile,"",14,screen.MUTED,430);
        }
        tile.setOnClickListener(v->{
            if(!active()||box.row==null)return;
            if(bit==VIDEO)screen.movie(email,box.row,null,false);else screen.jump(box.row.id);
        });
        return box;
    }
    private void reset(Tile box){
        box.position=RecyclerView.NO_POSITION;box.row=null;box.tile.setEnabled(false);box.tile.setContentDescription(null);
        box.date.setText("");if(box.label!=null)box.label.setText("");
        if(box.chat!=null)box.chat.setEnabled(false);
        if(box.image!=null){
            box.image.setTag(null);box.image.setScaleType(ImageView.ScaleType.CENTER);
            box.image.setImageDrawable(screen.ui.icon(bit==VIDEO?"play":"photo",screen.TEAL,28));
        }
    }
    @Override public void onBindViewHolder(@NonNull Tile box,int position){
        bindTile(box,position);
    }
    private void bindTile(Tile box,int position){
        reset(box);
        if(!active())return;
        int page=position/PAGE;near=page;
        List<Threads.Item> rows=pages.get(page);
        box.position=position;
        if(rows==null)request(page);
        // Read the adjacent metadata page about half a page before the edge.
        if(position%PAGE>=PAGE/2)request(page+1);
        if(position%PAGE<PAGE/2)request(page-1);
        if(rows==null)return;
        Threads.Item row=rows.get(position%PAGE);
        box.row=row;box.tile.setEnabled(true);
        if(!gallery){
            box.label.setText(!row.title.isEmpty()?row.title:!row.address.isEmpty()?row.address:row.kind);
            box.date.setText(screen.getString(sms.backup.plus.R.string.media_row_date,History.caption(row),screen.stamp(row.ms,true)));
            return;
        }
        String when=screen.stamp(row.ms,false);box.date.setText(when);
        box.tile.setContentDescription((bit==VIDEO?"Play video":"Show photo in conversation")+" from "+when);
        if(box.chat!=null)box.chat.setEnabled(true);
        restore(box);
        if(box.tile.isAttachedToWindow())schedule();
    }
    private static void paint(Tile box,Bitmap image){
        box.image.setScaleType(ImageView.ScaleType.CENTER_CROP);
        box.image.setImageBitmap(image);box.image.setTag(box.row.id);
    }
    private void restore(Tile box){
        if(box.image.getTag()!=null)return;
        Bitmap image=previews.peek(box.row.id);
        if(image!=null)paint(box,image);
    }
    void show(int at,String id,Bitmap image){
        RecyclerView.ViewHolder h=screen.gallery.findViewHolderForAdapterPosition(at);
        if(h instanceof Tile){
            Tile box=(Tile)h;
            if(box.position==at&&box.row!=null&&id.equals(box.row.id))paint(box,image);
        }
    }
    @Override public void onViewAttachedToWindow(@NonNull Tile box){
        int at=box.getAdapterPosition();
        if(at==RecyclerView.NO_POSITION||!active())return;
        if(box.row==null||box.position!=at)bindTile(box,at);
        else if(gallery)restore(box);
        schedule();
    }
    @Override public void onViewDetachedFromWindow(@NonNull Tile box){schedule();}
    @Override public void onViewRecycled(@NonNull Tile box){reset(box);}
    private void schedule(){
        if(!closed&&!scheduled){scheduled=true;main.post(sync);}
    }
    // Collect only the final set of tiles after RecyclerView finishes its layout.
    // Bind-time memory hits are synchronous, even before a tile attaches.
    private void syncViewport(){
        scheduled=false;
        RecyclerView list=screen.gallery;
        if(!active()||list.getAdapter()!=this)return;
        Map<Integer,Threads.Item> rows=new LinkedHashMap<>();
        Map<Integer,Integer> rank=new HashMap<>();
        int first=order.length,last=-1;
        for(int i=0;i<list.getChildCount();i++){
            Tile box=(Tile)list.getChildViewHolder(list.getChildAt(i));
            int at=box.getAdapterPosition();
            if(at<0||at>=order.length||box.position!=at)continue;
            first=Math.min(at,first);last=Math.max(at,last);
            if(box.row==null){
                if(pages.containsKey(at/PAGE))bindTile(box,at);else request(at/PAGE);
            }
            if(!gallery||box.row==null||box.image.getTag()!=null)continue;
            restore(box);
            if(box.image.getTag()==null){rows.put(at,box.row);rank.put(at,GalleryPreviews.VISIBLE);}
        }
        if(last>=0){
            near=(first+(last-first)/2)/PAGE;
            request(near+direction);
        }
        if(!gallery)return;
        if(last>=0&&!stale){
            // Always warm from local storage. At rest, at most three upcoming
            // photos may also use approved automatic unmetered reads.
            for(int i=1;i<=9;i++){
                int at=direction>0?last+i:first-i;
                warm(at,!moving&&i<=3&&bit==PHOTO?GalleryPreviews.AHEAD:GalleryPreviews.LOCAL,rows,rank);
                if(i<=3)warm(direction>0?first-i:last+i,GalleryPreviews.LOCAL,rows,rank);
            }
        }
        previews.update(rows,rank);
    }
    private void warm(int at,int priority,Map<Integer,Threads.Item> rows,Map<Integer,Integer> rank){
        if(at<0||at>=order.length)return;
        List<Threads.Item> page=pages.get(at/PAGE);
        if(page==null){request(at/PAGE);return;}
        Threads.Item item=page.get(at%PAGE);
        if(previews.peek(item.id)==null){rows.put(at,item);rank.put(at,priority);}
    }
}
